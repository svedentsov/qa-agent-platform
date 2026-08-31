import { mkdirSync } from 'node:fs';
import { resolve } from 'node:path';
import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const projectId = 'f08d46b7-e519-49f2-8c91-5ab16e066f35';
const headers = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const runs = [
  {
    runId: 'transition-run-baseline',
    sourceFilename: 'push-baseline-2026-08-20.csv',
    totalRows: 67,
    totalScore: 98.6,
    verdict: 'REVIEW',
    completedAt: '2026-08-20T09:00:00.000Z',
    configFingerprint: 'transition-config-v4',
    populationFingerprint: 'transition-population-v2',
    segment: 'SEG-09',
  },
  {
    runId: 'transition-run-nearer-incompatible',
    sourceFilename: 'push-expanded-2026-08-23.csv',
    totalRows: 174,
    totalScore: 98.9,
    verdict: 'REVIEW',
    completedAt: '2026-08-23T09:00:00.000Z',
    configFingerprint: 'transition-config-v4',
    populationFingerprint: 'transition-population-expanded',
    segment: 'SEG-09',
  },
  {
    runId: 'transition-run-candidate',
    sourceFilename: 'push-candidate-2026-08-25.csv',
    totalRows: 67,
    totalScore: 99.5,
    verdict: 'REVIEW',
    completedAt: '2026-08-25T09:00:00.000Z',
    configFingerprint: 'transition-config-v4',
    populationFingerprint: 'transition-population-v2',
    segment: 'SEG-09',
  },
  {
    runId: 'transition-run-holdout-seed',
    sourceFilename: 'push-holdout-2026-08-26.csv',
    totalRows: 20,
    totalScore: 97.7,
    verdict: 'REVIEW',
    completedAt: '2026-08-26T09:00:00.000Z',
    configFingerprint: 'transition-holdout-config-0',
    populationFingerprint: 'transition-population-holdout',
    segment: 'SEG-10',
  },
  ...Array.from({ length: 9 }, (_, index) => ({
    runId: `transition-run-holdout-${index + 1}`,
    sourceFilename: `push-holdout-${index + 1}.csv`,
    totalRows: 20,
    totalScore: 97.8 + index / 10,
    verdict: 'REVIEW',
    completedAt: new Date(Date.UTC(2026, 7, 27 + index, 9)).toISOString(),
    configFingerprint: `transition-holdout-config-${index + 1}`,
    populationFingerprint: 'transition-population-holdout',
    segment: `SEG-${11 + index}`,
  })),
].map((run, index) => ({
  ...run,
  sourceSha256: `transition-sha-${index}`,
  sourceState: 'AVAILABLE',
  status: 'COMPLETED',
  progress: 100,
  processedRows: run.totalRows,
  completedChecks: index === 0 ? 80 : 82,
  totalChecks: 82,
  inputTokens: 0,
  outputTokens: 0,
  totalTokens: 0,
  llmCallCount: 0,
  llmAverageLatencyMillis: 0,
  llmTimingCallCount: 0,
  llmAverageInputProcessingMillis: null,
  llmAverageOutputProcessingMillis: null,
  llmAverageInputTokensPerSecond: null,
  llmAverageOutputTokensPerSecond: null,
  llmLifecycleTimingCallCount: 0,
  llmAverageProviderTotalMillis: null,
  llmAverageProviderLoadMillis: null,
  llmMaximumProviderLoadMillis: null,
  llmAverageEffectiveInputMillis: null,
  llmAverageWarmInputMillis: null,
  llmEffectiveInputTokensPerSecond: null,
  llmWarmInputTokensPerSecond: null,
  durationMillis: 120_000,
  runType: 'FULL_RESCORE',
  createdAt: run.completedAt,
  startedAt: run.completedAt,
  updatedAt: run.completedAt,
  statusUrl: `/api/v1/push-evaluations/${run.runId}`,
  resultUrl: `/api/v1/push-evaluations/${run.runId}`,
}));

const metric = (
  value: number,
  population: number,
  configFingerprint = 'transition-config-v4',
  populationFingerprint = 'transition-population-v2',
) => ({
  schemaVersion: 'push-quality-metric-v1',
  metricKey: 'batch_quality_score',
  definitionVersion: '1',
  valueType: 'DECIMAL',
  grain: 'RUN',
  unit: 'PERCENT',
  status: 'AVAILABLE',
  totalPopulation: population,
  eligiblePopulation: population,
  evaluatedPopulation: population,
  denominatorCode: 'ROWS',
  roundingMode: 'HALF_UP',
  precision: 2,
  reasonCounts: {},
  reasonCode: null,
  configFingerprint,
  populationFingerprint,
  value,
});

const metricForRun = (run: (typeof runs)[number], value = run.totalScore) => metric(
  value,
  run.totalRows,
  run.configFingerprint,
  run.populationFingerprint,
);

const trendValues: Record<string, number[]> = {
  near_duplicate_rate: [0.872, 0.903, 0.9403, 0.918, 0.889, 0.926, 0.951, 0.934, 0.907, 0.919, 0.948, 0.932, 0.921],
  exact_duplicate_rate: [0.008, 0.004, 0, 0.003, 0.006, 0.002, 0.004, 0.001, 0, 0.003, 0.002, 0.004, 0],
  effective_variant_count: [31.4, 27.8, 18.31, 25.2, 29.7, 22.4, 20.8, 18.9, 23.6, 26.1, 24.7, 20.2, 19.4],
  top_cluster_share: [0.184, 0.161, 0.1045, 0.151, 0.193, 0.176, 0.142, 0.129, 0.158, 0.169, 0.147, 0.133, 0.121],
};

const trendMetricForRun = (
  run: (typeof runs)[number],
  metricKey: string,
  index: number,
) => {
  if (metricKey === 'batch_quality_score') return metricForRun(run);
  const value = trendValues[metricKey]?.[index] ?? null;
  const rate = metricKey !== 'effective_variant_count';
  return {
    ...metricForRun(run, value ?? 0),
    metricKey,
    valueType: rate ? 'RATE' : 'DECIMAL',
    unit: rate ? 'RATIO' : 'COUNT',
    status: value === null ? 'N/A' : 'AVAILABLE',
    value,
  };
};

const evaluatorSummaryItem = (
  evaluatorCode: string,
  evaluatorName: string,
  familyCode: string,
  averageScore: number,
  missingRows = 0,
) => ({
  evaluatorCode,
  evaluatorName,
  evaluatorDescription: null,
  familyCode,
  scoreGroupId: familyCode,
  expectedRows: 67,
  observedRows: 67 - missingRows,
  scoredRows: 67 - missingRows,
  notApplicableRows: 0,
  failedRows: 0,
  missingRows,
  coveragePercent: ((67 - missingRows) / 67) * 100,
  averageScore,
  inputTokens: 0,
  outputTokens: 0,
  processingDurationMillis: 28_000,
  status: missingRows > 0 ? 'PARTIAL' : 'COMPLETED',
});

async function installMocks(
  page: Page,
  options: {
    compareFailure?: boolean;
    incompatibleDelta?: number;
    omitScoreMetric?: boolean;
  } = {},
): Promise<void> {
  await page.route('**/api/v1/**', async route => {
    const requestUrl = new URL(route.request().url());
    const { pathname } = requestUrl;

    if (pathname === '/api/v1/push-quality/projects') {
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify([{ id: projectId, name: 'Демонстрационный проект' }]),
      });
      return;
    }

    if (pathname === `/api/v1/projects/${projectId}/push-evaluations`) {
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          projectId,
          page: 0,
          size: 100,
          totalItems: runs.length,
          totalPages: 1,
          items: [...runs].reverse(),
        }),
      });
      return;
    }

    if (pathname === `/api/v1/projects/${projectId}/push-evaluations/trends`) {
      const metricKey = requestUrl.searchParams.get('metricKey') ?? 'batch_quality_score';
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          projectId,
          metricKey,
          from: requestUrl.searchParams.get('from'),
          to: requestUrl.searchParams.get('to'),
          points: runs.map((run, index) => ({
            runId: run.runId,
            occurredAt: run.completedAt,
            comparabilityKey: `${run.configFingerprint}:${run.populationFingerprint}`,
            configFingerprint: run.configFingerprint,
            populationFingerprint: run.populationFingerprint,
            segment: run.segment,
            metric: trendMetricForRun(run, metricKey, index),
          })),
        }),
      });
      return;
    }

    if (pathname === `/api/v1/projects/${projectId}/push-evaluations/compare`) {
      if (options.compareFailure) {
        await route.fulfill({
          status: 503,
          headers,
          body: JSON.stringify({ code: 'COMPARE_UNAVAILABLE' }),
        });
        return;
      }
      const baselineRunId = requestUrl.searchParams.get('baselineRunId');
      const candidateRunId = requestUrl.searchParams.get('candidateRunId');
      const baseline = runs.find(run => run.runId === baselineRunId);
      const candidate = runs.find(run => run.runId === candidateRunId);
      if (!baseline || !candidate) {
        await route.fulfill({
          status: 404,
          headers,
          body: JSON.stringify({ code: 'RUN_NOT_FOUND' }),
        });
        return;
      }
      const compatible = baseline.totalRows === candidate.totalRows
        && baseline.configFingerprint === candidate.configFingerprint;
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          projectId,
          baselineRunId: baseline.runId,
          candidateRunId: candidate.runId,
          populationCompatibilityStatus: compatible ? 'COMPATIBLE' : 'DIFFERENT',
          populationReasons: compatible ? [] : ['TOTAL_POPULATION_DIFFERS'],
          metrics: [
            ...(!options.omitScoreMetric ? [
            {
              metricKey: 'batch_quality_score',
              comparabilityStatus: compatible ? 'COMPARABLE' : 'INCOMPATIBLE',
              reasons: compatible ? [] : ['POPULATION_SIZE_MISMATCH'],
              baseline: metricForRun(baseline),
              candidate: metricForRun(candidate),
              delta: compatible
                ? candidate.totalScore - baseline.totalScore
                : options.incompatibleDelta ?? null,
            },
            ] : []),
            {
              metricKey: 'execution_completeness',
              comparabilityStatus: compatible ? 'COMPARABLE' : 'INCOMPATIBLE',
              reasons: compatible ? [] : ['POPULATION_SIZE_MISMATCH'],
              baseline: metricForRun(baseline, 97.6),
              candidate: metricForRun(candidate, 100),
              delta: compatible ? 2.4 : null,
            },
          ],
        }),
      });
      return;
    }

    const summaryMatch = pathname.match(
      /^\/api\/v1\/push-evaluations\/([^/]+)\/evaluator-results\/summary$/,
    );
    if (summaryMatch) {
      const runIndex = Math.max(0, runs.findIndex(run => run.runId === summaryMatch[1]));
      const drift = ((runIndex % 5) - 2) * 0.012;
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          runId: summaryMatch[1],
          totalRows: 67,
          totalEvaluators: 6,
          items: [
            evaluatorSummaryItem('PUSH_STRUCTURE', 'Структура сообщения', 'LENGTH', 0.91 + drift),
            evaluatorSummaryItem('PUSH_CLARITY', 'Ясность формулировки', 'STYLE', 0.95 - drift / 2),
            evaluatorSummaryItem('PUSH_APPEARANCE', 'Оформление сообщения', 'FORMAT', 0.89 + drift, runIndex % 4 === 0 ? 1 : 0),
            evaluatorSummaryItem('PUSH_CONTEXT', 'Контекст и данные', 'NUMBERS', 0.87 - drift),
            evaluatorSummaryItem('PUSH_MARKETING', 'Маркетинг и бренд', 'BRAND', 0.93 + drift / 2),
            evaluatorSummaryItem('PUSH_ETHICS', 'Этика и риски', 'ETHICS', 0.98 - drift / 3),
          ],
        }),
      });
      return;
    }

    if (/\/api\/v1\/push-evaluations\/[^/]+\/score-explanation$/.test(pathname)) {
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          contractVersion: 'push-score-explanation-v2',
          numericScore: {
            groups: [
              { groupId: 'LANGUAGE', label: 'Язык и стиль' },
              { groupId: 'APPEARANCE', label: 'Оформление' },
            ],
          },
        }),
      });
      return;
    }

    await route.fulfill({
      status: 404,
      headers,
      body: JSON.stringify({ code: 'TRANSITIONS_E2E_ROUTE_NOT_MOCKED', path: pathname }),
    });
  });
  await page.route('**/api/tms/**', route => route.fulfill({
    status: 200,
    headers,
    body: '[]',
  }));
  await installAuthenticatedSessionMock(page);
}

async function expectNoPageOverflow(page: Page): Promise<void> {
  const dimensions = await page.evaluate(() => ({
    viewport: document.documentElement.clientWidth,
    document: document.documentElement.scrollWidth,
    surfaceClient: document.querySelector<HTMLElement>(
      '[data-quality-transitions]',
    )?.clientWidth ?? 0,
    surfaceScroll: document.querySelector<HTMLElement>(
      '[data-quality-transitions]',
    )?.scrollWidth ?? 0,
  }));
  expect(dimensions.document).toBeLessThanOrEqual(dimensions.viewport + 1);
  expect(dimensions.surfaceScroll).toBeLessThanOrEqual(dimensions.surfaceClient + 1);
}

test.describe('Push Quality baseline-to-candidate transition matrix', () => {
  test.setTimeout(60_000);

  for (const viewport of [
    { label: 'desktop', width: 1440, height: 900 },
    { label: 'mobile', width: 390, height: 844 },
  ] as const) {
    test(`${viewport.label} keeps matching, impact and evidence usable`, async ({ page }) => {
      await installMocks(page);
      await page.setViewportSize(viewport);
      await page.goto(
        `/ai-agent-testing/push-quality/transitions?projectId=${projectId}`,
        { waitUntil: 'domcontentloaded' },
      );

      await expect(page).toHaveURL(new RegExp(
        `baseline=${runs[0].runId}.*candidate=${runs[2].runId}`,
      ));

      await expect(page.getByRole('heading', {
        level: 1,
        name: 'Матрица переходов baseline → candidate',
      })).toBeVisible();
      if (viewport.width <= 760) {
        const closeProjectList = page.getByRole('button', { name: 'Скрыть список проектов' });
        if (await closeProjectList.isVisible()) await closeProjectList.click();
      }

      await expect(page.getByLabel('Сводка выбранной пары')
        .getByText('COMPATIBLE', { exact: true })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Тренды по прогонам' })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Near-duplicate rate' })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Exact-duplicate rate' })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Effective variants' })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Top-cluster share' })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'UI-макрогруппа × run' })).toBeVisible();
      await expect(page.getByRole('heading', {
        name: 'System verdict: baseline × candidate',
      })).toBeVisible();
      const trendsBox = await page.getByRole('heading', { name: 'Тренды по прогонам' }).boundingBox();
      const matrixHeadingBox = await page.getByRole('heading', {
        name: 'System verdict: baseline × candidate',
      }).boundingBox();
      expect(matrixHeadingBox?.y).toBeGreaterThan(trendsBox?.y ?? 0);
      await expect(page.getByText('Только в baseline', { exact: true })).toBeVisible();
      await expect(page.getByText('Только в candidate', { exact: true })).toBeVisible();
      await expect(page.getByText('Не сопоставлено', { exact: true })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Изменение пары' })).toBeVisible();

      if (process.env.IMPECCABLE_CAPTURE === '1') {
        const outputDirectory = resolve(
          process.cwd(),
          '../../../../.impeccable/review/transitions',
        );
        mkdirSync(outputDirectory, { recursive: true });
        await page.evaluate(() => {
          window.scrollTo({ top: 0, behavior: 'auto' });
          document.querySelector<HTMLElement>('[data-quality-transitions]')
            ?.scrollTo({ top: 0, behavior: 'auto' });
        });
        await page.screenshot({
          path: resolve(outputDirectory, `${viewport.label}.png`),
          animations: 'disabled',
        });
      }

      const timelineToggle = page.getByRole('button', { name: 'Показать', exact: true });
      await expect(timelineToggle).toHaveAttribute('aria-expanded', 'false');
      await timelineToggle.click();
      await expect(page.getByLabel('Лента завершённых прогонов')).toBeVisible();
      await page.getByRole('button', { name: 'Свернуть', exact: true }).click();

      const baselineCombobox = page.getByRole('combobox', {
        name: 'Baseline full batch audit',
      });
      await page.mouse.move(0, 0);
      await baselineCombobox.focus();
      await baselineCombobox.press('Escape');
      await baselineCombobox.press('ArrowDown');
      await expect(baselineCombobox).toHaveAttribute('aria-activedescendant', /-0$/);
      await baselineCombobox.press('Escape');

      const systemTab = page.getByRole('tab', { name: 'System verdict' });
      await systemTab.press('End');
      await expect(page.getByRole('tab', { name: 'Evaluator outcome' }))
        .toHaveAttribute('aria-selected', 'true');
      await page.getByRole('tab', { name: 'Evaluator outcome' }).press('Home');
      await expect(systemTab).toHaveAttribute('aria-selected', 'true');

      const improvedCell = page.getByRole('button', {
        name: /REVIEW → PASS: 1 строк/,
      });
      await expect(improvedCell).toBeVisible();
      if (viewport.width <= 760) {
        const directionFontSize = await improvedCell.locator('span').first().evaluate(
          element => getComputedStyle(element).fontSize,
        );
        expect(directionFontSize).toBe('10px');
      }
      await improvedCell.click();
      await expect(page.getByRole('heading', { name: 'REVIEW → PASS' })).toBeVisible();

      const stableRow = page.getByRole('button', { name: /lin_demo_/ }).first();
      await expect(stableRow).toBeVisible();
      await stableRow.click();
      await expect(page.getByText('System score immutable.')).toBeVisible();
      await expect(page.getByText('Основная идея сохранена', { exact: false })).toBeVisible();

      if (process.env.IMPECCABLE_CAPTURE === '1') {
        const outputDirectory = resolve(
          process.cwd(),
          '../../../../.impeccable/review/transitions',
        );
        await page.screenshot({
          path: resolve(outputDirectory, `${viewport.label}-detail.png`),
          animations: 'disabled',
        });
      }

      await page.getByRole('tab', { name: 'Evaluator outcome' }).click();
      await expect(page.getByRole('heading', {
        name: 'Row-result outcome: baseline × candidate',
      })).toBeVisible();
      await expect(page.getByText(/evaluator-summary statuses в матрицу не входят/)).toBeVisible();

      await expectNoPageOverflow(page);
      const axe = await new AxeBuilder({ page }).analyze();
      expect(axe.violations.filter(violation => (
        violation.impact === 'critical' || violation.impact === 'serious'
      ))).toEqual([]);
    });
  }

  test('suppresses the matrix when the selected mode has no metric contract', async ({ page }) => {
    await installMocks(page, { omitScoreMetric: true });
    await page.goto(
      `/ai-agent-testing/push-quality/transitions?projectId=${projectId}`
        + `&baseline=${runs[0].runId}&candidate=${runs[2].runId}`,
      { waitUntil: 'domcontentloaded' },
    );

    await expect(page.getByText('DIFFERENT / INCOMPATIBLE', { exact: true })).toBeVisible();
    await expect(page.getByRole('heading', {
      name: 'Переходы для этой пары не рассчитываются',
    })).toBeVisible();
    await expect(page.getByRole('heading', {
      name: 'System verdict: baseline × candidate',
    })).toHaveCount(0);
    await expect(page.getByText(/^net [−+0]/)).toHaveCount(0);
  });

  test('keeps the matrix closed when compare API is unavailable', async ({ page }) => {
    await installMocks(page, { compareFailure: true });
    await page.goto(
      `/ai-agent-testing/push-quality/transitions?projectId=${projectId}`,
      { waitUntil: 'domcontentloaded' },
    );

    await expect(page.getByText('Не удалось подобрать совместимую пару', {
      exact: true,
    })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Повторить подбор' })).toBeVisible();
    await expect(page.getByRole('heading', {
      name: 'System verdict: baseline × candidate',
    })).toHaveCount(0);
  });

  test('suppresses a signed delta from an incompatible server payload', async ({ page }) => {
    await installMocks(page, { incompatibleDelta: 42.5 });
    await page.goto(
      `/ai-agent-testing/push-quality/transitions?projectId=${projectId}`
        + `&baseline=${runs[1].runId}&candidate=${runs[2].runId}`,
      { waitUntil: 'domcontentloaded' },
    );

    await expect(page.getByText('DIFFERENT / INCOMPATIBLE', { exact: true })).toBeVisible();
    const delta = page.getByRole('group', {
      name: 'Изменение candidate относительно baseline',
    });
    await expect(delta.getByText('—', { exact: true })).toBeVisible();
    await expect(delta.getByText('+42,5 п.п.', { exact: true })).toHaveCount(0);
    await expect(page.getByRole('heading', {
      name: 'System verdict: baseline × candidate',
    })).toHaveCount(0);
  });
});
