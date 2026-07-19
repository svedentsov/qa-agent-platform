import { defineConfig, devices } from '@playwright/test';

const baseURL = process.env.REAL_BACKEND_BASE_URL || 'http://127.0.0.1:18080';
const storageState = process.env.REAL_BACKEND_STORAGE_STATE;

export default defineConfig({
  testDir: './e2e-real',
  outputDir: 'test-results-real',
  timeout: 45 * 60_000,
  fullyParallel: false,
  workers: 1,
  retries: 0,
  forbidOnly: true,
  reporter: [
    ['list'],
    ['html', { outputFolder: 'playwright-report-real', open: 'never' }],
    ['json', { outputFile: 'playwright-report-real/results.json' }],
  ],
  use: {
    baseURL,
    ...(storageState ? { storageState } : {}),
    trace: 'on',
    screenshot: 'only-on-failure',
    video: 'retain-on-failure',
    actionTimeout: 30_000,
    navigationTimeout: 60_000,
  },
  projects: [
    {
      name: 'real-backend-chromium',
      use: {
        ...devices['Desktop Chrome'],
        viewport: { width: 1440, height: 900 },
      },
    },
  ],
});
