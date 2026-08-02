import { defineConfig, devices } from '@playwright/test';
import baseConfig from './playwright.config';

export default defineConfig({
  ...baseConfig,
  testMatch: 'auth-flow.spec.ts',
  grep: /saved dark application theme|login remains light|passes serious and critical axe|messages do not shift|uses the shadcn login v2 component geometry|phone, tablet, desktop|200 percent text zoom|wide short viewport/,
  outputDir: 'test-results/auth-browsers',
  reporter: [
    ['list'],
    ['html', { outputFolder: 'playwright-report/auth-browsers', open: 'never' }],
  ],
  projects: [
    {
      name: 'auth-chromium',
      use: {
        ...devices['Desktop Chrome'],
        viewport: { width: 1440, height: 900 },
      },
    },
    {
      name: 'auth-firefox',
      use: {
        ...devices['Desktop Firefox'],
        viewport: { width: 1440, height: 900 },
      },
    },
    {
      name: 'auth-webkit',
      use: {
        ...devices['Desktop Safari'],
        viewport: { width: 1440, height: 900 },
      },
    },
  ],
});
