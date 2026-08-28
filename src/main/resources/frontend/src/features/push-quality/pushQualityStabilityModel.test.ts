import { describe, expect, it } from 'vitest';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import {
  analyzePushStability,
  buildPushStabilityObservations,
  pushStabilityEntities,
  type PushStabilityObservation,
} from './pushQualityStabilityModel';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';

const observation = (
  runId: string,
  value: number | null,
): PushStabilityObservation => ({
  runId,
  value,
  occurredAt: `2026-08-${String(Number(runId) + 1).padStart(2, '0')}T10:00:00Z`,
  segment: 'segment-a',
  runType: 'FULL_RESCORE',
  coveragePercent: 100,
  expectedCount: 67,
  scoredCount: 67,
  executionPercent: 100,
  completedChecks: 82,
  totalChecks: 82,
  totalRows: 67,
  verdict: 'PASS',
});

const evaluator = (
  code: string,
  score: number,
  scoredRows = 60,
  expectedRows = 67,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode: code,
  evaluatorName: code,
  evaluatorDescription: null,
  familyCode: 'TONE',
  scoreGroupId: 'LANGUAGE',
  expectedRows,
  observedRows: scoredRows,
  scoredRows,
  notApplicableRows: 0,
  failedRows: 0,
  missingRows: expectedRows - scoredRows,
  coveragePercent: (scoredRows / expectedRows) * 100,
  averageScore: score,
  inputTokens: 0,
  outputTokens: 0,
  processingDurationMillis: 0,
  usageAvailable: false,
  status: 'COMPLETED',
});

const summary = (
  runId: string,
  items: PushEvaluatorResultSummaryItem[],
): PushEvaluatorResultSummary => ({
  runId,
  totalRows: 67,
  totalEvaluators: items.length,
  items,
});

describe('pushQualityStabilityModel', () => {
  it('calculates standard I-MR limits from consecutive observations', () => {
    const values = [98.0, 98.2, 97.9, 98.4, 98.1, 98.3, 97.8, 98.2];
    const analysis = analyzePushStability(values.map((value, index) => (
      observation(String(index), value)
    )));

    expect(analysis.limits?.observationCount).toBe(8);
    expect(analysis.limits?.movingRangeCount).toBe(7);
    expect(analysis.limits?.centerLine).toBeCloseTo(98.1125, 4);
    expect(analysis.limits?.movingRangeCenter).toBeCloseTo(0.342857, 4);
    expect(analysis.limits?.movingRangeUcl).toBeCloseTo(1.120114, 4);
  });

  it('refuses control limits when there are too few observations or a missing gap', () => {
    expect(analyzePushStability([
      observation('0', 98),
      observation('1', 99),
      observation('2', 98),
    ]).limits).toBeNull();

    const withGap = [98, 99, 98, 99, null, 98, 99, 98, 99]
      .map((value, index) => observation(String(index), value));
    const analysis = analyzePushStability(withGap);
    expect(analysis.limits).toBeNull();
    expect(analysis.movingRanges[4]).toBeNull();
    expect(analysis.movingRanges[5]).toBeNull();
  });

  it('detects outside-limit, shift, trend and moving-range signals', () => {
    const outside = analyzePushStability([
      ...Array.from({ length: 20 }, (_, index) => observation(String(index), 0)),
      observation('20', 100),
    ]);
    expect(outside.signals.some(signal => signal.kind === 'OUTSIDE_LIMIT')).toBe(true);
    expect(outside.signals.some(signal => signal.kind === 'MR_SPIKE')).toBe(true);
    const mrSpike = outside.signals.find(signal => signal.kind === 'MR_SPIKE');
    expect(mrSpike?.value).toBe(outside.movingRanges[mrSpike!.observationIndex]);
    expect(mrSpike?.deltaToCenter).toBe(
      mrSpike!.value - outside.limits!.movingRangeCenter,
    );

    const shift = analyzePushStability([
      ...Array.from({ length: 8 }, (_, index) => observation(String(index), 10)),
      ...Array.from({ length: 8 }, (_, index) => observation(String(index + 8), 20)),
    ]);
    expect(shift.signals.filter(signal => signal.kind === 'SHIFT')).toHaveLength(2);

    const trend = analyzePushStability(
      [10, 11, 12, 13, 14, 15, 14, 13].map((value, index) => (
        observation(String(index), value)
      )),
    );
    expect(trend.signals.some(signal => signal.kind === 'TREND')).toBe(true);
  });

  it('builds evaluator observations with exact coverage denominators', () => {
    const run = {
      runId: 'run-1',
      totalScore: 99,
      totalRows: 67,
      completedChecks: 80,
      totalChecks: 82,
      runType: 'FULL_RESCORE',
      verdict: 'REVIEW',
      completedAt: '2026-08-01T10:00:00Z',
      updatedAt: '2026-08-01T10:00:00Z',
      createdAt: '2026-08-01T10:00:00Z',
    } as PushEvaluationHistoryItem;
    const summaries = new Map([
      ['run-1', summary('run-1', [evaluator('LANG_TONE', 96, 60, 67)])],
    ]);
    const result = buildPushStabilityObservations(
      [run],
      summaries,
      new Map(),
      new Map([['run-1', 'segment-a']]),
      { kind: 'evaluator', entityId: 'LANG_TONE' },
    );

    expect(result[0]).toMatchObject({
      value: 96,
      expectedCount: 67,
      scoredCount: 60,
      executionPercent: (80 / 82) * 100,
      segment: 'segment-a',
    });
  });

  it('derives entities from real formula and evaluator payloads', () => {
    const explanations = [{
      numericScore: {
        groups: [{ groupId: 'LANGUAGE', label: 'Язык и стиль' }],
      },
    } as PushScoreExplanationV1];
    const summaries = [summary('run-1', [evaluator('LANG_TONE', 96)])];

    expect(pushStabilityEntities('formula-group', summaries, explanations))
      .toEqual([{ id: 'LANGUAGE', label: 'Язык и стиль' }]);
    expect(pushStabilityEntities('evaluator', summaries, explanations))
      .toEqual([{ id: 'LANG_TONE', label: 'LANG_TONE' }]);
  });
});
