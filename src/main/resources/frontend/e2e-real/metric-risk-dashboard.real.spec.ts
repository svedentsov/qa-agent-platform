import { expect, test, type Page, type Response, type TestInfo } from '@playwright/test';

interface MetricRiskDashboardPayload {
  summary?: {
    currentValue?: number | null;
    formattedValue?: string | null;
  } | null;
  distribution?: {
    buckets?: unknown[];
  } | null;
  latestRuns?: Array<{
    runId?: string | null;
    status?: string | null;
    comment?: string | null;
  }>;
  dataQuality?: {
    currentSamples?: number | null;
    currentAttempts?: number | null;
    missingCurrentValues?: number | null;
    sourceSignalCount?: number | null;
    collectionIssues?: Array<{
      reason?: string | null;
      count?: number | null;
    }>;
  } | null;
  pageMeta?: {
    totalMetricResults?: number | null;
    totalMetricAttempts?: number | null;
  } | null;
}

const username = process.env.QA_METRICS_E2E_USERNAME ?? process.env.QA_CSP_PROBE_USERNAME;
const password = process.env.QA_METRICS_E2E_PASSWORD ?? process.env.QA_CSP_PROBE_PASSWORD;
const route = '/agentops/metrics/seed_stability/risk-dashboard';

const isDashboardResponse = (response: Response): boolean => {
  const url = new URL(response.url());
  return response.request().method() === 'GET'
    && url.pathname === '/api/v1/agentops/metrics/seed_stability/risk-dashboard';
};

const signInIfRequired = async (
  page: Page,
  beforeSubmit?: () => void
): Promise<void> => {
  if (!new URL(page.url()).pathname.startsWith('/login')) {
    return;
  }
  await page.locator('#auth-username').fill(username!);
  await page.locator('#auth-password').fill(password!);
  beforeSubmit?.();
  await page.getByRole('button', { name: /войти/i }).click();
  await expect(page).toHaveURL(new RegExp(`${route.replaceAll('/', '\\/')}(?:[?#]|$)`));
};

const attachPayload = async (
  testInfo: TestInfo,
  payload: MetricRiskDashboardPayload
): Promise<void> => {
  await testInfo.attach('metric-risk-dashboard-api-response', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify(payload, null, 2)),
  });
};

test('seed stability dashboard renders persisted calculation truth from the real backend', async ({ page }, testInfo) => {
  test.skip(!username || !password, 'Real-backend credentials were not supplied.');

  const diagnostics: string[] = [];
  page.on('console', (message) => {
    if (message.type() === 'error') {
      diagnostics.push(`[console] ${message.text()}`);
    }
  });
  page.on('requestfailed', (request) => {
    if (request.url().includes('/api/')) {
      diagnostics.push(`[requestfailed] ${request.method()} ${request.url()} ${request.failure()?.errorText ?? ''}`);
    }
  });
  page.on('response', (response) => {
    if (response.url().includes('/api/') && response.status() >= 500) {
      diagnostics.push(`[http ${response.status()}] ${response.request().method()} ${response.url()}`);
    }
  });

  const dashboardResponsePromise = page.waitForResponse(isDashboardResponse);
  await page.goto(route);
  await signInIfRequired(page, () => {
    // The unauthenticated login document may emit its own expected 401/CSP
    // diagnostics. Only errors from the authenticated dashboard are relevant.
    diagnostics.length = 0;
  });

  const dashboardResponse = await dashboardResponsePromise;
  expect(dashboardResponse.ok()).toBeTruthy();
  const payload = await dashboardResponse.json() as MetricRiskDashboardPayload;
  await attachPayload(testInfo, payload);

  await expect(page.getByRole('heading', { level: 1, name: 'Стабильность seed' })).toBeVisible();

  const currentSamples = payload.dataQuality?.currentSamples
    ?? payload.pageMeta?.totalMetricResults
    ?? (payload.summary?.currentValue == null ? 0 : 1);
  const currentAttempts = payload.dataQuality?.currentAttempts
    ?? payload.pageMeta?.totalMetricAttempts
    ?? payload.latestRuns?.length
    ?? 0;
  const missingCurrentValues = payload.dataQuality?.missingCurrentValues
    ?? Math.max(0, currentAttempts - currentSamples);

  expect(payload.pageMeta?.totalMetricResults ?? currentSamples).toBe(currentSamples);
  expect(payload.pageMeta?.totalMetricAttempts ?? currentAttempts).toBe(currentAttempts);
  expect(currentSamples + missingCurrentValues).toBe(currentAttempts);

  if (currentSamples === 0) {
    expect(payload.summary?.currentValue).toBeNull();
    expect(payload.distribution?.buckets ?? []).toEqual([]);
    await expect(page.getByTestId('metric-risk-no-data')).toBeVisible();
    await expect(page.getByTestId('metric-risk-attempt-count')).toHaveText(String(currentAttempts));
    await expect(page.getByTestId('metric-risk-value-count')).toHaveText('0');
    await expect(page.getByTestId('metric-risk-missing-count')).toHaveText(String(missingCurrentValues));
    await expect(page.getByTestId('metric-risk-signal-count')).toHaveText(
      String(payload.dataQuality?.sourceSignalCount ?? 0)
    );
    await expect(page.getByRole('heading', { level: 2, name: 'Распределение' })).toHaveCount(0);
    await expect(page.getByText('0% к базовой линии', { exact: true })).toHaveCount(0);

    for (const issue of payload.dataQuality?.collectionIssues ?? []) {
      if (issue.reason) {
        await expect(page.getByText(issue.reason, { exact: true })).toBeVisible();
      }
    }
  } else {
    await expect(page.getByTestId('metric-risk-no-data')).toHaveCount(0);
    await expect(page.getByText(payload.summary?.formattedValue ?? '—', { exact: true }).first()).toBeVisible();
    await expect(page.getByRole('heading', { level: 2, name: 'Тренд' })).toBeVisible();
  }

  expect(diagnostics, diagnostics.join('\n')).toEqual([]);
});
