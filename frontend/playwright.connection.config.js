import { defineConfig } from '@playwright/test';

/*
 * The connection screens against a pretend bank (e2e/connection/mock.js), served from the built app:
 * no API, no database. Motion is on, as a visitor has it, apart from the project that turns it off.
 *   npm run test:connection
 */
export default defineConfig({
  testDir: './e2e/connection',
  timeout: 45_000,
  workers: 2,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: { baseURL: 'http://localhost:4175', browserName: 'chromium', trace: 'retain-on-failure' },
  projects: [
    { name: 'desktop', testIgnore: /reduced/, use: { viewport: { width: 1280, height: 900 } } },
    { name: 'phone', testIgnore: /reduced/, use: { viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true } },
    { name: 'reduced-motion', testMatch: /reduced/, use: { viewport: { width: 1280, height: 900 }, reducedMotion: 'reduce' } },
  ],
  webServer: {
    command: 'node e2e/visual/serve.js',
    env: { PORT: '4175' },
    url: 'http://localhost:4175',
    reuseExistingServer: !process.env.CI,
  },
});
