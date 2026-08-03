import { expect, test } from '@playwright/test';
import type {
  Page,
  Response,
  TestInfo,
} from '@playwright/test';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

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
  partialFailure: boolean;
};

type MetricResult = {
  metricKey: string;
  valueType: string;
  status: 'AVAILABLE' | 'PARTIAL' | 'N/A' | 'EMPTY';
  totalPopulation: number;
  eligiblePopulation: number;
  evaluatedPopulation: number;
  denominatorCode: string | null;
  reasonCounts: Record<string, number>;
  reasonCode: string | null;
  configFingerprint: string;
  populationFingerprint: string;
  [key: string]: unknown;
};

type DashboardResponse = {
  snapshotToken: string;
  runId: string;
  runDecisionVersion: number;
  reviewCutoff: string;
  dataWatermark: string;
  configFingerprint: string;
  filterSchemaVersion: string;
  filtersFingerprint: string;
  appliedFilters: Record<string, unknown>;
  metricCatalogVersion: string;
  registeredMetricCount: number;
  systemBatchVerdict: string | null;
  effectiveBatchVerdict: string | null;
  totalPopulation: number;
  filteredPopulation: number;
  generatedAt: string;
  expiresAt: string;
  isCurrent: boolean;
  metrics: MetricResult[];
};

type RowsResponse = {
  runId: string;
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
  runDecisionVersion: number;
  filtersFingerprint: string;
  snapshotTokenHashReference: string;
  isCurrent: boolean;
  items: Array<{
    rowId: string;
    rowNumber: number;
    systemVerdict: string;
    effectiveVerdict: string;
  }>;
};

type TrendResponse = {
  projectId: string;
  metricKey: string;
  points: Array<{
    runId: string;
    configFingerprint: string;
    populationFingerprint: string;
    comparabilityKey: string;
    segment: string;
    metric: MetricResult;
  }>;
};

type OperationalDashboardResponse = {
  projectId: string;
  registeredGroupCount: number;
  presentedGroupCount: number;
  groups: Array<{
    groupKey: string;
    status: string;
    observations: Array<Record<string, unknown>>;
  }>;
};

type MetricExpectation = {
  metricKey: string;
  presentation: 'KPI' | 'CHART' | 'TABLE';
  valueType: string;
  denominatorCode: string | null;
  expectedStatus: MetricResult['status'];
  expectedReasonCode: string | null;
  payloadFields: string[];
};

type ExactState = {
  captureState: 'PENDING_LIVE_CAPTURE' | 'VERIFIED';
  stableMetricsCanonicalSha256: string | null;
  expectedChangedMetricKeys?: string[];
  expectedInvariantMetricKeys?: string[];
};

type ExpectedManifest = {
  schemaVersion: string;
  fixtureId: string;
  fixtureVersion: string;
  fixtureSha256: string;
  profileContract: {
    compatibleProfileName: string;
    compatibleProfileVersion: number;
    compatibleProfileConfigFingerprint: string;
    incompatibleProfileName: string;
    incompatibleProfileVersion: number;
    incompatibleProfileConfigFingerprint: string;
  };
  snapshotContract: {
    totalPopulation: number;
    pageSize: number;
    minimumUiPages: number;
    registeredMetricCount: number;
    presentationCounts: Record<'KPI' | 'CHART' | 'TABLE', number>;
    reviewRowNumber: number;
    reviewAction: 'BLOCK_ROW';
  };
  metricCatalog: MetricExpectation[];
  knownExactInitialValues: Record<string, Record<string, unknown>>;
  stateHashContract: {
    schemaVersion: 'push-quality-dashboard-stable-state-hash-v1';
    liveSemanticVariantMetricKeys: string[];
  };
  states: {
    initial: ExactState;
    postReview: ExactState & { decisionVersionDelta: number };
  };
  uiContract: {
    requiredOperationalGroups: string[];
    forbiddenVisualizationKinds: string[];
  };
  privacyContract: {
    forbiddenRawValues: string[];
  };
};

type DashboardEvidence = {
  etag: string;
  dashboard: DashboardResponse;
};

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
const fixtureDirectory = resolve(
  process.cwd(),
  'e2e-real',
  'push-quality',
  'fixtures',
  'v1',
);
const fixtureName = 'UI-E2E-DASHBOARD.csv';
const fixturePath = resolve(fixtureDirectory, fixtureName);
const expectedManifestPath = resolve(
  fixtureDirectory,
  'UI-E2E-DASHBOARD.expected.json',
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
const expectedManifest = JSON.parse(
  readFileSync(expectedManifestPath, 'utf8'),
) as ExpectedManifest;
const runtimeManifest = enabled
  ? JSON.parse(readFileSync(runtimeManifestPath, 'utf8')) as {
      projects: Array<{ id: string; name: string; owner: string }>;
      dashboardProfileVariants?: {
        compatible: {
          name: string;
          version: number;
          profileConfigFingerprint: string;
        };
        incompatible: {
          name: string;
          version: number;
          profileConfigFingerprint: string;
        };
      };
    }
  : null;
const projectId = runtimeManifest?.projects.find(
  project => project.name === 'PCQG E2E Project A',
)?.id ?? '';
const profileLabel = (name: string, version: number) => (
  `${name} · v${version}`
);

test.describe.configure({ mode: 'serial' });
test.skip(
  !enabled,
  'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.',
);

test(
  'DOD-MVP-18 keeps product metrics, drill-down and export on one snapshot',
  async ({ page, baseURL }, testInfo) => {
    test.setTimeout(30 * 60_000);
    expect(baseURL).toBe(expectedBaseUrl);
    expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);
    expect(expectedManifest.schemaVersion)
      .toBe('push-quality-dashboard-expected-metrics-v2');
    expect(expectedManifest.stateHashContract.schemaVersion)
      .toBe('push-quality-dashboard-stable-state-hash-v1');
    expect(expectedManifest.fixtureSha256).toBe(
      sha256(readFileSync(fixturePath)),
    );
    expect(runtimeManifest?.dashboardProfileVariants).toEqual({
      compatible: {
        name: expectedManifest.profileContract.compatibleProfileName,
        version: expectedManifest.profileContract.compatibleProfileVersion,
        profileConfigFingerprint:
          expectedManifest.profileContract.compatibleProfileConfigFingerprint,
      },
      incompatible: {
        name: expectedManifest.profileContract.incompatibleProfileName,
        version: expectedManifest.profileContract.incompatibleProfileVersion,
        profileConfigFingerprint:
          expectedManifest.profileContract.incompatibleProfileConfigFingerprint,
      },
    });

    const password = readFileSync(passwordPath, 'utf8').trim();
    expect(password.length).toBeGreaterThanOrEqual(40);
    const diagnostics = observeDiagnostics(page);

    let mainRun: RunStatus | null = null;
    let compatibleRun: RunStatus | null = null;
    let incompatibleRun: RunStatus | null = null;
    let initialEvidence: DashboardEvidence | null = null;
    let postReviewEvidence: DashboardEvidence | null = null;
    let reviewResult: Record<string, unknown> | null = null;
    let staleRows: RowsResponse | null = null;
    let trends: TrendResponse | null = null;
    let operational: OperationalDashboardResponse | null = null;

    try {
      await login(page, password);
      mainRun = await createCompletedRun(
        page,
        expectedManifest.profileContract.compatibleProfileName,
        expectedManifest.profileContract.compatibleProfileVersion,
      );

      initialEvidence = await refreshAndCaptureDashboard(
        page,
        mainRun.runId,
      );
      assertDashboardContract(initialEvidence, expectedManifest);
      await assertProductMetricUi(
        page,
        initialEvidence.dashboard,
        expectedManifest,
      );
      await attachExactStateCandidate(
        testInfo,
        'initial',
        initialEvidence,
        expectedManifest.states.initial,
        expectedManifest,
      );

      const dashboardRequestsBeforePaging = dashboardRequests(page);
      const pageTwoResponse = page.waitForResponse(response => (
        isRowsResponse(response, mainRun!.runId)
        && new URL(response.url()).searchParams.get('page') === '1'
      ));
      await page.getByRole('button', { name: 'Далее' }).click();
      expect((await pageTwoResponse).status()).toBe(200);
      await expect(page.getByRole('rowheader', {
        name: '#26',
        exact: true,
      })).toBeVisible();
      expect(dashboardRequests(page)).toBe(dashboardRequestsBeforePaging);
      await page.getByRole('button', { name: 'Назад' }).click();
      await expect(page.getByRole('rowheader', {
        name: '#1',
        exact: true,
      })).toBeVisible();

      const normalizedFilterResponse = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).searchParams.get('language') === 'ru'
      ));
      await page.getByRole('combobox', {
        name: 'Системный вердикт',
        exact: true,
      })
        .selectOption('BLOCK');
      await page.getByRole('combobox', {
        name: 'Критичность',
        exact: true,
      })
        .selectOption('CRITICAL');
      await page.getByRole('textbox', {
        name: 'Язык',
        exact: true,
      }).fill(' RU ');
      await page.getByRole('textbox', {
        name: 'Идентификатор кластера',
        exact: true,
      }).fill('30000000-0000-0000-0000-000000000000');
      await page.getByRole('button', { name: 'Применить фильтры' }).click();
      const filteredHttp = await normalizedFilterResponse;
      expect(filteredHttp.request().headers()['x-push-snapshot-token'])
        .toBe(initialEvidence.dashboard.snapshotToken);
      const filteredDashboard =
        await filteredHttp.json() as DashboardResponse;
      expect(filteredDashboard.runDecisionVersion)
        .toBe(initialEvidence.dashboard.runDecisionVersion);
      expect(filteredDashboard.filteredPopulation).toBe(0);
      expect(filteredDashboard.metrics.some(metric => metric.status === 'EMPTY'))
        .toBe(true);
      expect(filteredDashboard.metrics.some(metric => metric.status === 'N/A'))
        .toBe(true);
      expect(page.url()).toContain('systemVerdict=BLOCK');
      expect(page.url()).toContain('severity=CRITICAL');
      expect(page.url()).toContain('language=ru');
      expect(page.url()).toContain(
        'clusterId=30000000-0000-0000-0000-000000000000',
      );
      expect(page.url()).not.toContain(initialEvidence.dashboard.snapshotToken);

      const resetResponse = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).search === ''
      ));
      await page.getByRole('button', { name: 'Сбросить' }).click();
      const resetDashboard =
        await (await resetResponse).json() as DashboardResponse;
      expect(resetDashboard.snapshotToken)
        .toBe(initialEvidence.dashboard.snapshotToken);

      const reviewRow = page.getByRole('rowheader', {
        name: `#${expectedManifest.snapshotContract.reviewRowNumber}`,
        exact: true,
      }).locator('..');
      await expect(reviewRow).toBeVisible();
      const rowLink = reviewRow.getByRole('link', {
        name: 'Открыть оценку',
      });
      const rowHref = await rowLink.getAttribute('href');
      expect(rowHref).toMatch(
        new RegExp(`/push-quality/${mainRun.runId}/rows/[0-9a-f-]{36}$`, 'i'),
      );
      const reviewPage = await page.context().newPage();
      await reviewPage.goto(rowHref!);
      await expect(reviewPage.getByRole('heading', { name: /^Строка #15/ }))
        .toBeVisible();
      await reviewPage.getByRole('textbox', {
        name: 'Причина действия ручной проверки',
        exact: true,
      }).fill(
        'DOD-MVP-18: блокировка REVIEW-строки для проверки версии снимка.',
      );
      const reviewResponse = reviewPage.waitForResponse(response => (
        response.request().method() === 'POST'
        && new URL(response.url()).pathname.endsWith('/review')
      ));
      const blockRow = reviewPage.getByRole('button', {
        name: 'Заблокировать строку',
      });
      await expect(blockRow).toBeEnabled();
      await blockRow.click();
      const reviewHttp = await reviewResponse;
      expect(reviewHttp.status()).toBe(200);
      reviewResult = await reviewHttp.json() as Record<string, unknown>;
      expect(reviewResult).toMatchObject({
        action: expectedManifest.snapshotContract.reviewAction,
        effectiveVerdict: 'BLOCK',
      });
      expect(reviewResult.previousEffectiveVerdict).not.toBe('BLOCK');
      await reviewPage.close();

      const stalePageResponse = page.waitForResponse(response => (
        isRowsResponse(response, mainRun!.runId)
        && new URL(response.url()).searchParams.get('page') === '1'
      ));
      await page.getByRole('button', { name: 'Далее' }).click();
      const staleRowsHttp = await stalePageResponse;
      expect(staleRowsHttp.request().headers()['x-push-snapshot-token'])
        .toBe(initialEvidence.dashboard.snapshotToken);
      staleRows = await staleRowsHttp.json() as RowsResponse;
      expect(staleRows.runDecisionVersion)
        .toBe(initialEvidence.dashboard.runDecisionVersion);
      expect(staleRows.isCurrent).toBe(false);
      await expect(page.locator('[data-push-stale-snapshot-banner]'))
        .toBeVisible();

      const verdictChart = page.locator('article', {
        has: page.locator('code', {
          hasText: 'row_verdict_distribution',
        }),
      });
      await verdictChart.locator('summary').click();
      const anchoredDrilldownResponse = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).searchParams.has('effectiveVerdict')
      ));
      await verdictChart.getByRole('button', { name: 'Открыть' }).first()
        .press('Enter');
      const anchoredHttp = await anchoredDrilldownResponse;
      expect(anchoredHttp.request().headers()['x-push-snapshot-token'])
        .toBe(initialEvidence.dashboard.snapshotToken);
      const anchoredDashboard =
        await anchoredHttp.json() as DashboardResponse;
      expect(anchoredDashboard.runDecisionVersion)
        .toBe(initialEvidence.dashboard.runDecisionVersion);
      expect(anchoredDashboard.isCurrent).toBe(false);
      await expect(page.getByText(/Доступна новая версия решения/))
        .toBeVisible();

      const oldUnfilteredResponse = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).search === ''
      ));
      await page.getByRole('button', { name: 'Сбросить' }).click();
      expect((await oldUnfilteredResponse).request()
        .headers()['x-push-snapshot-token'])
        .toBe(initialEvidence.dashboard.snapshotToken);

      const postReviewHttpPromise = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).search === ''
      ));
      await page.getByRole('button', { name: 'Обновить снимок' }).click();
      const postReviewHttp = await postReviewHttpPromise;
      expect(postReviewHttp.request().headers()['x-push-snapshot-token'])
        .toBeUndefined();
      postReviewEvidence = {
        etag: postReviewHttp.headers().etag ?? '',
        dashboard: await postReviewHttp.json() as DashboardResponse,
      };
      expect(postReviewEvidence.dashboard.runDecisionVersion).toBe(
        initialEvidence.dashboard.runDecisionVersion
        + expectedManifest.states.postReview.decisionVersionDelta,
      );
      expect(postReviewEvidence.dashboard.snapshotToken)
        .not.toBe(initialEvidence.dashboard.snapshotToken);
      assertExpectedReviewChanges(
        initialEvidence.dashboard,
        postReviewEvidence.dashboard,
        expectedManifest.states.postReview,
      );
      await attachExactStateCandidate(
        testInfo,
        'post-review',
        postReviewEvidence,
        expectedManifest.states.postReview,
        expectedManifest,
      );

      await page.getByRole('button', { name: 'Новый файл' }).click();
      compatibleRun = await createCompletedRun(
        page,
        expectedManifest.profileContract.compatibleProfileName,
        expectedManifest.profileContract.compatibleProfileVersion,
      );
      await page.getByRole('button', { name: 'Новый файл' }).click();
      incompatibleRun = await createCompletedRun(
        page,
        expectedManifest.profileContract.incompatibleProfileName,
        expectedManifest.profileContract.incompatibleProfileVersion,
      );

      const trendResponsePromise = page.waitForResponse(response => (
        response.status() === 200
        && new URL(response.url()).pathname ===
          `/api/v1/projects/${projectId}/push-evaluations/trends`
      ));
      await page.goto(
        `/ai-agent-testing/push-quality/${mainRun.runId}`,
      );
      trends = await (await trendResponsePromise).json() as TrendResponse;
      const expectedTrendRunIds = new Set([
        mainRun.runId,
        compatibleRun.runId,
        incompatibleRun.runId,
      ]);
      const relevantTrendPoints = trends.points.filter(point => (
        expectedTrendRunIds.has(point.runId)
      ));
      expect(new Set(relevantTrendPoints.map(point => point.runId)))
        .toEqual(expectedTrendRunIds);
      expect(new Set(relevantTrendPoints.map(point => point.segment)).size)
        .toBe(2);
      const mainPoint = relevantTrendPoints.find(
        point => point.runId === mainRun!.runId,
      );
      const compatiblePoint = relevantTrendPoints.find(
        point => point.runId === compatibleRun!.runId,
      );
      const incompatiblePoint = relevantTrendPoints.find(
        point => point.runId === incompatibleRun!.runId,
      );
      expect(mainPoint).toBeDefined();
      expect(compatiblePoint).toBeDefined();
      expect(incompatiblePoint).toBeDefined();
      expect(compatiblePoint!.configFingerprint)
        .toBe(mainPoint!.configFingerprint);
      expect(compatiblePoint!.segment).toBe(mainPoint!.segment);
      expect(incompatiblePoint!.configFingerprint)
        .not.toBe(mainPoint!.configFingerprint);
      expect(incompatiblePoint!.segment).not.toBe(mainPoint!.segment);
      await expect(page.getByText(/несовместим.*сегмент/i)).toBeVisible();

      const currentMain = await refreshAndCaptureDashboard(
        page,
        mainRun.runId,
      );
      const exportRequestPromise = page.waitForRequest(request => (
        request.method() === 'GET'
        && new URL(request.url()).pathname ===
          `/api/v1/push-evaluations/${mainRun!.runId}/export`
      ));
      const downloadPromise = page.waitForEvent('download');
      await page.getByRole('button', {
        name: 'Скачать текущую выборку',
      }).click();
      const [exportRequest, download] = await Promise.all([
        exportRequestPromise,
        downloadPromise,
      ]);
      expect(exportRequest.headers()['x-push-snapshot-token'])
        .toBe(currentMain.dashboard.snapshotToken);
      expect(download.suggestedFilename()).toMatch(/\.csv$/i);

      const operationsResponsePromise = page.waitForResponse(response => (
        response.status() === 200
        && new URL(response.url()).pathname ===
          `/api/v1/projects/${projectId}/push-quality/operations`
      ));
      await page.getByRole('link', {
        name: 'Открыть операционный дашборд',
      }).click();
      operational = await (
        await operationsResponsePromise
      ).json() as OperationalDashboardResponse;
      expect(operational.registeredGroupCount).toBe(11);
      expect(operational.presentedGroupCount).toBe(11);
      expect(operational.groups.map(group => group.groupKey))
        .toEqual(expectedManifest.uiContract.requiredOperationalGroups);
      await expect(
        page.locator('[data-push-operational-dashboard]')
          .getByText('11/11', { exact: true }),
      ).toBeVisible();
      assertPrivacySafe(
        JSON.stringify(operational),
        expectedManifest.privacyContract.forbiddenRawValues,
      );
      assertPrivacySafe(
        await page.locator('[data-push-operational-dashboard]').innerText(),
        expectedManifest.privacyContract.forbiddenRawValues,
      );

      expect(diagnostics).toEqual([]);
      await testInfo.attach('dod-mvp-18-evidence', {
        contentType: 'application/json',
        body: Buffer.from(JSON.stringify({
          fixture: fixtureName,
          mainRun,
          compatibleRun,
          incompatibleRun,
          initial: evidenceSummary(initialEvidence),
          reviewResult,
          staleRows,
          postReview: evidenceSummary(postReviewEvidence),
          trendSegments: [...new Set(
            trends.points.map(point => point.segment),
          )],
          operationalGroups:
            operational.groups.map(group => group.groupKey),
          diagnostics,
        }, null, 2)),
      });
    } catch (error) {
      await page.screenshot({
        path: testInfo.outputPath('dod-mvp-18-failure.png'),
        fullPage: true,
      });
      await testInfo.attach('dod-mvp-18-partial-evidence', {
        contentType: 'application/json',
        body: Buffer.from(JSON.stringify({
          mainRun,
          compatibleRun,
          incompatibleRun,
          initial: evidenceSummary(initialEvidence),
          reviewResult,
          staleRows,
          postReview: evidenceSummary(postReviewEvidence),
          trends,
          operational,
          diagnostics,
        }, null, 2)),
      });
      throw error;
    }
  },
);

async function login(page: Page, password: string) {
  await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality');
  await page.getByLabel('Логин', { exact: true }).fill('pcqg-e2e-user-a');
  await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
  await page.getByRole('button', { name: 'Войти' }).click();
  await expect(page).toHaveURL(
    `${expectedBaseUrl}/ai-agent-testing/push-quality`,
    { timeout: 30_000 },
  );
  await expect(page.getByRole('heading', {
    name: 'Аудит push-контента',
  })).toBeVisible();
}

async function createCompletedRun(
  page: Page,
  profileName: string,
  profileVersion: number,
): Promise<RunStatus> {
  await expect(page.getByRole('button', {
    name: 'Загрузить файлы',
    exact: true,
  })).toBeEnabled();
  const uploadResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname ===
      `/api/v1/projects/${projectId}/push-evaluations`
  ));
  await page.locator('input[type="file"]').setInputFiles(fixturePath);
  const uploadedHttp = await uploadResponse;
  expect(uploadedHttp.status()).toBe(201);
  const uploaded = await uploadedHttp.json() as RunStatus;
  expect(uploaded).toMatchObject({
    projectId,
    status: 'UPLOADED',
    sourceSha256: expectedManifest.fixtureSha256,
    totalRows: expectedManifest.snapshotContract.totalPopulation,
  });
  await page.getByRole('combobox', {
    name: 'Профиль оценки',
    exact: true,
  }).selectOption({
    label: profileLabel(profileName, profileVersion),
  });

  const startResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname ===
      `/api/v1/push-evaluations/${uploaded.runId}/start`
  ));
  await page.getByRole('button', { name: 'Запустить аудит' }).click();
  expect((await startResponse).status()).toBe(202);
  const completed = await waitForCompletedRun(page, uploaded.runId);
  await expect(page.getByRole('heading', {
    name: 'Качество push-контента',
  })).toBeVisible({ timeout: 60_000 });
  return completed;
}

async function waitForCompletedRun(
  page: Page,
  runId: string,
): Promise<RunStatus> {
  let latest: RunStatus | null = null;
  await expect.poll(
    async () => {
      latest = await page.evaluate(async path => {
        const response = await fetch(path, {
          credentials: 'same-origin',
          headers: { Accept: 'application/json' },
        });
        if (!response.ok) {
          throw new Error(`Run status returned HTTP ${response.status}`);
        }
        return await response.json() as RunStatus;
      }, `/api/v1/push-evaluations/${runId}`);
      if (['FAILED', 'CANCELLED', 'PARTIAL'].includes(latest.status)) {
        throw new Error(
          `Run ${runId} reached ${latest.status}: `
          + `${latest.failureCode ?? 'NO_FAILURE_CODE'}`,
        );
      }
      return latest.status;
    },
    {
      timeout: 8 * 60_000,
      intervals: [1_000, 2_000, 2_000, 5_000],
    },
  ).toBe('COMPLETED');
  expect(latest).not.toBeNull();
  expect(latest!).toMatchObject({
    runId,
    status: 'COMPLETED',
    processedRows: expectedManifest.snapshotContract.totalPopulation,
    totalRows: expectedManifest.snapshotContract.totalPopulation,
    progress: 1,
    partialFailure: false,
  });
  return latest!;
}

async function refreshAndCaptureDashboard(
  page: Page,
  runId: string,
): Promise<DashboardEvidence> {
  const responsePromise = page.waitForResponse(response => (
    isDashboardResponse(response, runId)
    && new URL(response.url()).search === ''
  ));
  const refreshButton = page.getByRole('button', {
    name: 'Обновить снимок',
    exact: true,
  });
  await refreshButton.click();
  const response = await responsePromise;
  expect(response.status()).toBe(200);
  await expect(refreshButton).toBeEnabled();
  return {
    etag: response.headers().etag ?? '',
    dashboard: await response.json() as DashboardResponse,
  };
}

function assertDashboardContract(
  evidence: DashboardEvidence,
  manifest: ExpectedManifest,
) {
  const dashboard = evidence.dashboard;
  expect(evidence.etag).toMatch(/^"push-dashboard-[0-9a-f]{32}"$/);
  expect(dashboard.snapshotToken.length).toBeGreaterThan(40);
  expect(dashboard.registeredMetricCount)
    .toBe(manifest.snapshotContract.registeredMetricCount);
  expect(dashboard.metrics).toHaveLength(
    manifest.snapshotContract.registeredMetricCount,
  );
  expect(dashboard.totalPopulation)
    .toBe(manifest.snapshotContract.totalPopulation);
  expect(dashboard.filteredPopulation)
    .toBe(manifest.snapshotContract.totalPopulation);
  expect(dashboard.configFingerprint).toMatch(/^[0-9a-f]{64}$/);
  expect(dashboard.metrics.every(metric => (
    metric.configFingerprint === dashboard.configFingerprint
  ))).toBe(true);
  expect(dashboard.isCurrent).toBe(true);
  expect(new Set(dashboard.metrics.map(metric => metric.metricKey)).size)
    .toBe(dashboard.metrics.length);
  expect(dashboard.metrics.map(metric => metric.metricKey))
    .toEqual(manifest.metricCatalog.map(metric => metric.metricKey));

  for (const contract of manifest.metricCatalog) {
    const metric = requireMetric(dashboard, contract.metricKey);
    expect(metric.valueType, contract.metricKey).toBe(contract.valueType);
    expect(metric.denominatorCode, contract.metricKey)
      .toBe(contract.denominatorCode);
    expect(metric.status, contract.metricKey).toBe(contract.expectedStatus);
    expect(metric.reasonCode, contract.metricKey)
      .toBe(contract.expectedReasonCode);
    for (const field of contract.payloadFields) {
      expect(
        Object.prototype.hasOwnProperty.call(metric, field),
        `${contract.metricKey}.${field}`,
      ).toBe(true);
    }
  }

  for (const [metricKey, expected] of Object.entries(
    manifest.knownExactInitialValues,
  )) {
    expect(requireMetric(dashboard, metricKey)).toMatchObject(expected);
  }
  expect(requireMetric(dashboard, 'ready_rows').value as number
    + (requireMetric(dashboard, 'review_rows').value as number)
    + (requireMetric(dashboard, 'blocked_rows').value as number))
    .toBe(manifest.snapshotContract.totalPopulation);
  assertPrivacySafe(
    JSON.stringify(dashboard),
    manifest.privacyContract.forbiddenRawValues,
  );
}

async function assertProductMetricUi(
  page: Page,
  dashboard: DashboardResponse,
  manifest: ExpectedManifest,
) {
  const productDashboard = page.locator(
    'section[aria-labelledby="push-metrics-title"]',
  );
  await expect(productDashboard.getByText(
    `Покрытие: ${manifest.snapshotContract.registeredMetricCount}/`
      + manifest.snapshotContract.registeredMetricCount,
    { exact: false },
  )).toBeVisible();
  await expect(productDashboard.locator('[data-push-hard-gate-banner]'))
    .toBeVisible();
  const registry = productDashboard.getByText(
    `Все ключи метрик (${manifest.snapshotContract.registeredMetricCount})`,
  );
  await registry.click();
  const registryTable = productDashboard.getByRole('table', {
    name: 'Полный реестр продуктовых метрик текущего снимка',
  });
  await expect(registryTable.getByRole('row')).toHaveCount(
    manifest.snapshotContract.registeredMetricCount + 1,
  );

  const chartMetrics = manifest.metricCatalog.filter(contract => {
    const metric = requireMetric(dashboard, contract.metricKey);
    return contract.presentation === 'CHART'
      && (metric.status === 'AVAILABLE' || metric.status === 'PARTIAL')
      && Array.isArray(metric.buckets)
      && metric.buckets.length > 0;
  });
  await expect(productDashboard.getByRole('img')).toHaveCount(
    chartMetrics.length,
  );
  for (const contract of chartMetrics) {
    const metric = requireMetric(dashboard, contract.metricKey);
    const chart = productDashboard.locator('article', {
      has: page.locator('code', {
        hasText: contract.metricKey,
      }),
    });
    await expect(chart).toBeVisible();
    await chart.locator('summary').click();
    const table = chart.getByRole('table');
    await expect(table.locator('tbody tr')).toHaveCount(
      (metric.buckets as unknown[]).length,
    );
  }
  await expect(productDashboard.getByText(
    /p10 .*p50 .*p90/,
  )).toBeVisible();
  await expect(productDashboard.getByRole('table', {
    name: 'Недоступные, пустые и частичные продуктовые метрики',
  })).toBeVisible();
  const bodyText = (await productDashboard.innerText()).toLowerCase();
  for (const forbidden of manifest.uiContract.forbiddenVisualizationKinds) {
    const escapedKind = forbidden.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const standaloneKind = new RegExp(
      `(?:^|[^\\p{L}\\p{N}])${escapedKind}(?:$|[^\\p{L}\\p{N}])`,
      'u',
    );
    expect(bodyText).not.toMatch(standaloneKind);
  }
}

function assertExpectedReviewChanges(
  initial: DashboardResponse,
  postReview: DashboardResponse,
  state: ExactState,
) {
  for (const metricKey of state.expectedChangedMetricKeys ?? []) {
    expect(
      canonicalMetric(requireMetric(postReview, metricKey), metricKey),
      `${metricKey} must change after BLOCK_ROW`,
    ).not.toEqual(
      canonicalMetric(requireMetric(initial, metricKey), metricKey),
    );
  }
  for (const metricKey of state.expectedInvariantMetricKeys ?? []) {
    expect(
      canonicalMetric(requireMetric(postReview, metricKey), metricKey),
      `${metricKey} must remain invariant after BLOCK_ROW`,
    ).toEqual(
      canonicalMetric(requireMetric(initial, metricKey), metricKey),
    );
  }
}

async function attachExactStateCandidate(
  testInfo: TestInfo,
  name: string,
  evidence: DashboardEvidence,
  state: ExactState,
  manifest: ExpectedManifest,
) {
  const liveSemanticVariantMetricKeys = new Set(
    manifest.stateHashContract.liveSemanticVariantMetricKeys,
  );
  const stableMetrics = evidence.dashboard.metrics
    .filter(metric => !liveSemanticVariantMetricKeys.has(metric.metricKey))
    .map(metric => (
      canonicalMetric(metric, metric.metricKey)
    ));
  const stableMetricsCanonicalSha256 = sha256(
    Buffer.from(JSON.stringify(stableMetrics)),
  );
  if (state.captureState === 'VERIFIED') {
    expect(stableMetricsCanonicalSha256)
      .toBe(state.stableMetricsCanonicalSha256);
    return;
  }
  testInfo.annotations.push({
    type: 'live-capture-pending',
    description: `${name}: promote attached exact metrics after review`,
  });
  await testInfo.attach(`dod-mvp-18-${name}-exact-metrics-candidate`, {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      schemaVersion: manifest.schemaVersion,
      state: name,
      snapshotTokenHash: sha256(evidence.dashboard.snapshotToken),
      etag: evidence.etag,
      runDecisionVersion: evidence.dashboard.runDecisionVersion,
      reviewCutoff: evidence.dashboard.reviewCutoff,
      dataWatermark: evidence.dashboard.dataWatermark,
      configFingerprint: evidence.dashboard.configFingerprint,
      filtersFingerprint: evidence.dashboard.filtersFingerprint,
      stableMetricsCanonicalSha256,
      stableMetrics,
      liveSemanticVariantMetrics: evidence.dashboard.metrics
        .filter(metric => liveSemanticVariantMetricKeys.has(metric.metricKey))
        .map(metric => canonicalMetric(metric, metric.metricKey)),
    }, null, 2)),
  });
}

function canonicalMetric(
  metric: MetricResult,
  metricKey: string,
): Record<string, unknown> {
  const contract = expectedManifest.metricCatalog.find(
    candidate => candidate.metricKey === metricKey,
  );
  if (!contract) throw new Error(`Unknown expected metric ${metricKey}`);
  const result: Record<string, unknown> = {
    metricKey: metric.metricKey,
    valueType: metric.valueType,
    status: metric.status,
    totalPopulation: metric.totalPopulation,
    eligiblePopulation: metric.eligiblePopulation,
    evaluatedPopulation: metric.evaluatedPopulation,
    denominatorCode: metric.denominatorCode,
    reasonCounts: metric.reasonCounts,
    reasonCode: metric.reasonCode,
  };
  for (const field of contract.payloadFields) {
    const value = metric[field];
    result[field] = field === 'tableUrl' && typeof value === 'string'
      ? value.replace(
          /\/push-evaluations\/[0-9a-f-]{36}\//i,
          '/push-evaluations/{runId}/',
        )
      : value;
  }
  return result;
}

function requireMetric(
  dashboard: DashboardResponse,
  metricKey: string,
): MetricResult {
  const metric = dashboard.metrics.find(
    candidate => candidate.metricKey === metricKey,
  );
  if (!metric) throw new Error(`Dashboard is missing metric ${metricKey}`);
  return metric;
}

function observeDiagnostics(page: Page): string[] {
  const diagnostics: string[] = [];
  let authenticated = false;
  page.on('console', message => {
    if (message.type() !== 'error' && message.type() !== 'warning') return;
    if (message.text().startsWith('Failed to load resource:')) return;
    diagnostics.push(`[console:${message.type()}] ${message.text()}`);
  });
  page.on('pageerror', error => {
    diagnostics.push(`[pageerror] ${error.message}`);
  });
  page.on('requestfailed', request => {
    if (request.failure()?.errorText === 'net::ERR_ABORTED') return;
    diagnostics.push(
      `[requestfailed] ${request.method()} ${request.url()} `
      + `${request.failure()?.errorText ?? ''}`,
    );
  });
  page.on('response', response => {
    const url = new URL(response.url());
    if (
      !authenticated
      && response.status() === 200
      && url.pathname === '/api/v1/auth/login'
    ) {
      authenticated = true;
    }
    const anonymousProbe = !authenticated
      && response.status() === 401
      && url.pathname === '/api/v1/auth/me';
    if (response.status() >= 400 && !anonymousProbe) {
      diagnostics.push(
        `[http:${response.status()}] `
        + `${response.request().method()} ${url.pathname}`,
      );
    }
  });
  return diagnostics;
}

function isDashboardResponse(response: Response, runId: string): boolean {
  return response.status() === 200
    && response.request().method() === 'GET'
    && new URL(response.url()).pathname ===
      `/api/v1/push-evaluations/${runId}/dashboard`;
}

function isRowsResponse(response: Response, runId: string): boolean {
  return response.status() === 200
    && response.request().method() === 'GET'
    && new URL(response.url()).pathname ===
      `/api/v1/push-evaluations/${runId}/rows`;
}

const dashboardRequestCounts = new WeakMap<Page, number>();

function dashboardRequests(page: Page): number {
  if (!dashboardRequestCounts.has(page)) {
    dashboardRequestCounts.set(page, 0);
    page.on('request', request => {
      if (/\/api\/v1\/push-evaluations\/[0-9a-f-]{36}\/dashboard$/i
        .test(new URL(request.url()).pathname)) {
        dashboardRequestCounts.set(
          page,
          (dashboardRequestCounts.get(page) ?? 0) + 1,
        );
      }
    });
  }
  return dashboardRequestCounts.get(page) ?? 0;
}

function assertPrivacySafe(value: string, forbiddenValues: string[]) {
  for (const forbidden of forbiddenValues) {
    expect(value).not.toContain(forbidden);
  }
}

function evidenceSummary(
  evidence: DashboardEvidence | null,
): Record<string, unknown> | null {
  if (!evidence) return null;
  return {
    etag: evidence.etag,
    snapshotTokenHash: sha256(evidence.dashboard.snapshotToken),
    runId: evidence.dashboard.runId,
    runDecisionVersion: evidence.dashboard.runDecisionVersion,
    reviewCutoff: evidence.dashboard.reviewCutoff,
    dataWatermark: evidence.dashboard.dataWatermark,
    configFingerprint: evidence.dashboard.configFingerprint,
    filtersFingerprint: evidence.dashboard.filtersFingerprint,
    registeredMetricCount: evidence.dashboard.registeredMetricCount,
    filteredPopulation: evidence.dashboard.filteredPopulation,
  };
}

function sha256(value: string | Buffer): string {
  return createHash('sha256').update(value).digest('hex');
}
