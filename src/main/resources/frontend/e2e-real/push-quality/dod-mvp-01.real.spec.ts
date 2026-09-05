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
const fixtureName = 'UI-E2E-COMPLEX-PASS.csv';
const fixture = createInMemoryCsvFileFromBase64(fixtureName, '77u/dXNlcl9pZCx0aXRsZSxkZXNjcmlwdGlvbgpjb21wbGV4LTAwMSwi0JfQsNC60LDQtyDQs9C+0YLQvtCyIPCfjokiLCLQl9Cw0LHQtdGA0LjRgtC1INC30LDQutCw0Lcg0YHQtdCz0L7QtNC90Y8sINC00L4gMjE6MDAiCmNvbXBsZXgtMDAyLCLQodC60LjQtNC60LAsINGC0L7Qu9GM0LrQviDRgdC10LPQvtC00L3RjyIsItCa0L7QtCAiItCb0JXQotCeIiIg0LTQtdC50YHRgtCy0YPQtdGCINC90LAg0YLQvtCy0LDRgNGLINC40Lcg0L/QvtC00LHQvtGA0LrQuCIKY29tcGxleC0wMDMs0KHRgtCw0YLRg9GBINC00L7RgdGC0LDQstC60LgsItCa0YPRgNGM0LXRgCDRg9C20LUg0LIg0L/Rg9GC0LguCtCe0LbQuNC00LDQudGC0LUg0LfQstC+0L3QutCwINC/0LXRgNC10LQg0L/RgNC40LXQt9C00L7QvCIK');
const passwordPath = resolve(
    repositoryRoot,
    '.secrets',
    'push-quality-e2e-user-a-password',
);
let projectId = '';
let evaluationProfile: PushQualityRuntimeProfile | null = null;
let evaluationProfileLabel = '';
const expectedSourceSha256 = sha256(fixture.buffer);

async function expectPageCanScroll(
  page: import('@playwright/test').Page,
  state: string,
) {
  const metrics = await page.locator('[data-push-quality-page]').evaluate(
    element => {
      const computed = getComputedStyle(element);
      const target = element as HTMLElement;
      target.scrollTop = Math.min(
        240,
        Math.max(0, target.scrollHeight - target.clientHeight),
      );
      const scrollTop = target.scrollTop;
      target.scrollTop = 0;
      return {
        clientHeight: target.clientHeight,
        scrollHeight: target.scrollHeight,
        scrollTop,
        overflowY: computed.overflowY,
      };
    },
  );
  expect(metrics.overflowY, `${state}: overflow-y`).toBe('auto');
  expect(metrics.scrollHeight, `${state}: scrollable content`)
    .toBeGreaterThan(metrics.clientHeight);
  expect(metrics.scrollTop, `${state}: programmatic vertical scroll`)
    .toBeGreaterThan(0);
}

test.describe.configure({ mode: 'serial' });
test.skip(!enabled, 'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.');

test('DOD-MVP-01 completes a content-only audit through the 8080 UI', async ({
  page,
  baseURL,
}, testInfo) => {
  expect(baseURL).toBe(expectedBaseUrl);
  await page.setViewportSize({ width: 1100, height: 600 });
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

  try {
    await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality');
    await page.getByLabel('Логин').fill('pcqg-e2e-user-a');
    await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
    const projectsResponsePromise = page.waitForResponse(
      response => (
        response.request().method() === 'GET'
        && response.url().endsWith('/api/v1/push-quality/projects')
      ),
      { timeout: 90_000 },
    );
    const profilesResponsePromise = page.waitForResponse(
      response => (
        response.request().method() === 'GET'
        && new URL(response.url()).pathname.endsWith(
          '/push-evaluation-profiles',
        )
      ),
      { timeout: 90_000 },
    );
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page).toHaveURL(
      `${expectedBaseUrl}/ai-agent-testing/push-quality`,
      { timeout: 90_000 },
    );
    authenticated = true;
    await expect(page.getByRole('heading', { name: 'Аудит push-контента' }))
      .toBeVisible();
    const projectsResponse = await projectsResponsePromise;
    expect(projectsResponse.status()).toBe(200);
    const projectOptions = await projectsResponse.json() as Array<{
      id: string;
      name: string;
    }>;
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
    expect(evaluationProfile).not.toBeNull();
    expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);
    expect(projectOptions).toEqual([{
      id: projectId,
      name: 'PCQG E2E Project A',
    }]);

    const profilesResponse = await profilesResponsePromise;
    expect(profilesResponse.status()).toBe(200);
    const profiles = await profilesResponse.json() as Array<{
      id: string;
      name: string;
      version: number;
    }>;
    expect(profiles).toContainEqual(expect.objectContaining({
      name: evaluationProfile!.name,
      version: evaluationProfile!.version,
    }));
    await expectPageCanScroll(page, 'Загрузка и preflight');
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
    const uploaded = await uploadResponse.json() as RunStatus;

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
    await expect(page.getByRole('heading', {
      name: 'Предпросмотр первых строк',
    })).toBeVisible();
    await expect(page.getByRole('columnheader', { name: 'user_id' })).toBeVisible();
    await expect(page.getByRole('columnheader', { name: 'title' })).toBeVisible();
    await expect(page.getByRole('columnheader', { name: 'description' })).toBeVisible();
    const preview = page.getByRole('region', {
      name: 'Предпросмотр первых строк',
    });
    await expect(preview.getByRole('cell', { name: 'Заказ готов 🎉' })).toBeVisible();
    await expect(preview.getByRole('cell', { name: 'Скидка, только сегодня' }))
      .toBeVisible();
    await expect(preview.getByRole('cell', {
      name:
      'Курьер уже в пути. Ожидайте звонка перед приездом',
    })).toBeVisible();
    await expect(page.getByText('e367ac402061…', { exact: true })).toBeVisible();
    await expect(page.getByRole('option', {
      name: evaluationProfileLabel,
    })).toBeAttached({ timeout: 30_000 });
    await expect(page.getByLabel('Профиль оценки'))
      .toHaveValue(/^[0-9a-f-]{36}$/i);
    await expect(page.getByLabel('Локаль')).toHaveValue('ru-RU');
    await expect(page.getByLabel('Платформа')).toHaveValue('ANDROID');
    await expect(page.getByLabel('Провайдер')).toHaveValue('FCM');
    await expectPageCanScroll(page, 'Настройка и запуск');
    await expect(page.getByRole('heading', {
      name: /Проверяем структуру|Выполняем проверки|Собираем итог|Аудит завершён/,
    })).toHaveCount(0);

    const startButton = page.getByRole('button', { name: 'Запустить аудит' });
    await expect(startButton).toBeEnabled();
    const startResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'POST'
      && response.url().endsWith(`/api/v1/push-evaluations/${uploaded.runId}/start`)
    ));
    await startButton.click();
    const startResponse = await startResponsePromise;
    expect(startResponse.status()).toBe(202);
    const started = await startResponse.json() as RunStatus;
    expect(started.evaluationStarted).toBe(true);
    expect(started.startedAt).toMatch(/^\d{4}-\d{2}-\d{2}T/);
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

    await expect(page.getByRole('heading', { name: 'Аудит завершён' }))
      .toBeVisible({ timeout: 30_000 });
    await expect(page.getByRole('group').filter({
      hasText: 'Аудит завершён. Итоговый вердикт:',
    }).first())
      .toBeVisible();
    await expect(page.getByRole('heading', { name: 'Качество push-контента' }))
      .toBeVisible({ timeout: 60_000 });
    const unavailableMetrics = page.getByRole('region', {
      name: 'Что не удалось оценить',
    });
    await expect(
      unavailableMetrics.locator('strong:visible')
        .filter({ hasText: /^Нет данных$/ }).first(),
    ).toBeVisible();
    await expectPageCanScroll(page, 'Выполнение');

    expect(completed).toMatchObject({
      runId: uploaded.runId,
      status: 'COMPLETED',
      evaluationStarted: true,
      processedRows: 3,
      totalRows: 3,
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

    expect(diagnostics).toEqual([]);
    await attachEvidence(testInfo, uploaded, started, completed, diagnostics);
  } catch (error) {
    await page.screenshot({
      path: testInfo.outputPath('dod-mvp-01-failure.png'),
      fullPage: true,
    }).catch(() => undefined);
    await attachEvidence(
      testInfo,
      observedStatuses[0] ?? null,
      observedStatuses.find(status => status.evaluationStarted) ?? null,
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
  await testInfo.attach('dod-mvp-01-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      baseUrl: expectedBaseUrl,
      fixture: 'UI-E2E-COMPLEX-PASS.csv',
      project: 'PCQG E2E Project A',
      profile: evaluationProfileLabel,
      uploaded,
      started,
      completed,
      diagnostics,
    }, null, 2), 'utf8'),
  });
}
