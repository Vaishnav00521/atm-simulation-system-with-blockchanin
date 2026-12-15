/*
 * A fixed, made-up account for the screenshot tests, so every run draws the same screens.
 * Answers every /api request in the browser; nothing reaches a server.
 */
const at = (minutesAgo) => new Date(Date.parse('2026-12-14T10:30:00Z') - minutesAgo * 60_000).toISOString();

const transactions = [
  { id: 6, reference: 'TXN-1006', type: 'WITHDRAW', direction: 'OUT', amount: '2500.00', currency: 'INR', status: 'SUCCESS', counterparty: null, balanceAfter: '98450.00', timestamp: at(12) },
  { id: 5, reference: 'TXN-1005', type: 'TRANSFER', direction: 'IN', amount: '1200.00', currency: 'INR', status: 'SUCCESS', counterparty: 'meera', balanceAfter: '100950.00', timestamp: at(95) },
  { id: 4, reference: 'TXN-1004', type: 'TRANSFER', direction: 'OUT', amount: '750.00', currency: 'INR', status: 'SUCCESS', counterparty: 'kabir', balanceAfter: '99750.00', timestamp: at(60 * 26) },
  { id: 3, reference: 'TXN-1003', type: 'DEPOSIT', direction: 'IN', amount: '500.00', currency: 'INR', status: 'SUCCESS', counterparty: null, balanceAfter: '100500.00', timestamp: at(60 * 27) },
  { id: 1, reference: 'TXN-1001', type: 'OPENING', direction: 'IN', amount: '100000.00', currency: 'INR', status: 'SUCCESS', counterparty: null, balanceAfter: '100000.00', timestamp: at(60 * 75) },
];

const ANSWERS = {
  'POST /api/auth/refresh': { token: 'visual-test', username: 'demo', antiPhishingPhrase: 'blue heron', totpEnabled: true },
  'GET /api/config': { currency: 'INR', demoDeposits: true },
  'GET /api/dashboard/metrics': { balance: '98450.00', currency: 'INR' },
  'GET /api/limits': { dailyLimit: 50000, dailyUsed: 12500, weeklyLimit: 200000, weeklyUsed: 48000, currency: 'INR' },
  'GET /api/transactions': { items: transactions, totalElements: transactions.length, totalPages: 1 },
  'GET /api/transactions/failed': { items: [], totalElements: 0, totalPages: 0 },
  'GET /api/alerts': {
    alerts: [
      { id: 2, kind: 'LARGE_AMOUNT', detail: 'WITHDRAW of INR 30000.00', reference: 'TXN-0998', createdAt: at(300), acknowledgedAt: null },
      { id: 1, kind: 'NEW_DEVICE', detail: 'Signed in from a new browser', reference: null, createdAt: at(4000), acknowledgedAt: at(3900) },
    ],
    unacknowledged: 1,
  },
  'GET /api/approvals/methods': { passkey: true, totp: true },
  'GET /api/schedules': [
    { id: 1, type: 'TRANSFER', amount: '1500.00', currency: 'INR', targetAddress: 'meera', cronExpression: '0 0 12 1 * *', active: true, nextExecutionTime: '2027-01-01T12:00:00' },
    { id: 2, type: 'WITHDRAW', amount: '250.00', currency: 'INR', targetAddress: null, cronExpression: '0 0 12 * * MON', active: false, nextExecutionTime: null },
  ],
  'GET /api/totp/status': { enabled: true, recoveryCodesLeft: 8 },
  'GET /api/auth/webauthn/credentials': [{ id: 1, label: 'Work laptop', createdAt: at(60 * 24 * 9) }],
  'GET /api/audit/events': {
    events: [
      { id: 3, action: 'LOGIN', outcome: 'SUCCESS', detail: 'Signed in with a passkey', ipAddress: '203.0.113.7', timestamp: at(15) },
      { id: 2, action: 'WITHDRAW', outcome: 'SUCCESS', detail: 'WITHDRAW 2500.00 INR', ipAddress: '203.0.113.7', timestamp: at(12) },
      { id: 1, action: 'LOGIN_FAILED', outcome: 'FAILURE', detail: 'Wrong password', ipAddress: '198.51.100.4', timestamp: at(60 * 30) },
    ],
    totalPages: 1,
    totalEvents: 3,
  },
};

/** Answers the app's API calls from ANSWERS; anything else gets an empty success. */
export const mockApi = async (page) => {
  await page.route('**/api/**', (route) => {
    const request = route.request();
    const key = `${request.method()} ${new URL(request.url()).pathname}`;
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(ANSWERS[key] ?? {}) });
  });
  // No live updates in screenshots: the socket is refused, so the dot says "Connecting"
  await page.route('**/ws', (route) => route.abort());
};

/** As mockApi, but signed out: the refresh cookie is not accepted. */
export const mockSignedOut = async (page) => {
  await page.route('**/api/**', (route) => route.fulfill({ status: 401, contentType: 'application/json', body: '{"code":"UNAUTHENTICATED"}' }));
};
