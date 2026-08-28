import { describe, expect, it } from 'vitest';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import {
  buildPushControlRoomCheckChanges,
  buildPushControlRoomTrustSignals,
  findPreviousComparablePushRun,
  hasPushControlRoomParadox,
  pushControlRoomCoveragePercent,
  pushControlRoomFailedDataSources,
  pushControlRoomVerdictCounts,
} from './pushQualityControlRoomModel';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';

const run = (
  runId: string,
  verdict: string | null = 'PASS',
  totalScore = 98,
): PushEvaluationHistoryItem => ({
  runId,
  sourceSha256: runId,
  sourceState: 'READY',
  status: 'COMPLETED',
  progress: 100,
  totalRows: 10,
  processedRows: 10,
  completedChecks: 1,
  totalChecks: 1,
  inputTokens: 1,
  outputTokens: 1,
  totalTokens: 2,
  llmCallCount: 1,
  llmAverageLatencyMillis: 1,
  llmTimingCallCount: 1,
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
  durationMillis: 1000,
  totalScore,
  verdict,
  runType: 'BATCH',
  createdAt: '2026-08-20T10:00:00Z',
  startedAt: '2026-08-20T10:00:00Z',
  updatedAt: '2026-08-20T10:00:01Z',
  completedAt: '2026-08-20T10:00:01Z',
  statusUrl: '',
  resultUrl: '',
});

const evaluator = (
  evaluatorCode: string,
  averageScore: number | null,
  coveragePercent: number,
  failedRows = 0,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode,
  evaluatorName: evaluatorCode,
  evaluatorDescription: null,
  familyCode: 'STYLE',
  scoreGroupId: 'style',
  expectedRows: 10,
  observedRows: 10,
  scoredRows: coveragePercent === 100 ? 10 : 8,
  notApplicableRows: 0,
  failedRows,
  missingRows: coveragePercent === 100 ? 0 : 2,
  coveragePercent,
  averageScore,
  inputTokens: 10,
  outputTokens: 5,
  processingDurationMillis: 200,
  usageAvailable: true,
  status: failedRows > 0 ? 'PARTIAL' : 'COMPLETED',
});

const summary = (
  runId: string,
  items: PushEvaluatorResultSummaryItem[],
): PushEvaluatorResultSummary => ({
  runId,
  totalRows: 10,
  totalEvaluators: items.length,
  items,
});

const explanation = {
  verdicts: [
    { verdict: 'PASS', rowCount: 8 },
    { verdict: 'REVIEW', rowCount: 2 },
  ],
  totalsMatch: true,
  versionsConsistent: true,
  numericScore: {
    coverage: 0.94,
    scoreState: 'INCOMPLETE',
  },
} as PushScoreExplanationV1;

describe('pushQualityControlRoomModel', () => {
  it('uses only the immediately preceding run in the same comparability segment', () => {
    const runs = [run('r1'), run('r2'), run('r3')];
    const segments = new Map([
      ['r1', 'segment-a'],
      ['r2', 'segment-a'],
      ['r3', 'segment-b'],
    ]);

    expect(findPreviousComparablePushRun(runs, 'r2', segments)?.runId).toBe('r1');
    expect(findPreviousComparablePushRun(runs, 'r3', segments)).toBeNull();
  });

  it('does not treat two runs without server comparability segments as compatible', () => {
    const runs = [run('r1'), run('r2')];

    expect(findPreviousComparablePushRun(runs, 'r2', new Map())).toBeNull();
  });

  it('ranks regressed checks and preserves the coverage denominator counts', () => {
    const changes = buildPushControlRoomCheckChanges(
      summary('candidate', [evaluator('tone', 95, 80, 1), evaluator('cta', 99, 100)]),
      summary('baseline', [evaluator('tone', 98, 100), evaluator('cta', 98, 100)]),
    );

    expect(changes[0]).toMatchObject({
      evaluatorCode: 'tone',
      delta: -3,
      coverageDelta: -20,
      affectedRows: 3,
      coverageCounts: '10/10/8/0/1/2',
      groupLabel: 'Язык и стиль',
    });
  });

  it('builds verdict, coverage and trust signals without treating missing work as score zero', () => {
    const inspected = run('r1', 'REVIEW', 99.5);

    expect(pushControlRoomVerdictCounts(explanation)).toEqual({
      PASS: 8,
      WARN: 0,
      REVIEW: 2,
      BLOCK: 0,
    });
    expect(pushControlRoomCoveragePercent(explanation)).toBe(94);
    expect(buildPushControlRoomTrustSignals(inspected, explanation))
      .toHaveLength(2);
    expect(hasPushControlRoomParadox(inspected, explanation)).toBe(true);
  });

  it('names unavailable explanation and evaluator-summary sources', () => {
    expect(pushControlRoomFailedDataSources({
      trendFailed: false,
      explanationFailed: true,
      failedSummaryCount: 2,
    })).toEqual([
      'сводки проверок (2)',
      'расчёт оценки и решения по строкам',
    ]);
  });
});
