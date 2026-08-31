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

const scores = [
  98.1, 97.8, 97.6, 97.3, 97.1, 97.4, 97.9, 98.2,
  98.4, 98.6, 98.8, 99.0, 99.2, 99.4, 99.6, 98.3,
  98.2, 98.3, 98.5, 98.7, 99.5, 98.4, 98.6, 98.8,
];

const completedRuns = scores.map((score, index) => {
  const occurredAt = new Date(Date.UTC(2026, 5, 15 + index * 3, 9, 0, 0)).toISOString();
  const runId = `stability-run-${String(index + 1).padStart(2, '0')}`;
  return {
    runId,
    sourceSha256: `sha-${index + 1}`,
    sourceFilename: `push-audit-${index + 1}.csv`,
    sourceState: 'AVAILABLE',
    status: 'COMPLETED',
    progress: 100,
    totalRows: 67,
    processedRows: 67,
    completedChecks: index % 7 === 0 ? 80 : 82,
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
    totalScore: score,
    verdict: index % 6 === 0 ? 'REVIEW' : 'PASS',
    runType: index === 5 ? 'INITIAL' : 'FULL_RESCORE',
    createdAt: occurredAt,
    startedAt: occurredAt,
    updatedAt: occurredAt,
    completedAt: occurredAt,
    statusUrl: `/api/v1/push-evaluations/${runId}`,
    resultUrl: `/api/v1/push-evaluations/${runId}`,
  };
});

const failedRun = {
  ...completedRuns.at(-1)!,
  runId: 'stability-run-failed',
  sourceFilename: 'push-audit-failed.csv',
  status: 'FAILED',
  progress: 36,
  processedRows: 24,
  completedChecks: 19,
  totalScore: null,
  verdict: null,
  completedAt: null,
  createdAt: '2026-08-25T09:00:00.000Z',
  startedAt: '2026-08-25T09:00:00.000Z',
  updatedAt: '2026-08-25T09:04:00.000Z',
};

const metric = (score: number, index: number) => ({
  schemaVersion: 'push-quality-metric-v1',
  metricKey: 'batch_quality_score',
  definitionVersion: '1',
  valueType: 'DECIMAL',
  grain: 'RUN',
  unit: 'PERCENT',
  status: 'AVAILABLE',
  totalPopulation: 67,
  eligiblePopulation: 67,
  evaluatedPopulation: index % 5 === 0 ? 66 : 67,
  denominatorCode: 'ROWS',
  roundingMode: 'HALF_UP',
  precision: 2,
  reasonCounts: {},
  reasonCode: null,
  configFingerprint: index < 8 ? 'config-v1' : index < 16 ? 'config-v2' : 'config-v3',
  populationFingerprint: 'population-stable',
  value: score,
});

async function installMocks(page: Page): Promise<void> {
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

    if (pathname === `/api/v1/projects/${projectId}/push-evaluations/trends`) {
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          projectId,
          metricKey: 'batch_quality_score',
          from: requestUrl.searchParams.get('from'),
          to: requestUrl.searchParams.get('to'),
          points: completedRuns.map((run, index) => ({
            runId: run.runId,
            occurredAt: run.completedAt,
            comparabilityKey: 'comparable-demo',
            configFingerprint: metric(run.totalScore!, index).configFingerprint,
            populationFingerprint: 'population-stable',
            segment: 'SEG-04',
            metric: metric(run.totalScore!, index),
          })),
        }),
      });
      return;
    }

    if (pathname === `/api/v1/projects/${projectId}/push-evaluations`) {
      const items = [failedRun, ...completedRuns].reverse();
      await route.fulfill({
        status: 200,
        headers,
        body: JSON.stringify({
          projectId,
          page: 0,
          size: 100,
          totalItems: items.length,
          totalPages: 1,
          items,
        }),
      });
      return;
    }

    const summaryMatch = pathname.match(
      /^\/api\/v1\/push-evaluations\/([^/]+)\/evaluator-results\/summary$/,
    );
    if (summaryMatch) {
      const run = completedRuns.find(candidate => candidate.runId === summaryMatch[1]);
      const runIndex = Math.max(0, completedRuns.findIndex(candidate => candidate.runId === summaryMatch[1]));
      const scoredRows = runIndex % 5 === 0 ? 66 : 67;
      await route.fulfill({
        status: run ? 200 : 404,
        headers,
        body: JSON.stringify(run ? {
          runId: run.runId,
          totalRows: 67,
          totalEvaluators: 1,
          items: [{
            evaluatorCode: 'PUSH_QUALITY_DEMO',
            evaluatorName: 'Демонстрационная проверка',
            evaluatorDescription: null,
            familyCode: 'LANGUAGE',
            scoreGroupId: 'LANGUAGE',
            expectedRows: 67,
            observedRows: scoredRows,
            scoredRows,
            notApplicableRows: 0,
            failedRows: 0,
            missingRows: 67 - scoredRows,
            coveragePercent: (scoredRows / 67) * 100,
            averageScore: run.totalScore,
            inputTokens: 0,
            outputTokens: 0,
            processingDurationMillis: 30_000,
            status: scoredRows === 67 ? 'COMPLETED' : 'PARTIAL',
          }],
        } : { code: 'RUN_NOT_FOUND' }),
      });
      return;
    }

    await route.fulfill({
      status: 404,
      headers,
      body: JSON.stringify({ code: 'STABILITY_E2E_ROUTE_NOT_MOCKED', path: pathname }),
    });
  });
  await page.route('**/api/tms/**', route => route.fulfill({
    status: 200,
    headers,
    body: '[]',
  }));
  await installAuthenticatedSessionMock(page);
}

async function expectNoHorizontalOverflow(page: Page): Promise<void> {
  const dimensions = await page.evaluate(() => ({
    viewport: document.documentElement.clientWidth,
    document: document.documentElement.scrollWidth,
    surfaceClient: document.querySelector<HTMLElement>(
      '[data-push-quality-stability]',
    )?.clientWidth ?? 0,
    surfaceScroll: document.querySelector<HTMLElement>(
      '[data-push-quality-stability]',
    )?.scrollWidth ?? 0,
  }));
  expect(dimensions.document).toBeLessThanOrEqual(dimensions.viewport + 1);
  expect(dimensions.surfaceScroll).toBeLessThanOrEqual(dimensions.surfaceClient + 1);
}

test.describe('Push Quality statistical stability map', () => {
  for (const viewport of [
    { label: 'desktop', width: 1440, height: 900 },
    { label: 'mobile', width: 390, height: 844 },
  ] as const) {
    test(`${viewport.label} keeps the SPC investigation flow usable`, async ({ page }) => {
      await installMocks(page);
      await page.setViewportSize(viewport);
      await page.goto(
        `/ai-agent-testing/push-quality/stability?projectId=${projectId}&windowDays=90`,
        { waitUntil: 'domcontentloaded' },
      );

      await expect(page.getByRole('heading', {
        level: 1,
        name: 'Статистическая карта стабильности процесса',
      })).toBeVisible();
      if (viewport.width <= 760) {
        const closeProjectList = page.getByRole('button', { name: 'Скрыть список проектов' });
        if (await closeProjectList.isVisible()) await closeProjectList.click();
      }
      await expect(page.getByText('Демонстрационная аналитика')).toBeVisible();
      await expect(page.getByText(/Порог профиля 99,20/)).toBeVisible();
      await expect(page.getByRole('heading', { name: 'I–MR контрольные карты' })).toBeVisible();
      await expect(page.getByRole('heading', { name: 'Сигналы для расследования' })).toBeVisible();
      await expect(page.getByText('Смена конфигурации')).toBeVisible();
      await expect(page.locator('[data-app-status-badge]:visible', { hasText: 'Высокая' }).first()).toBeVisible();
      const affectedRowsLink = page.locator('a:visible', { hasText: 'Affected rows' }).first();
      await expect(affectedRowsLink).toBeVisible();
      await expect(affectedRowsLink).toHaveAttribute('href', /#coverage-affected-rows$/);
      await expect(page.locator('a:visible', { hasText: 'Structured evidence' }).first()).toBeVisible();
      await expect(page.locator('dd:visible', { hasText: 'MR; Δ к MR̄' }).first()).toBeVisible();

      const metricSelect = page.getByLabel('Показатель');
      await expect(metricSelect.locator('option[value="ui-group"]')).toBeDisabled();
      await expect(metricSelect.locator('option[value="evaluator"]')).toBeDisabled();
      if (viewport.label === 'mobile') {
        const parameters = page.getByRole('button', { name: /Параметры/ });
        await expect(parameters).toBeVisible();
        await expect(page.locator('#stability-mobile-signal-inspector')).toBeVisible();
        await parameters.click();
        await expect(page.getByText(/Профиль \/ модель:/)).toBeVisible();
        await parameters.click();

        const eventTarget = page.locator('[aria-label*="FULL"][aria-pressed]').first();
        const eventBox = await eventTarget.boundingBox();
        expect(eventBox?.width ?? 0).toBeGreaterThanOrEqual(44);
        expect(eventBox?.height ?? 0).toBeGreaterThanOrEqual(44);
      } else {
        await expect(page.getByText(/Профиль \/ модель:/)).toBeVisible();
        for (const heading of ['Покрытие evaluator outcomes', 'Полнота выполнения']) {
          const box = await page.getByText(heading, { exact: true }).boundingBox();
          expect(box?.y ?? viewport.height).toBeLessThan(viewport.height);
        }
        const chartScrollerWidth = await page.getByLabel('Прокручиваемая I-chart').evaluate(
          element => ({ client: element.clientWidth, scroll: element.scrollWidth }),
        );
        expect(chartScrollerWidth.scroll).toBeLessThanOrEqual(chartScrollerWidth.client + 1);
        const labelsOverlap = await page.locator(
          'text[data-limit="ucl"], text[data-profile-target-label]',
        ).evaluateAll(labels => {
          const [ucl, target] = labels.map(label => label.getBoundingClientRect());
          if (!ucl || !target) return true;
          return ucl.left < target.right
            && ucl.right > target.left
            && ucl.top < target.bottom
            && ucl.bottom > target.top;
        });
        expect(labelsOverlap).toBe(false);
      }

      await expect(page.locator('[data-stability-signal-card] button[aria-pressed="true"]')).toHaveCount(1);

      const overlappingSignalContent = await page.locator(
        '[data-stability-signal-card]',
      ).evaluateAll(cards => cards.flatMap((card, index) => {
        const title = card.querySelector<HTMLElement>('[data-stability-signal-title]');
        const actions = card.querySelector<HTMLElement>('[data-stability-signal-actions]');
        if (!title || !actions) return [];
        const titleRect = title.getBoundingClientRect();
        const actionsRect = actions.getBoundingClientRect();
        return titleRect.bottom > actionsRect.top + 0.5
          ? [{ index, titleBottom: titleRect.bottom, actionsTop: actionsRect.top }]
          : [];
      }));
      expect(overlappingSignalContent).toEqual([]);

      await expectNoHorizontalOverflow(page);
      const axe = await new AxeBuilder({ page }).analyze();
      expect(axe.violations.filter(violation => (
        violation.impact === 'critical' || violation.impact === 'serious'
      ))).toEqual([]);

      if (process.env.IMPECCABLE_CAPTURE === '1') {
        const outputDirectory = resolve(
          process.cwd(),
          '../../../../.impeccable/review/stability',
        );
        mkdirSync(outputDirectory, { recursive: true });
        await page.screenshot({
          path: resolve(outputDirectory, `${viewport.label}.png`),
          animations: 'disabled',
        });
      }
    });
  }
});
