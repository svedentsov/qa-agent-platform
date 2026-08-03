import { expect, test } from '@playwright/test';
import type { Response, TestInfo } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { isExpectedPushTrendNavigationAbort } from './support/diagnostics';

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
const fixtureName = 'UI-E2E-PRIVACY.csv';
const fixturePath = resolve(
  process.cwd(),
  'e2e-real',
  'push-quality',
  'fixtures',
  'v1',
  fixtureName,
);
const passwordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
const runtimeManifestPath = resolve(
  repositoryRoot,
  '.codex-tmp',
  'push-quality-e2e-runtime.json',
);
const runtimeManifest = enabled
  ? JSON.parse(readFileSync(runtimeManifestPath, 'utf8')) as {
      projects: Array<{ id: string; name: string; owner: string }>;
      evaluationProfiles: Array<{
        id: string;
        projectId: string;
        name: string;
        version: number;
      }>;
    }
  : null;
const projectId = runtimeManifest?.projects.find(
  project => project.name === 'PCQG E2E Project A',
)?.id ?? '';
const evaluationProfile = runtimeManifest?.evaluationProfiles.find(
  profile => profile.projectId === projectId
    && profile.name === 'PCQG E2E Content-only v1',
) ?? null;
const evaluationProfileLabel = evaluationProfile
  ? `${evaluationProfile.name} · v${evaluationProfile.version}`
  : '';
const expectedSourceSha256 =
  'a247f801783891a9e769c4337e2795fd1c0a98050d74ae6852690403725f95b4';
const rawSensitiveSentinels = [
  'privacy-001',
  'privacy-002',
  'privacy-003',
  '+7 999 000-00-02',
  'qa-e2e-privacy@example.invalid',
];

test.describe.configure({ mode: 'serial' });
test.skip(!enabled, 'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.');

test('DOD-MVP-04 detects privacy findings without leaking raw values', async ({
  page,
  baseURL,
}, testInfo) => {
  expect(baseURL).toBe(expectedBaseUrl);
  expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);
  expect(evaluationProfile).not.toBeNull();
  const password = readFileSync(passwordPath, 'utf8').trim();
  expect(password.length).toBeGreaterThanOrEqual(40);

  const diagnostics: string[] = [];
  const observedStatuses: RunStatus[] = [];
  let authenticated = false;
  page.on('console', message => {
    if (message.type() === 'error' || message.type() === 'warning') {
      if (message.text().startsWith('Failed to load resource:')) return;
      diagnostics.push(`[console:${message.type()}] ${message.text()}`);
    }
  });
  page.on('pageerror', error => diagnostics.push(`[pageerror] ${error.message}`));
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
      && response.url().endsWith(
        `/api/v1/projects/${projectId}/push-evaluation-profiles`,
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
    await page.locator('input[type="file"]').setInputFiles(fixturePath);
    const uploadResponse = await uploadResponsePromise;
    expect(uploadResponse.status()).toBe(201);
    uploaded = await uploadResponse.json() as RunStatus;
    expect(uploaded).toMatchObject({
      projectId,
      status: 'UPLOADED',
      sourceSha256: expectedSourceSha256,
      evaluationStarted: false,
      processedRows: 0,
      totalRows: 4,
    });

    const startButton = page.getByRole('button', { name: 'Запустить аудит' });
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
    expect(started.status).toBe('VALIDATING');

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
      processedRows: 4,
      totalRows: 4,
      progress: 1,
      verdict: 'BLOCK',
      partialFailure: false,
    });
    await expect(page.getByRole('heading', { name: 'Качество push-контента' }))
      .toBeVisible({ timeout: 60_000 });

    const findingsTable = page.getByRole('table', {
      name: 'Результаты проверки push-сообщений',
    });
    await expect(findingsTable).toBeVisible({ timeout: 60_000 });
    await expect(findingsTable.getByRole('row')).toHaveCount(5);

    await page.getByLabel('Критичность', { exact: true })
      .selectOption('CRITICAL');
    const criticalRowsResponse = page.waitForResponse(response => (
      response.status() === 200
      && response.request().method() === 'GET'
      && new URL(response.url()).pathname.endsWith(
        `/api/v1/push-evaluations/${uploaded!.runId}/rows`,
      )
      && new URL(response.url()).searchParams.get('severity') === 'CRITICAL'
    ));
    await page.getByRole('button', { name: 'Применить фильтры' }).click();
    await criticalRowsResponse;
    await expect(findingsTable.getByRole('row')).toHaveCount(3);
    const criticalRow = findingsTable.locator('tbody tr').first();
    await expect(criticalRow).toContainText('Заблокировано');
    await expect(criticalRow).toContainText('Критическая');
    await criticalRow.getByRole('link', { name: 'Открыть оценку' }).click();

    await expect(page.getByRole('heading', { name: /^Строка #/ }))
      .toBeVisible({ timeout: 30_000 });
    const criticalHeading = await page.getByRole('heading', {
      name: /^Строка #/,
    }).textContent();
    expect(criticalHeading).toMatch(/u-\*\*\*-[0-9a-f]{4}$/);
    expect(criticalHeading).not.toContain('privacy-001');
    const recipientFinding = page.locator('article').filter({
      hasText: 'RECIPIENT_ID_EXPOSED',
    }).first();
    await expect(recipientFinding).toBeVisible();
    await expect(recipientFinding).toContainText('Критическая');
    await expect(recipientFinding).toContainText('Блокирует выпуск');
    const criticalEvidence = await recipientFinding.locator('pre').textContent();
    expectNoSensitiveSentinel(criticalEvidence ?? '');
    await expect(page.getByRole('heading', { name: '[REDACTED]', exact: true })).toBeVisible();
    await expect(page.getByLabel('Предпросмотр на устройстве')
      .getByText('[REDACTED]', { exact: true }))
      .toBeVisible();

    await page.getByRole('link', { name: 'К аудиту' }).click();
    await expect(findingsTable).toBeVisible({ timeout: 60_000 });
    await page.getByLabel('Критичность', { exact: true })
      .selectOption('HIGH');
    const highRowsResponse = page.waitForResponse(response => (
      response.status() === 200
      && response.request().method() === 'GET'
      && new URL(response.url()).pathname.endsWith(
        `/api/v1/push-evaluations/${uploaded!.runId}/rows`,
      )
      && new URL(response.url()).searchParams.get('severity') === 'HIGH'
    ));
    await page.getByRole('button', { name: 'Применить фильтры' }).click();
    await highRowsResponse;
    const highRows = findingsTable.locator('tbody tr');
    await expect(highRows).toHaveCount(2);
    await highRows.first().getByRole('link', {
      name: 'Открыть оценку',
    }).click();

    await expect(page.getByRole('heading', { name: /^Строка #/ }))
      .toBeVisible({ timeout: 30_000 });
    const candidateFinding = page.locator('article').filter({
      hasText: 'PII_CANDIDATE',
    }).first();
    await expect(candidateFinding).toBeVisible();
    await expect(candidateFinding).toContainText('Высокая');
    await expect(candidateFinding).not.toContainText('Блокирует выпуск');
    const candidateEvidence = await candidateFinding.locator('pre').textContent();
    expectNoSensitiveSentinel(candidateEvidence ?? '');
    const detailPage = await page.locator('body').innerText();
    expectNoSensitiveSentinel(detailPage);

    expect(diagnostics).toEqual([]);
    await attachEvidence(
      testInfo,
      uploaded,
      started,
      completed,
      diagnostics,
    );
  } catch (error) {
    await page.screenshot({
      path: testInfo.outputPath('dod-mvp-04-failure.png'),
      fullPage: true,
    });
    await attachEvidence(
      testInfo,
      uploaded,
      started,
      observedStatuses.at(-1) ?? null,
      diagnostics,
    );
    throw error;
  }
});

function expectNoSensitiveSentinel(text: string): void {
  for (const sentinel of rawSensitiveSentinels) {
    expect(text).not.toContain(sentinel);
  }
}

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
  diagnostics: string[],
) {
  await testInfo.attach('dod-mvp-04-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      baseUrl: expectedBaseUrl,
      fixture: fixtureName,
      project: 'PCQG E2E Project A',
      profile: evaluationProfileLabel,
      expectedPrivacyRules: [
        'RECIPIENT_ID_EXPOSED',
        'PII_CANDIDATE',
      ],
      rawSentinelsExcludedFromDetailAndEvidence: rawSensitiveSentinels,
      uploaded,
      started,
      completed,
      diagnostics,
    }, null, 2), 'utf8'),
  });
}
