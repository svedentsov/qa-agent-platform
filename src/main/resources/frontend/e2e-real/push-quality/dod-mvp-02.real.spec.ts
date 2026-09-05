import { expect, test } from '@playwright/test';
import type { Response, TestInfo } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { isExpectedPushTrendNavigationAbort } from './support/diagnostics';
import { createInMemoryCsvFileFromBase64, sha256 } from './support/apiCsv';
import {
  loadPushQualityRuntime,
  requirePushQualityProfile,
  requirePushQualityProject,
  type PushQualityRuntimeProfile,
} from './support/runtime';

type RunStatus = {
  runId: string;
  projectId: string;
  status: string;
  sourceSha256: string;
  evaluationStarted: boolean;
  startedAt: string | null;
  processedRows: number;
  totalRows: number;
  progress: number;
  verdict: string | null;
  failureCode: string | null;
  partialFailure: boolean;
  startAllowed: boolean;
  preflight: {
    status: string;
    headers: string[];
    errors: Array<{
      code: string;
      field: string | null;
      message: string;
    }>;
  };
  timeline: Array<{
    sequenceNumber: number;
    previousStatus: string | null;
    newStatus: string;
    occurredAt: string;
  }>;
};

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
const fixtureName = 'UI-E2E-CONTRACT-FIX.csv';
const fixture = createInMemoryCsvFileFromBase64(fixtureName, 'cmVjaXBpZW50LHRpdGxlLG1lc3NhZ2UKY29udHJhY3QtMDAxLNCX0LDQutCw0Lcg0YHQvtCx0YDQsNC9LNCX0LDQsdC10YDQuNGC0LUg0LXQs9C+INCyINC/0YPQvdC60YLQtSDQstGL0LTQsNGH0LgKY29udHJhY3QtMDAyLNCU0L7RgdGC0LDQstC60LAg0LfQsNCy0YLRgNCwLNCa0YPRgNGM0LXRgCDQv9C+0LfQstC+0L3QuNGCINC/0LXRgNC10LQg0L/RgNC40LXQt9C00L7QvAo=');
const passwordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
let projectId = '';
let evaluationProfile: PushQualityRuntimeProfile | null = null;
let evaluationProfileLabel = '';
const expectedSourceSha256 = sha256(fixture.buffer);
const preservedCampaignContext =
  'DOD-MVP-02: сохранить этот допустимый контекст после исправления mapping.';

test.describe.configure({ mode: 'serial' });
test.skip(!enabled, 'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.');

test('DOD-MVP-02 fixes an invalid column mapping before the explicit start', async ({
  page,
  baseURL,
}, testInfo) => {
  expect(baseURL).toBe(expectedBaseUrl);
  const password = readFileSync(passwordPath, 'utf8').trim();
  expect(password.length).toBeGreaterThanOrEqual(40);

  const diagnostics: string[] = [];
  const observedStatuses: RunStatus[] = [];
  let authenticated = false;
  let startRequestCount = 0;

  page.on('console', message => {
    if (message.type() === 'error' || message.type() === 'warning') {
      if (message.text().startsWith('Failed to load resource:')) return;
      diagnostics.push(`[console:${message.type()}] ${message.text()}`);
    }
  });
  page.on('pageerror', error => diagnostics.push(`[pageerror] ${error.message}`));
  page.on('request', request => {
    const url = new URL(request.url());
    if (
      request.method() === 'POST'
      && /^\/api\/v1\/push-evaluations\/[0-9a-f-]{36}\/start$/i.test(url.pathname)
    ) {
      startRequestCount += 1;
    }
  });
  page.on('requestfailed', request => {
    if (isExpectedPushTrendNavigationAbort(request)) return;
    diagnostics.push(
      `[requestfailed] ${request.method()} ${request.url()} `
      + `${request.failure()?.errorText ?? ''}`,
    );
  });
  page.on('response', async response => {
    const url = new URL(response.url());
    if (response.status() >= 400) {
      const expectedAnonymousProbe = !authenticated
        && response.status() === 401
        && url.pathname === '/api/v1/auth/me';
      if (!expectedAnonymousProbe) {
        diagnostics.push(
          `[http:${response.status()}] ${response.request().method()} ${url.pathname}`,
        );
      }
    }
    if (!isRunStatusResponse(response)) return;
    try {
      observedStatuses.push(await response.json() as RunStatus);
    } catch (error) {
      diagnostics.push(`[run-status-json] ${String(error)}`);
    }
  });

  let uploaded: RunStatus | null = null;
  let started: RunStatus | null = null;
  try {
    await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality');
    await page.getByLabel('Логин').fill('pcqg-e2e-user-a');
    await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
    const projectsResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'GET'
      && response.url().endsWith('/api/v1/push-quality/projects')
    ));
    const profilesResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'GET'
      && new URL(response.url()).pathname.endsWith(
        '/push-evaluation-profiles',
      )
    ));
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page).toHaveURL(
      `${expectedBaseUrl}/ai-agent-testing/push-quality`,
      { timeout: 30_000 },
    );
    authenticated = true;
    await expect(page.getByRole('heading', { name: 'Аудит push-контента' }))
      .toBeVisible();
    const runtime = await loadPushQualityRuntime(page);
    projectId = requirePushQualityProject(
      runtime,
      'PCQG E2E Project A',
    ).id;
    evaluationProfile = requirePushQualityProfile(
      runtime,
      profile => profile.projectId === projectId
        && profile.name === 'PCQG E2E Content-only v1',
      'PCQG E2E Content-only v1',
    );
    evaluationProfileLabel = `${evaluationProfile.name} · v${evaluationProfile.version}`;
    expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);
    expect(evaluationProfile).not.toBeNull();
    expect((await projectsResponsePromise).status()).toBe(200);
    expect((await profilesResponsePromise).status()).toBe(200);
    await expect(page.getByRole('button', {
      name: 'Загрузить файлы',
      exact: true,
    })).toBeEnabled();
    const uploadResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'POST'
      && response.url().includes(`/api/v1/projects/${projectId}/push-evaluations`)
    ));
    await page.locator('input[type="file"]').setInputFiles(fixture);
    const uploadResponse = await uploadResponsePromise;
    expect(uploadResponse.status()).toBe(201);
    uploaded = await uploadResponse.json() as RunStatus;

    expect(uploaded).toMatchObject({
      projectId,
      status: 'UPLOADED',
      sourceSha256: expectedSourceSha256,
      evaluationStarted: false,
      startedAt: null,
      processedRows: 0,
      totalRows: 2,
      preflight: {
        status: 'NEEDS_MAPPING',
        headers: ['recipient', 'title', 'message'],
      },
    });
    await expect(page.getByText(
      'Файл загружен — оценка ещё не запущена.',
      { exact: false },
    )).toBeVisible();

    const campaignContext = page.getByLabel('Контекст кампании (необязательно)');
    await campaignContext.fill(preservedCampaignContext);
    const recipientMapping = page.getByLabel('Идентификатор получателя');
    const titleMapping = page.getByLabel('Заголовок');
    const descriptionMapping = page.getByLabel('Описание');
    await recipientMapping.selectOption('recipient');
    await titleMapping.selectOption('title');
    await descriptionMapping.selectOption('title');

    const startButton = page.getByRole('button', { name: 'Запустить аудит' });
    await expect(page.getByText('Сопоставьте три разные колонки CSV.'))
      .toBeVisible();
    await expect(startButton).toBeDisabled();
    await expect(campaignContext).toHaveValue(preservedCampaignContext);
    await page.waitForTimeout(250);
    expect(startRequestCount).toBe(0);
    expect(observedStatuses.some(status => status.evaluationStarted)).toBe(false);

    await descriptionMapping.selectOption('message');
    await expect(page.getByText('Сопоставьте три разные колонки CSV.'))
      .toHaveCount(0);
    await expect(recipientMapping).toHaveValue('recipient');
    await expect(titleMapping).toHaveValue('title');
    await expect(descriptionMapping).toHaveValue('message');
    await expect(campaignContext).toHaveValue(preservedCampaignContext);
    await expect(startButton).toBeEnabled();

    const startResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'POST'
      && response.url().endsWith(
        `/api/v1/push-evaluations/${uploaded!.runId}/start`,
      )
    ));
    await startButton.click();
    const startResponse = await startResponsePromise;
    expect(startResponse.status()).toBe(202);
    started = await startResponse.json() as RunStatus;
    expect(startRequestCount).toBe(1);
    expect(started).toMatchObject({
      runId: uploaded.runId,
      status: 'VALIDATING',
      evaluationStarted: true,
      processedRows: 0,
      totalRows: 2,
    });
    expect(started.startedAt).toMatch(/^\d{4}-\d{2}-\d{2}T/);

    await expect.poll(
      () => {
        const latest = observedStatuses.at(-1);
        if (latest && ['FAILED', 'CANCELLED', 'PARTIAL'].includes(latest.status)) {
          throw new Error(
            `Run ${latest.runId} reached ${latest.status}: `
            + `${latest.failureCode ?? 'NO_FAILURE_CODE'}`,
          );
        }
        return latest?.status;
      },
      { timeout: 180_000 },
    ).toBe('COMPLETED');
    const completed = observedStatuses.at(-1)!;
    expect(completed).toMatchObject({
      runId: uploaded.runId,
      status: 'COMPLETED',
      evaluationStarted: true,
      processedRows: 2,
      totalRows: 2,
      progress: 1,
      partialFailure: false,
    });
    expect(completed.timeline.map(item => item.newStatus)).toEqual([
      'UPLOADED',
      'VALIDATING',
      'EVALUATING',
      'AGGREGATING',
      'COMPLETED',
    ]);
    await expect(page.getByRole('heading', { name: 'Аудит завершён' }))
      .toBeVisible({ timeout: 30_000 });
    expect(diagnostics).toEqual([]);
    await attachEvidence(
      testInfo,
      uploaded,
      started,
      completed,
      startRequestCount,
      diagnostics,
    );
  } catch (error) {
    await page.screenshot({
      path: testInfo.outputPath('dod-mvp-02-failure.png'),
      fullPage: true,
    });
    await attachEvidence(
      testInfo,
      uploaded,
      started,
      observedStatuses.at(-1) ?? null,
      startRequestCount,
      diagnostics,
    );
    throw error;
  }
});

function isRunStatusResponse(response: Response): boolean {
  if (response.status() !== 200) return false;
  const url = new URL(response.url());
  return /^\/api\/v1\/push-evaluations\/[0-9a-f-]{36}$/i.test(url.pathname);
}

async function attachEvidence(
  testInfo: TestInfo,
  uploaded: RunStatus | null,
  started: RunStatus | null,
  completed: RunStatus | null,
  startRequestCount: number,
  diagnostics: string[],
) {
  await testInfo.attach('dod-mvp-02-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      baseUrl: expectedBaseUrl,
      fixture: fixtureName,
      project: 'PCQG E2E Project A',
      profile: evaluationProfileLabel,
      invalidMapping: {
        userId: 'recipient',
        title: 'title',
        description: 'title',
        startDisabled: true,
        startRequestCountBeforeFix: 0,
      },
      correctedMapping: {
        userId: 'recipient',
        title: 'title',
        description: 'message',
      },
      preservedCampaignContext,
      uploaded,
      started,
      completed,
      startRequestCount,
      diagnostics,
    }, null, 2), 'utf8'),
  });
}
