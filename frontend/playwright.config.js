import { defineConfig, devices } from '@playwright/test';

/*
 * End-to-end tests run the real API (local profile), a throwaway PostgreSQL in Docker and
 * the Vite dev server. Build the API first: cd ../backend && ./mvnw package -DskipTests
 */
export default defineConfig({
  testDir: './e2e',
  // Screenshots have their own configuration and run in Linux: playwright.visual.config.js.
  // The connection screens run against a pretend bank, on a built app: playwright.connection.config.js
  testIgnore: ['visual/**', 'connection/**'],
  globalTeardown: './e2e/stop-database.js',
  timeout: 60_000,
  // The API keeps rate limits in memory, so tests share one server
  workers: 1,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: 'http://localhost:5173',
    trace: 'retain-on-failure',
  },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
    {
      // The main paths again, with motion turned off as some visitors ask for
      name: 'reduced-motion',
      use: { ...devices['Desktop Chrome'], reducedMotion: 'reduce' },
      grep: [/register, stay signed in/, /withdraw, then find it/, /transfer appears/, /idle warning stays/, /authenticator code/],
    },
  ],
  webServer: [
    {
      command: 'node e2e/start-api.js',
      url: 'http://localhost:8081/',
      // The first run also downloads the database image
      timeout: 180_000,
      reuseExistingServer: false,
    },
    {
      command: 'npm run dev -- --port 5173 --strictPort',
      env: { VITE_CASHFLOW_URL: 'https://cashflow.example' },
      url: 'http://localhost:5173',
      reuseExistingServer: false,
    },
  ],
});
