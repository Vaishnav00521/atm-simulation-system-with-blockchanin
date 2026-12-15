// Walks the whole connection in real browsers against the running stack, the way a person would, and
// saves a screenshot of each screen. It fails if a step does not happen, so it is a check as well as a camera.
//
//   node scripts/integration-env.mjs
//   docker compose -f docker-compose.integration.yml up --build -d
//   node scripts/integration-test/tour.mjs
//
// Needs Node 22, Docker and Playwright's Chromium (cd frontend && npx playwright install chromium).
// Makes its own demo accounts (simulated money) and ends the link at the end. Prints no secrets.
import { chromium, expect } from '@playwright/test';
import { createHmac, randomBytes, randomUUID } from 'node:crypto';
import { mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
const OUT = join(root, 'docs', 'screenshots', 'integration');
const BANK = process.env.GATEWAY_URL ?? 'http://localhost:8000';
const DUEFLOW = process.env.CASHFLOW_WEB_URL ?? 'http://127.0.0.1:8001';
const PASSWORD = 'correct-horse-battery';
mkdirSync(OUT, { recursive: true });

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

const call = async (base, method, path, { body, token, headers = {} } = {}) => {
  const response = await fetch(base + path, {
    method,
    headers: {
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      'X-Requested-With': 'fetch',
      ...headers,
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await response.text();
  let json = null;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = null;
  }
  return { status: response.status, json, text };
};

/** What an authenticator app shows. */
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

/** A code is good once: when this step's code is spent, wait for the next one, as a person would. */
let lastStep = Math.floor(Date.now() / 30_000) - 1; // sign-up used the step before this one
const freshCode = async (secret) => {
  const step = () => Math.floor(Date.now() / 30_000);
  if (lastStep === step()) await sleep(30_000 - (Date.now() % 30_000) + 500);
  lastStep = step();
  return totp(secret, 0);
};

const need = (response, what) => {
  if (response.status !== 200 && response.status !== 201) throw new Error(`${what}: ${response.status} ${response.text}`);
  return response.json;
};

// ---- the two people --------------------------------------------------------------------------------

const username = `tour${randomBytes(4).toString('hex')}`;
const made = need(await call(BANK, 'POST', '/api/auth/register', { body: { username, password: PASSWORD, confirmPassword: PASSWORD } }), 'bank sign-up');
const bankToken = made.token;
const setup = need(await call(BANK, 'POST', '/api/totp/setup', { token: bankToken, body: { password: PASSWORD } }), 'authenticator setup');
const secret = setup.secret;
need(await call(BANK, 'POST', '/api/totp/verify-setup', { token: bankToken, body: { code: totp(secret, -1) } }), 'authenticator enable');
// Some money to spend: simulated
const pay = async (path, amount, withApproval) => {
  const approved = withApproval
    ? { 'X-Approval': need(await call(BANK, 'POST', '/api/approvals/totp', { token: bankToken, body: { type: 'WITHDRAW', amount, code: await freshCode(secret) } }), 'approval').approvalId }
    : {};
  need(await call(BANK, 'POST', `/api/payments/${path}`, {
    token: bankToken, headers: { 'Idempotency-Key': randomUUID(), ...approved }, body: { amount, currency: 'INR' },
  }), path);
};

const phone = `9${100_000_000 + Math.floor(Math.random() * 900_000_000)}`;

const browser = await chromium.launch();
const shot = (page, name) => page.screenshot({ path: join(OUT, `${name}.png`), animations: 'allow' });

const bankSignIn = async (page) => {
  await page.goto(`${BANK}/login`);
  await page.getByLabel('Username').fill(username);
  await page.getByRole('button', { name: 'Continue' }).click();
  await page.getByTestId('security-phrase').waitFor();
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  // The account has an authenticator app, so the bank asks for its code
  await page.locator('#second-factor').fill(await freshCode(secret));
  await page.getByRole('button', { name: 'Check code' }).click();
  await page.waitForURL(/\/dashboard/, { timeout: 20_000 }).catch(async () => {
    await page.screenshot({ path: process.env.TOUR_FAIL_SHOT || join(OUT, '..', 'tour-failure.png') });
    throw new Error(`sign-in did not reach the dashboard: ${(await page.locator('[role=alert], [role=status]').allInnerTexts()).join(' / ').slice(0, 300).replace(/\s+/g, ' ')}`);
  });
  await page.getByRole('heading', { name: 'Dashboard' }).waitFor();
};

let linkId = null;
try {
  // ---- desktop: connect -----------------------------------------------------------------------------
  const desktop = await browser.newContext({ viewport: { width: 1280, height: 900 } });
  const bank = await desktop.newPage();
  await bankSignIn(bank);
  await bank.getByRole('link', { name: 'Dueflow link' }).first().click();
  await expect(bank.getByRole('heading', { name: 'Choose what Dueflow may see' })).toBeVisible();
  await shot(bank, '1-connect-consent');

  await bank.getByLabel(/I understand what is shared/).check();
  await bank.getByRole('button', { name: 'Approve and get my code' }).click();
  const dialog = bank.getByRole('dialog', { name: 'Approve security change' });
  await dialog.getByLabel('Authenticator code').fill(await freshCode(secret));
  await dialog.getByRole('button', { name: 'Approve', exact: true }).click();
  await expect(bank.getByTestId('linking-code')).toBeVisible();
  // The line a screen reader gets: "Your code: A B C D 2 3 4 5"
  const spoken = (await bank.getByTestId('linking-code').textContent()).match(/Your code:\s*((?:[A-Z0-9]\s){7}[A-Z0-9])/);
  const code = spoken ? spoken[1].replace(/\s/g, '') : '';
  if (!/^[A-Z0-9]{8}$/.test(code)) throw new Error('the code on screen is not an 8-character code');
  await shot(bank, '2-connect-code');

  // ---- Dueflow: the other person's screen -----------------------------------------------------------
  const dueflow = await (await browser.newContext({ viewport: { width: 1280, height: 900 } })).newPage();
  await dueflow.goto(DUEFLOW);
  await dueflow.getByLabel('Mobile number').fill(phone);
  await dueflow.getByRole('button', { name: 'Send code' }).click();
  await dueflow.getByLabel('6-digit code').fill(await dueflow.getByTestId('dev-code').textContent());
  await dueflow.getByRole('button', { name: 'Sign in' }).click();
  await dueflow.getByLabel('Business name').fill('Tour Traders');
  await dueflow.getByLabel('Udyam registration number').fill('UDYAM-MH-01-0000001');
  await dueflow.getByLabel('UPI ID that receives payments').fill('tour@okbank');
  await dueflow.getByRole('button', { name: 'Save' }).click();
  await dueflow.getByRole('link', { name: 'Settings' }).click();
  const panel = dueflow.getByRole('region', { name: 'Demo Bank link' });
  await panel.getByLabel('Code from the bank').fill(code);
  await panel.getByRole('button', { name: 'Connect' }).click();
  await expect(panel.getByText('Connected', { exact: true })).toBeVisible();
  await shot(dueflow, '3-dueflow-settings-linked');

  // ---- the bank screen changes by itself, then payments move ----------------------------------------
  await expect(bank.getByRole('heading', { name: /Live flow|Latest payments/ }).first()).toBeVisible({ timeout: 20_000 });
  const stage = bank.getByTestId('flow-stage');
  await expect(stage).toBeVisible();
  await expect(bank.getByTestId('dueflow-says')).toHaveText('Connected', { timeout: 20_000 });

  await pay('deposit', '12500.00');
  await sleep(700);
  await shot(bank, '4-live-flow-in-flight');
  await expect(bank.getByTestId('flow-said')).toContainText('arrived in Dueflow', { timeout: 30_000 });
  await pay('deposit', '4200.00');
  await pay('withdraw', '1800.00', true);
  await expect(bank.getByTestId('flow-said')).toContainText('Withdrawal arrived in Dueflow', { timeout: 40_000 });
  await sleep(1200);
  await shot(bank, '5-live-flow-delivered');

  linkId = (await call(BANK, 'GET', '/bank/api/v1/integration/links', { token: bankToken })).json?.[0]?.linkId ?? null;

  for (const [path, name, heading] of [
    ['status', '6-status', 'Connected'],
    ['cashflow', '7-cashflow', 'Money in'],
    ['history', '8-history', 'Delivered'],
  ]) {
    await bank.goto(`${BANK}/connection/${path}`);
    await expect(bank.getByText(heading).first()).toBeVisible({ timeout: 20_000 });
    await bank.waitForTimeout(900);
    await shot(bank, name);
  }
  // The privacy shield covers amounts here too
  await bank.getByRole('button', { name: 'Hide amounts' }).click();
  await expect(bank.getByText('₹12,500.00')).toHaveCount(0);
  await shot(bank, '9-history-amounts-hidden');

  // Dueflow holds the same payments
  await dueflow.getByRole('link', { name: 'Home' }).click();
  await dueflow.waitForTimeout(800);
  await shot(dueflow, '10-dueflow-home');

  // ---- phone ---------------------------------------------------------------------------------------
  const phoneContext = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, deviceScaleFactor: 2 });
  const small = await phoneContext.newPage();
  await bankSignIn(small);
  for (const [path, name, text] of [
    ['live', 'phone-1-live-flow', 'Connected'],
    ['status', 'phone-2-status', 'Connected'],
    ['cashflow', 'phone-3-cashflow', 'Money in'],
    ['history', 'phone-4-history', 'Delivered'],
  ]) {
    await small.goto(`${BANK}/connection/${path}`);
    await expect(small.getByText(text).first()).toBeVisible({ timeout: 20_000 });
    await small.waitForTimeout(900);
    await shot(small, name);
  }

  // Leave nothing joined
  if (linkId) await call(BANK, 'DELETE', `/bank/api/v1/integration/links/${linkId}`, { token: bankToken });
  console.log(`Tour finished: ${username} walked the whole connection. Screenshots are in docs/screenshots/integration.`);
} catch (error) {
  if (linkId) await call(BANK, 'DELETE', `/bank/api/v1/integration/links/${linkId}`, { token: bankToken }).catch(() => {});
  console.error('The tour stopped:', error.message);
  process.exitCode = 1;
} finally {
  await browser.close();
}
