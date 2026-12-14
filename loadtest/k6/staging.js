// Load test of the demo bank's API, for a staging copy only. See ../README.md.
//
// Each virtual user registers an account, switches on the authenticator, then reads and pays
// with pauses, as a person would. Besides speed it checks that the money stays right: each
// account's balance is what its own payments make it, and a repeated request charges nothing.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { randomBytes } from 'k6/crypto';
import exec from 'k6/execution';
import { currentStep, totp } from './totp.js';

const base = (__ENV.BASE_URL || '').replace(/\/+$/, '');
const users = Number(__ENV.USERS || 50);
const rampMinutes = Number(__ENV.RAMP_MINUTES || 2);
const holdMinutes = Number(__ENV.HOLD_MINUTES || 5);
const PAYEES = 5;

requireStaging();

// Stops before the first request. The accounts it makes can never be deleted from the ledger.
function requireStaging() {
  const match = /^https:\/\/([a-z0-9.-]+)(:\d+)?$/i.exec(base);
  if (!match) {
    throw new Error('BASE_URL must be the https address of the staging API, with no path');
  }
  const host = match[1].toLowerCase().replace(/\.$/, '');
  // The live API, and every Vercel address: the web app there forwards /api to the live API
  if (host === 'global-atm-backend.onrender.com' || host.endsWith('.vercel.app')) {
    throw new Error(`${host} is, or forwards to, the live service. It must not be load tested.`);
  }
  if ((__ENV.STAGING_HOST || '').toLowerCase() !== host) {
    throw new Error(`Set STAGING_HOST=${host} to confirm that this is a staging copy`);
  }
  // An access token lasts ten minutes and the script does not renew it
  if (!(users >= 1 && rampMinutes > 0 && holdMinutes > 0 && rampMinutes + holdMinutes <= 8)) {
    throw new Error('USERS, RAMP_MINUTES and HOLD_MINUTES must be positive, the minutes 8 or less together');
  }
}

export const options = {
  scenarios: {
    people: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: `${rampMinutes}m`, target: users },
        { duration: `${holdMinutes}m`, target: users },
        { duration: '30s', target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<2000', 'p(99)<5000'],
    checks: ['rate>0.99'],
  },
};

// This virtual user's account, kept from one iteration to the next
let me = null;
let attempts = 0;
let payments = 0;

function call(name, method, path, { body, token, headers } = {}) {
  const all = Object.assign({ 'Content-Type': 'application/json' }, headers);
  const bearer = token || (me && me.token);
  if (bearer) {
    all.Authorization = `Bearer ${bearer}`;
  }
  return http.request(method, base + path, body ? JSON.stringify(body) : null, {
    headers: all,
    tags: { name },
  });
}

function ok(response, name) {
  return check(response, { [`${name} answers 200`]: (r) => r.status === 200 });
}

function register(username, password) {
  const response = call('register', 'POST', '/api/auth/register', {
    body: { username, password, confirmPassword: password },
  });
  return ok(response, 'register') ? response.json('token') : null;
}

export function setup() {
  const run = Date.now().toString(36);
  // Made afresh for each run, so that no password for the accounts left behind is written down
  const password = Array.from(new Uint8Array(randomBytes(16)), (b) => b.toString(16).padStart(2, '0')).join('');
  const payees = [];
  for (let i = 1; i <= PAYEES; i++) {
    const username = `k6${run}p${i}`;
    if (!register(username, password)) {
      exec.test.abort('Could not register. Check the address and the rate limits (see loadtest/README.md).');
    }
    payees.push(username);
  }
  return { run, password, payees };
}

function join(data) {
  attempts++;
  const username = `k6${data.run}u${exec.vu.idInTest}a${attempts}`;
  const token = register(username, data.password);
  if (!token) {
    return null;
  }
  const started = call('totp setup', 'POST', '/api/totp/setup', { token, body: { password: data.password } });
  if (!ok(started, 'totp setup')) {
    return null;
  }
  const secret = started.json('secret');
  const step = currentStep();
  const enabled = call('totp verify', 'POST', '/api/totp/verify-setup', {
    token,
    body: { code: totp(secret, step) },
  });
  const balances = call('balances', 'GET', '/api/dashboard/metrics', { token });
  if (!ok(enabled, 'totp verify') || !ok(balances, 'balances')) {
    return null;
  }
  return { token, secret, lastStep: step, balance: balances.json('balance'), unsure: false };
}

function pay(data, kind, body) {
  const headers = { 'Idempotency-Key': `k6-${data.run}-${exec.vu.idInTest}-${++payments}` };
  if (kind !== 'deposit') {
    // A code approves one thing, so wait for the next one if this half minute's is spent
    const step = Math.max(me.lastStep + 1, currentStep());
    if (step > currentStep() + 1) {
      return;
    }
    me.lastStep = step;
    const approval = call('approve', 'POST', '/api/approvals/totp', {
      body: Object.assign({ type: kind.toUpperCase(), code: totp(me.secret, step) }, body),
    });
    if (!ok(approval, 'approve')) {
      return;
    }
    headers['X-Approval'] = approval.json('approvalId');
  }
  const first = call(kind, 'POST', `/api/payments/${kind}`, { body, headers });
  if (!ok(first, kind)) {
    me.unsure = true; // it may or may not have happened, so the balance can no longer be predicted
    return;
  }
  me.balance += kind === 'deposit' ? body.amount : -body.amount;
  // A client that lost the answer and asks again
  if (Math.random() < 0.2) {
    const again = call(`${kind} again`, 'POST', `/api/payments/${kind}`, { body, headers });
    check(again, {
      'a repeated request charges nothing': (r) => r.status === 200
        && r.headers['Idempotent-Replayed'] === 'true' && r.json('reference') === first.json('reference'),
    });
  }
}

export default function (data) {
  if (!me) {
    me = join(data);
    sleep(5);
    return;
  }
  const choice = Math.random();
  if (choice < 0.35) {
    const response = call('balances', 'GET', '/api/dashboard/metrics');
    if (ok(response, 'balances') && !me.unsure) {
      check(response, { 'the balance is what the payments make it': (r) => r.json('balance') === me.balance });
    }
  } else if (choice < 0.55) {
    ok(call('history', 'GET', '/api/transactions?page=0&size=10'), 'history');
  } else if (choice < 0.68) {
    ok(call('limits', 'GET', '/api/limits'), 'limits');
  } else if (choice < 0.76) {
    ok(call('activity', 'GET', '/api/audit/events?page=0&size=20'), 'activity');
  } else if (choice < 0.82) {
    ok(call('alerts', 'GET', '/api/alerts'), 'alerts');
  } else if (choice < 0.94) {
    pay(data, 'withdraw', { amount: 1 });
  } else if (choice < 0.98) {
    pay(data, 'transfer', { amount: 1, recipient: data.payees[exec.vu.idInTest % PAYEES] });
  } else {
    pay(data, 'deposit', { amount: 1 });
  }
  sleep(5 + Math.random() * 10);
}
