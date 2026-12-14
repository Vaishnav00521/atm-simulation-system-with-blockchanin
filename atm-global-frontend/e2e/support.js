import { createHmac, randomBytes } from 'node:crypto';
import { expect } from '@playwright/test';

export const PASSWORD = 'correct-horse-battery';

export const newUsername = () => `e2e${randomBytes(5).toString('hex')}`;

export const register = async (page, username) => {
  await page.goto('/login');
  await page.getByRole('button', { name: 'Create a demo account' }).click();
  await page.getByLabel('Username').fill(username);
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD);
  await page.getByLabel('Confirm password').fill(PASSWORD);
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
};

/** A software authenticator in the browser, which approves as a person would by touching it. */
export const virtualAuthenticator = async (context, page) => {
  const devtools = await context.newCDPSession(page);
  await devtools.send('WebAuthn.enable');
  await devtools.send('WebAuthn.addVirtualAuthenticator', {
    options: {
      protocol: 'ctap2',
      transport: 'internal',
      hasResidentKey: true,
      hasUserVerification: true,
      isUserVerified: true,
      automaticPresenceSimulation: true,
    },
  });
};

const securitySettings = async (page) => {
  await page.getByRole('link', { name: 'Settings', exact: true }).click();
  await page.getByRole('button', { name: 'Security & MFA' }).click();
};

/** A new account with a passkey, on the dashboard: ready to withdraw and transfer. */
export const registerWithPasskey = async (context, page, username) => {
  await virtualAuthenticator(context, page);
  await register(page, username);
  await securitySettings(page);
  await page.getByRole('textbox', { name: 'Passkey name' }).fill('Virtual key');
  await page.locator('input[aria-label="Password"]').last().fill(PASSWORD);
  await page.getByRole('button', { name: 'Add passkey' }).click();
  await expect(page.getByText('Passkey added.')).toBeVisible();
  await page.getByRole('link', { name: 'Dashboard', exact: true }).click();
};

export const approveWithPasskey = (page) => page.getByRole('button', { name: 'Approve with passkey' }).click();

/** Switches two-factor on and returns the secret the authenticator app would hold. */
export const enableAuthenticator = async (page) => {
  await securitySettings(page);
  await page.getByRole('button', { name: 'Set up' }).click();
  const dialog = page.getByRole('dialog', { name: 'Enable two-factor authentication' });
  await dialog.getByLabel('Password').fill(PASSWORD);
  await dialog.getByRole('button', { name: 'Continue' }).click();
  await dialog.getByRole('button', { name: 'Show secret' }).click();
  const secret = await dialog.getByTestId('totp-secret').innerText();
  // The previous time step is still accepted, which leaves the current one for later
  await dialog.getByLabel('Verification code').fill(totp(secret, -1));
  await dialog.getByRole('button', { name: 'Enable 2FA' }).click();
  await dialog.getByRole('button', { name: 'I have saved them' }).click();
  return secret;
};

/** Username, then the security phrase, then the password. */
export const enterPassword = async (page, username) => {
  await page.goto('/login');
  await page.getByLabel('Username').fill(username);
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByTestId('security-phrase')).not.toBeEmpty();
  await page.getByLabel('Password', { exact: true }).fill(PASSWORD);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
};

export const signOut = async (page) => {
  await page.getByRole('button', { name: 'Sign out', exact: true }).click();
  await expect(page).toHaveURL(/\/login$/);
};

/** RFC 6238, as an authenticator app computes it. */
export const totp = (secret, stepOffset = 0) => {
  const alphabet = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';
  const bits = [...secret].map((c) => alphabet.indexOf(c).toString(2).padStart(5, '0')).join('');
  const key = Buffer.from(bits.match(/.{8}/g).map((byte) => parseInt(byte, 2)));
  const counter = Buffer.alloc(8);
  counter.writeBigUInt64BE(BigInt(Math.floor(Date.now() / 30_000) + stepOffset));
  const digest = createHmac('sha1', key).update(counter).digest();
  const offset = digest[digest.length - 1] & 0x0f;
  return String((digest.readUInt32BE(offset) & 0x7fffffff) % 1_000_000).padStart(6, '0');
};
