import { defineConfig, devices } from '@playwright/test';

// Build the API first (./mvnw package -DskipTests in the project root), or set BASE_URL
// to test a copy that is already running, such as the Docker one.
const running = process.env.BASE_URL;

export default defineConfig({
  testDir: './e2e',
  // Screenshot tests run in a Linux container: npm run test:visual
  testIgnore: ['visual/**'],
  timeout: 60_000,
  workers: 1,
  reporter: 'list',
  use: {
    baseURL: running || 'http://localhost:5180',
    trace: 'retain-on-failure',
    // The local production setup signs its own certificate
    ignoreHTTPSErrors: !!running?.startsWith('https://localhost'),
  },
  projects: [
    { name: 'phone', use: { ...devices['Pixel 7'] } },
    // The main paths again with motion turned off: nothing may depend on an animation finishing
    { name: 'reduced-motion', use: { ...devices['Pixel 7'], reducedMotion: 'reduce' }, grep: /from sign-in to a reminder|come in from an Excel file/ },
  ],
  webServer: running ? undefined : [
    {
      // A fresh in-memory database for every run
      // Quoted: a Linux shell would otherwise cut the address at its first semicolon
      command: 'java -jar ../target/cashflow.jar "--spring.datasource.url=jdbc:h2:mem:e2e;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"',
      url: 'http://127.0.0.1:8090/api/health',
      timeout: 120_000,
      reuseExistingServer: false,
    },
    { command: 'npm run dev', url: 'http://localhost:5180', reuseExistingServer: false },
  ],
});
