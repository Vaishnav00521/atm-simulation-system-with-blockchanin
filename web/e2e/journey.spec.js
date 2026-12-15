import { expect, test } from '@playwright/test';
import { signInWithNewBusiness } from './signIn';

test('from sign-in to a reminder, a payment and a case file', async ({ page }) => {
  const problems = [];
  page.on('pageerror', (e) => problems.push(e.message));
  page.on('console', (m) => m.text().includes('Content Security Policy') && problems.push(m.text()));

  await signInWithNewBusiness(page, 'Sharma Fabricators');

  await page.getByRole('link', { name: 'Buyers', exact: true }).click();
  await page.getByRole('button', { name: 'Add a buyer' }).click();
  await page.getByLabel('Name').fill('Mehta Industries');
  await page.getByLabel('Mobile number').fill('9876543210');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByRole('button', { name: 'Mehta Industries' })).toBeVisible();

  const sixtyDaysAgo = new Date(Date.now() - 60 * 86_400_000).toISOString().slice(0, 10);
  await page.getByRole('link', { name: 'Invoices', exact: true }).click();
  await page.getByRole('link', { name: 'New invoice' }).click();
  await page.getByLabel('Invoice number').fill('INV-1');
  await page.getByLabel('Invoice date').fill(sixtyDaysAgo);
  await page.getByLabel('Amount before tax').fill('10000');
  await page.getByLabel('GST amount').fill('1800');
  await page.getByRole('button', { name: 'Save' }).click();

  await expect(page.getByTestId('balance')).toHaveText('₹11,800.00');
  await expect(page.getByText('15 days after acceptance')).toBeVisible();
  await expect(page.getByText('have not yet been checked')).toBeVisible();

  await page.getByRole('button', { name: 'WhatsApp' }).click();
  await expect(page.getByTestId('message')).toContainText('INV-1');
  await expect(page.getByRole('link', { name: 'Open WhatsApp' })).toHaveAttribute('href', /wa\.me\/919876543210/);
  await page.getByRole('button', { name: 'I sent it' }).click();
  await expect(page.getByText('Sent', { exact: true })).toBeVisible();

  const payLink = await page.getByRole('link', { name: 'Payment page for the buyer' }).getAttribute('href');

  await page.getByLabel('Received (₹)').fill('5000');
  await page.locator('form', { hasText: 'Record a payment' }).getByRole('button', { name: 'Save' }).click();
  await expect(page.getByTestId('balance')).toHaveText('₹6,800.00');

  // Reloading restores the session from the cookie
  await page.reload();
  await expect(page.getByTestId('balance')).toHaveText('₹6,800.00');

  await page.getByRole('link', { name: 'Case file' }).click();
  await expect(page.getByRole('heading', { name: 'Payment record: invoice INV-1' })).toBeVisible();
  await expect(page.getByText('₹5,000.00')).toBeVisible();

  await page.getByRole('link', { name: 'Home', exact: true }).click();
  await expect(page.getByTestId('overdue')).toHaveText('₹6,800.00');
  // Nothing is still to fall due, so that list is not there
  await expect(page.getByRole('heading', { name: 'Due next' })).toHaveCount(0);
  await page.screenshot({ path: 'test-results/home.png', fullPage: true });

  await page.getByRole('button', { name: 'हिन्दी' }).click();
  await expect(page.getByText('आपका बकाया पैसा')).toBeVisible();

  await page.goto(payLink);
  await expect(page.getByRole('heading', { name: /Sharma Fabricators/ })).toBeVisible();
  await expect(page.locator('a[href^="upi://pay"]')).toBeVisible();
  await page.screenshot({ path: 'test-results/pay.png', fullPage: true });

  expect(problems).toEqual([]);
});
