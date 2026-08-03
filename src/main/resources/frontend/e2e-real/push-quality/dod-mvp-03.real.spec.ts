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
const fixtureName = 'UI-E2E-HARD-GATE.csv';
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
  '7a764dd5d7a6531b6de152b6b4c6b1122dd20b582109308f5b46ba5a253dc9e5';

test.describe.configure({ mode: 'serial' });
test.skip(!enabled, 'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.');

test('DOD-MVP-03 keeps a deterministic hard gate immutable in the 8080 UI', async ({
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
      startedAt: null,
      processedRows: 0,
      totalRows: 3,
    });
    await expect(page.getByText(
      'Файл загружен — оценка ещё не запущена.',
      { exact: false },
    )).toBeVisible();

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
      processedRows: 3,
      totalRows: 3,
      progress: 1,
      verdict: 'BLOCK',
      partialFailure: false,
    });
    expect(completed.timeline.map(item => item.newStatus)).toEqual([
      'UPLOADED',
      'VALIDATING',
      'EVALUATING',
      'AGGREGATING',
      'COMPLETED',
    ]);
    await expect(page.getByRole('group').filter({
      hasText: 'Аудит завершён. Итоговый вердикт: Заблокировано.',
    }).first()).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Качество push-контента' }))
      .toBeVisible({ timeout: 60_000 });

    const findingsTable = page.getByRole('table', {
      name: 'Результаты проверки push-сообщений',
    });
    await expect(findingsTable).toBeVisible({ timeout: 60_000 });
    await expect(findingsTable.getByRole('row')).toHaveCount(4);
    const blockedCriticalRow = findingsTable.locator('tbody tr').filter({
      hasText: 'Заблокировано',
    }).filter({
      hasText: 'Критическая',
    }).first();
    await expect(blockedCriticalRow).toBeVisible();
    await blockedCriticalRow.getByRole('link', {
      name: 'Открыть оценку',
    }).click();

    await expect(page).toHaveURL(new RegExp(
      `${expectedBaseUrl}/ai-agent-testing/push-quality/`
      + `${uploaded.runId}/rows/[0-9a-f-]{36}$`,
      'i',
    ));
    await expect(page.getByRole('heading', { name: /^Строка #/ }))
      .toBeVisible({ timeout: 30_000 });
    await expect(page.getByText(
      'Блокировка — высокая оценка качества не отменяет блокирующее правило.',
      { exact: true },
    )).toBeVisible();
    const decision = page.getByRole('region', { name: 'Решение' });
    await expect(decision).toContainText('Системный вердикт');
    await expect(decision).toContainText('Заблокировано');
    await expect(decision).toContainText('Максимальная критичность');
    await expect(decision).toContainText('Критическая');

    const immutableFinding = page.locator('article').filter({
      hasText: 'Блокирует выпуск',
    }).first();
    await expect(immutableFinding).toBeVisible();
    await expect(immutableFinding).toContainText(
      /Критическая · (UNRESOLVED_PLACEHOLDER|DUPLICATE_RECIPIENT)/,
    );
    await expect(immutableFinding.getByText('Доказательства', { exact: true }))
      .toBeVisible();
    await expect(immutableFinding.locator('pre')).not.toHaveText('{}');

    const reviewReason = page.getByLabel(
      'Причина действия ручной проверки',
    );
    await reviewReason.fill(
      'DOD-MVP-03: попытка изменить deterministic CRITICAL запрещена.',
    );
    const dismissButton = immutableFinding.getByRole('button', {
      name: 'Отклонить замечание',
    });
    const approveRowButton = page.getByRole('button', {
      name: 'Подтвердить строку',
    });
    await expect(dismissButton).toBeDisabled();
    await expect(dismissButton).toHaveAttribute(
      'title',
      /DETERMINISTIC_BLOCK_IMMUTABLE/,
    );
    await expect(approveRowButton).toBeDisabled();
    await expect(approveRowButton).toHaveAttribute(
      'title',
      /DETERMINISTIC_BLOCK_IMMUTABLE/,
    );
    await expect(page.getByRole('main').getByText(
      /отправить push|dispatch/i,
    )).toHaveCount(0);

    await page.getByRole('link', { name: 'К аудиту' }).click();
    await expect(page.getByRole('group').filter({
      hasText: 'Аудит завершён. Итоговый вердикт: Заблокировано.',
    }).first()).toBeVisible({ timeout: 30_000 });
    await expect(page.getByRole('button', { name: 'Новый файл' }))
      .toBeVisible();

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
      path: testInfo.outputPath('dod-mvp-03-failure.png'),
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
  await testInfo.attach('dod-mvp-03-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      baseUrl: expectedBaseUrl,
      fixture: fixtureName,
      project: 'PCQG E2E Project A',
      profile: evaluationProfileLabel,
      expectedHardGateRules: [
        'UNRESOLVED_PLACEHOLDER',
        'DUPLICATE_RECIPIENT',
      ],
      immutableActions: [
        'DISMISS_FINDING',
        'APPROVE_ROW',
      ],
      uploaded,
      started,
      completed,
      diagnostics,
    }, null, 2), 'utf8'),
  });
}
