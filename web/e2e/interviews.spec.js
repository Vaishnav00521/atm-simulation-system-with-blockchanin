import { readFileSync } from 'node:fs';
import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

// The page reads this file; the test reads it too, so every question in it must be on the page
const markdown = readFileSync(new URL('../../docs/PHASE_0_INTERVIEWS.md', import.meta.url), 'utf8');

/** Numbered questions per "## " section of the file, as plain text without hints or markup. */
const questionsInFile = () => {
  const found = {};
  let section = null;
  for (const line of markdown.split(/\r?\n/)) {
    const heading = /^## (.+)/.exec(line);
    if (heading) section = heading[1];
    const item = /^(\d+)\.\s+(.*)/.exec(line);
    if (item && section && !/^rules/i.test(section) && /interview \(|^questions for/i.test(section)) {
      const text = item[2].replace(/\*\([^)]*\)\*/g, '').replace(/\*\*?|\[|\]\([^)]*\)/g, '').trim();
      (found[section] ??= []).push(text);
    }
  }
  return found;
};

test.describe('the interview page', () => {
  test.skip(!!process.env.BASE_URL, 'The interview page exists only on the development server');

  test('shows every numbered question of the file, one card each, and makes no outside requests', async ({ page, baseURL }) => {
    const outside = [];
    page.on('request', (request) => {
      const url = new URL(request.url());
      if (url.origin !== new URL(baseURL).origin || url.pathname.startsWith('/api/')) outside.push(request.url());
    });
    await page.goto('/interviews.html');
    const cards = page.locator('[data-question]');
    await expect(cards).toHaveCount(44);

    const sections = questionsInFile();
    expect(Object.values(sections).map((list) => list.length)).toEqual([20, 8, 8, 8]);
    for (const [title, questions] of Object.entries(sections)) {
      const section = page.locator('section', { has: page.getByRole('heading', { level: 2, name: title.replace(/\s*\(.*\)$/, '') }) });
      await expect(section.locator('[data-question]')).toHaveCount(questions.length);
      for (const [i, text] of questions.entries()) {
        // The start of each question, as the file says it
        await expect(section.locator('[data-question]').nth(i)).toContainText(text.slice(0, 40));
      }
    }
    expect(outside).toEqual([]);
  });

  test('has no serious accessibility problem, and fits a phone', async ({ page }) => {
    await page.emulateMedia({ reducedMotion: 'reduce' });
    await page.goto('/interviews.html');
    const card = page.locator('[data-question]').first();
    await card.getByRole('button', { name: 'Add notes' }).click();
    await page.waitForTimeout(300);
    const { violations } = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
    expect(violations.filter((v) => ['serious', 'critical'].includes(v.impact))
      .map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(' ')).join(', ')}`)).toEqual([]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(page.viewportSize().width);
    // The main column clips what sticks out, so look at the cards themselves too
    expect(await page.evaluate(() => [...document.querySelectorAll('main *')]
      .filter((element) => !element.closest('[aria-hidden="true"], .sr-only'))
      .filter((element) => element.getBoundingClientRect().right > window.innerWidth + 1)
      .map((element) => `${element.tagName.toLowerCase()}.${element.getAttribute('class') ?? ''}`)
      .slice(0, 5))).toEqual([]);
  });

  test('ticks and notes stay after a reload, and the export matches them', async ({ page }) => {
    await page.goto('/interviews.html');
    const card = page.locator('[data-question]').filter({ hasText: 'Who keeps track of who owes you money?' });
    await card.getByRole('button', { name: 'Asked' }).click();
    await card.getByRole('button', { name: 'Add notes' }).click();
    await card.getByLabel('Notes for question 5').fill('Uses a notebook\nand Tally at month end');
    await page.getByLabel('Type', { exact: true }).fill('Supplier');
    await page.getByLabel('Usual days to be paid').fill('60–90');

    await page.reload();
    await expect(card.getByRole('button', { name: 'Asked' })).toHaveAttribute('aria-pressed', 'true');
    await expect(card.getByLabel('Notes for question 5')).toHaveValue('Uses a notebook\nand Tally at month end');
    await expect(page.getByLabel('Type', { exact: true })).toHaveValue('Supplier');

    const download = page.waitForEvent('download');
    await page.getByRole('button', { name: 'Export record sheet' }).click();
    const file = await download;
    expect(file.suggestedFilename()).toMatch(/^interview-record-\d{4}-\d{2}-\d{2}\.md$/);
    const text = readFileSync(await file.path(), 'utf8');
    expect(text.startsWith('# Interview record\n\n| Field | Value |\n| --- | --- |\n| Date, who interviewed |  |\n| Type | Supplier |')).toBe(true);
    expect(text).toContain('| Usual days to be paid | 60–90 |');
    expect(text).toContain([
      '### Supplier interview',
      '',
      '5. Who keeps track of who owes you money? How: a book, Excel, Tally, an app? (asked)',
      '   Notes: Uses a notebook',
      '   and Tally at month end',
    ].join('\n'));

    // Starting again clears this browser's copy, after asking
    page.once('dialog', (dialog) => dialog.accept());
    await page.getByRole('button', { name: 'Start a new interview' }).click();
    await expect(card.getByRole('button', { name: 'Asked' })).toHaveAttribute('aria-pressed', 'false');
    await page.reload();
    await expect(page.getByLabel('Type', { exact: true })).toHaveValue('');
  });

  test('J, K and Space move between questions and mark them asked; interview mode shows one interview', async ({ page }) => {
    await page.goto('/interviews.html');
    await page.locator('body').click({ position: { x: 5, y: 5 } });
    await page.keyboard.press('j');
    await expect(page.locator('[data-question]').first()).toBeFocused();
    await page.keyboard.press('j');
    await page.keyboard.press('k');
    await expect(page.locator('[data-question]').first()).toBeFocused();
    await page.keyboard.press(' ');
    await expect(page.locator('[data-question]').first().getByRole('button', { name: 'Asked' })).toHaveAttribute('aria-pressed', 'true');

    await page.getByRole('button', { name: 'Interview mode' }).click();
    await page.getByRole('combobox', { name: 'Interview' }).selectOption({ label: 'CA' });
    await expect(page.locator('[data-question]')).toHaveCount(8);
    await expect(page.getByRole('heading', { level: 2 })).toHaveText(['Questions for the CA']);
  });
});
