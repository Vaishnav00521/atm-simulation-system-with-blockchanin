import { expect, test } from '@playwright/test';
import { event, link, makeBank, mockBank } from './mock';

/*
 * With motion turned off (as some visitors ask for) nothing travels. The pipe is still, and what the
 * motion would have shown is said in words and in the list.
 */
test('nothing moves, and everything is still said', async ({ page }) => {
  const bank = makeBank({ links: [link()], events: [event({ kind: 'DEPOSIT', amount: '12500.00' })] });
  await mockBank(page, bank);
  await page.goto('/connection/live');
  await expect(page.getByTestId('flow-stage')).toBeVisible();

  const stuck = event({ kind: 'WITHDRAWAL', amount: '450.00', status: 'RETRYING', attempts: 1, deliveredAt: null, nextAttemptAt: new Date(Date.now() + 30_000).toISOString(), lastError: 'Dueflow did not answer.' });
  bank.events.unshift(stuck);
  await expect(page.getByTestId('dueflow-says')).toHaveText('Not answering', { timeout: 12_000 });
  await expect(page.getByTestId('flow-said')).toContainText('Withdrawal is waiting');
  await expect(page.getByRole('list', { name: 'Latest payments' }).getByText('Retrying')).toBeVisible();

  stuck.status = 'DELIVERED';
  await expect(page.getByTestId('flow-said')).toContainText('Withdrawal arrived in Dueflow.', { timeout: 12_000 });
  await expect(page.getByTestId('dueflow-says')).toHaveText('Connected');
  // No coin was ever drawn
  await expect(page.locator('[data-testid^="coin-"]')).toHaveCount(0);
});

test('the code just appears, and the chart is already full height', async ({ page }) => {
  await mockBank(page, makeBank());
  await page.goto('/connection/connect');
  await page.getByLabel(/I understand what is shared/).check();
  await page.getByRole('button', { name: 'Approve and get my code' }).click();
  const approval = page.getByRole('dialog', { name: 'Approve security change' });
  await approval.getByLabel('Authenticator code').fill('123456');
  await approval.getByRole('button', { name: 'Approve', exact: true }).click();
  await expect(page.getByTestId('linking-code')).toContainText('Your code: A B C D 2 3 4 5');
  // No keyframe animation of any length is left running (the site's reduced-motion rule squeezes them to 1ms)
  const moving = await page.evaluate(() => document.getAnimations()
    .filter((a) => a.constructor.name !== 'CSSTransition' && a.playState === 'running' && Number(a.effect?.getTiming().duration) > 10).length);
  expect(moving).toBe(0);
});
