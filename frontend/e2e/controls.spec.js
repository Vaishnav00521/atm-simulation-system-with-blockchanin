import { expect, test } from '@playwright/test';
import {
  approveWithPasskey, enableAuthenticator, newUsername, register, registerWithPasskey, totp,
} from './support';

const stat = (page, title) => page.getByText(title, { exact: true }).locator('..').locator('p').first();
const balanceOf = (page) => stat(page, 'Account balance');
const frozenBanner = (page) => page.getByRole('region', { name: 'Payments are frozen' });

test('freezing stops a withdrawal, and unfreezing asks for the authenticator code', async ({ page }) => {
  await register(page, newUsername());
  const secret = await enableAuthenticator(page);

  await page.getByRole('button', { name: 'Freeze payments' }).click();
  await expect(page.getByRole('status').filter({ hasText: 'Payments are frozen since' })).toBeVisible();

  await page.getByRole('link', { name: 'Dashboard', exact: true }).click();
  await expect(frozenBanner(page)).toContainText('Money cannot leave this account');
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');

  // Refused before it asks for an approval, and nothing moves
  await page.getByRole('spinbutton', { name: 'Amount' }).fill('25');
  await page.getByRole('button', { name: 'Withdraw now' }).click();
  const overlay = page.getByRole('dialog', { name: 'Withdraw', exact: true });
  await expect(overlay).toContainText('Payments are frozen on this account');
  await overlay.getByRole('button', { name: 'Close' }).click();
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');

  await frozenBanner(page).getByRole('button', { name: 'Unfreeze payments' }).click();
  const approval = page.getByRole('dialog', { name: 'Approve security change' });
  await expect(approval).toContainText('Unfreeze payments on this account');
  // Cancelling leaves it frozen
  await approval.getByRole('button', { name: 'Cancel' }).click();
  await expect(frozenBanner(page)).toBeVisible();

  await frozenBanner(page).getByRole('button', { name: 'Unfreeze payments' }).click();
  await approval.getByLabel('Authenticator code').fill(totp(secret));
  await approval.getByRole('button', { name: 'Approve', exact: true }).click();
  await expect(frozenBanner(page)).toHaveCount(0);
});

test('a lower limit applies at once; a higher one asks for the code and waits a day', async ({ page }) => {
  await register(page, newUsername());
  const secret = await enableAuthenticator(page);

  await page.getByRole('button', { name: 'Your limits' }).click();
  await page.getByLabel('Daily limit').fill('1000');
  await page.getByRole('button', { name: 'Save limits' }).click();
  await expect(page.getByRole('status').filter({ hasText: 'A lower limit applies at once' })).toBeVisible();

  await page.getByRole('link', { name: 'Dashboard', exact: true }).click();
  await expect(stat(page, 'Left to withdraw today')).toHaveText('₹1,000.00');
  await expect(page.getByText('Your limit; the bank’s is ₹50,000.00')).toBeVisible();

  await page.getByRole('link', { name: 'Settings', exact: true }).click();
  await page.getByRole('button', { name: 'Your limits' }).click();
  await page.getByLabel('Daily limit').fill('5000');
  await page.getByRole('button', { name: 'Save limits' }).click();
  const approval = page.getByRole('dialog', { name: 'Approve security change' });
  await expect(approval).toContainText('Raise your own payment limit');
  await approval.getByLabel('Authenticator code').fill(totp(secret));
  await approval.getByRole('button', { name: 'Approve', exact: true }).click();

  await expect(page.getByText(/A raise to ₹5,000\.00 starts/)).toBeVisible();
  await page.getByRole('link', { name: 'Dashboard', exact: true }).click();
  // Still the lower limit: the raise waits
  await expect(stat(page, 'Left to withdraw today')).toHaveText('₹1,000.00');
  // And the person was told
  await page.getByRole('link', { name: /^Alerts/ }).click();
  await page.getByRole('tab', { name: /^Notices/ }).click();
  await expect(page.getByRole('listitem').filter({ hasText: 'Limit change' })).toContainText('Lower it again in Settings');
});

test('the monthly summary shows this month, has a table, and goes back a month', async ({ page }) => {
  await register(page, newUsername());
  const summary = page.getByRole('region', { name: 'Monthly summary' });

  await expect(summary).toContainText('Money in');
  await expect(summary).toContainText('₹1,00,000.00');
  await expect(summary).toContainText('Opening balance, in (1)');

  await summary.getByRole('button', { name: 'Show table' }).click();
  await expect(summary.getByRole('cell', { name: '₹1,00,000.00' }).first()).toBeVisible();
  await expect(summary.getByRole('button', { name: 'Show bars' })).toBeVisible();

  await expect(summary.getByRole('button', { name: 'Next month' })).toBeDisabled();
  await summary.getByRole('button', { name: 'Previous month' }).click();
  await expect(summary).toContainText('Nothing in');
  await expect(summary.getByRole('button', { name: 'Next month' })).toBeEnabled();

  // Privacy mode hides the figures
  await summary.getByRole('button', { name: 'Next month' }).click();
  await page.getByRole('button', { name: 'Hide amounts' }).click();
  await expect(summary).not.toContainText('₹1,00,000.00');
});

test('the next run of a schedule can be skipped, and notices have their own tab', async ({ context, page }) => {
  await registerWithPasskey(context, page, newUsername());
  await page.getByRole('link', { name: 'Scheduled Payments' }).click();
  await page.getByRole('button', { name: 'New Schedule' }).click();
  await page.locator('form select').first().selectOption('WITHDRAW');
  await page.getByPlaceholder('0.00').fill('250');
  await page.getByRole('button', { name: 'Activate Schedule' }).click();
  await approveWithPasskey(page);
  await expect(page.getByRole('cell', { name: '₹250.00' })).toBeVisible();

  await page.getByRole('button', { name: 'Skip next run' }).click();
  await expect(page.getByText('This run is skipped')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Skip next run' })).toHaveCount(0);

  await page.getByRole('link', { name: 'Alerts', exact: true }).click();
  await page.getByRole('tab', { name: /^Notices/ }).click();
  await expect(page.getByText('No notices.')).toBeVisible();
  await page.getByRole('tab', { name: /^Security/ }).click();
  await expect(page.getByText('No alerts.')).toBeVisible();
});

test('the phone menu can freeze payments', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await register(page, newUsername());
  await page.getByRole('button', { name: 'Open menu' }).click();

  await page.getByRole('button', { name: 'Freeze payments' }).click();

  await expect(page.getByRole('button', { name: 'Payments frozen: unfreeze' })).toBeVisible();
});

test('with the features switched off, the app does not offer them', async ({ page }) => {
  // The server says which are off; the screens follow
  await page.route('**/api/config', async (route) => {
    const response = await route.fetch();
    const config = await response.json();
    await route.fulfill({ response, json: { ...config, controls: { freeze: false, ownLimits: false, notices: false, insights: false } } });
  });
  await register(page, newUsername());

  await expect(page.getByRole('heading', { name: 'Account balance' }).or(page.getByText('Account balance', { exact: true }))).toBeVisible();
  await expect(page.getByRole('region', { name: 'Monthly summary' })).toHaveCount(0);

  await page.getByRole('link', { name: 'Settings', exact: true }).click();
  await page.getByRole('button', { name: 'Security' }).first().click();
  await expect(page.getByRole('button', { name: 'Your limits' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Freeze payments' })).toHaveCount(0);

  await page.getByRole('link', { name: /^Alerts/ }).click();
  await expect(page.getByRole('tab', { name: 'Notices' })).toHaveCount(0);
});
