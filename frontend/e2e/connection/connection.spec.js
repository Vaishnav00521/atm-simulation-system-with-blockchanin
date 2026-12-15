import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';
import { event, link, makeBank, mockBank } from './mock';

/** Opens a path with a pretend bank in the state the test chose. */
const open = async (page, bank, path) => {
  await mockBank(page, bank);
  await page.goto(path);
};

const connected = (extra = {}) => makeBank({
  links: [link()],
  events: [
    event({ kind: 'DEPOSIT', amount: '12500.00' }),
    event({ kind: 'WITHDRAWAL', amount: '3200.00' }),
    event({ kind: 'TRANSFER_OUT', amount: '800.00' }),
  ],
  ...extra,
});

/** Serious and critical problems axe finds, as readable lines. None are allowed. */
const seriousProblems = async (page) => {
  await page.waitForTimeout(700); // arrivals finished
  const { violations } = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
  return violations
    .filter((violation) => ['serious', 'critical'].includes(violation.impact))
    .map((violation) => `${violation.id}: ${violation.nodes.map((node) => node.target.join(' ')).join(', ')}`);
};

const openMenuOnPhone = async (page, isMobile) => {
  if (isMobile) await page.getByRole('button', { name: 'Open menu' }).click();
};

test.describe('the menu', () => {
  test('has the connection only where the deployment has it on', async ({ page, isMobile }) => {
    await open(page, makeBank({ integration: false }), '/dashboard');
    await expect(page.getByRole('heading', { name: 'Dashboard' })).toBeVisible();
    await openMenuOnPhone(page, isMobile);
    await expect(page.getByRole('link', { name: 'Dueflow link' })).toHaveCount(0);

    // A page typed in by hand goes back to the dashboard: there is nothing here
    await page.goto('/connection/status');
    await expect(page).toHaveURL(/\/dashboard$/);
  });

  test('has it when it is on, and marks it as the current place', async ({ page, isMobile }) => {
    await open(page, connected(), '/connection');
    await expect(page).toHaveURL(/\/connection\/status$/);
    await openMenuOnPhone(page, isMobile);
    await expect(page.getByRole('link', { name: 'Dueflow link' })).toHaveAttribute('aria-current', 'page');
  });
});

test.describe('connecting', () => {
  test('consent first, then an approval, then a code that is shown once', async ({ page }) => {
    const bank = makeBank();
    await open(page, bank, '/connection');
    await expect(page).toHaveURL(/\/connection\/connect$/);
    await expect(page.getByRole('heading', { name: 'Choose what Dueflow may see' })).toBeVisible();

    // Nothing can be sent before the person says they understand
    const start = page.getByRole('button', { name: 'Approve and get my code' });
    await expect(start).toBeDisabled();
    await expect(page.getByLabel('Your payments')).toBeChecked();
    await expect(page.getByLabel('Your payments')).toBeDisabled();
    await expect(page.getByLabel('Your balance after each payment')).not.toBeChecked();
    await page.getByLabel('Your balance after each payment').check();
    await page.getByLabel(/I understand what is shared/).check();
    await start.click();

    // The bank asks for an approval, as for any change to security, and nothing is made without one
    const approval = page.getByRole('dialog', { name: 'Approve security change' });
    await expect(approval).toBeVisible();
    expect(bank.links).toHaveLength(0);
    await approval.getByLabel('Authenticator code').fill('123456');
    await approval.getByRole('button', { name: 'Approve', exact: true }).click();

    await expect(page.getByTestId('linking-code')).toContainText('Your code: A B C D 2 3 4 5');
    await expect(page.getByRole('heading', { name: 'Enter this code in Dueflow' })).toBeVisible();
    const made = bank.calls.filter((call) => call.method === 'POST' && call.path === '/links');
    expect(made).toHaveLength(2); // refused, then sent again with the approval
    expect(made[0].approval).toBeUndefined();
    expect(made[1].approval).toBe('approval-1');
    expect(made[1].body).toEqual({ scopes: ['TRANSACTIONS', 'BALANCE'], consentVersion: '2026-12' });

    // Dueflow takes the code: the screen moves on by itself
    bank.links[0].state = 'CONNECTED';
    await expect(page).toHaveURL(/\/connection\/live$/, { timeout: 15_000 });
  });

  test('cancelling the approval makes nothing', async ({ page }) => {
    const bank = makeBank();
    await open(page, bank, '/connection/connect');
    await page.getByLabel(/I understand what is shared/).check();
    await page.getByRole('button', { name: 'Approve and get my code' }).click();
    const approval = page.getByRole('dialog', { name: 'Approve security change' });
    await approval.getByRole('button', { name: 'Cancel' }).click();
    await expect(approval).toHaveCount(0);
    expect(bank.links).toHaveLength(0);
    await expect(page.getByRole('alert')).toHaveCount(0);
  });

  test('a code lost from the screen can be started again', async ({ page }) => {
    const bank = makeBank({ links: [link({ state: 'PENDING', connectedAt: null, lastSyncAt: null })] });
    await open(page, bank, '/connection');
    await expect(page.getByText('The code is no longer on this screen.')).toBeVisible();
    await page.getByRole('button', { name: 'Start again' }).click();
    await expect(page.getByRole('heading', { name: 'Choose what Dueflow may see' })).toBeVisible();
    expect(bank.links[0].state).toBe('DISCONNECTED');
  });
});

test.describe('status', () => {
  test('says how it is going and lets the person pause, resume and disconnect', async ({ page }) => {
    const bank = connected({ links: [link({ counts: { delivered: 12, retrying: 1, failed: 2 } })] });
    await open(page, bank, '/connection/status');
    await expect(page.getByText('Everything is delivered. Nothing is waiting.')).toBeVisible();
    await expect(page.getByText('Payments only')).toBeVisible();
    await expect(page.getByText('2 could not be delivered.')).toBeVisible();

    await page.getByRole('button', { name: 'Pause' }).click();
    await expect(page.getByRole('button', { name: 'Resume' })).toBeVisible();
    await expect(page.getByText('You paused it.')).toBeVisible();
    await page.getByRole('button', { name: 'Resume' }).click();
    await expect(page.getByRole('button', { name: 'Pause' })).toBeVisible();

    await page.getByRole('button', { name: 'Disconnect' }).click();
    const confirm = page.getByRole('dialog', { name: 'Disconnect from Dueflow' });
    await confirm.getByRole('button', { name: 'Keep it' }).click();
    expect(bank.links[0].state).toBe('CONNECTED');
    await page.getByRole('button', { name: 'Disconnect' }).click();
    await page.getByRole('dialog', { name: 'Disconnect from Dueflow' }).getByRole('button', { name: 'Disconnect' }).click();
    // Nothing is linked now, so the only screen left is the one to connect
    await expect(page).toHaveURL(/\/connection\/connect$/);
  });

  test('shows a problem in words', async ({ page }) => {
    await open(page, connected({ links: [link({ state: 'ERROR', problem: 'An event could not be delivered. Open the history and choose Retry.' })] }), '/connection/status');
    await expect(page.getByRole('alert')).toContainText('Open the history and choose Retry');
    await expect(page.getByText('Needs attention').first()).toBeVisible();
  });
});

test.describe('live flow', () => {
  test('a payment that cannot get through waits on the pipe, then arrives', async ({ page }) => {
    const bank = connected();
    await open(page, bank, '/connection/live');
    await expect(page.getByTestId('flow-stage')).toBeVisible();
    await expect(page.getByTestId('dueflow-says')).toHaveText('Connected');
    await expect(page.getByTestId('coin-wait')).toHaveCount(0);

    // Dueflow stops answering: the next payment sets out and stops part of the way
    const stuck = event({ kind: 'WITHDRAWAL', amount: '450.00', status: 'RETRYING', attempts: 1, deliveredAt: null, nextAttemptAt: new Date(Date.now() + 30_000).toISOString(), lastError: 'Dueflow did not answer.' });
    bank.events.unshift(stuck);
    await expect(page.getByTestId('coin-wait')).toBeVisible({ timeout: 12_000 });
    await expect(page.getByTestId('coin-wait')).toHaveText('Withdrawal');
    await expect(page.getByTestId('dueflow-says')).toHaveText('Not answering');
    await expect(page.getByTestId('flow-said')).toContainText('Withdrawal is waiting');

    // It gets through: the same coin finishes the trip
    stuck.status = 'DELIVERED';
    stuck.attempts = 2;
    await expect(page.getByTestId('coin-arrive')).toBeVisible({ timeout: 12_000 });
    await expect(page.getByTestId('flow-said')).toContainText('Withdrawal arrived in Dueflow.');
    await expect(page.getByTestId('coin-arrive')).toHaveCount(0, { timeout: 6_000 });
    await expect(page.getByTestId('coin-wait')).toHaveCount(0);
    await expect(page.getByTestId('dueflow-says')).toHaveText('Connected');
  });

  test('a payment that fails for good drops off the pipe and says so', async ({ page }) => {
    const bank = connected();
    await open(page, bank, '/connection/live');
    await expect(page.getByTestId('flow-stage')).toBeVisible();
    bank.events.unshift(event({ kind: 'DEPOSIT', status: 'FAILED', attempts: 8, deliveredAt: null, lastError: 'Gave up after 8 tries.' }));
    await expect(page.getByTestId('coin-dead')).toBeVisible({ timeout: 12_000 });
    await expect(page.getByTestId('flow-said')).toContainText('could not be delivered');
    await expect(page.getByTestId('coin-dead')).toHaveCount(0, { timeout: 6_000 });
  });

  test('lists the latest payments and hides their amounts under the privacy shield', async ({ page }) => {
    await open(page, connected(), '/connection/live');
    const list = page.getByRole('list', { name: 'Latest payments' });
    await expect(list.getByText('₹12,500.00')).toBeVisible();
    await page.getByRole('button', { name: 'Hide amounts' }).click();
    await expect(list.getByText('₹12,500.00')).toHaveCount(0);
    await expect(list.getByText('••••', { exact: true }).first()).toBeVisible();
    await page.getByRole('button', { name: 'Show amounts' }).click();
    await expect(list.getByText('₹12,500.00')).toBeVisible();
  });
});

test.describe('history', () => {
  const many = () => [
    ...Array.from({ length: 12 }, (_, index) => event({ kind: 'DEPOSIT', amount: `${100 + index}.00` })),
    event({ kind: 'WITHDRAWAL', amount: '999.00', status: 'FAILED', attempts: 8, deliveredAt: null, lastError: 'Gave up after 8 tries. Dueflow did not answer.' }),
    event({ kind: 'TRANSFER_IN', amount: '55.00', status: 'RETRYING', attempts: 2, deliveredAt: null, nextAttemptAt: new Date(Date.now() + 120_000).toISOString(), lastError: 'Dueflow did not answer.' }),
  ];

  test('filters, pages, and retries only what failed', async ({ page }) => {
    const bank = connected({ events: many() });
    await open(page, bank, '/connection/history');
    await expect(page.getByText('Page 1 of 2')).toBeVisible();
    await page.getByRole('button', { name: 'Older' }).click();
    await expect(page.getByText('Page 2 of 2')).toBeVisible();

    await page.getByRole('radio', { name: 'Failed' }).click();
    await expect(page).toHaveURL(/status=FAILED/);
    await expect(page.getByText('Gave up after 8 tries. Dueflow did not answer.').locator('visible=true').first()).toBeVisible();
    await expect(page.getByRole('button', { name: /^Retry the/ })).toHaveCount(1);

    await page.getByRole('button', { name: /^Retry the/ }).click();
    await expect.poll(() => bank.calls.filter((call) => call.method === 'POST' && call.path.endsWith('/retry')).length).toBe(1);
    await expect(page.getByText('Nothing with that status')).toBeVisible();

    await page.getByRole('radio', { name: 'Retrying' }).click();
    await expect(page.getByText(/Try 2 of 8 failed\. Next in/).locator('visible=true').first()).toBeVisible();
    await expect(page.getByRole('button', { name: /^Retry the/ })).toHaveCount(0);
  });

  test('opens already filtered from the link on the status screen, and hides amounts when asked', async ({ page }) => {
    await open(page, connected({ events: many() }), '/connection/history?status=FAILED');
    await expect(page.getByRole('radio', { name: 'Failed' })).toHaveAttribute('aria-checked', 'true');
    await expect(page.getByText('₹999.00').locator('visible=true').first()).toBeVisible();
    await page.getByRole('button', { name: 'Hide amounts' }).click();
    await expect(page.getByText('₹999.00')).toHaveCount(0);
  });

  test('says so when nothing has been sent', async ({ page }) => {
    await open(page, connected({ events: [] }), '/connection/history');
    await expect(page.getByText('No payments sent yet')).toBeVisible();
  });
});

test.describe('cashflow', () => {
  test('draws what Dueflow holds, with a table for anyone who wants figures', async ({ page }) => {
    const bank = connected();
    await open(page, bank, '/connection/cashflow');
    const chart = page.getByTestId('series-chart');
    await expect(chart.getByRole('img')).toHaveCount(30);
    await expect(page.getByText('Money in').first()).toBeVisible();

    // A tooltip on focus, for the keyboard as much as the mouse
    await chart.getByRole('img').nth(5).focus();
    await expect(chart.getByText(/^In ₹/)).toBeVisible();

    await page.getByRole('button', { name: 'Show table' }).click();
    await expect(page.getByRole('table', { name: /Money in and out by day/ }).getByRole('row')).toHaveCount(31);
    await page.getByRole('button', { name: 'Show chart' }).click();

    await page.getByRole('radio', { name: '7 days' }).click();
    await expect.poll(() => bank.calls.filter((call) => call.path === '/summary').some((call) => call.query.bucket === 'DAY')).toBe(true);
    await page.getByRole('radio', { name: 'Month' }).click();
    await expect.poll(() => bank.calls.some((call) => call.path === '/summary' && call.query.bucket === 'MONTH')).toBe(true);
  });

  test('the privacy shield replaces the chart and the totals', async ({ page }) => {
    await open(page, connected(), '/connection/cashflow');
    await expect(page.getByTestId('series-chart')).toBeVisible();
    await page.getByRole('button', { name: 'Hide amounts' }).click();
    await expect(page.getByTestId('series-chart')).toHaveCount(0);
    await expect(page.getByText('Amounts are hidden')).toBeVisible();
    await expect(page.getByText('••••', { exact: true }).first()).toBeVisible();
  });

  test('when Dueflow does not answer it says so and can try again', async ({ page }) => {
    const bank = connected({ seriesStatus: 502 });
    await open(page, bank, '/connection/cashflow');
    await expect(page.getByRole('alert')).toContainText('Dueflow did not answer');
    bank.seriesStatus = 200;
    await page.getByRole('button', { name: 'Try again' }).click();
    await expect(page.getByTestId('series-chart')).toBeVisible();
  });
});

test.describe('for everyone', () => {
  // A screen that was still downloading once left the whole page invisible after a reload
  test('every screen is actually shown after a reload, not left at nothing', async ({ page }) => {
    await mockBank(page, connected());
    for (const path of ['status', 'live', 'cashflow', 'history']) {
      await page.goto(`/connection/${path}`);
      await expect(page.getByRole('navigation', { name: 'Connection screens' })).toBeVisible();
      await expect.poll(
        () => page.evaluate(() => getComputedStyle(document.querySelector('main > div')).opacity),
        { message: `${path} fades in to full`, timeout: 4000 },
      ).toBe('1');
    }
  });

  const screens = [
    ['connect', makeBank(), '/connection/connect'],
    ['status', connected(), '/connection/status'],
    ['live flow', connected(), '/connection/live'],
    ['cashflow', connected(), '/connection/cashflow'],
    ['history', connected(), '/connection/history'],
  ];

  for (const [name, bank, path] of screens) {
    test(`${name}: no serious accessibility problems and nothing wider than the screen`, async ({ page }) => {
      await open(page, bank, path);
      await expect(page.getByRole('main')).toBeVisible();
      expect(await seriousProblems(page)).toEqual([]);
      const overflow = await page.evaluate(() => {
        const main = document.getElementById('content');
        return Math.max(document.documentElement.scrollWidth - window.innerWidth, main.scrollWidth - main.clientWidth);
      });
      expect(overflow).toBeLessThanOrEqual(0);
    });
  }

  test('the five screens can be reached and left with the keyboard alone', async ({ page, isMobile }) => {
    test.skip(isMobile, 'a keyboard walk is for the desktop layout');
    await open(page, connected(), '/connection/status');
    const tabs = page.getByRole('navigation', { name: 'Connection screens' });
    await tabs.getByRole('link', { name: 'Live flow' }).focus();
    await page.keyboard.press('Enter');
    await expect(page).toHaveURL(/\/connection\/live$/);
    await expect(tabs.getByRole('link', { name: 'Live flow' })).toHaveAttribute('aria-current', 'page');
    await tabs.getByRole('link', { name: 'History' }).focus();
    await page.keyboard.press('Enter');
    await expect(page).toHaveURL(/\/connection\/history$/);
    // A dialog traps focus and Escape closes it
    await page.goto('/connection/status');
    await page.getByRole('button', { name: 'Disconnect' }).focus();
    await page.keyboard.press('Enter');
    const dialog = page.getByRole('dialog', { name: 'Disconnect from Dueflow' });
    await expect(dialog).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
  });
});
