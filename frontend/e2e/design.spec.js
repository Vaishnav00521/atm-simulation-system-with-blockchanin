import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';
import { newUsername, register } from './support';

/** Makes the browser report that WebGL is not there, as on an old or locked-down machine. */
const withoutWebGL = (page) => page.addInitScript(() => {
  const original = HTMLCanvasElement.prototype.getContext;
  HTMLCanvasElement.prototype.getContext = function getContext(kind, ...rest) {
    return /webgl/i.test(kind) ? null : original.call(this, kind, ...rest);
  };
});

/**
 * Waits for every animation that ends, so that nothing is read halfway through a fade. Fades run
 * by script do not show in getAnimations(); with motion off they last 120 ms at most.
 */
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

test('without WebGL, the sign-in page shows the still Vault and still works', async ({ page }) => {
  await withoutWebGL(page);
  const scenes = [];
  page.on('request', (request) => request.url().includes('/scenes/vault') && scenes.push(request.url()));

  await page.goto('/login');
  await expect(page.locator('[data-scene]')).toHaveAttribute('data-scene', 'poster');
  await expect(page.getByTestId('scene-poster')).toBeVisible();
  // Given time to try, it still does not load the scene's code
  await page.waitForTimeout(2000);
  await expect(page.locator('[data-scene]')).toHaveAttribute('data-scene', 'poster');
  expect(scenes).toEqual([]);

  await register(page, newUsername());
});

test.describe('with motion turned off', () => {
  test.use({ reducedMotion: 'reduce' });

  test('there is no 3D, and signing up still works', async ({ page }) => {
    const scenes = [];
    page.on('request', (request) => request.url().includes('/scenes/vault') && scenes.push(request.url()));
    await page.goto('/login');
    await page.waitForTimeout(2000);
    await expect(page.locator('[data-scene]')).toHaveAttribute('data-scene', 'poster');
    expect(scenes).toEqual([]);
    await register(page, newUsername());
  });
});

test('no screen has a serious accessibility problem', async ({ page }) => {
  // Motion off, so that axe reads each screen in its final state
  await page.emulateMedia({ reducedMotion: 'reduce' });
  await page.goto('/login');
  expect(await seriousProblems(page)).toEqual([]);

  await register(page, newUsername());
  await expect(page.getByRole('region', { name: 'Transaction history' }).locator('tbody tr').first()).toBeVisible();
  expect(await seriousProblems(page)).toEqual([]);

  for (const [link, ready] of [
    ['Scheduled Payments', 'New Schedule'],
    ['Account Activity', 'Refresh'],
    ['Alerts', null],
  ]) {
    await page.getByRole('navigation', { name: 'Main Menu' }).getByRole('link', { name: link }).click();
    if (ready) await expect(page.getByRole('button', { name: ready })).toBeVisible();
    expect(await seriousProblems(page)).toEqual([]);
  }

  await page.getByRole('navigation', { name: 'Main Menu' }).getByRole('link', { name: 'Settings' }).click();
  await page.getByRole('button', { name: 'Security & MFA' }).click();
  await expect(page.getByRole('button', { name: 'Add passkey' })).toBeVisible();
  expect(await seriousProblems(page)).toEqual([]);

  await page.getByRole('button', { name: 'Your limits' }).click();
  await expect(page.getByRole('button', { name: 'Save limits' })).toBeVisible();
  expect(await seriousProblems(page)).toEqual([]);

  await page.getByRole('navigation', { name: 'Main Menu' }).getByRole('link', { name: 'Alerts' }).click();
  await page.getByRole('tab', { name: /^Notices/ }).click();
  await expect(page.getByText('No notices.')).toBeVisible();
  expect(await seriousProblems(page)).toEqual([]);
});

test('on a phone, the bottom bar holds the main places and the menu the rest', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await register(page, newUsername());

  const bar = page.getByRole('navigation', { name: 'Main Menu' });
  for (const name of ['Home', 'Schedules', 'Alerts']) {
    await expect(bar.getByRole('link', { name })).toBeInViewport();
  }
  await bar.getByRole('link', { name: 'Schedules' }).click();
  await expect(page).toHaveURL(/\/schedules$/);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Scheduled Payments');

  await page.getByRole('button', { name: 'Open menu' }).click();
  await page.getByRole('link', { name: 'Account Activity' }).click();
  await expect(page).toHaveURL(/\/activity$/);
  // Choosing a place closes the menu again
  await expect(page.getByRole('link', { name: 'Settings', exact: true })).not.toBeInViewport();
});

test.describe('on a touch phone', () => {
  test.use({ viewport: { width: 360, height: 740 }, hasTouch: true, isMobile: true });

  /** Nothing wider than the screen, the page not zoomed, and no field that iPhones would zoom to. */
  const phoneProblems = async (page) => {
    await settle(page);
    return page.evaluate(() => {
      const problems = [];
      if (document.documentElement.scrollWidth > window.innerWidth) problems.push(`sideways scroll: ${document.documentElement.scrollWidth}px`);
      if (Math.abs(window.visualViewport.scale - 1) > 0.001) problems.push(`zoomed: ${window.visualViewport.scale}`);
      // The panel scrolls by itself, so the page's width alone would not show a card sticking out.
      // Rows of filters that are meant to scroll sideways are left out; tables are not, since on a
      // phone an amount must not be hidden off the screen.
      const scrollsOnPurpose = (element) => {
        if (element.closest('table')) return false;
        for (let box = element.parentElement; box && box.id !== 'content'; box = box.parentElement) {
          if (/auto|scroll/.test(getComputedStyle(box).overflowX)) return true;
        }
        return false;
      };
      const out = [...document.querySelectorAll('#content *')].find((element) => element.getBoundingClientRect().right > window.innerWidth + 1
        && !element.closest('[aria-hidden="true"], .sr-only') && !scrollsOnPurpose(element));
      if (out) problems.push(`past the edge: ${out.tagName.toLowerCase()}.${out.getAttribute('class')}`);
      for (const field of document.querySelectorAll('input, select, textarea')) {
        const size = parseFloat(getComputedStyle(field).fontSize);
        if (size < 16) problems.push(`${field.getAttribute('aria-label') || field.id || field.tagName}: ${size}px`);
      }
      return problems;
    });
  };

  test('no screen scrolls sideways or has a field that zooms the page', async ({ page }) => {
    await page.goto('/login');
    expect(await phoneProblems(page)).toEqual([]);

    await register(page, newUsername());
    await expect(page.getByRole('region', { name: 'Transaction history' }).locator('tbody tr').first()).toBeVisible();
    expect(await phoneProblems(page)).toEqual([]);

    for (const path of ['schedules', 'activity', 'alerts', 'settings']) {
      // Inside the app, without a reload: a reload would have to sign in again
      await page.evaluate((to) => {
        window.history.pushState({}, '', `/${to}`);
        window.dispatchEvent(new PopStateEvent('popstate'));
      }, path);
      await expect(page).toHaveURL(new RegExp(`/${path}$`));
      await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
      expect(await phoneProblems(page), path).toEqual([]);
    }

    await page.getByRole('button', { name: 'Security & MFA' }).click();
    await expect(page.getByRole('button', { name: 'Add passkey' })).toBeVisible();
    expect(await phoneProblems(page)).toEqual([]);

    await page.getByRole('button', { name: 'All settings' }).click();
    await page.getByRole('button', { name: 'Your limits' }).click();
    await expect(page.getByRole('button', { name: 'Save limits' })).toBeVisible();
    expect(await phoneProblems(page)).toEqual([]);

    await page.evaluate(() => {
      window.history.pushState({}, '', '/alerts');
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    await page.getByRole('tab', { name: /^Notices/ }).click();
    await expect(page.getByText('No notices.')).toBeVisible();
    expect(await phoneProblems(page)).toEqual([]);
  });
});

test('an English page downloads only the Latin fonts and the rupee sign', async ({ page }) => {
  await register(page, newUsername());
  await expect(page.getByRole('region', { name: 'Transaction history' }).locator('tbody tr').first()).toBeVisible();
  await page.evaluate(() => document.fonts.ready);
  const fonts = await page.evaluate(() => performance.getEntriesByType('resource')
    .map((entry) => entry.name.split('/').pop())
    .filter((name) => name.endsWith('.woff2')));
  expect(fonts.some((name) => name.startsWith('inter-latin-wght'))).toBe(true);
  // Devanagari and Gujarati are large: only Hindi, Marathi and Gujarati pages need them
  expect(fonts.filter((name) => /devanagari-devanagari|gujarati-gujarati|latin-ext-wght-normal/.test(name)
    && !name.startsWith('noto-sans-devanagari-latin-ext'))).toEqual([]);
});
