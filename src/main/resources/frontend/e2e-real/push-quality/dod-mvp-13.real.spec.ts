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
  processedRows: number;
  totalRows: number;
  progress: number;
  verdict: string | null;
  failureCode: string | null;
};

type RowsResponse = {
  items: Array<{
    rowId: string;
    initialRowEvaluationId: string | null;
  }>;
};

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
const fixturePath = resolve(
  process.cwd(),
  'e2e-real',
  'push-quality',
  'fixtures',
  'v1',
  'UI-E2E-COMPLEX-PASS.csv',
);
const runtimeManifestPath = resolve(
  repositoryRoot,
  '.codex-tmp',
  'push-quality-e2e-runtime.json',
);
const userAPasswordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-a-password',
);
const userBPasswordPath = resolve(
  repositoryRoot,
  '.secrets',
  'push-quality-e2e-user-b-password',
);
const runtimeManifest = enabled
  ? JSON.parse(readFileSync(runtimeManifestPath, 'utf8')) as {
      projects: Array<{ id: string; name: string; owner: string }>;
    }
  : null;
const projectAId = runtimeManifest?.projects.find(
  project => project.name === 'PCQG E2E Project A',
)?.id ?? '';
const projectBId = runtimeManifest?.projects.find(
  project => project.name === 'PCQG E2E Project B',
)?.id ?? '';
const expectedSourceSha256 =
  'e367ac402061fac2cea9ef99a6f4113c7fb8b9f8acdb901f7aedd94c4c7c1d90';
const privateSentinels = [
  'complex-001',
  'complex-002',
  'complex-003',
  'Заказ готов 🎉',
  'Код "ЛЕТО"',
];

test.describe.configure({ mode: 'serial' });
test.skip(
  !enabled,
  'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.',
);

test('DOD-MVP-13 keeps run, row, revision and export project-scoped', async ({
  page,
  baseURL,
}, testInfo) => {
  await page.setViewportSize({ width: 1100, height: 600 });
  expect(baseURL).toBe(expectedBaseUrl);
  expect(projectAId).toMatch(/^[0-9a-f-]{36}$/i);
  expect(projectBId).toMatch(/^[0-9a-f-]{36}$/i);
  expect(projectAId).not.toBe(projectBId);

  const userAPassword = readFileSync(userAPasswordPath, 'utf8').trim();
  const userBPassword = readFileSync(userBPasswordPath, 'utf8').trim();
  expect(userAPassword.length).toBeGreaterThanOrEqual(40);
  expect(userBPassword.length).toBeGreaterThanOrEqual(40);

  const diagnostics: string[] = [];
  const observedStatuses: RunStatus[] = [];
  let authenticated = false;
  let allowForeignNotFound = false;
  let runId = '';
  let rowId = '';
  let rowEvaluationId = '';
  const foreignResponses: Array<{ path: string; status: number }> = [];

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
      const expectedForeignResponse = allowForeignNotFound
        && response.status() === 404
        && runId.length > 0
        && url.pathname.startsWith(`/api/v1/push-evaluations/${runId}`);
      if (expectedForeignResponse) {
        foreignResponses.push({
          path: url.pathname,
          status: response.status(),
        });
      } else if (!expectedAnonymousProbe) {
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
    await login(
      page,
      'pcqg-e2e-user-a',
      userAPassword,
      projectAId,
      'PCQG E2E Project A',
    );
    authenticated = true;

    await expect(page.getByRole('button', {
      name: 'Загрузить файлы',
      exact: true,
    })).toBeEnabled();
    const uploadResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'POST'
      && response.url().includes(
        `/api/v1/projects/${projectAId}/push-evaluations`,
      )
    ));
    await page.locator('input[type="file"]').setInputFiles(fixturePath);
    const uploadResponse = await uploadResponsePromise;
    expect(uploadResponse.status()).toBe(201);
    const uploaded = await uploadResponse.json() as RunStatus;
    expect(uploaded).toMatchObject({
      projectId: projectAId,
      status: 'UPLOADED',
      sourceSha256: expectedSourceSha256,
      processedRows: 0,
      totalRows: 3,
    });
    runId = uploaded.runId;

    const startResponsePromise = page.waitForResponse(response => (
      response.request().method() === 'POST'
      && response.url().endsWith(
        `/api/v1/push-evaluations/${runId}/start`,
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
      runId,
      status: 'COMPLETED',
      processedRows: 3,
      totalRows: 3,
      progress: 1,
    });

    const rowsResponse = await page.evaluate(async path => {
      const response = await fetch(path, {
        credentials: 'same-origin',
        headers: { Accept: 'application/json' },
      });
      return {
        status: response.status,
        body: await response.json() as unknown,
      };
    },
    `/api/v1/push-evaluations/${runId}/rows?page=0&size=25`,
    );
    expect(rowsResponse.status).toBe(200);
    const rows = rowsResponse.body as RowsResponse;
    expect(rows.items).toHaveLength(3);
    rowId = rows.items[0]?.rowId ?? '';
    rowEvaluationId = rows.items[0]?.initialRowEvaluationId ?? '';
    expect(rowId).toMatch(/^[0-9a-f-]{36}$/i);
    expect(rowEvaluationId).toMatch(/^[0-9a-f-]{36}$/i);

    const downloadPromise = page.waitForEvent('download');
    await page.getByRole('button', {
      name: 'Скачать текущую выборку',
    }).click();
    const download = await downloadPromise;
    expect(download.suggestedFilename()).toMatch(/\.csv$/i);
    expect((await download.createReadStream())?.readable).toBe(true);

    const runPath = `/ai-agent-testing/push-quality/${runId}`;
    const rowPath = `${runPath}/rows/${rowId}`;
    const revisionPath = `${rowPath}/evaluations/${rowEvaluationId}`;
    await page.goto(rowPath);
    await expect(page.getByRole('heading', { name: /^Строка #/ }))
      .toBeVisible({ timeout: 30_000 });
    await page.waitForLoadState('networkidle');
    await expectPushQualityRowPageCanScroll(page, 'row detail');

    await page.goto(revisionPath);
    await expect(page.locator('[data-push-quality-row-page]'))
      .toBeVisible({ timeout: 30_000 });
    await page.waitForLoadState('networkidle');
    await expectPushQualityRowPageCanScroll(page, 'row revision');

    await logout(page);
    authenticated = false;
    await login(
      page,
      'pcqg-e2e-user-b',
      userBPassword,
      projectBId,
      'PCQG E2E Project B',
    );
    authenticated = true;
    allowForeignNotFound = true;
    await page.waitForLoadState('networkidle');

    for (const protectedPath of [runPath, rowPath, revisionPath]) {
      const deniedResponse = page.waitForResponse(response => (
        response.status() === 404
        && new URL(response.url()).pathname.startsWith(
          `/api/v1/push-evaluations/${runId}`,
        )
      ));
      await page.goto(protectedPath);
      expect((await deniedResponse).status()).toBe(404);
      await page.waitForLoadState('networkidle');
      await expectNoPrivateSentinels(page.locator('body'));
      await expect(page.getByText('PCQG E2E Project A', { exact: true }))
        .toHaveCount(0);
    }

    const foreignExport = await page.evaluate(async path => {
      const response = await fetch(path, {
        credentials: 'same-origin',
        headers: { Accept: 'text/csv' },
      });
      return {
        status: response.status,
        body: await response.text(),
      };
    },
    `/api/v1/push-evaluations/${runId}/export?format=annotated_csv`,
    );
    expect(foreignExport.status).toBe(404);
    expect(foreignExport.body).not.toContain('complex-');

    const runApiPath = `/api/v1/push-evaluations/${runId}`;
    const rowApiPath = `${runApiPath}/rows/${rowId}`;
    const revisionApiPath =
      `${rowApiPath}/evaluations/${rowEvaluationId}`;
    expect(foreignResponses.length).toBeGreaterThanOrEqual(4);
    expect(foreignResponses.some(response => response.path === runApiPath))
      .toBe(true);
    expect(foreignResponses.some(response => response.path === rowApiPath))
      .toBe(true);
    expect(foreignResponses.some(response => (
      response.path === revisionApiPath
    )))
      .toBe(true);
    expect(foreignResponses.some(response => (
      response.path === `${runApiPath}/export`
    ))).toBe(true);
    expect(diagnostics).toEqual([]);
    await attachEvidence(
      testInfo,
      completed,
      rowId,
      rowEvaluationId,
      foreignResponses,
      diagnostics,
    );
  } catch (error) {
    await page.screenshot({
      path: testInfo.outputPath('dod-mvp-13-failure.png'),
      fullPage: true,
    });
    await attachEvidence(
      testInfo,
      observedStatuses.at(-1) ?? null,
      rowId,
      rowEvaluationId,
      foreignResponses,
      diagnostics,
    );
    throw error;
  }
});

async function login(
  page: import('@playwright/test').Page,
  username: string,
  password: string,
  projectId: string,
  projectName: string,
) {
  await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality');
  await page.getByLabel('Логин').fill(username);
  await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
  const projectsResponsePromise = page.waitForResponse(response => (
    response.status() === 200
    && response.request().method() === 'GET'
    && response.url().endsWith('/api/v1/push-quality/projects')
  ));
  await page.getByRole('button', { name: 'Войти' }).click();
  await expect(page).toHaveURL(
    `${expectedBaseUrl}/ai-agent-testing/push-quality`,
    { timeout: 30_000 },
  );
  const projects = await (await projectsResponsePromise).json() as Array<{
    id: string;
    name: string;
  }>;
  expect(projects).toEqual([{ id: projectId, name: projectName }]);
}

async function logout(page: import('@playwright/test').Page) {
  await page.getByRole('button', { name: 'Меню пользователя' }).click();
  await page.getByRole('menuitem', { name: 'Выйти' }).click();
  const confirm = page.getByRole('group', {
    name: 'Действия подтверждения выхода',
  });
  const logoutResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname === '/api/v1/auth/logout'
  ));
  await confirm.getByRole('menuitem', { name: 'Выйти' }).click();
  expect((await logoutResponse).status()).toBe(204);
  await expect(page).toHaveURL(/\/login\?reason=logged-out$/);
}

async function expectNoPrivateSentinels(
  locator: import('@playwright/test').Locator,
) {
  const text = await locator.innerText();
  for (const sentinel of privateSentinels) {
    expect(text).not.toContain(sentinel);
  }
}

async function expectPushQualityRowPageCanScroll(
  page: import('@playwright/test').Page,
  state: string,
) {
  const scrollRoot = page.locator('[data-push-quality-row-page]');
  await expect(scrollRoot, `${state}: scroll root`).toBeVisible();
  const metrics = await scrollRoot.evaluate((element) => {
    const node = element as HTMLElement;
    const initialScrollTop = node.scrollTop;
    const targetScrollTop = Math.min(
      Math.max(1, node.scrollHeight - node.clientHeight),
      240,
    );
    node.scrollTop = targetScrollTop;
    const scrolledTop = node.scrollTop;
    node.scrollTop = initialScrollTop;
    return {
      overflowY: getComputedStyle(node).overflowY,
      clientHeight: node.clientHeight,
      scrollHeight: node.scrollHeight,
      scrolledTop,
    };
  });

  expect(
    metrics.scrollHeight,
    `${state}: content must exceed the scroll viewport`,
  ).toBeGreaterThan(metrics.clientHeight);
  expect(
    ['auto', 'scroll'],
    `${state}: vertical overflow policy`,
  ).toContain(metrics.overflowY);
  expect(metrics.scrolledTop, `${state}: scrollTop must change`).toBeGreaterThan(0);
}

function isRunStatusResponse(response: Response): boolean {
  if (response.status() !== 200) return false;
  const url = new URL(response.url());
  return /^\/api\/v1\/push-evaluations\/[0-9a-f-]{36}$/i.test(url.pathname);
}

async function attachEvidence(
  testInfo: TestInfo,
  completed: RunStatus | null,
  rowId: string,
  rowEvaluationId: string,
  foreignResponses: Array<{ path: string; status: number }>,
  diagnostics: string[],
) {
  await testInfo.attach('dod-mvp-13-evidence', {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      expectedBaseUrl,
      completed,
      rowId,
      rowEvaluationId,
      foreignResponses,
      diagnostics,
    }, null, 2)),
  });
}
