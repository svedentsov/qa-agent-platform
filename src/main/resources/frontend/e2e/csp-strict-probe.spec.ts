import { expect, test, type Page } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

interface CspViolation {
  blockedUri: string;
  columnNumber: number;
  disposition: string;
  effectiveDirective: string;
  lineNumber: number;
  sample: string;
  sourceFile: string;
}

const probeEnabled = process.env.QA_CSP_REPORT_ONLY === 'true';

const installCspViolationCollector = async (page: Page): Promise<void> => {
  await page.addInitScript(() => {
    const probeWindow = window as typeof window & { __qaCspViolations?: CspViolation[] };
    probeWindow.__qaCspViolations = [];
    document.addEventListener('securitypolicyviolation', (event) => {
      probeWindow.__qaCspViolations?.push({
        blockedUri: event.blockedURI,
        columnNumber: event.columnNumber,
        disposition: event.disposition,
        effectiveDirective: event.effectiveDirective,
        lineNumber: event.lineNumber,
        sample: event.sample,
        sourceFile: event.sourceFile,
      });
    });
  });
};

const styleAttributeViolations = async (page: Page): Promise<CspViolation[]> => page.evaluate(() => {
  const probeWindow = window as typeof window & { __qaCspViolations?: CspViolation[] };
  return (probeWindow.__qaCspViolations ?? [])
    .filter((violation) => violation.effectiveDirective === 'style-src-attr');
});

test.describe('strict style-src-attr CSP probe', () => {
  test.skip(!probeEnabled, 'Run explicitly with QA_CSP_REPORT_ONLY=true.');

  test('anonymous login has no inline-style CSP violations', async ({ page }) => {
    await page.route('**/api/v1/auth/me', (route) => route.fulfill({
      status: 401,
      contentType: 'application/json',
      body: JSON.stringify({ code: 'UNAUTHENTICATED' }),
    }));
    await installCspViolationCollector(page);

    await page.goto('/login');
    await page.locator('#auth-username').waitFor();
    await page.waitForTimeout(250);

    expect(await styleAttributeViolations(page)).toEqual([]);
  });

  test('authenticated application shell has no inline-style CSP violations', async ({ page }) => {
    await installAuthenticatedSessionMock(page);
    await installCspViolationCollector(page);

    await page.goto('/welcome');
    await expect(page.locator('#app-root')).not.toBeEmpty();
    await page.waitForTimeout(250);

    expect(await styleAttributeViolations(page)).toEqual([]);
  });
});
