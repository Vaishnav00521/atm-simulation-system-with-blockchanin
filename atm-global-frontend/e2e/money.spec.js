import { expect, test } from '@playwright/test';
import { readFile } from 'node:fs/promises';
import { newUsername, register } from './support';

const history = (page) => page.getByRole('region', { name: 'Transaction history' });
const rows = (page) => history(page).locator('tbody tr');
const usdBalance = (page) => page.getByText('USD balance').locator('..').locator('p').first();

const amountOf = async (locator) => Number((await locator.innerText()).replace(/[^0-9.]/g, ''));

test('withdraw, then find it in the history with its receipt', async ({ page }) => {
  await register(page, newUsername());
  await expect(usdBalance(page)).toHaveText(/\$/);
  const before = await amountOf(usdBalance(page));

  await page.getByRole('textbox', { name: 'Amount' }).or(page.getByRole('spinbutton', { name: 'Amount' })).fill('40');
  await page.getByRole('button', { name: 'Withdraw now' }).click();
  const overlay = page.getByRole('dialog', { name: 'Withdraw' });
  await expect(overlay.getByText('Transaction complete')).toBeVisible();
  await overlay.getByRole('button', { name: 'Close' }).click();

  await expect.poll(() => amountOf(usdBalance(page))).toBeCloseTo(before - 40, 2);
  await expect(rows(page).first()).toContainText('Withdraw');
  await expect(rows(page).first()).toContainText('−$40.00');

  // The figures survive a reload: they come from the server
  await page.reload();
  await expect(rows(page).first()).toContainText('−$40.00');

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

test('a transfer appears on the recipient’s screen without a reload', async ({ browser, page }) => {
  const recipient = newUsername();
  const elsewhere = await browser.newContext();
  const theirs = await elsewhere.newPage();
  await register(theirs, recipient);
  await expect(theirs.getByRole('status').filter({ hasText: 'Live' })).toBeVisible();
  // A new account starts with play money: wait for that history, or the count can be taken too early
  await expect(rows(theirs).first()).toBeVisible();
  const before = await rows(theirs).count();
  await register(page, newUsername());

  await page.getByRole('tab', { name: 'Transfer' }).click();
  await page.getByRole('spinbutton', { name: 'Amount' }).fill('7');
  await page.getByRole('textbox', { name: 'Recipient username' }).fill(recipient);
  await page.getByRole('button', { name: 'Transfer now' }).click();
  await expect(page.getByText('Transaction complete')).toBeVisible();

  await expect(rows(theirs)).toHaveCount(before + 1);
  await expect(rows(theirs).first()).toContainText('+$7.00');
  await elsewhere.close();
});

test('the assistant proposes a payment and nothing moves until it is confirmed', async ({ page }) => {
  await register(page, newUsername());
  await expect(usdBalance(page)).toHaveText(/\$/);
  const before = await amountOf(usdBalance(page));
  await page.getByRole('button', { name: 'Ask Lisa' }).click();
  const chat = page.getByRole('region', { name: 'Lisa' });
  const say = async (text) => {
    await chat.getByRole('textbox').fill(text);
    await chat.getByRole('button', { name: 'Send' }).click();
  };

  await say('withdraw 15 usd');
  const confirm = chat.getByRole('dialog', { name: 'Confirm payment' });
  await expect(confirm).toContainText('$15.00');
  await confirm.getByRole('button', { name: 'Cancel' }).click();
  await expect(chat.getByText('Cancelled. Nothing was moved.')).toBeVisible();
  expect(await amountOf(usdBalance(page))).toBeCloseTo(before, 2);

  await say('withdraw 15 usd');
  await confirm.getByRole('button', { name: 'Confirm' }).click();
  await expect(chat.getByText(/Done\. Reference TXN-/)).toBeVisible();
  await expect.poll(() => amountOf(usdBalance(page))).toBeCloseTo(before - 15, 2);
});

test('the wallet and contract screens say that on-chain sending is off', async ({ page }) => {
  await register(page, newUsername());

  await page.getByRole('link', { name: 'Wallet', exact: true }).click();
  await expect(page.getByText('On-chain withdrawals are turned off in this deployment.')).toBeVisible();

  await page.getByRole('link', { name: 'Smart Contracts' }).click();
  await expect(page.getByText('so no contract is in use')).toBeVisible();

  await page.getByRole('link', { name: 'Network', exact: true }).click();
  await expect(page.getByRole('note')).toContainText('invented');

  // The language choice reaches the navigation
  await page.getByRole('button', { name: 'Español' }).click();
  await expect(page.getByRole('link', { name: 'Monedero' })).toBeVisible();
});
