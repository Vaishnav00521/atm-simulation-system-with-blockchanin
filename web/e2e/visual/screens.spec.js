import { expect, test } from '@playwright/test';
import { mockApi, mockPayPage, mockSignedOut } from './mock-api';

/*
 * Screenshots of the key screens, compared with the approved ones in __screenshots__. Run in the
 * Linux Playwright image (npm run test:visual), so fonts draw the same on every machine.
 * After an intended change: npm run test:visual -- --update-snapshots, then look at the images.
 */
test.beforeEach(async ({ page }) => {
  await page.clock.setFixedTime(new Date('2026-12-14T10:30:00Z'));
});

const shoot = async (page, name) => {
  await page.evaluate(() => document.fonts.ready);
  await expect(page).toHaveScreenshot(`${name}.png`, { fullPage: true, animations: 'disabled' });
};

test('landing', async ({ page }) => {
  await mockSignedOut(page);
  await page.goto('/');
  await expect(page.getByRole('button', { name: 'Send code' })).toBeVisible();
  // Sections further down appear as they are scrolled to
  await page.getByRole('contentinfo').scrollIntoViewIfNeeded();
  await page.evaluate(() => window.scrollTo(0, 0));
  await shoot(page, 'landing');
});

for (const [name, path, ready] of [
  ['home', '/', (page) => page.getByRole('heading', { name: 'Due next' })],
  ['invoices', '/invoices', (page) => page.getByRole('link', { name: /INV-101/ })],
  ['invoice', '/invoices/1', (page) => page.getByTestId('balance')],
  ['buyers', '/buyers', (page) => page.getByRole('button', { name: 'Khan Fabricators' })],
  ['settings', '/settings', (page) => page.getByRole('button', { name: 'Delete my account' })],
]) {
  test(name, async ({ page }) => {
    await mockApi(page);
    await page.goto(path);
    await expect(ready(page)).toBeVisible();
    await shoot(page, name);
  });
}

test('pay page', async ({ page }) => {
  await mockPayPage(page);
  await page.goto('/pay/sample-link');
  await expect(page.getByRole('link', { name: 'Pay with a UPI app' })).toBeVisible();
  await shoot(page, 'pay');
});
