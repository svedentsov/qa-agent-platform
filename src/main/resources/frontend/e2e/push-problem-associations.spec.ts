import { expect, test, type Page } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import path from 'node:path';
import type {
  PushProblemAssociationEvaluator,
  PushProblemAssociationOccurrence,
  PushProblemAssociationPair,
  PushProblemAssociationOccurrencesResponse,
  PushProblemAssociationsResponse,
} from '../src/features/push-quality/pushQualityApiContract.generated';
import { installAuthenticatedSessionMock } from './fixtures/auth-session-mock';

const projectId = '92a32e7d-7dee-4da3-8607-db7f4279a28a';
const snapshotToken = 'a'.repeat(64);
const reviewDirectory = path.resolve(process.cwd(), '../../../../.impeccable/review');
const jsonHeaders = {
  'cache-control': 'no-store',
  'content-type': 'application/json; charset=utf-8',
};

const evaluatorDefinitions = [
  ['E101', 'Наркотики', 'SAFETY_ETHICS', '1.1', 'SAFETY'],
  ['E102', 'Оружие', 'SAFETY_ETHICS', '1.1', 'SAFETY'],
  ['E103', 'Азартные игры', 'SAFETY_ETHICS', '1.1', 'SAFETY'],
  ['E104', 'Суицид', 'SAFETY_ETHICS', '1.1', 'SAFETY'],
  ['E105', 'Жестокость', 'SAFETY_ETHICS', '1.1', 'SAFETY'],
  ['E201', 'Факты', 'ACCURACY_TRUST', '2.1', 'ACCURACY'],
  ['E202', 'Статистика', 'ACCURACY_TRUST', '2.1', 'ACCURACY'],
  ['E203', 'Цитаты', 'ACCURACY_TRUST', '2.1', 'ACCURACY'],
  ['E301', 'Читаемость', 'LANGUAGE_STYLE', '3.1', 'STYLE'],
] as const;

const evaluators: PushProblemAssociationEvaluator[] = evaluatorDefinitions.map(([
  evaluatorCode,
  evaluatorName,
  uiMacroGroupCode,
  scoreGroupId,
  familyCode,
], ordinal) => {
  const problemRows = 31 - ordinal;
  return {
    ordinal,
    evaluatorCode,
    evaluatorName,
    evaluatorDescription: `${evaluatorName}: демонстрационная проверка`,
    evaluatorVersion: 1,
    evaluatorFingerprint: `fingerprint-${evaluatorCode.toLowerCase()}`,
    familyCode,
    scoreGroupId,
    uiMacroGroupCode,
    eligibleRows: 67,
    problemRows,
    problemPrevalence: problemRows / 67,
  };
});

const pairs: PushProblemAssociationPair[] = evaluators.flatMap((left, leftOrdinal) => (
  evaluators.slice(leftOrdinal + 1).map((right, offset) => {
    const rightOrdinal = leftOrdinal + offset + 1;
    const base = Math.max(2, 20 - Math.abs(rightOrdinal - leftOrdinal) * 3 - leftOrdinal);
    const coAffectedRows = Math.min(base, left.problemRows, right.problemRows);
    const unionProblemRows = left.problemRows + right.problemRows - coAffectedRows;
    const supportRuns = Math.max(2, 8 - Math.abs(rightOrdinal - leftOrdinal));
    return {
      leftOrdinal,
      rightOrdinal,
      eligibleRows: 67,
      leftProblemRows: left.problemRows,
      rightProblemRows: right.problemRows,
      coAffectedRows,
      unionProblemRows,
      coProblemRate: coAffectedRows / 67,
      jaccard: coAffectedRows / unionProblemRows,
      lift: coAffectedRows * 67 / (left.problemRows * right.problemRows),
      supportRuns,
      latestOccurrenceAt: '2026-08-29T08:00:00Z',
      lowSupport: coAffectedRows < 10 || supportRuns < 3,
    };
  })
));

const rankedPairs = [...pairs]
  .sort((left, right) => (
    (right.jaccard ?? -1) - (left.jaccard ?? -1)
    || right.coAffectedRows - left.coAffectedRows
  ))
  .map((pair, index) => ({
    leftOrdinal: pair.leftOrdinal,
    rightOrdinal: pair.rightOrdinal,
    rank: index + 1,
  }));

const response: PushProblemAssociationsResponse = {
  contractVersion: 'push-evaluator-problem-associations-v1',
  projectId,
  snapshot: {
    token: snapshotToken,
    generatedAt: '2026-08-29T08:05:00Z',
    dataWatermark: '2026-08-29T08:00:00Z',
    expiresAt: '2026-08-29T08:20:00Z',
  },
  selection: {
    from: '2026-06-01T00:00:00Z',
    to: '2026-08-29T08:05:00Z',
    segmentId: 'segment-mobile-push',
    profileId: null,
    source: null,
    runTypes: ['INITIAL', 'FULL_RESCORE'],
    rowVerdicts: [],
    minimumSupportRows: 10,
    minimumSupportRuns: 3,
    includeLowSupport: true,
  },
  population: {
    foundRuns: 16,
    includedRuns: 16,
    excludedRuns: 0,
    rowObservations: 67,
    observedResults: 603,
    eligibleResults: 603,
    expectedResults: 603,
    evaluatorCount: evaluators.length,
  },
  comparability: {
    status: 'COMPARABLE',
    segmentId: 'segment-mobile-push',
    configurationFingerprint: 'configuration-fingerprint-v32',
    excludedRunReasonCounts: {},
  },
  problemPolicy: {
    version: 'push-evaluator-problem-signal-v1',
    mode: 'LOW_SCORE_OR_FINDING',
    scoreBelow: 95,
    thresholdSource: 'ANALYTICS_POLICY',
    rowVerdictUsage: 'FILTER_ONLY',
    unscoredTreatment: 'EXCLUDED',
  },
  scales: {
    jaccard: { type: 'FIXED', boundaries: [0, 0.15, 0.3, 0.5, 0.75, 1] },
    count: { type: 'POPULATION_STEPS', boundaries: [0, 5, 10, 15, 20, 30] },
    lift: {
      type: 'FIXED_AROUND_ONE',
      boundaries: [0, 0.75, 1.25, 1.75, 2.5, 1_000_000_000],
    },
  },
  supportRules: {
    rows: { minimum: 1, maximum: 100_000, defaultValue: 10 },
    runs: { minimum: 1, maximum: 10_000, defaultValue: 3 },
  },
  evaluators,
  pairs,
  rankedPairs,
  clusters: { available: false, algorithm: null, version: null, items: [] },
  facets: {
    segments: [{
      id: 'segment-mobile-push',
      label: 'Mobile Push',
      runCount: 16,
      latestAt: '2026-08-29T08:00:00Z',
      configurationFingerprint: 'configuration-fingerprint-v32',
    }],
    profiles: [],
    sources: [],
    runTypes: [
      { id: 'INITIAL', label: 'Initial', runCount: 8, latestAt: '2026-08-29T08:00:00Z', configurationFingerprint: null },
      { id: 'FULL_RESCORE', label: 'Full rescore', runCount: 8, latestAt: '2026-08-29T08:00:00Z', configurationFingerprint: null },
    ],
  },
  capabilities: { clusters: false, aggregateExport: false },
};

const occurrenceItem: PushProblemAssociationOccurrence = {
  runId: 'b99158fa-57c1-4d0d-9141-2e578ae9fccc',
  sourceFilename: 'campaign-august.csv',
  completedAt: '2026-08-29T08:00:00Z',
  rowId: '5b5edbbc-50cf-8a19-b8f0-1e0cee2f6c77',
  rowNumber: 17,
  contentVisibility: 'FULL',
  systemVerdict: 'REVIEW',
  effectiveVerdict: 'REVIEW',
  leftResult: {
    resultPresence: 'PRESENT',
    status: 'COMPLETED',
    score: 35,
    scoreScaleVersion: 'push-score-0-100-v1',
    problemThreshold: 95,
    problemBasis: ['LOW_SCORE', 'FINDING'],
    reason: 'Обнаружено неподтверждённое утверждение.',
    hasEvidence: true,
    rowEvaluationId: 'e101-row-evaluation',
  },
  rightResult: {
    resultPresence: 'PRESENT',
    status: 'COMPLETED',
    score: 42,
    scoreScaleVersion: 'push-score-0-100-v1',
    problemThreshold: 95,
    problemBasis: ['LOW_SCORE'],
    reason: 'Смежная проблема подтверждена в той же строке.',
    hasEvidence: false,
    rowEvaluationId: 'e102-row-evaluation',
  },
};

const occurrenceResponse = (
  leftEvaluator: PushProblemAssociationEvaluator,
  rightEvaluator: PushProblemAssociationEvaluator,
): PushProblemAssociationOccurrencesResponse => {
  const pair = pairs.find(candidate => (
    candidate.leftOrdinal === leftEvaluator.ordinal
    && candidate.rightOrdinal === rightEvaluator.ordinal
  ))!;
  return {
    contractVersion: 'push-evaluator-problem-associations-v1',
    projectId,
    snapshotToken,
    pair,
    leftEvaluator,
    rightEvaluator,
    page: 0,
    size: 25,
    totalItems: pair.coAffectedRows,
    totalPages: 1,
    runs: [{
      runId: occurrenceItem.runId,
      sourceFilename: occurrenceItem.sourceFilename,
      completedAt: occurrenceItem.completedAt,
      coAffectedRows: pair.coAffectedRows,
      eligibleRows: pair.eligibleRows,
      coProblemRate: pair.coProblemRate,
    }],
    leftExcludedStatusCounts: {},
    rightExcludedStatusCounts: {},
    items: [occurrenceItem],
  };
};

async function installMocks(page: Page): Promise<void> {
  await page.route('**/api/v1/**', async route => {
    const request = route.request();
    const requestUrl = new URL(request.url());
    const { pathname } = requestUrl;

    if (pathname === '/api/v1/push-quality/projects') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([{ id: projectId, name: 'Mobile Push' }]),
      });
      return;
    }

    if (pathname === '/api/v1/tms/projects') {
      await route.fulfill({
        status: 200,
        headers: jsonHeaders,
        body: JSON.stringify([{
          id: projectId,
          name: 'Mobile Push',
          description: 'Проект оценки качества push-уведомлений',
          status: 'ACTIVE',
          createdAt: '2026-06-01T00:00:00Z',
          updatedAt: '2026-08-29T08:00:00Z',
        }]),
      });
      return;
    }

    if (pathname === `/api/v1/projects/${projectId}/push-evaluations/problem-associations`) {
      await route.fulfill({
        status: 200,
        headers: { ...jsonHeaders, etag: '"associations-e2e"' },
        body: JSON.stringify(response),
      });
      return;
    }

    const occurrenceMatch = pathname.match(
      /\/push-evaluations\/problem-associations\/pairs\/([^/]+)\/([^/]+)\/occurrences$/,
    );
    if (occurrenceMatch) {
      const left = evaluators.find(item => item.evaluatorCode === decodeURIComponent(occurrenceMatch[1]));
      const right = evaluators.find(item => item.evaluatorCode === decodeURIComponent(occurrenceMatch[2]));
      if (left && right) {
        await route.fulfill({
          status: 200,
          headers: jsonHeaders,
          body: JSON.stringify(occurrenceResponse(left, right)),
        });
        return;
      }
    }

    await route.fulfill({
      status: 404,
      headers: jsonHeaders,
      body: JSON.stringify({ code: 'E2E_ROUTE_NOT_MOCKED', message: pathname }),
    });
  });
  await installAuthenticatedSessionMock(page);
}

async function expectNoBlockingAxeViolations(page: Page): Promise<void> {
  const result = await new AxeBuilder({ page }).analyze();
  const blocking = result.violations.filter(violation => (
    violation.impact === 'critical' || violation.impact === 'serious'
  ));
  expect(
    blocking,
    blocking.map(violation => `${violation.id}: ${violation.help}`).join('\n'),
  ).toEqual([]);
}

async function expectNoDocumentOverflow(page: Page): Promise<void> {
  const dimensions = await page.evaluate(() => ({
    clientWidth: document.documentElement.clientWidth,
    scrollWidth: document.documentElement.scrollWidth,
  }));
  expect(dimensions.scrollWidth).toBeLessThanOrEqual(dimensions.clientWidth + 1);
}

test.describe('Push problem associations responsive contract', () => {
  for (const viewport of [
    { label: 'desktop', width: 1440, height: 900 },
    { label: 'mobile', width: 390, height: 844 },
  ] as const) {
    test(`${viewport.label} keeps the matrix workflow legible and reachable`, async ({ page }) => {
      await installMocks(page);
      await page.setViewportSize(viewport);
      await page.goto(
        `/ai-agent-testing/push-quality/related-issues?projectId=${projectId}`,
        { waitUntil: 'domcontentloaded' },
      );

      const workspace = page.locator('[data-push-quality-page="true"]');
      await expect(workspace.getByRole('heading', {
        level: 1,
        name: 'Связанные проблемы',
      })).toBeVisible();
      if (viewport.width <= 760) {
        const closeProjectList = page.getByRole('button', {
          name: 'Скрыть список проектов',
        });
        if (await closeProjectList.isVisible()) await closeProjectList.click();
      }

      await expect(workspace).toContainText('eligible / observed / expected');
      await expect(workspace).toContainText('ANALYTICS_POLICY');
      if (viewport.width <= 560) {
        const filterDisclosure = workspace.getByRole('button', {
          name: /Фильтры population.*последние 90 дней/,
        });
        await expect(filterDisclosure).toHaveAttribute('aria-expanded', 'false');
        await expect(workspace.getByRole('region', {
          name: 'Фильтры population',
        })).toHaveCount(0);
        await expect(page.getByRole('heading', {
          level: 2,
          name: 'Канонические пары',
        })).toBeInViewport();
      } else {
        const filterSurface = workspace.getByRole('region', {
          name: 'Фильтры population',
        });
        const filterBox = await filterSurface.boundingBox();
        expect(filterBox?.height ?? Number.POSITIVE_INFINITY).toBeLessThan(220);
        await expect(page.getByRole('heading', {
          level: 2,
          name: 'Evaluator × Evaluator',
        })).toBeInViewport();
      }
      await page.screenshot({
        path: path.join(reviewDirectory, `${viewport.label}.png`),
        fullPage: false,
      });

      if (viewport.width <= 560) {
        const filterDisclosure = workspace.getByRole('button', {
          name: /Фильтры population.*последние 90 дней/,
        });
        await filterDisclosure.click();
        await expect(workspace.getByRole('region', {
          name: 'Фильтры population',
        })).toBeVisible();
        await filterDisclosure.click();
        await expect(workspace.getByRole('region', {
          name: 'Фильтры population',
        })).toHaveCount(0);
      }

      if (viewport.width > 560) {
        await expect(page.getByRole('grid', {
          name: /Матрица связанных проблем/,
        })).toBeVisible();
        await page.getByRole('button', {
          name: /Наркотики.*Оружие.*Jaccard = AB \/ U.*AB:.*N:.*A:.*B:.*U:/,
        }).first().click();
      } else {
        await expect(page.getByRole('heading', {
          level: 2,
          name: 'Канонические пары',
        })).toBeVisible();
        await page.locator('table').filter({ hasText: 'Проверка A' })
          .getByRole('button').first().click();
      }

      const inspectorHeading = page.getByRole('heading', {
        level: 2,
        name: /Наркотики.*Оружие/,
      });
      await expect(inspectorHeading).toBeVisible();
      await expect(page.getByRole('button', {
        name: /Выбрана.*Наркотики.*Оружие/,
      })).toHaveAttribute('aria-pressed', 'true');
      if (viewport.width <= 560) {
        const dialog = page.getByRole('dialog', { name: /Наркотики.*Оружие/ });
        await expect(dialog).toBeVisible();
        const back = dialog.getByRole('button', { name: 'Назад' });
        await expect(back).toBeFocused();
        const backBox = await back.boundingBox();
        expect(backBox?.height ?? 0).toBeGreaterThanOrEqual(44);
      }
      const runsTab = page.getByRole('tab', { name: /Запуски/ });
      await expect(runsTab).toBeVisible();
      await runsTab.click();
      await expect(page.getByRole('link', { name: 'Открыть аудит' })).toBeVisible();
      await inspectorHeading.scrollIntoViewIfNeeded();
      await expectNoDocumentOverflow(page);
      await expectNoBlockingAxeViolations(page);

      await page.screenshot({
        path: path.join(reviewDirectory, `${viewport.label}-detail.png`),
        fullPage: false,
      });
    });
  }
});
