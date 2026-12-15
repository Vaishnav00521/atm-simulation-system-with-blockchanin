import { expect, test } from '@playwright/test';
import { signInWithNewBusiness } from './signIn';

// Filled in with Microsoft Excel from the app's template: dates typed day first,
// GST as a formula, and one row naming a buyer who does not exist
const FILE = 'e2e/fixtures/filled-in-excel.xlsx';

test('buyers and invoices come in from an Excel file', async ({ page }) => {
  const problems = [];
  page.on('pageerror', (e) => problems.push(e.message));
  await signInWithNewBusiness(page, 'Sharma Fabricators');

  await page.getByRole('link', { name: 'Invoices', exact: true }).click();
  await page.getByRole('link', { name: 'Import from Excel' }).click();

  const download = page.waitForEvent('download');
  await page.getByRole('link', { name: 'Download the template' }).click();
  expect((await download).suggestedFilename()).toBe('import-template.xlsx');

  await page.getByLabel('Filled Excel file').setInputFiles(FILE);
  await page.getByRole('button', { name: 'Check the file' }).click();
  const report = page.getByTestId('report');
  await expect(report.getByRole('heading')).toHaveText('New: 3 · Already there: 0 · Problem, not saved: 1');
  await expect(report).toContainText('₹33,940.00');
  await expect(report).toContainText('No buyer is called Unknown Co');
  // 5 October typed in Excel stays 5 October, and is due 30 days later
  await expect(report).toContainText('5 Oct 2026 → Due date: 4 Nov 2026');
  await page.screenshot({ path: 'test-results/import.png', fullPage: true });

  await page.getByRole('button', { name: 'Save 3 new rows' }).click();
  await expect(page.getByRole('status')).toHaveText('Saved: 3 new rows');

  // The same file again adds nothing
  await page.getByRole('button', { name: 'Check the file' }).click();
  await expect(report.getByRole('heading')).toHaveText('New: 0 · Already there: 3 · Problem, not saved: 1');

  await page.getByRole('link', { name: 'Home', exact: true }).click();
  await expect(page.getByTestId('owed')).toHaveText('₹33,940.00');
  expect(problems).toEqual([]);
});
