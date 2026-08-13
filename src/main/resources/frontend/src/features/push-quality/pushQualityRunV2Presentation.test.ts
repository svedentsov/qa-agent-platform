import { describe, expect, it } from 'vitest';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import {
  buildPushRunV2Model,
  pushRunV2DashboardScope,
  pushRunV2RowsScope,
  selectPushRunV2AttentionRows,
} from './pushQualityRunV2Presentation';
import type {
  PushDashboardResponse,
  PushEvaluationResponse,
  PushEvaluationRow,
  PushEvaluationRowsResponse,
  PushMetricResult,
} from './types';

const run = (overrides: Partial<PushEvaluationResponse> = {}): PushEvaluationResponse => ({
  apiVersion: 'v1',
  runId: '2a13bf03-7434-495c-adc6-ffee253007d0',
  projectId: '92a32e7d-7dee-4da3-8607-db7f4279a28a',
  status: 'COMPLETED',
  evaluationStarted: true,
  startedAt: '2026-08-12T06:29:16.606Z',
  sourceSha256: 'a'.repeat(64),
  sourceFilename: 'pushes.csv',
  sourceState: 'AVAILABLE',
  retentionDeadline: '2026-09-12T00:00:00Z',
  preflight: {
    status: 'READY',
    encoding: 'UTF-8',
    delimiter: ',',
    headers: ['user_id', 'title', 'description'],
    totalRows: 3,
    previewRowLimit: 20,
    previewRows: [],
    proposedColumnMapping: {
      userId: 'user_id',
      title: 'title',
      description: 'description',
    },
    errors: [],
  },
  preflightErrors: [],
  mappingReady: true,
  startAllowed: false,
  allowedActions: [],
  progress: 1,
  totalRows: 3,
  processedRows: 3,
  partialFailure: true,
  partialFailureCount: 1,
  totalScore: 91.839,
  verdict: 'BLOCK',
  decisionVersion: 1,
  runType: 'FULL_RESCORE',
  parentRunId: null,
  rootRunId: null,
  failureCode: null,
  job: null,
  evaluatorPlan: {
    profileId: '10000000-0000-4000-8000-000000000001',
    profileFamilyId: '10000000-0000-4000-8000-000000000002',
    profileVersion: 1,
    publicationVersion: 'pub-1',
    executionPlanDigest: 'b'.repeat(64),
    bindings: [
      {
        evaluatorCode: 'TOV_UNFAMILIAR_EXPLANATION',
        evaluatorVersionId: '10000000-0000-4000-8000-000000000003',
        evaluatorVersion: 1,
        familyCode: 'STYLE',
        taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
      },
      {
        evaluatorCode: 'TOV_USER_BENEFIT',
        evaluatorVersionId: '10000000-0000-4000-8000-000000000004',
        evaluatorVersion: 1,
        familyCode: 'STYLE',
        taskType: 'CONFIGURABLE_EVALUATOR_EXECUTE',
      },
    ],
  },
  timeline: [],
  createdAt: '2026-08-12T06:29:16.606Z',
  uploadedAt: '2026-08-12T06:29:16.606Z',
  updatedAt: '2026-08-12T13:00:11.648Z',
  completedAt: '2026-08-12T13:00:11.648Z',
  etag: '"push-run-1"',
  statusUrl: '/status',
  startUrl: '/start',
  rowsUrl: '/rows',
  cancelUrl: '/cancel',
  retryUrl: '/retry',
  rescoreUrl: '/rescore',
  ...overrides,
});

const row = (
  rowNumber: number,
  overrides: Partial<PushEvaluationRow> = {},
): PushEvaluationRow => ({
  rowId: `10000000-0000-4000-8000-${String(rowNumber).padStart(12, '0')}`,
  rowNumber,
  systemVerdict: 'BLOCK',
  effectiveVerdict: 'BLOCK',
  qualityScore: 90,
  maxSeverity: 'CRITICAL',
  requiresHumanReview: true,
  clusterId: null,
  clusterSize: 1,
  semanticNearDuplicate: false,
  semanticState: 'PARTIAL',
  reviewState: 'PENDING',
  sourceState: 'AVAILABLE',
  contentVisibility: 'FULL',
  maskedUserId: `recipient-${rowNumber}`,
  content: {
    title: `Заголовок ${rowNumber}`,
    description: `Описание ${rowNumber}`,
  },
  rowVersion: 1,
  reviewVersion: 0,
  initialRowEvaluationId: null,
  latestRowEvaluationId: null,
  latestRevisionNumber: 1,
  latestRevisionStatus: 'COMPLETED',
  inputTokens: 10,
  outputTokens: 5,
  processingDurationMillis: 100,
  completedChecks: 50,
  totalChecks: 51,
  updatedAt: '2026-08-12T13:00:11.648Z',
  detailUrl: `/rows/${rowNumber}`,
  ...overrides,
});

const rows = (
  items: PushEvaluationRow[],
  overrides: Partial<PushEvaluationRowsResponse> = {},
): PushEvaluationRowsResponse => ({
  runId: run().runId,
  page: 0,
  size: 200,
  totalItems: 3,
  totalPages: 1,
  runDecisionVersion: 1,
  reviewCutoff: '2026-08-12T13:00:11.648Z',
  dataWatermark: '2026-08-12T13:00:11.648Z',
  filtersFingerprint: 'filters-empty',
  appliedFilters: {},
  snapshotTokenHashReference: 'snapshot',
  isCurrent: true,
  items,
  ...overrides,
});

const score = (
  overrides: Partial<PushScoreExplanationV1> = {},
): PushScoreExplanationV1 => ({
  contractVersion: 'push-score-explanation-v1',
  runId: run().runId,
  projectId: run().projectId,
  runStatus: 'COMPLETED',
  totalScore: 91.839,
  recomputedTotalScore: 91.839,
  totalsMatch: true,
  verdict: 'BLOCK',
  formulaCode: 'AVERAGE_INCLUDED_ROW_SOFT_SCORE',
  roundingScale: 3,
  roundingMode: 'HALF_UP',
  scoreSum: 275.517,
  includedRowCount: 3,
  excludedRowCount: 0,
  totalRowCount: 3,
  partialFailureCount: 1,
  minimumRowScore: 80.952,
  maximumRowScore: 100,
  verdicts: [
    { verdict: 'BLOCK', rowCount: 2 },
    { verdict: 'REVIEW', rowCount: 1 },
  ],
  dimensions: [
    {
      code: 'TOV_USER_BENEFIT',
      weightPercent: 50,
      averageScore: 61.842,
      averageContribution: 30.921,
    },
    {
      code: 'TOV_UNFAMILIAR_EXPLANATION',
      weightPercent: 50,
      averageScore: 23.611,
      averageContribution: 11.806,
    },
  ],
  scoreDefinitionVersion: 'score-v1',
  thresholdVersion: 'threshold-v1',
  hardGatePolicyVersion: 'hard-gate-v1',
  versionsConsistent: true,
  semanticUsage: {
    attemptCount: 153,
    completedAttemptCount: 152,
    inputTokens: 1000,
    outputTokens: 500,
    latencyMillis: 10000,
  },
  llmTraceAccess: true,
  numericScore: null,
  ...overrides,
});

const metric = (
  metricKey: string,
  overrides: Partial<PushMetricResult> = {},
): PushMetricResult => ({
  schemaVersion: '1',
  metricKey,
  definitionVersion: '1',
  valueType: 'CATEGORY_SERIES',
  grain: 'ROW',
  unit: 'SCORE',
  status: 'AVAILABLE',
  totalPopulation: 3,
  eligiblePopulation: 3,
  evaluatedPopulation: 3,
  denominatorCode: 'FILTERED_ROWS',
  roundingMode: 'HALF_UP',
  precision: 3,
  reasonCounts: {},
  reasonCode: null,
  configFingerprint: 'config',
  populationFingerprint: 'population',
  ...overrides,
});

const dashboard = (
  overrides: Partial<PushDashboardResponse> = {},
): PushDashboardResponse => ({
  snapshotToken: 'snapshot',
  runId: run().runId,
  runDecisionVersion: 1,
  reviewCutoff: '2026-08-12T13:00:11.648Z',
  dataWatermark: '2026-08-12T13:00:11.648Z',
  configFingerprint: 'config',
  filterSchemaVersion: 'filters-v1',
  filtersFingerprint: 'filters-empty',
  appliedFilters: {},
  metricCatalogVersion: 'metrics-v1',
  registeredMetricCount: 30,
  systemBatchVerdict: 'BLOCK',
  effectiveBatchVerdict: 'BLOCK',
  totalPopulation: 3,
  filteredPopulation: 3,
  generatedAt: '2026-08-12T13:01:00Z',
  expiresAt: '2026-08-12T13:16:00Z',
  isCurrent: true,
  metrics: [metric('quality_dimension_summary', {
    buckets: [
      { key: 'TOV_USER_BENEFIT', value: 61.842 },
      { key: 'TOV_UNFAMILIAR_EXPLANATION', value: 23.611 },
    ],
  }), metric('soft_score_histogram', {
    valueType: 'HISTOGRAM',
    buckets: [
      {
        count: 1,
        lower: '80',
        upper: '90',
        lowerInclusive: true,
        upperInclusive: false,
      },
      {
        count: 2,
        lower: '90',
        upper: '100',
        lowerInclusive: true,
        upperInclusive: true,
      },
    ],
  })],
  ...overrides,
});

describe('pushQualityRunV2Presentation', () => {
  it('builds a trustworthy anomalies-first model from a complete run scope', () => {
    const runRows = rows([
      row(1, { qualityScore: 95 }),
      row(2, { qualityScore: 80.952 }),
      row(3, {
        systemVerdict: 'REVIEW',
        effectiveVerdict: 'REVIEW',
        qualityScore: 100,
        maxSeverity: null,
        semanticState: 'COMPLETED',
        completedChecks: 51,
      }),
    ]);

    const model = buildPushRunV2Model({
      run: run(),
      rows: runRows,
      dashboard: dashboard(),
      score: score(),
    });

    expect(model.summary).toMatchObject({
      title: 'Выпуск файла заблокирован',
      tone: 'critical',
      score: 91.839,
      processedRows: 3,
      totalRows: 3,
    });
    expect(model.verdictDistribution).toMatchObject({
      scope: 'complete',
      observedRows: 3,
    });
    expect(model.verdictDistribution.items.map(item => [item.code, item.count]))
      .toEqual([['BLOCK', 2], ['REVIEW', 1]]);
    expect(model.attentionRows[0]).toMatchObject({
      rowNumber: 2,
      qualityScore: 80.952,
    });
    expect(model.evaluatorSignals).toMatchObject({
      scope: 'complete',
      source: 'score-explanation',
      registeredEvaluatorCount: 2,
      scoredDimensionCount: 2,
    });
    expect(model.evaluatorSignals.items[0]).toMatchObject({
      code: 'TOV_UNFAMILIAR_EXPLANATION',
      averageScore: 23.611,
      tone: 'critical',
    });
    expect(model.scoreDistribution).toMatchObject({
      scope: 'complete',
      observedRows: 3,
    });
    expect(model.scoreDistribution.items.map(item => [item.label, item.count]))
      .toEqual([['[80; 90)', 1], ['[90; 100]', 2]]);
    expect(model.coverage).toEqual({
      includedRows: 3,
      excludedRows: 0,
      minimumRowScore: 80.952,
      maximumRowScore: 100,
      semanticAttemptCount: 153,
      completedSemanticAttemptCount: 152,
    });
    expect(model.warnings).toContain(
      'Строк с частичным результатом: 1.',
    );
  });

  it('never treats a filtered dashboard snapshot as the file summary', () => {
    const filtered = dashboard({
      filteredPopulation: 1,
      appliedFilters: { effectiveVerdicts: ['REVIEW'] },
    });

    expect(pushRunV2DashboardScope(run(), filtered)).toBe('untrusted');

    const model = buildPushRunV2Model({ run: run(), dashboard: filtered });
    expect(model.evaluatorSignals).toMatchObject({
      scope: 'untrusted',
      source: null,
      items: [],
    });
    expect(model.warnings).toContain(
      'Dashboard содержит фильтрованный или устаревший срез и не используется для итогов файла.',
    );
  });

  it('labels a paginated row sample as partial instead of extrapolating it', () => {
    const partialRows = rows([row(1)], { totalItems: 3, totalPages: 2 });

    expect(pushRunV2RowsScope(run(), partialRows)).toBe('partial');

    const model = buildPushRunV2Model({ run: run(), rows: partialRows });
    expect(model.severityDistribution).toMatchObject({
      scope: 'partial',
      observedRows: 1,
      totalRows: 3,
    });
    expect(model.severityDistribution.items).toHaveLength(1);
    expect(model.warnings).toContain(
      'Распределения по строкам рассчитаны только по загруженной части списка.',
    );
  });

  it('excludes rows from another decision version and keeps missing facts null', () => {
    const staleRows = rows([row(1), row(2), row(3)], {
      runDecisionVersion: 0,
    });
    const mismatchedScore = score({ totalRowCount: 2 });

    expect(pushRunV2RowsScope(run(), staleRows)).toBe('untrusted');

    const model = buildPushRunV2Model({
      run: run({ totalScore: null }),
      rows: staleRows,
      score: mismatchedScore,
    });
    expect(model.summary.score).toBeNull();
    expect(model.attentionRows).toEqual([]);
    expect(model.scoreDistribution.items).toEqual([]);
    expect(model.coverage.includedRows).toBeNull();
    expect(model.warnings).toContain(
      'Объяснение оценки не совпадает с областью текущего запуска.',
    );
  });

  it('orders attention by severity, verdict and low score without a hidden threshold', () => {
    const selected = selectPushRunV2AttentionRows([
      row(1, { maxSeverity: 'HIGH', qualityScore: 10 }),
      row(2, { maxSeverity: 'CRITICAL', qualityScore: 95 }),
      row(3, { maxSeverity: 'CRITICAL', qualityScore: 80 }),
    ]);

    expect(selected.map(item => item.rowNumber)).toEqual([3, 2, 1]);
    expect(selected[0].reasons.map(reason => reason.code)).not.toContain(
      'LOW_SCORE',
    );
  });

  it('does not treat neutral severity values as attention reasons', () => {
    const selected = selectPushRunV2AttentionRows(
      ['NONE', 'UNKNOWN', 'N/A'].map((maxSeverity, index) => (
        row(index + 1, {
          systemVerdict: 'PASS',
          effectiveVerdict: 'PASS',
          qualityScore: 100,
          maxSeverity,
          requiresHumanReview: false,
          semanticState: 'COMPLETED',
          reviewState: 'APPROVED',
          completedChecks: 51,
          totalChecks: 51,
        })
      )),
    );

    expect(selected).toEqual([]);
  });

  it('presents an in-progress run as provisional even when a score is present', () => {
    const model = buildPushRunV2Model({
      run: run({
        status: 'EVALUATING',
        verdict: null,
        totalScore: 88,
        progress: 0.5,
        processedRows: 1,
        completedAt: null,
      }),
    });

    expect(model.summary).toMatchObject({
      title: 'Оценка файла выполняется',
      tone: 'neutral',
      isFinal: false,
      progressPercent: 50,
    });
  });
});
