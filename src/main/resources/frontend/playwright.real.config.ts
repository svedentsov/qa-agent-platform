import { defineConfig, devices } from '@playwright/test';

const baseURL = process.env.REAL_BACKEND_BASE_URL || 'http://127.0.0.1:8080';
const storageState = process.env.REAL_BACKEND_STORAGE_STATE;

export default defineConfig({
  testDir: './e2e-real',
  // Playwright writes an error-context DOM snapshot before it can clean a failed
  // test's output directory. Golden dataset acceptance therefore belongs to the
  // in-app browser, where evidence is metadata-only and never persisted.
  testIgnore: ['push-quality/**'],
  outputDir: 'test-results-real',
  preserveOutput: 'never',
  timeout: 45 * 60_000,
  fullyParallel: false,
  workers: 1,
  retries: 0,
  forbidOnly: true,
  reporter: [['list']],
  use: {
    baseURL,
    ...(storageState ? { storageState } : {}),
    trace: 'off',
    screenshot: 'off',
    video: 'off',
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
