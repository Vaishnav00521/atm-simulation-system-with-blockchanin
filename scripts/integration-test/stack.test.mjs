// The two apps and the gateway, running as in docker-compose.integration.yml, tested through their real
// addresses: a person links the accounts, pays, and the payment turns up in Dueflow; and what goes wrong
// (a duplicate, a bad signature, the receiver being down) is handled and can be seen.
//
//   node scripts/integration-env.mjs
//   docker compose -f docker-compose.integration.yml up --build -d
//   node --test scripts/integration-test/stack.test.mjs
//
// Needs Node 22 and Docker. It creates its own accounts and a link, and ends the link at the end.
// The two secrets come from .env (or the environment) and are never printed.
import { after, before, describe, it } from 'node:test';
import assert from 'node:assert/strict';
import { createHash, createHmac, randomBytes, randomUUID } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
const composeFile = join(root, 'docker-compose.integration.yml');

const GATEWAY = process.env.GATEWAY_URL ?? 'http://localhost:8000';
const CASHFLOW_WEB = process.env.CASHFLOW_WEB_URL ?? 'http://127.0.0.1:8001';
// Published for these tests only: the gateway never routes /api/v1/service/**
const BANK_DIRECT = process.env.BANK_DIRECT_URL ?? 'http://127.0.0.1:8181';
const CASHFLOW_DIRECT = process.env.CASHFLOW_DIRECT_URL ?? 'http://127.0.0.1:8191';

const PASSWORD = 'correct-horse-battery';

// ---- settings -------------------------------------------------------------------------------------

const fromFile = () => {
  const file = join(root, '.env');
  if (!existsSync(file)) return {};
  return Object.fromEntries(
    readFileSync(file, 'utf8').split(/\r?\n/)
      .map((line) => line.match(/^([A-Z0-9_]+)=(.*)$/)).filter(Boolean).map((m) => [m[1], m[2].trim()]),
  );
};
const settings = { ...fromFile(), ...process.env };
const BANK_SECRET = settings.BANK_TO_CASHFLOW_SECRET;
const CASHFLOW_SECRET = settings.CASHFLOW_TO_BANK_SECRET;

// ---- plumbing -------------------------------------------------------------------------------------

const compose = (...args) =>
  execFileSync('docker', ['compose', '-f', composeFile, ...args], { encoding: 'utf8', cwd: root, maxBuffer: 64 * 1024 * 1024 });

const sql = (statement) =>
  compose('exec', '-T', 'bank-db', 'psql', '-U', 'atm_owner', '-d', 'atm', '-At', '-F', '|', '-c', statement).trim();

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Tries until the check returns something other than false/undefined, or the time is up. */
const eventually = async (what, check, { seconds = 30, every = 1000 } = {}) => {
  const until = Date.now() + seconds * 1000;
  let last;
  while (Date.now() < until) {
    try {
      last = await check();
      if (last) return last;
    } catch (error) {
      last = error;
    }
    await sleep(every);
  }
  throw new Error(`Gave up waiting for ${what}${last instanceof Error ? `: ${last.message}` : ''}`);
};

const call = async (base, method, path, { body, token, headers = {}, raw } = {}) => {
  const response = await fetch(base + path, {
    method,
    redirect: 'manual',
    headers: {
      ...(body === undefined || raw !== undefined ? {} : { 'Content-Type': 'application/json' }),
      ...(raw !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      'X-Requested-With': 'fetch',
      ...headers,
    },
    body: raw ?? (body === undefined ? undefined : JSON.stringify(body)),
  });
  const text = await response.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  return { status: response.status, json, text, headers: response.headers };
};

/** A call as one service makes it on the other (docs/INTEGRATION.md, section 6). */
const signedCall = (base, method, path, { query = '', body = '', secret, service, timestamp, tamper } = {}) => {
  const ts = timestamp ?? Math.floor(Date.now() / 1000);
  const sortedQuery = query.split('&').filter(Boolean).sort().join('&');
  const canonical = [method, path, sortedQuery, ts, createHash('sha256').update(body).digest('hex')].join('\n');
  const signature = `v1=${createHmac('sha256', Buffer.from(secret, 'base64')).update(canonical).digest('hex')}`;
  return call(base, method, path + (query ? `?${query}` : ''), {
    raw: method === 'GET' ? undefined : tamper ? body + ' ' : body,
    headers: { 'X-Service-Id': service, 'X-Key-Id': '1', 'X-Timestamp': String(ts), 'X-Signature': signature, 'X-Trace-Id': randomUUID() },
  });
};

const asBank = (method, path, options = {}) =>
  signedCall(CASHFLOW_DIRECT, method, path, { secret: BANK_SECRET, service: 'bank', ...options });

/** RFC 6238, as an authenticator app computes it. */
const totp = (secret, stepOffset = 0) => {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  const bits = [...secret].map((c) => alphabet.indexOf(c).toString(2).padStart(5, '0')).join('');
  const key = Buffer.from(bits.match(/.{8}/g).map((byte) => parseInt(byte, 2)));
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30_000) + stepOffset));
  const digest = createHmac('sha1', key).update(counter).digest();
  const offset = digest[digest.length - 1] & 0x0f;
  return String((digest.readUInt32BE(offset) & 0x7fffffff) % 1_000_000).padStart(6, '0');
};

/** The day in India, which is how the Cashflow Platform counts days. */
const indiaToday = () => new Date(Date.now() + 5.5 * 3600 * 1000).toISOString().slice(0, 10);

// ---- the two people and their link ---------------------------------------------------------------

const state = {};

const bankSignUp = async () => {
  const username = `stack${randomBytes(5).toString('hex')}`;
  const made = await call(GATEWAY, 'POST', '/api/auth/register', {
    body: { username, password: PASSWORD, confirmPassword: PASSWORD },
  });
  assert.equal(made.status, 200, `register: ${made.text}`);
  const token = made.json.token;
  assert.ok(token, 'the bank gave a token');
  // An authenticator app is what approves a security change; this is what a person does to get one
  const setup = await call(GATEWAY, 'POST', '/api/totp/setup', { token, body: { password: PASSWORD } });
  assert.equal(setup.status, 200, `totp setup: ${setup.text}`);
  const secret = setup.json.secret;
  const enabled = await call(GATEWAY, 'POST', '/api/totp/verify-setup', { token, body: { code: totp(secret, -1) } });
  assert.equal(enabled.status, 200, `totp enable: ${enabled.text}`);
  return { username, token, secret };
};

/** A code is good once, so a second approval waits for the next half minute, as a person's app would show a new one. */
const approval = async (person, terms = { type: 'CHANGE_SECURITY' }) => {
  const step = () => Math.floor(Date.now() / 30_000);
  if (person.lastStep === step()) await sleep(30_000 - (Date.now() % 30_000) + 500);
  person.lastStep = step();
  const granted = await call(GATEWAY, 'POST', '/api/approvals/totp', {
    token: person.token, body: { ...terms, code: totp(person.secret, 0) },
  });
  assert.equal(granted.status, 200, `approval: ${granted.text}`);
  return granted.json.approvalId;
};

const cashflowSignUp = async () => {
  const phone = `9${100_000_000 + Math.floor(Math.random() * 900_000_000)}`;
  const asked = await call(CASHFLOW_WEB, 'POST', '/api/auth/code', { body: { phone } });
  assert.equal(asked.status, 200, `code: ${asked.text}`);
  assert.ok(asked.json.devCode, 'the sign-in code is shown, as it is on a computer of your own');
  const verified = await call(CASHFLOW_WEB, 'POST', '/api/auth/verify', { body: { phone, code: asked.json.devCode } });
  assert.equal(verified.status, 200, `verify: ${verified.text}`);
  return { phone, token: verified.json.accessToken };
};

const pay = async (path, amount) => {
  // Taking money out needs an approval for exactly this amount
  const approved = path === 'withdraw' ? { 'X-Approval': await approval(state.bank, { type: 'WITHDRAW', amount }) } : {};
  const paid = await call(GATEWAY, 'POST', `/api/payments/${path}`, {
    token: state.bank.token,
    headers: { 'Idempotency-Key': randomUUID(), ...approved },
    body: { amount, currency: 'INR' },
  });
  assert.equal(paid.status, 200, `${path}: ${paid.text}`);
  return paid.json;
};

const bankEvents = async () => {
  const page = await call(GATEWAY, 'GET', `/bank/api/v1/integration/events?linkId=${state.linkId}&size=100`, {
    token: state.bank.token,
  });
  assert.equal(page.status, 200, page.text);
  return page.json.events;
};

/** What the Cashflow Platform holds for today, asked as the bank asks it. */
const cashflowDay = async () => {
  const answer = await asBank('GET', `/api/v1/service/links/${state.linkId}/summary`, { query: `date=${indiaToday()}` });
  assert.equal(answer.status, 200, answer.text);
  return { count: answer.json.count, moneyIn: Number(answer.json.moneyIn), moneyOut: Number(answer.json.moneyOut) };
};

/** One event as the bank holds it, in the form it travels in. */
const eventAsSent = (eventId) => {
  const [id, link, sequence, kind, amount, currency, occurredAt] = sql(
    `select event_id, link_id, sequence, kind, amount, currency, to_char(occurred_at at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') `
    + `from integration_outbox where event_id = '${eventId}'`,
  ).split('|');
  return JSON.stringify({
    eventId: id, linkId: link, type: 'transaction.completed', occurredAt, sequence: Number(sequence),
    data: { kind, amount, currency },
  });
};

// ---- the tests --------------------------------------------------------------------------------------

describe('the Demo Bank and Dueflow together', { concurrency: false }, () => {
  before(async () => {
    assert.ok(BANK_SECRET && CASHFLOW_SECRET, 'BANK_TO_CASHFLOW_SECRET and CASHFLOW_TO_BANK_SECRET must be set (node scripts/integration-env.mjs)');
    await eventually('the gateway', async () => (await call(GATEWAY, 'GET', '/api/v1/health')).status === 200, { seconds: 120 });
    await eventually('Dueflow', async () => (await call(CASHFLOW_WEB, 'GET', '/api/v1/health')).status === 200, { seconds: 120 });
  });

  after(async () => {
    // Leave nothing running: the link ends, and the other side is told
    if (state.linkId && state.bank) {
      await call(GATEWAY, 'DELETE', `/bank/api/v1/integration/links/${state.linkId}`, { token: state.bank.token });
    }
    try {
      compose('start', 'cashflow-api');
    } catch {
      // already running
    }
  });

  it('routes each address to the right app and never routes the service paths', async () => {
    const bankHealth = await call(GATEWAY, 'GET', '/bank/api/v1/health');
    assert.deepEqual([bankHealth.status, bankHealth.json.integration], [200, 'ON']);
    const cashflowHealth = await call(GATEWAY, 'GET', '/cashflow/api/v1/health');
    assert.deepEqual([cashflowHealth.status, cashflowHealth.json.integration], [200, 'ON']);
    assert.equal((await call(GATEWAY, 'GET', '/')).status, 200);
    assert.equal((await call(CASHFLOW_WEB, 'GET', '/')).status, 200);
    const moved = await call(GATEWAY, 'GET', '/cashflow/');
    assert.deepEqual([moved.status, moved.headers.get('location')], [302, 'http://127.0.0.1:8001/']);

    for (const path of ['/api/v1/service/events', '/bank/api/v1/service/events', '/cashflow/api/v1/service/events',
      '/API/V1/SERVICE/events', '/api/v1/%73ervice/events', '//api/v1/service/events', '/api/v1/service']) {
      assert.equal((await call(GATEWAY, 'POST', path, { raw: '{}' })).status, 404, `${path} through the gateway`);
    }
    assert.equal((await call(CASHFLOW_WEB, 'POST', '/api/v1/service/events', { raw: '{}' })).status, 404);
    // The services themselves do answer, and only to a signature
    assert.equal((await call(BANK_DIRECT, 'POST', '/api/v1/service/events', { raw: '{}' })).status, 401);
    assert.equal((await call(CASHFLOW_DIRECT, 'POST', '/api/v1/service/events', { raw: '{}' })).status, 401);
  });

  it('a person links the accounts: consent in the bank, the code in Dueflow', async () => {
    state.bank = await bankSignUp();
    state.cashflow = await cashflowSignUp();
    const business = await call(CASHFLOW_WEB, 'POST', '/api/businesses', {
      token: state.cashflow.token,
      body: { legalName: 'Stack Test Traders', udyamNumber: 'UDYAM-MH-01-0000001', udyamCategory: 'MICRO', activity: 'TRADING' },
    });
    assert.equal(business.status, 200, business.text);
    state.business = business.json.id;

    // Without an approval the bank shares nothing
    const refused = await call(GATEWAY, 'POST', '/bank/api/v1/integration/links', {
      token: state.bank.token, body: { scopes: ['TRANSACTIONS'], consentVersion: '2026-12' },
    });
    assert.equal(refused.status, 403);

    const made = await call(GATEWAY, 'POST', '/bank/api/v1/integration/links', {
      token: state.bank.token, headers: { 'X-Approval': await approval(state.bank) },
      body: { scopes: ['TRANSACTIONS'], consentVersion: '2026-12' },
    });
    assert.equal(made.status, 201, made.text);
    state.linkId = made.json.linkId;
    assert.match(made.json.code, /^[A-Z0-9]{8}$/);

    // The code travels by hand, as it would between two people's screens
    const entered = await call(GATEWAY, 'POST', `/cashflow/api/v1/businesses/${state.business}/bank-link`, {
      token: state.cashflow.token, body: { code: made.json.code },
    });
    assert.equal(entered.status, 201, entered.text);
    assert.equal(entered.json.linked, true);

    const link = await call(GATEWAY, 'GET', `/bank/api/v1/integration/links/${state.linkId}`, { token: state.bank.token });
    assert.equal(link.json.state, 'CONNECTED');
    // The code works once
    const again = await call(GATEWAY, 'POST', `/cashflow/api/v1/businesses/${state.business}/bank-link`, {
      token: state.cashflow.token, body: { code: made.json.code },
    });
    assert.ok([404, 409, 422].includes(again.status), `a used code: ${again.status}`);
  });

  it('SUCCESS: a payment in the bank turns up in Dueflow by itself', async () => {
    const before = await cashflowDay();
    await pay('deposit', '100.00');
    await eventually('the deposit to be delivered', async () => (await bankEvents()).every((e) => e.status === 'DELIVERED') && (await bankEvents()).length === 1);

    const after = await cashflowDay();
    assert.equal(after.count, before.count + 1);
    assert.equal(after.moneyIn - before.moneyIn, 100);

    await pay('withdraw', '30.00');
    await eventually('the withdrawal to be delivered', async () => (await bankEvents()).filter((e) => e.status === 'DELIVERED').length === 2);
    const last = await cashflowDay();
    assert.equal(last.moneyOut - after.moneyOut, 30);

    // The history shows what happened, without anything the person did not agree to share
    const events = await bankEvents();
    assert.deepEqual(events.map((e) => e.kind).sort(), ['DEPOSIT', 'WITHDRAWAL']);
    assert.ok(events.every((e) => e.attempts === 1));
    assert.ok(!JSON.stringify(events).includes(state.bank.username));
  });

  it('the same trace id is in the logs of both services', async () => {
    const [traceId] = sql(`select trace_id from integration_outbox where link_id = '${state.linkId}' order by sequence limit 1`).split('|');
    assert.ok(traceId, 'the event has a trace id');
    const logs = (service) => compose('logs', '--no-log-prefix', '--no-color', service);
    const bankLines = logs('bank-api').split('\n').filter((line) => line.includes(`[${traceId}]`));
    const cashflowLines = logs('cashflow-api').split('\n').filter((line) => line.includes(`[${traceId}]`));
    assert.ok(bankLines.some((line) => line.includes('Event delivered')), 'the bank logged the delivery under the id');
    assert.ok(cashflowLines.some((line) => line.includes('Event stored')), 'Dueflow logged the storing under the same id');
    // Nothing from the payment itself is written down
    for (const line of [...bankLines, ...cashflowLines]) {
      assert.ok(!line.includes(state.bank.username), 'no name in a log line');
      assert.ok(!/amount=/i.test(line), 'no amount in a log line');
    }
  });

  it('DUPLICATE: the same event sent again is answered as seen and changes nothing', async () => {
    const [{ eventId }] = await bankEvents();
    const body = eventAsSent(eventId);
    const before = await cashflowDay();

    const first = await asBank('POST', '/api/v1/service/events', { body });
    const second = await asBank('POST', '/api/v1/service/events', { body });
    assert.equal(first.status, 200, first.text);
    assert.deepEqual(first.json, { eventId, duplicate: true });
    assert.equal(second.status, 200);
    assert.equal(second.json.duplicate, true);
    assert.deepEqual(await cashflowDay(), before);
  });

  it('BAD SIGNATURE: a call that is not signed correctly is refused and stores nothing', async () => {
    const [{ eventId }] = await bankEvents();
    const fresh = JSON.parse(eventAsSent(eventId));
    fresh.eventId = randomUUID();
    fresh.sequence = 9_999;
    const body = JSON.stringify(fresh);
    const before = await cashflowDay();

    const wrongSecret = await asBank('POST', '/api/v1/service/events', { body, secret: CASHFLOW_SECRET });
    const wrongService = await asBank('POST', '/api/v1/service/events', { body, service: 'cashflow' });
    const tampered = await asBank('POST', '/api/v1/service/events', { body, tamper: true });
    const stale = await asBank('POST', '/api/v1/service/events', { body, timestamp: Math.floor(Date.now() / 1000) - 3600 });
    const unsigned = await call(CASHFLOW_DIRECT, 'POST', '/api/v1/service/events', { raw: body });
    const userToken = await call(CASHFLOW_DIRECT, 'POST', '/api/v1/service/events', { raw: body, token: state.cashflow.token });
    for (const [name, answer] of Object.entries({ wrongSecret, wrongService, tampered, stale, unsigned, userToken })) {
      assert.equal(answer.status, 401, `${name}: ${answer.text}`);
    }
    // The same answer for every reason, so that a caller learns nothing about which part was wrong
    assert.equal(new Set([wrongSecret, wrongService, tampered, stale, unsigned, userToken].map((a) => a.text)).size, 1);
    assert.deepEqual(await cashflowDay(), before);
    // The bank refuses a call signed with the bank's own secret, too
    const toBank = await signedCall(BANK_DIRECT, 'POST', '/api/v1/service/links/redeem', {
      body: '{"code":"ABCD2345","businessId":1}', secret: BANK_SECRET, service: 'cashflow',
    });
    assert.equal(toBank.status, 401);
  });

  it('RECEIVER DOWN: events wait, are tried again with a pause, and arrive when Dueflow is back', async () => {
    const before = await cashflowDay();
    compose('stop', 'cashflow-api');
    try {
      assert.notEqual((await call(GATEWAY, 'GET', '/cashflow/api/v1/health')).status, 200, 'the gateway cannot reach Dueflow');
      // The bank carries on while the other side is away
      await pay('deposit', '7.00');
      const waiting = await eventually('a failed first attempt', async () => {
        const events = await bankEvents();
        return events.find((e) => e.status === 'RETRYING' && e.attempts >= 1 && e.lastError);
      }, { seconds: 30 });
      assert.ok(waiting.lastError, 'the reason is shown');
      assert.ok(!waiting.lastError.includes(state.bank.username));
      assert.ok(Date.parse(waiting.nextAttemptAt) > Date.now(), 'the next try is later, not at once');
      const link = await call(GATEWAY, 'GET', `/bank/api/v1/integration/links/${state.linkId}`, { token: state.bank.token });
      assert.ok(['SYNCING', 'ERROR'].includes(link.json.state), `the link says so: ${link.json.state}`);
    } finally {
      compose('start', 'cashflow-api');
      // Whatever happened above, the next test needs it up
      await eventually('Dueflow to be back', async () => (await call(CASHFLOW_WEB, 'GET', '/api/v1/health')).status === 200, { seconds: 120 });
    }

    // The first retry comes after about half a minute; nobody presses a button
    const delivered = await eventually('the waiting event to arrive', async () => {
      const events = await bankEvents();
      return events.find((e) => e.status === 'DELIVERED' && e.amount === '7.00' && e.attempts >= 2);
    }, { seconds: 150, every: 2000 });
    assert.ok(delivered.attempts >= 2);
    assert.equal((await cashflowDay()).moneyIn - before.moneyIn, 7);
    assert.equal((await bankEvents()).filter((e) => e.amount === '7.00').length, 1, 'once, not twice');
  });

  it('ENDING IT: disconnecting in the bank is known in Dueflow, and nothing more is sent', async () => {
    const gone = await call(GATEWAY, 'DELETE', `/bank/api/v1/integration/links/${state.linkId}`, { token: state.bank.token });
    assert.equal(gone.status, 204);
    const view = await eventually('Dueflow to know', async () => {
      const answer = await call(GATEWAY, 'GET', `/cashflow/api/v1/businesses/${state.business}/bank-link`, { token: state.cashflow.token });
      return answer.json?.linked === false || answer.json?.state === 'DISCONNECTED' ? answer.json : null;
    });
    assert.ok(view);
    const sent = (await bankEvents()).length;
    await pay('deposit', '1.00');
    await sleep(5000);
    assert.equal((await bankEvents()).length, sent, 'no event is made for a link that has ended');
  });
});
