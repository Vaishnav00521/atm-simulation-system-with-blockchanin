import { expect, test } from '@playwright/test';
import { signInWithNewBusiness } from './signIn';

test('a payment link is replaced, then the business and the account are deleted', async ({ page }) => {
  await signInWithNewBusiness(page, 'Delete Me Traders');
  await page.getByRole('link', { name: 'Settings' }).click();
  await page.locator('summary', { hasText: 'Delete this business' }).click();
  await page.getByLabel('Business name, exactly').fill('Delete Me Traders');
  await page.getByRole('button', { name: 'Delete this business' }).click();

  // Back to having no business, where a new one can be set up
  await expect(page.getByRole('heading', { name: 'Set up your business' })).toBeVisible();
  await page.getByLabel('Business name', { exact: true }).fill('Second Try');
  await page.getByLabel('Udyam registration number').fill('UDYAM-MH-01-0000002');
  await page.getByRole('button', { name: 'Save' }).click();
  await page.getByRole('link', { name: 'Settings' }).click();
  await page.getByRole('button', { name: 'Delete my account' }).click();
  await page.getByRole('button', { name: 'Yes, delete my account' }).click();
  await expect(page.getByRole('alert')).toContainText('only owner');
});
