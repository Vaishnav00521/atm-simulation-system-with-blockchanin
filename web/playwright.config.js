import { defineConfig, devices } from '@playwright/test';

// Build the API first (./mvnw package -DskipTests in the project root), or set BASE_URL
// to test a copy that is already running, such as the Docker one.
const running = process.env.BASE_URL;

export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  workers: 1,
  reporter: 'list',
  use: {
    baseURL: running || 'http://localhost:5180',
    trace: 'retain-on-failure',
    // The local production setup signs its own certificate
    ignoreHTTPSErrors: !!running?.startsWith('https://localhost'),
  },
  projects: [{ name: 'phone', use: { ...devices['Pixel 7'] } }],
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
