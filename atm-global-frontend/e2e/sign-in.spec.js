import { expect, test } from '@playwright/test';
import {
  PASSWORD, enterPassword, newUsername, register, signOut, totp, virtualAuthenticator,
} from './support';

test('register, stay signed in across a reload, sign out and back in', async ({ page }) => {
  const username = newUsername();
  await register(page, username);

  // The access token is only in memory; the reload restores it from the cookie
  await page.reload();
  await expect(page).toHaveURL(/\/dashboard$/);
  expect(await page.evaluate(() => Object.keys(localStorage))).not.toContain('fintech_jwt');

  await signOut(page);
  await page.goto('/dashboard');
  await expect(page).toHaveURL(/\/login$/);

  await enterPassword(page, username);
  await expect(page).toHaveURL(/\/dashboard$/);
});

test('a second tab is signed out with the first', async ({ context, page }) => {
  await register(page, newUsername());
  const other = await context.newPage();
  await other.goto('/settings');
  await expect(other.getByRole('heading', { level: 1 })).toBeVisible();

  await signOut(page);

  await expect(other).toHaveURL(/\/login$/);
});

test('sign in with an authenticator code', async ({ page }) => {
  const username = newUsername();
  await register(page, username);

  await page.getByRole('link', { name: 'Settings', exact: true }).click();
  await page.getByRole('button', { name: 'Security & MFA' }).click();
  await page.getByRole('button', { name: 'Set up' }).click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Password').fill(PASSWORD);
  await dialog.getByRole('button', { name: 'Continue' }).click();
  // The key and the recovery codes stay hidden until asked for
  await expect(dialog.getByTestId('totp-secret')).toHaveText(/^\*+$/);
  await dialog.getByRole('button', { name: 'Show secret' }).click();
  const secret = await dialog.getByTestId('totp-secret').innerText();
  await expect(dialog.getByLabel('Verification code')).toHaveAttribute('type', 'password');
  // The previous time step is still accepted, which leaves the current one for signing in
  await dialog.getByLabel('Verification code').fill(totp(secret, -1));
  await dialog.getByRole('button', { name: 'Enable 2FA' }).click();
  await expect(dialog.getByTestId('recovery-codes').getByRole('listitem')).toHaveCount(10);
  const first = dialog.getByTestId('recovery-codes').getByRole('listitem').first();
  await expect(first).toHaveText('****-****-****-****');
  await dialog.getByRole('button', { name: 'Show codes' }).click();
  const recoveryCode = await first.innerText();
  await dialog.getByRole('button', { name: 'I have saved them' }).click();
  await signOut(page);

  await enterPassword(page, username);
  await page.getByLabel('Code from your authenticator app').fill(totp(secret));
  await page.getByRole('button', { name: 'Check code' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
  await signOut(page);

  await enterPassword(page, username);
  await page.getByRole('button', { name: 'Lost your phone? Use a recovery code' }).click();
  await page.getByLabel('Recovery code').fill(recoveryCode);
  await page.getByRole('button', { name: 'Check code' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
});

test('the phrase and the password can be changed, each only with the password', async ({ page }) => {
  const username = newUsername();
  await register(page, username);
  await page.getByRole('link', { name: 'Settings', exact: true }).click();
  await page.getByRole('button', { name: 'Security & MFA' }).click();

  await page.getByLabel('Anti-phishing phrase').fill('blue heron');
  await page.getByLabel('Your password').fill(PASSWORD);
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByText('Phrase saved.')).toBeVisible();

  const next = 'a-different-long-phrase';
  await page.getByLabel('Current password').fill(PASSWORD);
  await page.getByLabel('New password').fill(next);
  await page.getByRole('button', { name: 'Change password' }).click();
  await expect(page).toHaveURL(/\/login$/);

  await page.getByLabel('Username').fill(username);
  await page.getByRole('button', { name: 'Continue' }).click();
  await expect(page.getByTestId('security-phrase')).toContainText('blue heron');
  await page.getByLabel('Password', { exact: true }).fill(next);
  await page.getByRole('button', { name: 'Sign in', exact: true }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
});

test('add a passkey and sign in with it', async ({ context, page }) => {
  await virtualAuthenticator(context, page);
  const username = newUsername();
  await register(page, username);

  await page.getByRole('link', { name: 'Settings', exact: true }).click();
  await page.getByRole('button', { name: 'Security & MFA' }).click();
  await page.getByRole('textbox', { name: 'Passkey name' }).fill('Virtual key');
  await page.locator('input[aria-label="Password"]').last().fill(PASSWORD);
  await page.getByRole('button', { name: 'Add passkey' }).click();
  await expect(page.getByText('Passkey added.')).toBeVisible();
  await expect(page.getByText('Virtual key')).toBeVisible();
  await signOut(page);

  await page.getByLabel('Username').fill(username);
  await page.getByRole('button', { name: 'Sign in with a passkey' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
});

test('the business app is linked from the sign-in page and the menu, with nothing attached', async ({ page }) => {
  const link = page.getByRole('link', { name: 'For businesses: get paid on time' });
  const expectPlainLink = async () => {
    // The configured address exactly: no account, name or token added to it
    await expect(link).toHaveAttribute('href', 'https://cashflow.example');
    await expect(link).toHaveAttribute('target', '_blank');
    await expect(link).toHaveAttribute('rel', 'noopener noreferrer');
  };

  await page.goto('/login');
  await expectPlainLink();
  await register(page, newUsername());
  await expectPlainLink();
});

test('on a phone, the menu button is there only once signed in, and opens the menu', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const button = page.getByRole('button', { name: 'Open menu' });

  await page.goto('/login');
  await expect(page.getByRole('button', { name: 'Continue' })).toBeVisible();
  await expect(button).toHaveCount(0);

  await register(page, newUsername());
  const settings = page.getByRole('link', { name: 'Settings', exact: true });
  await expect(settings).not.toBeInViewport();
  await button.click();
  await expect(settings).toBeInViewport();
});

/** Makes the app see nine idle minutes, without waiting them out. */
const goIdle = async (page) => {
  await page.evaluate(() => localStorage.setItem('atm_last_activity', String(Date.now() - 545_000)));
  await expect(page.getByRole('heading', { name: 'Session Expiring' })).toBeVisible();
};

test('"Logout Now" in the idle warning ends the session', async ({ page }) => {
  await register(page, newUsername());
  await goIdle(page);

  await page.getByRole('button', { name: 'Logout Now' }).click();
  await expect(page.getByRole('button', { name: 'Create a demo account' })).toBeVisible();

  // A session left alive would be restored from its cookie here
  await page.goto('/dashboard');
  await expect(page).toHaveURL(/\/login$/);
});

test('the idle warning stays until it is answered', async ({ page }) => {
  await register(page, newUsername());
  await goIdle(page);
  const warning = page.getByRole('heading', { name: 'Session Expiring' });

  // Reaching for a button moves the mouse, which must not close the warning
  await page.mouse.move(20, 20);
  await page.mouse.move(300, 300);
  await page.waitForTimeout(2000);
  await expect(warning).toBeVisible();

  // Keyboard users start on the button that keeps them signed in
  await expect(page.getByRole('button', { name: 'Stay Logged In' })).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(warning).toBeHidden();
  await expect(page).toHaveURL(/\/dashboard$/);
});

test('the server is told that the person is still there', async ({ page }) => {
  const told = page.waitForResponse((response) => response.url().endsWith('/api/auth/keep-alive') && response.ok());
  await register(page, newUsername());
  await told;
});
