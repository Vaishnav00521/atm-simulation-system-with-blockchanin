import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';
import { signInWithNewBusiness } from './signIn';

/** Makes the browser report that WebGL is not there, as on an old or locked-down phone. */
const withoutWebGL = (page) => page.addInitScript(() => {
  const original = HTMLCanvasElement.prototype.getContext;
  HTMLCanvasElement.prototype.getContext = function getContext(kind, ...rest) {
    return /webgl/i.test(kind) ? null : original.call(this, kind, ...rest);
  };
});

const sceneRequests = (page) => {
  const seen = [];
  page.on('request', (request) => /scenes\/flow|\/flow-[\w-]+\.js/.test(request.url()) && seen.push(request.url()));
  return seen;
};

/** Waits for every animation that ends, so that nothing is read halfway through a fade. */
const settle = async (page) => {
  await page.evaluate(() => Promise.all(document.getAnimations()
    .filter((animation) => animation.effect?.getTiming().iterations !== Infinity)
    .map((animation) => animation.finished.catch(() => {}))));
  await page.waitForTimeout(300);
};

/** Problems axe rates serious or critical: none are allowed. */
const seriousProblems = async (page) => {
  await settle(page);
  const { violations } = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
  return violations
    .filter((violation) => ['serious', 'critical'].includes(violation.impact))
    .map((violation) => `${violation.id}: ${violation.nodes.map((node) => node.target.join(' ')).join(', ')}`);
};

/** Nothing may be wider than the screen: a phone would zoom the whole page out. */
const expectNoSidewaysScroll = async (page) => {
  await settle(page);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(page.viewportSize().width);
  // Zoomed out, even for a moment during an animation, a phone stays a little zoomed
  expect(await page.evaluate(() => window.visualViewport.scale)).toBe(1);
  // The page clips what sticks out, so the width alone would not show a card cut off at the edge
  expect(await page.evaluate(() => [...document.querySelectorAll('main *, footer *')]
    .filter((element) => !element.closest('[aria-hidden="true"], .skip-link, .sr-only'))
    .filter((element) => element.getBoundingClientRect().right > window.innerWidth + 1)
    .map((element) => `${element.tagName.toLowerCase()}.${element.getAttribute('class') ?? ''}`)
    .slice(0, 5))).toEqual([]);
};

const expectNoSidewaysScrollAfter = async (page, action) => {
  await action();
  await page.getByRole('heading', { level: 1 }).first().waitFor();
  await expectNoSidewaysScroll(page);
};

/** A buyer and an invoice 60 days old, leaving the invoice's page open. */
const addInvoice = async (page) => {
  await page.getByRole('link', { name: 'Buyers', exact: true }).click();
  await page.getByRole('button', { name: 'Add a buyer' }).click();
  await page.getByLabel('Name').fill('Mehta Industries');
  await page.getByLabel('Mobile number').fill('9876543210');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByRole('button', { name: 'Mehta Industries' })).toBeVisible();
  await page.getByRole('link', { name: 'Invoices', exact: true }).click();
  await page.getByRole('link', { name: 'New invoice' }).click();
  await page.getByLabel('Invoice number').fill('INV-9');
  await page.getByLabel('Invoice date').fill(new Date(Date.now() - 60 * 86_400_000).toISOString().slice(0, 10));
  await page.getByLabel('Amount before tax').fill('10000');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByTestId('balance')).toHaveText('₹10,000.00');
};

test('without WebGL, the front page shows the still Flow and sign-in still works', async ({ page }) => {
  await withoutWebGL(page);
  const scenes = sceneRequests(page);
  await page.goto('/');
  await expect(page.locator('[data-scene]')).toHaveAttribute('data-scene', 'poster');
  await expect(page.getByTestId('scene-poster')).toBeVisible();
  // Given time to try, it still does not fetch the scene's code
  await page.waitForTimeout(2000);
  await expect(page.locator('[data-scene]')).toHaveAttribute('data-scene', 'poster');
  expect(scenes).toEqual([]);
  await signInWithNewBusiness(page, 'Poster Traders');
});

test.describe('with motion turned off', () => {
  test.use({ reducedMotion: 'reduce' });

  test('there is no 3D, the totals show at once, and signing up still works', async ({ page }) => {
    const scenes = sceneRequests(page);
    await page.goto('/');
    await page.waitForTimeout(2000);
    await expect(page.locator('[data-scene]')).toHaveAttribute('data-scene', 'poster');
    expect(scenes).toEqual([]);
    await signInWithNewBusiness(page, 'Still Traders');
    await expect(page.getByTestId('owed')).toHaveText('₹0.00');
  });
});

test('no screen has a serious accessibility problem', async ({ page }) => {
  // Motion off, so that axe reads each screen in its final state
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await page.goto('/');
  expect(await seriousProblems(page)).toEqual([]);

  await signInWithNewBusiness(page, 'Axe Traders');
  expect(await seriousProblems(page)).toEqual([]);
  await addInvoice(page);
  expect(await seriousProblems(page)).toEqual([]);
  const payLink = await page.getByRole('link', { name: 'Payment page for the buyer' }).getAttribute('href');

  await page.getByRole('link', { name: 'Case file' }).click();
  await expect(page.getByRole('heading', { name: 'Payment record: invoice INV-9' })).toBeVisible();
  expect(await seriousProblems(page)).toEqual([]);

  for (const [link, ready] of [
    ['Invoices', 'INV-9'],
    ['Buyers', 'Mehta Industries'],
    ['Settings', 'Team'],
    ['Home', 'How late'],
  ]) {
    await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: link, exact: true }).click();
    await expect(page.getByText(ready).first()).toBeVisible();
    expect(await seriousProblems(page)).toEqual([]);
  }

  await page.getByRole('link', { name: 'New invoice' }).click();
  await expect(page.getByLabel('Invoice number')).toBeVisible();
  expect(await seriousProblems(page)).toEqual([]);
  await page.goto('/import');
  await expect(page.getByLabel('Filled Excel file')).toBeAttached();
  expect(await seriousProblems(page)).toEqual([]);

  await page.goto(payLink);
  await expect(page.getByRole('heading', { name: /Axe Traders/ })).toBeVisible();
  expect(await seriousProblems(page)).toEqual([]);
});

test('on a phone, the four places sit in a bar at the bottom', async ({ page }) => {
  await signInWithNewBusiness(page, 'Thumb Traders');
  const bar = page.getByRole('navigation', { name: 'Main' });
  for (const name of ['Home', 'Invoices', 'Buyers', 'Settings']) {
    await expect(bar.getByRole('link', { name, exact: true })).toBeInViewport();
  }
  const box = await bar.boundingBox();
  const height = page.viewportSize().height;
  expect(box.y + box.height).toBeGreaterThan(height - 40);

  await bar.getByRole('link', { name: 'Invoices', exact: true }).click();
  await expect(page.getByRole('heading', { level: 1, name: 'Invoices' })).toBeVisible();
  await settle(page);
  // The floating "New invoice" sits above the bar, within reach
  const fab = await page.getByRole('link', { name: 'New invoice' }).boundingBox();
  expect(fab.y + fab.height).toBeLessThan(box.y);
  expect(fab.y).toBeGreaterThan(height / 2);
});

test('on a phone, no screen is wider than the screen', async ({ page }) => {
  await expectNoSidewaysScrollAfter(page, () => page.goto('/'));
  await signInWithNewBusiness(page, 'Narrow Traders');
  await addInvoice(page);
  await expectNoSidewaysScroll(page);
  await page.getByRole('button', { name: 'WhatsApp' }).click();
  await expect(page.getByTestId('message')).toBeVisible();
  await expectNoSidewaysScroll(page);
  const payLink = await page.getByRole('link', { name: 'Payment page for the buyer' }).getAttribute('href');
  await expectNoSidewaysScrollAfter(page, () => page.getByRole('link', { name: 'Case file' }).click());
  for (const link of ['Home', 'Invoices', 'Buyers', 'Settings']) {
    await page.getByRole('navigation', { name: 'Main' }).getByRole('link', { name: link, exact: true }).click();
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expectNoSidewaysScroll(page);
  }
  await page.goto('/import');
  await page.getByLabel('Filled Excel file').setInputFiles('e2e/fixtures/filled-in-excel.xlsx');
  await page.getByRole('button', { name: 'Check the file' }).click();
  await expect(page.getByTestId('report')).toContainText('Unknown Co');
  await expectNoSidewaysScroll(page);
  await expectNoSidewaysScrollAfter(page, () => page.goto(payLink));
});

test('what is not yet due is listed on the home page, soonest first', async ({ page }) => {
  await signInWithNewBusiness(page, 'Soon Traders');
  await addInvoice(page); // 60 days old: overdue, so not "due next"
  await page.getByRole('link', { name: 'Invoices', exact: true }).click();
  await page.getByRole('link', { name: 'New invoice' }).click();
  await page.getByLabel('Invoice number').fill('INV-10');
  await page.getByLabel('Amount before tax').fill('500');
  await page.getByRole('button', { name: 'Save' }).click();
  await expect(page.getByTestId('balance')).toHaveText('₹500.00');
  await page.getByRole('link', { name: 'Home', exact: true }).click();

  const list = page.locator('section', { has: page.getByRole('heading', { name: 'Due next' }) });
  await expect(list.getByRole('listitem')).toHaveCount(1);
  await expect(list).toContainText('INV-10');
  await expect(list).not.toContainText('INV-9');
});

test('the case file prints as a plain document', async ({ page }) => {
  await signInWithNewBusiness(page, 'Paper Traders');
  await addInvoice(page);
  await page.getByRole('link', { name: 'Case file' }).click();
  await expect(page.getByRole('heading', { name: 'Payment record: invoice INV-9' })).toBeVisible();

  await page.emulateMedia({ media: 'print' });
  for (const gone of [page.locator('.topbar'), page.getByRole('navigation', { name: 'Main' }), page.getByRole('button', { name: 'Print or save as PDF' })]) {
    await expect(gone).toBeHidden();
  }
  await expect(page.getByRole('heading', { name: 'Payment record: invoice INV-9' })).toBeVisible();
  const plain = await page.locator('article').evaluate((element) => {
    const style = getComputedStyle(element);
    return [style.boxShadow, style.backgroundImage, style.backgroundColor];
  });
  expect(plain).toEqual(['none', 'none', 'rgb(255, 255, 255)']);
});

test('in Hindi, with its longer words, no screen is wider than a small phone', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 740 });
  await signInWithNewBusiness(page, 'Hindi Traders');
  await addInvoice(page);
  await page.getByRole('button', { name: 'हिन्दी' }).click();
  await expect(page.locator('html')).toHaveAttribute('lang', 'hi');
  await expectNoSidewaysScroll(page);
  for (const link of ['मुख्य पृष्ठ', 'इनवॉइस', 'ग्राहक', 'सेटिंग']) {
    await page.getByRole('navigation', { name: 'मुख्य मेनू' }).getByRole('link', { name: link, exact: true }).click();
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expectNoSidewaysScroll(page);
  }
});

test('an English page downloads only the Latin fonts and the rupee sign', async ({ page }) => {
  await signInWithNewBusiness(page, 'Latin Traders');
  await expect(page.getByTestId('owed')).toHaveText('₹0.00');
  await page.evaluate(() => document.fonts.ready);
  const fonts = await page.evaluate(() => performance.getEntriesByType('resource')
    .map((entry) => decodeURIComponent(entry.name.split('/').pop().split('?')[0]))
    .filter((name) => name.endsWith('.woff2')));
  expect(fonts.some((name) => name.startsWith('inter-latin-wght'))).toBe(true);
  // Devanagari is large: only Hindi pages need it. "हिन्दी" on the button uses the system font.
  expect(fonts.filter((name) => /devanagari-devanagari|latin-ext-wght-normal/.test(name)
    && !name.startsWith('noto-sans-devanagari-latin-ext'))).toEqual([]);
});

test('the payment page for buyers stays calm: no 3D and nothing to download for it', async ({ page }) => {
  await signInWithNewBusiness(page, 'Calm Traders');
  await addInvoice(page);
  const payLink = await page.getByRole('link', { name: 'Payment page for the buyer' }).getAttribute('href');

  const fresh = await page.context().browser().newPage();
  const scenes = sceneRequests(fresh);
  await fresh.goto(payLink);
  await expect(fresh.getByRole('heading', { name: /Calm Traders/ })).toBeVisible();
  await fresh.waitForTimeout(1500);
  await expect(fresh.locator('[data-scene], canvas')).toHaveCount(0);
  expect(scenes).toEqual([]);
  await fresh.close();
});
