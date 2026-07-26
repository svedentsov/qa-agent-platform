import { defineConfig, devices } from '@playwright/test';

const port = Number(process.env.PLAYWRIGHT_PORT || 4175);
const npmCommand = process.platform === 'win32' ? 'npm.cmd' : 'npm';
const cspReportOnlyProbeEnabled = process.env.QA_CSP_REPORT_ONLY === 'true';
const requestedWorkers = Number(process.env.PLAYWRIGHT_WORKERS ?? 2);
const workers = Number.isInteger(requestedWorkers) && requestedWorkers > 0
  ? Math.min(requestedWorkers, 2)
  : 2;

export default defineConfig({
  testDir: './e2e',
  outputDir: 'test-results/ui-contract-mocked',
  timeout: 30_000,
  fullyParallel: true,
  // The full mocked gate follows the Docker-backed suites and opens enough concurrent sockets
  // to exhaust the Windows ephemeral buffer even with four workers. Keep the gate deterministic.
  workers,
  expect: {
    timeout: 10_000,
  },
  retries: process.env.CI ? 1 : 0,
  globalSetup: cspReportOnlyProbeEnabled ? './e2e/cspProbeGlobalSetup.ts' : undefined,
  globalTeardown: cspReportOnlyProbeEnabled ? './e2e/cspProbeGlobalTeardown.ts' : undefined,
  reporter: [
    ['list'],
    ['html', { outputFolder: 'playwright-report/ui-contract-mocked', open: 'never' }],
    ['json', { outputFile: 'playwright-report/ui-contract-mocked-results.json' }],
  ],
  use: {
    baseURL: `http://127.0.0.1:${port}`,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'retain-on-failure',
  },
  projects: [
    {
      name: 'ui-contract-mocked-chromium',
      use: {
        ...devices['Desktop Chrome'],
        viewport: { width: 1440, height: 900 },
      },
    },
  ],
  webServer: {
    command: `${npmCommand} run dev -- --host 127.0.0.1 --port ${port} --base /`,
    url: `http://127.0.0.1:${port}`,
    reuseExistingServer: !process.env.CI,
    timeout: 120_000,
  },
});
