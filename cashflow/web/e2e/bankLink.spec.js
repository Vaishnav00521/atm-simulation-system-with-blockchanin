import { expect, test } from '@playwright/test';
import { signInWithNewBusiness } from './signIn';

// The bank end of the link is pretended: this checks what the owner sees and sends, not the bank.
// The real two-service run is scripts/integration-test/stack.test.mjs at the root.
const pretendBank = async (page, { accepts }) => {
  const state = { linked: false, posts: [], deletes: 0 };
  await page.route('**/api/v1/businesses/*/bank-link', async (route) => {
    const request = route.request();
    const json = (status, body) => route.fulfill({ status, contentType: 'application/json', body: body === null ? '' : JSON.stringify(body) });
    if (request.method() === 'GET') {
      return json(200, state.linked
        ? { linked: true, state: 'CONNECTED', scopes: ['TRANSACTIONS'], connectedAt: new Date().toISOString(), lastEventAt: null }
        : { linked: false, state: null, scopes: [], connectedAt: null, lastEventAt: null });
    }
    if (request.method() === 'POST') {
      state.posts.push(request.postDataJSON());
      if (!accepts) return json(422, { detail: 'That code was not accepted. A code works once and for ten minutes: make a new one in the bank.' });
      state.linked = true;
      return json(201, { linked: true, state: 'CONNECTED', scopes: ['TRANSACTIONS'], connectedAt: new Date().toISOString(), lastEventAt: null });
    }
    state.deletes += 1;
    state.linked = false;
    return json(204, null);
  });
  return state;
};

test('the owner enters the bank code, sees it connected, and can disconnect', async ({ page }) => {
  const bank = await pretendBank(page, { accepts: true });
  await signInWithNewBusiness(page, 'Linked Traders');
  await page.getByRole('link', { name: 'Settings' }).click();

  const panel = page.getByRole('region', { name: 'Demo Bank link' });
  await expect(panel.getByLabel('Code from the bank')).toBeVisible();
  // Typed small and spaced, sent clean and in capitals
  await panel.getByLabel('Code from the bank').fill('abcd2345');
  await panel.getByRole('button', { name: 'Connect' }).click();
  await expect(panel.getByText('Connected', { exact: true })).toBeVisible();
  expect(bank.posts).toEqual([{ code: 'ABCD2345' }]);
  await expect(panel.getByLabel('Code from the bank')).toHaveCount(0);

  await panel.getByRole('button', { name: 'Disconnect' }).click();
  await expect(panel.getByLabel('Code from the bank')).toBeVisible();
  expect(bank.deletes).toBe(1);
});

test('a code the bank does not accept is said plainly and nothing is connected', async ({ page }) => {
  const bank = await pretendBank(page, { accepts: false });
  await signInWithNewBusiness(page, 'Refused Traders');
  await page.getByRole('link', { name: 'Settings' }).click();
  const panel = page.getByRole('region', { name: 'Demo Bank link' });
  await panel.getByLabel('Code from the bank').fill('ZZZZ9999');
  await panel.getByRole('button', { name: 'Connect' }).click();
  await expect(panel.getByRole('alert')).toContainText('That code was not accepted');
  await expect(panel.getByLabel('Code from the bank')).toBeVisible();
  expect(bank.posts).toHaveLength(1);
});
