import { expect, test } from '@playwright/test';
import type { Response, TestInfo } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { isExpectedPushTrendNavigationAbort } from './support/diagnostics';
import { sha256 } from './support/apiCsv';
import type { InMemoryCsvFile } from './support/apiCsv';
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
  job: {
    status: string;
    checkpointRowNumber: number;
    attemptCount: number;
    failureCode: string | null;
  } | null;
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
const fixtureName = 'UI-E2E-LARGE.csv';
const passwordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
let projectId = '';
let volumeProfile: PushQualityRuntimeProfile | null = null;
let volumeProfileLabel = '';
const expectedRows = 100_000;
const expectedBytes = 6_500_026;

const createLargeFixture = (): InMemoryCsvFile => {
  const lines = new Array<string>(expectedRows + 1);
  lines[0] = 'user_id,title,description';
  for (let index = 1; index <= expectedRows; index += 1) {
    const group = (index * 7919) % 997;
    const value = String(index).padStart(6, '0');
    lines[index] = `large-${value},Safe title ${value},Safe description ${value} group ${String(group).padStart(3, '0')}`;
  }
  return {
    name: fixtureName,
    mimeType: 'text/csv',
    buffer: Buffer.from(`${lines.join('\\n')}\\n`, 'utf8'),
  };
};

test.describe.configure({ mode: 'serial' });
test.skip(
  !enabled,
  'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.',
);

test(
  'DOD-MVP-15 processes the maximum agreed CSV through the 8080 UI',
  async ({ page, baseURL }, testInfo) => {
    test.setTimeout(90 * 60_000);
    expect(baseURL).toBe(expectedBaseUrl);
    const fixture = createLargeFixture();
    const expectedSourceSha256 = sha256(fixture.buffer);
    expect(fixture.buffer.byteLength).toBe(expectedBytes);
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
    page.on(
      'pageerror',
      error => diagnostics.push(`[pageerror] ${error.message}`),
    );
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
            `[http:${response.status()}] ${response.request().method()} `
            + `${url.pathname}`,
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
    const uploadStartedAt = Date.now();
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
        && new URL(response.url()).pathname.endsWith('/push-evaluation-profiles')
      ));
      await page.getByRole('button', { name: 'Войти' }).click();
      await expect(page).toHaveURL(
        `${expectedBaseUrl}/ai-agent-testing/push-quality`,
        { timeout: 30_000 },
      );
      authenticated = true;
      await expect(page.getByRole('heading', {
        name: 'Аудит push-контента',
      })).toBeVisible();
      const runtime = await loadPushQualityRuntime(page);
      projectId = requirePushQualityProject(
        runtime,
        'PCQG E2E Project A',
      ).id;
      const selectedProfile = requirePushQualityProfile(
        runtime,
        profile => profile.projectId === projectId
          && profile.name === 'PCQG E2E Deterministic volume v1',
        'PCQG E2E Deterministic volume v1',
      );
      volumeProfile = selectedProfile;
      volumeProfileLabel = `${selectedProfile.name} · v${selectedProfile.version}`;
      expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);
      expect(volumeProfile).not.toBeNull();
      expect((await projectsResponsePromise).status()).toBe(200);
      expect((await profilesResponsePromise).status()).toBe(200);
      await expect(page.getByRole('button', {
        name: 'Загрузить файлы',
        exact: true,
      })).toBeEnabled();
      await page.getByLabel('Профиль оценки').selectOption({
        label: volumeProfileLabel,
      });
      await expect(page.getByLabel('Профиль оценки'))
        .toHaveValue(volumeProfile!.id);
      const uploadResponsePromise = page.waitForResponse(
        response => (
          response.request().method() === 'POST'
          && response.url().includes(
            `/api/v1/projects/${projectId}/push-evaluations`,
          )
        ),
        { timeout: 10 * 60_000 },
      );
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
        totalRows: expectedRows,
      });
      await expect(page.getByText(
        'Файл загружен — оценка ещё не запущена.',
        { exact: false },
      )).toBeVisible();
      await expect(page.getByText('100 000', { exact: true }))
        .toBeVisible();

      const startResponsePromise = page.waitForResponse(response => (
        response.request().method() === 'POST'
        && response.url().endsWith(
          `/api/v1/push-evaluations/${uploaded!.runId}/start`,
        )
      ));
      await page.getByRole('button', { name: 'Запустить аудит' }).click();
      const startResponse = await startResponsePromise;
      expect(startResponse.status()).toBe(202);
      started = await startResponse.json() as RunStatus;
      expect(started).toMatchObject({
        runId: uploaded.runId,
        evaluationStarted: true,
        status: 'VALIDATING',
        processedRows: 0,
        totalRows: expectedRows,
      });
      expect(started.startedAt).toMatch(/^\d{4}-\d{2}-\d{2}T/);

      await expect.poll(
        () => maximumObservedProcessedRows(observedStatuses),
        {
          timeout: 30 * 60_000,
          intervals: [1_000, 2_000, 2_000, 5_000],
        },
      ).toBeGreaterThan(25);
      await expect(page.getByRole('heading', {
        name: 'Замечания по строкам',
      })).toBeVisible();
      await expect(page.getByText(
        /Результаты обновляются во время обработки/,
      )).toBeVisible();
      const nextPage = page.getByRole('button', { name: 'Далее' });
      await expect(nextPage).toBeEnabled({ timeout: 60_000 });
      const pageTwoResponse = page.waitForResponse(response => (
        response.request().method() === 'GET'
        && response.url().includes(
          `/api/v1/push-evaluations/${uploaded!.runId}/rows?`,
        )
        && response.url().includes('page=1')
      ));
      await nextPage.click();
      expect((await pageTwoResponse).status()).toBe(200);
      await expect(page.getByRole('rowheader', { name: '#26' }))
        .toBeVisible();

      await expect.poll(
        () => {
          const latest = observedStatuses.at(-1);
          if (
            latest
            && ['FAILED', 'CANCELLED', 'PARTIAL'].includes(latest.status)
          ) {
            throw new Error(
              `Run ${latest.runId} reached ${latest.status}: `
              + `${latest.failureCode ?? 'NO_FAILURE_CODE'}`,
            );
          }
          return latest?.status;
        },
        {
          timeout: 75 * 60_000,
          intervals: [2_000, 2_000, 5_000, 5_000],
        },
      ).toBe('COMPLETED');
      const completed = observedStatuses.at(-1)!;
      expect(completed).toMatchObject({
        runId: uploaded.runId,
        status: 'COMPLETED',
        processedRows: expectedRows,
        totalRows: expectedRows,
        progress: 1,
        partialFailure: false,
      });
      await expect(page.getByRole('heading', {
        name: 'Качество push-контента',
      })).toBeVisible({ timeout: 60_000 });
      expect(diagnostics).toEqual([]);
      await attachEvidence(
        testInfo,
        uploaded,
        started,
        completed,
        observedStatuses,
        Date.now() - uploadStartedAt,
        diagnostics,
      );
    } catch (error) {
      await page.screenshot({
        path: testInfo.outputPath('dod-mvp-15-failure.png'),
        fullPage: true,
      });
      await attachEvidence(
        testInfo,
        uploaded,
        started,
        observedStatuses.at(-1) ?? null,
        observedStatuses,
        Date.now() - uploadStartedAt,
        diagnostics,
      );
      throw error;
    }
  },
);

function maximumObservedProcessedRows(statuses: RunStatus[]): number {
  return statuses.reduce(
    (maximum, status) => Math.max(maximum, status.processedRows),
    0,
  );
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
  statuses: RunStatus[],
  elapsedMs: number,
  diagnostics: string[],
) {
  await testInfo.attach('dod-mvp-15-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      baseUrl: expectedBaseUrl,
      fixture: fixtureName,
      fixtureBytes: expectedBytes,
      fixtureRows: expectedRows,
      sourceSha256: expectedSourceSha256,
      profile: volumeProfileLabel,
      uploaded,
      started,
      completed,
      maximumObservedProcessedRows:
        maximumObservedProcessedRows(statuses),
      observedStatusCount: statuses.length,
      elapsedMs,
      diagnostics,
    }, null, 2)),
  });
}
