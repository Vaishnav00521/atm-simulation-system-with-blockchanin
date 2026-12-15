import { expect, test } from '@playwright/test';
import { signInWithNewBusiness } from './signIn';

const daysAgo = (n) => new Date(Date.now() - n * 86_400_000).toISOString().slice(0, 10);

async function addInvoice(page, number, dateAgo, amount) {
  await page.getByRole('link', { name: 'Invoices', exact: true }).click();
  await page.getByRole('link', { name: 'New invoice' }).click();
  await page.getByLabel('Invoice number').fill(number);
  await page.getByLabel('Invoice date').fill(daysAgo(dateAgo));
  await page.getByLabel('Amount before tax').fill(String(amount));
  await page.getByLabel('GST amount').fill('0');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByTestId('balance')).toHaveText(`₹${amount.toLocaleString('en-IN')}.00`);
}

test('a buyer’s record, the forecast, and today’s reminders one after another', async ({ page }) => {
  await signInWithNewBusiness(page, 'Sharma Fabricators');
  await page.getByRole('link', { name: 'Buyers', exact: true }).click();
  await page.getByRole('button', { name: 'Add a buyer' }).click();
  await page.getByLabel('Name').fill('Mehta Industries');
  await page.getByLabel('Mobile number').fill('9876543210');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByRole('button', { name: 'Mehta Industries' })).toBeVisible();
  // No invoice paid yet: it says so, rather than showing zeros
  await expect(page.getByText('No invoice paid yet, so no record')).toBeVisible();

  // Due 45 days ago, paid today: 45 days late
  await addInvoice(page, 'INV-1', 60, 1000);
  await page.getByLabel('Received (₹)').fill('1000');
  await page.locator('form', { hasText: 'Record a payment' }).getByRole('button', { name: 'Save' }).click();
  await expect(page.getByTestId('balance')).toHaveText('₹0.00');
  await addInvoice(page, 'INV-2', 60, 2000);
  await addInvoice(page, 'INV-3', 60, 500);
  await addInvoice(page, 'INV-4', 0, 3000);

  await page.getByRole('link', { name: 'Buyers', exact: true }).click();
  await expect(page.getByText('Paid late 1 of 1 times, 45 days on average')).toBeVisible();
  await expect(page.getByRole('list', { name: 'Last payments' }).getByRole('listitem')).toHaveText(['INV-1: +45 45 days late']);

  await page.getByRole('link', { name: 'Home', exact: true }).click();
  const forecast = page.getByTestId('forecast');
  await expect(forecast).toContainText('An estimate');
  await expect(forecast).toContainText('It is not a promise');
  // Both overdue invoices are expected this week, the new one in nine weeks (15 + 45 days)
  const rows = forecast.getByRole('listitem');
  await expect(rows.first()).toContainText('₹2,500.00');
  await expect(rows.nth(8)).toContainText('₹3,000.00');
  // This buyer has history, so no amount is marked as placed only on its due date
  await expect(forecast).not.toContainText('no payment history yet');

  // Today's reminders: two are due; the larger first
  await page.getByRole('button', { name: 'Send today’s reminders' }).click();
  await expect(page.getByText('Reminder 1 of 2')).toBeVisible();
  await expect(page.getByTestId('pass-message')).toContainText('INV-2');
  await expect(page.getByRole('link', { name: 'Open WhatsApp' })).toHaveAttribute('href', /wa\.me\/919876543210/);
  await page.getByRole('button', { name: 'I sent it' }).click();
  await expect(page.getByText('Reminder 2 of 2')).toBeVisible();
  await expect(page.getByTestId('pass-message')).toContainText('INV-3');
  // Leaving halfway keeps what was marked sent and leaves the rest due
  await page.getByRole('button', { name: 'Stop here' }).click();
  await expect(page.getByRole('status')).toContainText('All done. 1 sent, 1 left for later.');
  await page.getByRole('button', { name: 'Close' }).click();

  await expect(page.getByRole('button', { name: 'Send today’s reminders' })).toBeVisible();
  await expect(page.getByRole('link', { name: /Mehta Industries · INV-2/ })).toHaveCount(0);
  await page.getByRole('button', { name: 'Send today’s reminders' }).click();
  await expect(page.getByText('Reminder 1 of 1')).toBeVisible();
  await expect(page.getByTestId('pass-message')).toContainText('INV-3');
  await page.getByRole('button', { name: 'Skip for now' }).click();
  await expect(page.getByRole('status')).toContainText('All done. 0 sent, 1 left for later.');
});

test('in Hindi the same screens are in Hindi', async ({ page }) => {
  await signInWithNewBusiness(page, 'Sharma Fabricators');
  await page.getByRole('button', { name: 'हिन्दी' }).click();
  await expect(page.getByText('आने वाला पैसा')).toBeVisible();
  await expect(page.getByTestId('forecast')).toContainText('यह कोई वादा नहीं है');
});
