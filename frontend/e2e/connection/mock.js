import { mockApi } from '../visual/mock-api';

/*
 * A pretend bank for the connection screens: the link, its events and Dueflow's series, kept in an
 * object that a test can change while the page is open, as the real server's answers change.
 * Nothing reaches a server. Each call is written down in `calls`, for tests to look at.
 */
const minutesAgo = (minutes) => new Date(Date.now() - minutes * 60_000).toISOString();

export const link = (overrides = {}) => ({
  linkId: '11111111-1111-4111-8111-111111111111',
  state: 'CONNECTED',
  scopes: ['TRANSACTIONS'],
  connectedAt: minutesAgo(60 * 24 * 3),
  lastSyncAt: minutesAgo(4),
  counts: { delivered: 12, retrying: 0, failed: 0 },
  problem: null,
  ...overrides,
});

let counter = 0;
export const event = (overrides = {}) => {
  counter += 1;
  return {
    eventId: `00000000-0000-4000-8000-${String(counter).padStart(12, '0')}`,
    linkId: '11111111-1111-4111-8111-111111111111',
    kind: 'DEPOSIT',
    amount: '12500.00',
    currency: 'INR',
    occurredAt: minutesAgo(10),
    status: 'DELIVERED',
    attempts: 1,
    maxAttempts: 8,
    nextAttemptAt: null,
    deliveredAt: minutesAgo(10),
    lastError: null,
    ...overrides,
  };
};

const day = (offset) => new Date(Date.now() - offset * 86_400_000).toISOString().slice(0, 10);
export const series = () => {
  const points = Array.from({ length: 30 }, (_, index) => {
    const moneyIn = index % 4 === 0 ? 0 : 1500 + ((index * 937) % 9000);
    const moneyOut = index % 3 === 0 ? 0 : 700 + ((index * 611) % 5000);
    return { start: day(29 - index), moneyIn: moneyIn.toFixed(2), moneyOut: moneyOut.toFixed(2), net: (moneyIn - moneyOut).toFixed(2) };
  });
  const sum = (key) => points.reduce((total, point) => total + Number(point[key]), 0);
  return {
    currency: 'INR', bucket: 'DAY', points,
    totals: { moneyIn: sum('moneyIn').toFixed(2), moneyOut: sum('moneyOut').toFixed(2), net: (sum('moneyIn') - sum('moneyOut')).toFixed(2) },
  };
};

export const makeBank = (overrides = {}) => ({
  integration: true,
  approvalRequired: true,
  links: [],
  events: [],
  series: series(),
  seriesStatus: 200,
  calls: [],
  ...overrides,
});

const json = (route, status, body) => route.fulfill({
  status, contentType: status >= 400 ? 'application/problem+json' : 'application/json', body: body === undefined ? '' : JSON.stringify(body),
});

export const mockBank = async (page, bank) => {
  await mockApi(page, {
    'GET /api/config': { currency: 'INR', demoDeposits: true, controls: { integration: bank.integration } },
    'GET /api/approvals/methods': { passkey: false, totp: true },
    'POST /api/approvals/totp': { approvalId: 'approval-1', expiresInSeconds: 120 },
  });

  await page.route('**/api/v1/integration/**', async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const path = url.pathname.replace('/api/v1/integration', '');
    const method = request.method();
    bank.calls.push({ method, path, query: Object.fromEntries(url.searchParams), body: request.postData() ? JSON.parse(request.postData()) : null, approval: request.headers()['x-approval'] });

    if (method === 'GET' && path === '/links') return json(route, 200, bank.links);
    if (method === 'POST' && path === '/links') {
      if (bank.approvalRequired && !request.headers()['x-approval']) {
        return json(route, 403, { title: 'Forbidden', status: 403, code: 'APPROVAL_REQUIRED', message: 'Approve this with your passkey or authenticator code.' });
      }
      const made = link({ state: 'PENDING', connectedAt: null, lastSyncAt: null, scopes: JSON.parse(request.postData()).scopes, counts: { delivered: 0, retrying: 0, failed: 0 } });
      bank.links = [made];
      return json(route, 201, { linkId: made.linkId, code: 'ABCD2345', expiresAt: new Date(Date.now() + 10 * 60_000).toISOString() });
    }
    const one = path.match(/^\/links\/([^/]+)$/);
    if (one) {
      const found = bank.links.find((candidate) => candidate.linkId === one[1]);
      if (!found) return json(route, 404, { title: 'Not Found', status: 404, message: 'Not found' });
      if (method === 'GET') return json(route, 200, found);
      if (method === 'PATCH') {
        found.state = JSON.parse(request.postData()).paused ? 'PAUSED' : 'CONNECTED';
        return json(route, 200, found);
      }
      if (method === 'DELETE') {
        found.state = 'DISCONNECTED';
        return json(route, 204);
      }
    }
    if (method === 'GET' && path === '/events') {
      const status = url.searchParams.get('status');
      const size = Number(url.searchParams.get('size') ?? 20);
      const page = Number(url.searchParams.get('page') ?? 0);
      const all = bank.events.filter((candidate) => !status || candidate.status === status);
      return json(route, 200, { events: all.slice(page * size, page * size + size), page, size, totalElements: all.length });
    }
    const retry = path.match(/^\/events\/([^/]+)\/retry$/);
    if (method === 'POST' && retry) {
      const found = bank.events.find((candidate) => candidate.eventId === retry[1]);
      if (!found) return json(route, 404, { title: 'Not Found', status: 404 });
      found.status = 'RETRYING';
      found.nextAttemptAt = new Date(Date.now() + 5_000).toISOString();
      return json(route, 202, found);
    }
    if (method === 'GET' && path === '/summary') {
      if (bank.seriesStatus !== 200) return json(route, bank.seriesStatus, { title: 'Bad Gateway', status: bank.seriesStatus, message: 'Dueflow could not be reached.' });
      return json(route, 200, bank.series);
    }
    return json(route, 404, { title: 'Not Found', status: 404 });
  });
};
