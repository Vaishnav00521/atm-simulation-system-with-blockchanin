/*
 * A made-up business for the screenshot tests, so that they need no server and always show the
 * same amounts and dates. The names and numbers are invented.
 */
const json = (body, status = 200) => ({ status, contentType: 'application/json', body: JSON.stringify(body) });

const business = {
  id: 1,
  legalName: 'Sharma Engineering Works',
  role: 'OWNER',
  udyamCategory: 'MICRO',
  activity: 'MANUFACTURING',
  udyamNumber: 'UDYAM-MH-01-0000001',
  gstin: '27ABCDE1234F1Z5',
  upiId: 'sharma@okbank',
};

const invoice = (id, number, buyerId, buyerName, invoiceDate, dueDate, total, paid, status, daysOverdue) => ({
  id, number, buyerId, buyerName, invoiceDate, dueDate,
  total, paid, balance: total - paid, status, daysOverdue,
});

const invoices = [
  invoice(1, 'INV-101', 1, 'Mehta Industries', '2026-10-02', '2026-11-16', 184500, 50000, 'OVERDUE', 28),
  invoice(2, 'INV-102', 2, 'Patil Traders', '2026-09-05', '2026-10-05', 62000, 0, 'OVERDUE', 70),
  invoice(3, 'INV-103', 3, 'Iyer Components', '2026-11-25', '2026-12-18', 98750, 0, 'OPEN', 0),
  invoice(4, 'INV-104', 1, 'Mehta Industries', '2026-12-01', '2027-01-15', 41200, 0, 'OPEN', 0),
  invoice(5, 'INV-105', 4, 'Khan Fabricators', '2026-11-01', '2026-12-01', 27300, 27300, 'PAID', 0),
];

const buyers = [
  { id: 1, name: 'Mehta Industries', phone: '9876500001', gstin: null, language: 'en', writtenAgreement: true, paymentDays: 45, noReminders: false },
  { id: 2, name: 'Patil Traders', phone: '9876500002', gstin: null, language: 'hi', writtenAgreement: false, paymentDays: null, noReminders: false },
  { id: 3, name: 'Iyer Components', phone: '9876500003', gstin: null, language: 'en', writtenAgreement: true, paymentDays: 30, noReminders: false },
  { id: 4, name: 'Khan Fabricators', phone: '9876500004', gstin: null, language: 'en', writtenAgreement: true, paymentDays: 30, noReminders: false },
];

const settled = (invoiceId, number, daysLate, paidOn, total) => ({ invoiceId, number, dueDate: null, paidOn, daysLate, total });
const noRecord = { paid: 0, rated: 0, late: 0, averageDaysLate: null, typicalDelayDays: null, recent: [] };
const records = {
  1: { paid: 4, rated: 4, late: 3, averageDaysLate: 18, typicalDelayDays: 14, recent: [
    settled(9, 'INV-090', 22, '2026-11-20', 54000), settled(8, 'INV-081', 0, '2026-10-30', 31000),
    settled(7, 'INV-070', 21, '2026-09-28', 77000), settled(6, 'INV-066', 11, '2026-08-19', 45000)] },
  4: { paid: 3, rated: 3, late: 0, averageDaysLate: null, typicalDelayDays: 0, recent: [] },
};
for (const buyer of buyers) buyer.paymentRecord = records[buyer.id] ?? noRecord;

// Weeks from the fixed day, 14 December 2026
const weekly = [196500, 0, 41200, 0, 0, 98750, 0, 0, 0, 0, 0, 0];
const forecast = {
  estimate: true,
  weeks: weekly.map((expected, i) => {
    const start = new Date(Date.UTC(2026, 11, 14 + 7 * i));
    const end = new Date(Date.UTC(2026, 11, 20 + 7 * i));
    return {
      start: start.toISOString().slice(0, 10), end: end.toISOString().slice(0, 10), expected,
      withoutHistory: i === 5 ? 98750 : 0, invoices: expected > 0 ? 1 : 0,
    };
  }),
  later: 0, laterInvoices: 0, notPlaced: 0, notPlacedInvoices: 0, total: 336450,
};

const dashboard = {
  owed: 336450,
  overdue: 196500,
  dueWithin7Days: 98750,
  ageing: { notDue: 139950, upTo30: 134500, upTo60: 0, over60: 62000 },
  topBuyers: [
    { buyerName: 'Mehta Industries', balance: 175700 },
    { buyerName: 'Iyer Components', balance: 98750 },
    { buyerName: 'Patil Traders', balance: 62000 },
  ],
  reminders: [
    { ...invoices[1], step: 'OVERDUE_30' },
    { ...invoices[0], step: 'OVERDUE_15' },
  ],
  features: { paymentRecord: true, forecast: true, reminderPass: true },
};

const detail = {
  ...invoices[0],
  deliveryDate: '2026-10-02',
  description: 'Machined flanges, batch 14',
  subtotal: 156356,
  tax: 28144,
  writtenAgreement: true,
  paymentDays: 45,
  objectedOn: null,
  objectionRemovedOn: null,
  reason: 'LAW_AGREED',
  lawApplies: true,
  interest: 2140,
  rulesConfirmed: false,
  payLink: 'http://localhost:4173/pay/sample-link',
  payments: [{ id: 1, amount: 50000, receivedOn: '2026-11-20', method: 'BANK', reference: 'NEFT 4471', reversed: false }],
  reminders: [{ id: 1, step: 'DUE_TODAY', channel: 'WHATSAPP', body: '', preparedAt: '2026-11-16', sentAt: '2026-11-16' }],
};

const payPage = {
  sellerName: business.legalName,
  buyerName: 'Mehta Industries',
  number: 'INV-101',
  invoiceDate: '2026-10-02',
  dueDate: '2026-11-16',
  total: 184500,
  balance: 134500,
  status: 'OVERDUE',
  upiId: business.upiId,
  upiLink: 'upi://pay?pa=sharma@okbank&pn=Sharma%20Engineering%20Works&am=134500.00&cu=INR&tn=INV-101',
};

export const mockSignedOut = (page) =>
  page.route('**/api/**', (route) => route.fulfill(json({ detail: 'Not signed in' }, 401)));

export const mockPayPage = (page) =>
  page.route('**/api/**', (route) => route.fulfill(json(payPage)));

export async function mockApi(page) {
  const answers = {
    '/api/auth/refresh': { accessToken: 'made-up' },
    '/api/businesses': [business],
    '/api/businesses/invitations': [],
    '/api/businesses/1': business,
    '/api/businesses/1/dashboard': dashboard,
    '/api/businesses/1/forecast': forecast,
    '/api/businesses/1/invoices': invoices,
    '/api/businesses/1/invoices/1': detail,
    '/api/businesses/1/buyers': buyers,
    '/api/businesses/1/members': [
      { userId: 1, phone: '98••••••01', role: 'OWNER', accepted: true },
      { userId: 2, phone: '98••••••02', role: 'STAFF', accepted: true },
    ],
  };
  await page.route('**/api/**', (route) => {
    const answer = answers[new URL(route.request().url()).pathname];
    return route.fulfill(answer ? json(answer) : json({ detail: 'Not found' }, 404));
  });
}
