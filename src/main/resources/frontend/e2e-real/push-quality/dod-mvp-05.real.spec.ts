import { expect, test } from '@playwright/test';
import type { Response, TestInfo } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { isExpectedPushTrendNavigationAbort } from './support/diagnostics';
import { createInMemoryCsvFileFromBase64, sha256 } from './support/apiCsv';
import {
  loadPushQualityRuntime,
  requirePushQualityProject,
} from './support/runtime';

type RunStatus = {
  runId: string;
  projectId: string;
  status: string;
  sourceSha256: string;
  processedRows: number;
  totalRows: number;
  progress: number;
  verdict: string | null;
  failureCode: string | null;
};

type RowSummary = {
  rowId: string;
  clusterId: string | null;
  clusterSize: number;
  semanticNearDuplicate: boolean;
};

type RowsResponse = {
  totalItems: number;
  items: RowSummary[];
};

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
const fixtureName = 'UI-E2E-DUPLICATES.csv';
const fixture = createInMemoryCsvFileFromBase64(fixtureName, 'dXNlcl9pZCx0aXRsZSxkZXNjcmlwdGlvbgpkdXBsaWNhdGUtMDAxLNCX0LDQutCw0Lcg0LPQvtGC0L7QsizQl9Cw0LHQtdGA0LjRgtC1INC30LDQutCw0Lcg0LIg0L/Rg9C90LrRgtC1INCy0YvQtNCw0YfQuApkdXBsaWNhdGUtMDAyLNCX0LDQutCw0Lcg0LPQvtGC0L7QsizQl9Cw0LHQtdGA0LjRgtC1INC30LDQutCw0Lcg0LIg0L/Rg9C90LrRgtC1INCy0YvQtNCw0YfQuApkdXBsaWNhdGUtMDAzLNCS0LDRiCDQt9Cw0LrQsNC3INGD0LbQtSDQs9C+0YLQvtCyLNCV0LPQviDQvNC+0LbQvdC+INC30LDQsdGA0LDRgtGMINCyINC/0YPQvdC60YLQtSDQstGL0LTQsNGH0LgKZHVwbGljYXRlLTAwNCzQlNC+0YHRgtCw0LLQutCwINC/0LXRgNC10L3QtdGB0LXQvdCwLNCd0L7QstCw0Y8g0LTQsNGC0LAg0LTQvtGB0YLQsNCy0LrQuCDigJQg0LfQsNCy0YLRgNCwCmR1cGxpY2F0ZS0wMDUs0J3QvtCy0LDRjyDQtNCw0YLQsCDQtNC+0YHRgtCw0LLQutC4LNCa0YPRgNGM0LXRgCDQv9GA0LjQtdC00LXRgiDQt9Cw0LLRgtGA0LAK');
const passwordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
let projectId = '';
const expectedSourceSha256 = sha256(fixture.buffer);

test.describe.configure({ mode: 'serial' });
test.skip(
  !enabled,
  'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.',
);

test('DOD-MVP-05 exposes exact and semantic duplicate clusters', async ({
  page,
  baseURL,
}, testInfo) => {
  expect(baseURL).toBe(expectedBaseUrl);
  const password = readFileSync(passwordPath, 'utf8').trim();
  expect(password.length).toBeGreaterThanOrEqual(40);

  const diagnostics: string[] = [];
  const observedStatuses: RunStatus[] = [];
  let observedSemanticClusterSizes: number[] | null = null;
  let authenticated = false;
  let uploaded: RunStatus | null = null;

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
    await page.getByRole('button', { name: 'Войти' }).click();
    await expect(page).toHaveURL(
      `${expectedBaseUrl}/ai-agent-testing/push-quality`,
      { timeout: 30_000 },
    );
    authenticated = true;
    const runtime = await loadPushQualityRuntime(page);
    projectId = requirePushQualityProject(
      runtime,
      'PCQG E2E Project A',
    ).id;
    expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);
    await expect(page.getByRole('button', {
      name: 'Загрузить файлы',
      exact: true,
    })).toBeEnabled();
    const uploadResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'POST'
      && response.url().includes(
        `/api/v1/projects/${projectId}/push-evaluations`,
      )
    ));
    await page.locator('input[type="file"]').setInputFiles(fixture);
    const uploadResponse = await uploadResponsePromise;
    expect(uploadResponse.status()).toBe(201);
    uploaded = await uploadResponse.json() as RunStatus;
    expect(uploaded).toMatchObject({
      projectId,
      status: 'UPLOADED',
      sourceSha256: expectedSourceSha256,
      processedRows: 0,
      totalRows: 5,
    });

    const allRowsResponsePromise = page.waitForResponse(
      response => (
        response.status() === 200
        && response.request().method() === 'GET'
        && new URL(response.url()).pathname.endsWith(
          `/api/v1/push-evaluations/${uploaded!.runId}/rows`,
        )
        && !new URL(response.url()).searchParams.has('live')
        && !new URL(response.url()).searchParams.has('duplicate')
        && !new URL(response.url()).searchParams.has('clusterId')
      ),
      { timeout: 240_000 },
    );
    const startResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'POST'
      && response.url().endsWith(
        `/api/v1/push-evaluations/${uploaded!.runId}/start`,
      )
    ));
    await page.getByRole('button', { name: 'Запустить аудит' }).click();
    expect((await startResponsePromise).status()).toBe(202);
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
      processedRows: 5,
      totalRows: 5,
      progress: 1,
    });

    await expect(page.getByRole('heading', {
      name: 'Качество push-контента',
    })).toBeVisible({ timeout: 60_000 });
    const exactDuplicateMetric = page.locator('article').filter({
      hasText: 'Доля точных дубликатов',
    }).first();
    await expect(exactDuplicateMetric).toContainText('40%');
    await expect(exactDuplicateMetric).toContainText('Доступно');
    const nearDuplicateMetric = page.locator('article').filter({
      hasText: 'Доля близких дубликатов',
    }).first();
    await expect(nearDuplicateMetric).toContainText('100%');
    await expect(nearDuplicateMetric).toContainText('Доступно');

    const findingsTable = page.getByRole('table', {
      name: 'Результаты проверки push-сообщений',
    });
    await expect(findingsTable.getByRole('row')).toHaveCount(6);
    const allRowsResponse = await allRowsResponsePromise;
    expect(allRowsResponse.status()).toBe(200);
    const allRows = await allRowsResponse.json() as RowsResponse;
    expect(allRows.totalItems).toBe(5);
    expect(allRows.items).toHaveLength(5);
    const semanticClusters = new Map<string, RowSummary[]>();
    for (const row of allRows.items) {
      expect(row.semanticNearDuplicate).toBe(true);
      expect(row.clusterId).toMatch(/^[0-9a-f-]{36}$/i);
      const clusterId = row.clusterId!;
      semanticClusters.set(
        clusterId,
        [...(semanticClusters.get(clusterId) ?? []), row],
      );
    }
    observedSemanticClusterSizes = Array.from(semanticClusters.values())
      .map(rows => rows.length)
      .sort((left, right) => left - right);
    expect(observedSemanticClusterSizes).toEqual([2, 3]);
    for (const rows of semanticClusters.values()) {
      expect(rows.every(row => row.clusterSize === rows.length)).toBe(true);
    }

    await page.getByLabel('Точный дубликат').selectOption('true');
    const exactRowsResponse = page.waitForResponse(response => (
      response.status() === 200
      && response.request().method() === 'GET'
      && new URL(response.url()).pathname.endsWith(
        `/api/v1/push-evaluations/${uploaded!.runId}/rows`,
      )
      && new URL(response.url()).searchParams.get('duplicate') === 'true'
    ));
    await page.getByRole('button', { name: 'Применить фильтры' }).click();
    const exactRows = await exactRowsResponse;
    const exactRowsBody = await exactRows.json() as RowsResponse;
    expect(exactRowsBody.totalItems).toBe(2);
    expect(exactRowsBody.items).toHaveLength(2);
    expect(exactRowsBody.items.map(row => row.clusterSize))
      .toEqual([3, 3]);
    await expect(findingsTable.getByRole('row')).toHaveCount(3);

    const exactClusterId = exactRowsBody.items[0].clusterId!;
    await findingsTable.locator('tbody tr').first().getByRole('link', {
      name: 'Открыть оценку',
    }).click();
    await expect(page.getByRole('heading', { name: /^Строка #/ }))
      .toBeVisible({ timeout: 30_000 });
    const corpusPanel = page.locator('article').filter({
      has: page.getByRole('heading', { name: 'Корпус' }),
    });
    await expect(corpusPanel).toContainText('Дубликат');
    await expect(corpusPanel).toContainText('Семантический');
    await expect(corpusPanel).toContainText(`${exactClusterId} · 3`);
    await expect(corpusPanel).toContainText('Семантический дубликат');
    await expect(corpusPanel).toContainText('да');

    await page.goto(
      `/ai-agent-testing/push-quality/${encodeURIComponent(uploaded.runId)}`,
    );
    await expect(page.getByRole('heading', {
      name: 'Качество push-контента',
    })).toBeVisible({ timeout: 30_000 });
    await page.getByLabel('Точный дубликат').selectOption('');
    await page.getByLabel('Идентификатор кластера').fill(exactClusterId);
    const semanticClusterRowsResponse = page.waitForResponse(response => (
      response.status() === 200
      && response.request().method() === 'GET'
      && new URL(response.url()).pathname.endsWith(
        `/api/v1/push-evaluations/${uploaded!.runId}/rows`,
      )
      && new URL(response.url()).searchParams.get('clusterId')
        === exactClusterId
      && !new URL(response.url()).searchParams.has('duplicate')
    ));
    await page.getByRole('button', { name: 'Применить фильтры' }).click();
    const semanticRows = await semanticClusterRowsResponse;
    const semanticRowsBody = await semanticRows.json() as RowsResponse;
    expect(semanticRowsBody.totalItems).toBe(3);
    expect(semanticRowsBody.items).toHaveLength(3);
    await expect(findingsTable.getByRole('row')).toHaveCount(4);

    expect(diagnostics).toEqual([]);
    await attachEvidence(
      testInfo,
      completed,
      exactRowsBody.totalItems,
      observedSemanticClusterSizes,
      diagnostics,
    );
  } catch (error) {
    await page.screenshot({
      path: testInfo.outputPath('dod-mvp-05-failure.png'),
      fullPage: true,
    }).catch(() => undefined);
    await attachEvidence(
      testInfo,
      observedStatuses.at(-1) ?? uploaded,
      null,
      observedSemanticClusterSizes,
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
  completed: RunStatus | null,
  exactDuplicateRows: number | null,
  semanticClusterSizes: number[] | null,
  diagnostics: string[],
) {
  await testInfo.attach('dod-mvp-05-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      expectedBaseUrl,
      completed,
      exactDuplicateRows,
      semanticClusteringStatus: 'COMPLETED',
      semanticClusterSizes,
      semanticThreshold: 0.85,
      semanticThresholdVersion: 'push-semantic-cosine-ru-v1',
      diagnostics,
    }, null, 2)),
  });
}
