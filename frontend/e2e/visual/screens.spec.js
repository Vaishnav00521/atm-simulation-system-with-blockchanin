import { expect, test } from '@playwright/test';
import { mockApi, mockSignedOut } from './mock-api';

/*
 * Screenshots of the key screens, compared with the approved ones in __screenshots__. Run in the
 * Linux Playwright image (npm run test:visual), so fonts draw the same on every machine.
 * After an intended change: npm run test:visual -- --update-snapshots, then look at the images.
 */
test.beforeEach(async ({ page }) => {
  await page.clock.setFixedTime(new Date('2026-12-14T10:30:00Z'));
});

const shoot = (page, name) => expect(page).toHaveScreenshot(`${name}.png`, { fullPage: true, animations: 'disabled' });

test('sign-in', async ({ page }) => {
  await mockSignedOut(page);
  await page.goto('/login');
  await expect(page.getByRole('heading', { name: 'Sign in' })).toBeVisible();
  await shoot(page, 'sign-in');
});

test('dashboard', async ({ page }) => {
  await mockApi(page);
  await page.goto('/dashboard');
  await expect(page.getByText('TXN-1006').or(page.getByRole('cell', { name: '−₹2,500.00' }))).toBeVisible();
  await shoot(page, 'dashboard');
  // The screen scrolls inside its panel, so the history below it is taken on its own, in a
  // window tall enough that the bars fixed to its edges do not cover it
  await page.setViewportSize({ width: page.viewportSize().width, height: 2600 });
  await expect(page.getByRole('region', { name: 'Transaction history' })).toHaveScreenshot('history.png', { animations: 'disabled' });
  await expect(page.getByRole('region', { name: 'Monthly summary' })).toHaveScreenshot('insights.png', { animations: 'disabled' });
  await expect(page.getByRole('region', { name: 'Repeating payments' })).toHaveScreenshot('repeats.png', { animations: 'disabled' });
});

test('dashboard with payments frozen', async ({ page }) => {
  await mockApi(page, { 'GET /api/account/controls': { frozen: true, frozenAt: '2026-12-14T09:00:00Z' } });
  await page.goto('/dashboard');
  await expect(page.getByRole('region', { name: 'Payments are frozen' })).toBeVisible();
  await expect(page.getByText('TXN-1006').or(page.getByRole('cell', { name: '−₹2,500.00' }))).toBeVisible();
  await shoot(page, 'dashboard-frozen');
});

test('scheduled payments', async ({ page }) => {
  await mockApi(page);
  await page.goto('/schedules');
  await expect(page.getByRole('cell', { name: '₹1,500.00' })).toBeVisible();
  await shoot(page, 'schedules');
});

test('alerts', async ({ page }) => {
  await mockApi(page);
  await page.goto('/alerts');
  await expect(page.getByText('1 not yet seen')).toBeVisible();
  await shoot(page, 'alerts');
});

test('notices', async ({ page }) => {
  await mockApi(page);
  await page.goto('/alerts');
  await page.getByRole('tab', { name: /^Notices/ }).click();
  await expect(page.getByText('Payment coming up')).toBeVisible();
  await shoot(page, 'notices');
});

test('your limits', async ({ page }) => {
  await mockApi(page, {
    'GET /api/limits': {
      dailyLimit: 20000, dailyUsed: 12500, weeklyLimit: 200000, weeklyUsed: 48000, currency: 'INR',
      bankDaily: 50000, bankWeekly: 200000, ownDaily: 20000, ownWeekly: null,
      pendingDaily: 30000, pendingWeekly: null, pendingAt: '2026-12-15T09:30:00Z',
    },
  });
  await page.goto('/settings');
  await page.getByRole('button', { name: 'Your limits' }).click();
  await expect(page.getByText(/A raise to ₹30,000\.00 starts/)).toBeVisible();
  await shoot(page, 'limits');
});

test('security settings', async ({ page }) => {
  await mockApi(page);
  await page.goto('/settings');
  await page.getByRole('button', { name: 'Security & MFA' }).click();
  await expect(page.getByText('Work laptop')).toBeVisible();
  await shoot(page, 'security');
});
