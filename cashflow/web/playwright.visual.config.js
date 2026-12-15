import { defineConfig } from '@playwright/test';

/*
 * Screenshot tests: the built app with a made-up business, at a phone's width and a laptop's.
 * Motion is off and the clock is fixed, so each run draws the same pixels. Run with
 * npm run test:visual, which uses the Linux Playwright image (e2e/visual/run-in-docker.js).
 */
export default defineConfig({
  testDir: './e2e/visual',
  snapshotPathTemplate: '{testDir}/__screenshots__/{projectName}/{arg}{ext}',
  timeout: 30_000,
  workers: 2,
  reporter: 'list',
  expect: { toHaveScreenshot: { maxDiffPixels: 100 } },
  use: {
    baseURL: 'http://localhost:4173',
    reducedMotion: 'reduce',
    timezoneId: 'UTC',
    locale: 'en-IN',
    browserName: 'chromium',
  },
  projects: [
    { name: 'phone', use: { viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true } },
    { name: 'desktop', use: { viewport: { width: 1440, height: 900 } } },
  ],
  webServer: {
    command: 'node e2e/visual/serve.js',
    url: 'http://localhost:4173',
    reuseExistingServer: false,
  },
});
