import { expect, test } from '@playwright/test';
import { readFile } from 'node:fs/promises';
import {
  approveWithPasskey, enableAuthenticator, newUsername, register, registerWithPasskey, totp,
} from './support';

const history = (page) => page.getByRole('region', { name: 'Transaction history' });
const rows = (page) => history(page).locator('tbody tr');
const stat = (page, title) => page.getByText(title, { exact: true }).locator('..').locator('p').first();
const balanceOf = (page) => stat(page, 'Account balance');

const amountOf = async (locator) => Number((await locator.innerText()).replace(/[^0-9.]/g, ''));

test('withdraw, then find it in the history with its receipt', async ({ context, page }) => {
  await registerWithPasskey(context, page, newUsername());
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');
  await expect(stat(page, 'Left to withdraw today')).toHaveText('₹50,000.00');
  const before = await amountOf(balanceOf(page));

  await page.getByRole('textbox', { name: 'Amount' }).or(page.getByRole('spinbutton', { name: 'Amount' })).fill('40');
  await page.getByRole('button', { name: 'Withdraw now' }).click();
  await expect(page.getByRole('dialog', { name: 'Approve withdrawal' })).toContainText('₹40.00');
  await approveWithPasskey(page);
  const overlay = page.getByRole('dialog', { name: 'Withdraw', exact: true });
  await expect(overlay.getByText('Success')).toBeVisible();
  await overlay.getByRole('button', { name: 'Close' }).click();

  await expect.poll(() => amountOf(balanceOf(page))).toBeCloseTo(before - 40, 2);
  await expect(stat(page, 'Left to withdraw today')).toHaveText('₹49,960.00');
  await expect(rows(page).first()).toContainText('Withdraw');
  await expect(rows(page).first()).toContainText('−₹40.00');
  await expect(rows(page).first()).toContainText('Success');

  // The figures survive a reload: they come from the server
  await page.reload();
  await expect(rows(page).first()).toContainText('−₹40.00');

  await history(page).getByLabel('Filter by type').selectOption('WITHDRAW');
  await expect(rows(page)).toHaveCount(1);
  await rows(page).first().getByRole('button', { name: 'View' }).click();
  const details = page.getByRole('dialog', { name: 'Transaction details' });
  await expect(details).toContainText('TXN-');
  const [receipt] = await Promise.all([
    page.waitForEvent('download'),
    details.getByRole('button', { name: 'Download receipt' }).click(),
  ]);
  expect((await readFile(await receipt.path())).subarray(0, 5).toString()).toBe('%PDF-');
});

test('a transfer appears on the recipient’s screen without a reload', async ({ browser, context, page }) => {
  const recipient = newUsername();
  const elsewhere = await browser.newContext();
  const theirs = await elsewhere.newPage();
  await register(theirs, recipient);
  await expect(theirs.getByRole('status').filter({ hasText: 'Live' })).toBeVisible();
  // A new account starts with play money: wait for that history, or the count can be taken too early
  await expect(rows(theirs).first()).toBeVisible();
  const before = await rows(theirs).count();
  await registerWithPasskey(context, page, newUsername());

  await page.getByRole('tab', { name: 'Transfer' }).click();
  await page.getByRole('spinbutton', { name: 'Amount' }).fill('7');
  await page.getByRole('textbox', { name: 'Recipient username' }).fill(recipient);
  await page.getByRole('button', { name: 'Transfer now' }).click();
  await expect(page.getByRole('dialog', { name: 'Approve transfer' })).toContainText(recipient);
  await approveWithPasskey(page);
  await expect(page.getByRole('dialog', { name: 'Transfer', exact: true }).getByText('Success')).toBeVisible();

  await expect(rows(theirs)).toHaveCount(before + 1);
  await expect(rows(theirs).first()).toContainText('+₹7.00');
  await elsewhere.close();
});

test('the assistant answers questions and cannot move money', async ({ page }) => {
  await register(page, newUsername());
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');
  await page.getByRole('button', { name: 'Ask Lisa' }).click();
  const chat = page.getByRole('region', { name: 'Lisa' });
  const say = async (text) => {
    await chat.getByRole('textbox').fill(text);
    await chat.getByRole('button', { name: 'Send' }).click();
  };

  await say('withdraw ₹15');
  await expect(chat.getByText(/I cannot move money/)).toBeVisible();
  await expect(chat.getByRole('dialog')).toHaveCount(0);
  await say('balance');
  await expect(chat.getByText('Your balance is 100000.00 INR.')).toBeVisible();
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');
});

test('a large payment raises an alert, which can be marked as seen', async ({ context, page }) => {
  await registerWithPasskey(context, page, newUsername());
  await page.getByRole('spinbutton', { name: 'Amount' }).fill('30000');
  await page.getByRole('button', { name: 'Withdraw now' }).click();
  await approveWithPasskey(page);
  const overlay = page.getByRole('dialog', { name: 'Withdraw', exact: true });
  await overlay.getByRole('button', { name: 'Close' }).click();

  const link = page.getByRole('link', { name: /^Alerts/ });
  await expect(link).toContainText('1');
  await link.click();
  await expect(page.getByRole('listitem').filter({ hasText: 'Large payment' })).toContainText('WITHDRAW of INR 30000.00');
  await page.getByRole('button', { name: 'Mark as seen' }).click();
  await expect(page.getByText('0 not yet seen', { exact: true })).toBeVisible();
  await expect(link).toHaveText('Alerts');
});

const shield = (page) => page.getByRole('dialog', { name: 'Privacy Shield Active' });

test('scrolling and touching keep the privacy shield away; being idle brings it down', async ({ page }) => {
  await page.clock.install();
  await register(page, newUsername());
  await expect(rows(page).first()).toBeVisible();
  const main = page.locator('main');
  // A real scroll of the panel: it does not reach the window unless listened for on the way down
  const scroll = () => main.evaluate((panel) => new Promise((done) => {
    panel.addEventListener('scroll', done, { once: true });
    panel.scrollTop = panel.scrollTop ? 0 : 200;
  }));

  await page.clock.fastForward('01:50');
  await scroll();
  await page.clock.fastForward('01:50');
  await expect(shield(page)).toHaveCount(0);
  await main.evaluate((panel) => panel.dispatchEvent(new Event('touchmove')));
  await page.clock.fastForward('01:50');
  await expect(shield(page)).toHaveCount(0);
  // Still signed in well past five minutes, so both also count against the automatic sign-out
  await expect(page).toHaveURL(/\/dashboard$/);

  await page.clock.fastForward('02:05');
  await expect(shield(page)).toBeVisible();
});

test('the passkey window does not set off the privacy shield, leaving the page does', async ({ context, page }) => {
  await registerWithPasskey(context, page, newUsername());
  // As the system's passkey window does: the page loses focus while it is open
  await page.evaluate(() => {
    const get = navigator.credentials.get.bind(navigator.credentials);
    navigator.credentials.get = (options) => {
      window.dispatchEvent(new Event('blur'));
      return get(options);
    };
  });
  await page.getByRole('spinbutton', { name: 'Amount' }).fill('12');
  await page.getByRole('button', { name: 'Withdraw now' }).click();
  await approveWithPasskey(page);
  await expect(page.getByRole('dialog', { name: 'Withdraw', exact: true }).getByText('Success')).toBeVisible();
  await expect(shield(page)).toHaveCount(0);

  await page.evaluate(() => window.dispatchEvent(new Event('blur')));
  await expect(shield(page)).toBeVisible();
});

test('without a passkey or authenticator nothing can be withdrawn', async ({ page }) => {
  await register(page, newUsername());
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');
  await expect(page.getByRole('link', { name: 'add a passkey or an authenticator app' })).toBeVisible();

  await page.getByRole('spinbutton', { name: 'Amount' }).fill('40');
  await page.getByRole('button', { name: 'Withdraw now' }).click();

  await expect(page.getByRole('dialog', { name: 'Withdraw', exact: true })).toContainText('authenticator app');
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');
});

test('the authenticator code approves a withdrawal, and cancelling moves nothing', async ({ page }) => {
  await register(page, newUsername());
  const secret = await enableAuthenticator(page);
  await page.getByRole('link', { name: 'Dashboard', exact: true }).click();
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');

  const amount = page.getByRole('spinbutton', { name: 'Amount' });
  const approval = page.getByRole('dialog', { name: 'Approve withdrawal' });
  await amount.fill('25');
  await page.getByRole('button', { name: 'Withdraw now' }).click();
  await approval.getByRole('button', { name: 'Cancel' }).click();
  await expect(approval).toHaveCount(0);
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');

  await page.getByRole('button', { name: 'Withdraw now' }).click();
  await approval.getByLabel('Authenticator code').fill(totp(secret));
  await approval.getByRole('button', { name: 'Approve', exact: true }).click();

  await expect(page.getByRole('dialog', { name: 'Withdraw', exact: true }).getByText('Success')).toBeVisible();
  await expect.poll(() => amountOf(balanceOf(page))).toBeCloseTo(99_975, 2);
});

test('a withdrawal over the daily limit is refused and nothing moves', async ({ page }) => {
  await register(page, newUsername());
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');

  await page.getByRole('spinbutton', { name: 'Amount' }).fill('50000.01');
  await page.getByRole('button', { name: 'Withdraw now' }).click();

  const overlay = page.getByRole('dialog', { name: 'Withdraw', exact: true });
  await expect(overlay).toContainText(/limit/i);
  await expect(overlay.getByRole('heading', { name: 'Failed' })).toBeVisible();
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');
  await overlay.getByRole('button', { name: 'Close' }).click();

  await history(page).getByRole('button', { name: 'Failed', exact: true }).click();
  await expect(rows(page)).toHaveCount(1);
  await expect(rows(page).first()).toContainText('50000.01 INR');
  await expect(rows(page).first()).toContainText(/limit exceeded/i);
  await expect(rows(page).first()).toContainText('Failed');
});

test('a payment with no answer stays Processing', async ({ page }) => {
  await register(page, newUsername());
  await expect(balanceOf(page)).toHaveText('₹1,00,000.00');
  await page.route('**/api/payments/deposit', (route) => route.abort());

  await page.getByRole('tab', { name: 'Deposit' }).click();
  await page.getByRole('spinbutton', { name: 'Amount' }).fill('5');
  await page.getByRole('button', { name: 'Deposit now' }).click();

  const overlay = page.getByRole('dialog', { name: 'Deposit', exact: true });
  await expect(overlay.getByRole('heading', { name: 'Processing' })).toBeVisible();
  await expect(overlay).toContainText('has not confirmed');
  await overlay.getByRole('button', { name: 'Close' }).click();
});

test('a scheduled payment is approved, listed in rupees and can be cancelled', async ({ context, page }) => {
  await registerWithPasskey(context, page, newUsername());
  await page.getByRole('link', { name: 'Scheduled Payments' }).click();
  await page.getByRole('button', { name: 'New Schedule' }).click();
  await page.locator('form select').first().selectOption('WITHDRAW');
  await page.getByPlaceholder('0.00').fill('250');
  await page.getByRole('button', { name: 'Activate Schedule' }).click();
  await approveWithPasskey(page);

  await expect(page.getByRole('cell', { name: '₹250.00' })).toBeVisible();
  await page.getByRole('button', { name: 'Cancel schedule' }).click();
  await expect(page.getByText('Cancelled', { exact: true })).toBeVisible();
});

test('the blockchain screens are gone, and the language reaches the navigation', async ({ page }) => {
  await register(page, newUsername());

  for (const name of ['Wallet', 'Network', 'Smart Contracts']) {
    await expect(page.getByRole('link', { name, exact: true })).toHaveCount(0);
  }
  await page.goto('/wallet');
  await expect(page).toHaveURL(/\/dashboard$/);

  await page.getByRole('button', { name: 'Español' }).click();
  await expect(page.getByRole('link', { name: 'Pagos programados' })).toBeVisible();
});
