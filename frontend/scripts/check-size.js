/*
 * Checks the built app (dist) against the performance budgets in docs/FRONTEND_PLAN.md and
 * fails when one is exceeded. Run after `npm run build`; no dependencies.
 *
 *   first load  JS and CSS the first page needs (index.html's scripts, preloads and styles)
 *   fonts       the Latin files every page draws with, and the rupee sign's small file
 *   3D scene    the lazy chunk of the sign-in page's scene
 */
import { readdirSync, readFileSync } from 'node:fs';
import { gzipSync } from 'node:zlib';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const dist = fileURLToPath(new URL('../dist/', import.meta.url));
const assets = join(dist, 'assets');
const files = readdirSync(assets);
const KB = 1024;

const gzipped = (name) => gzipSync(readFileSync(join(assets, name)), { level: 9 }).length;
const raw = (name) => readFileSync(join(assets, name)).length;
const find = (pattern) => {
  const found = files.filter((name) => pattern.test(name));
  if (found.length === 0) throw new Error(`No file in dist/assets matches ${pattern}`);
  return found;
};

// What index.html loads straight away
const html = readFileSync(join(dist, 'index.html'), 'utf8');
const initial = [...html.matchAll(/(?:src|href)="\/assets\/([^"]+\.(?:js|css))"/g)].map((match) => match[1]);

const budgets = [
  { name: 'First load, JS and CSS (gzip)', files: initial, size: gzipped, limit: 240 * KB },
  {
    // Fonts are already compressed (woff2): counted as they are sent
    name: 'Fonts on first load (woff2)',
    files: [
      ...find(/^inter-latin-wght-normal-.*\.woff2$/),
      ...find(/^fraunces-latin-wght-normal-.*\.woff2$/),
      ...find(/^noto-sans-devanagari-latin-ext-wght-normal-.*\.woff2$/),
    ],
    size: raw,
    limit: 100 * KB,
  },
  { name: '3D scene chunk (gzip)', files: find(/^vault-.*\.js$/), size: gzipped, limit: 200 * KB },
];

let failed = false;
for (const budget of budgets) {
  const total = budget.files.reduce((sum, name) => sum + budget.size(name), 0);
  const ok = total <= budget.limit;
  failed ||= !ok;
  console.log(`${ok ? 'ok  ' : 'OVER'} ${budget.name}: ${(total / KB).toFixed(1)} KB of ${(budget.limit / KB).toFixed(0)} KB`);
  for (const name of budget.files) console.log(`       ${name}  ${(budget.size(name) / KB).toFixed(1)} KB`);
}
if (failed) {
  console.error('A performance budget is exceeded. See docs/FRONTEND_PLAN.md, section 9.4.');
  process.exit(1);
}
