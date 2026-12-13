import { defineConfig, devices } from '@playwright/test';

/*
 * End-to-end tests run the real API (local profile, in-memory database) and the Vite
 * dev server. Build the API first: ../mvnw -f ../pom.xml package -DskipTests
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  // The API keeps rate limits and the database in memory, so tests share one server
  workers: 1,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: 'http://localhost:5173',
    trace: 'retain-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: [
    {
      command: 'node e2e/start-api.js',
      url: 'http://localhost:8081/',
      timeout: 120_000,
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
