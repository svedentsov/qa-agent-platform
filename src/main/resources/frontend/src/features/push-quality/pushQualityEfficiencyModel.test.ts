import { describe, expect, it } from 'vitest';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummaryItem,
} from './types';
import {
  buildPushEfficiencyEvaluatorRows,
  buildPushEfficiencyGroupLanes,
  estimatePushCostUsd,
  filterPushEfficiencyRows,
  previousComparableRunIndex,
} from './pushQualityEfficiencyModel';

const run = (
  runId: string,
  totalScore: number,
): PushEvaluationHistoryItem => ({
  runId,
  sourceSha256: runId,
  sourceFilename: `${runId}.csv`,
  sourceState: 'AVAILABLE',
  status: 'COMPLETED',
  progress: 100,
  totalRows: 10,
  processedRows: 10,
  completedChecks: 2,
  totalChecks: 2,
  inputTokens: 1_000,
  outputTokens: 100,
  totalTokens: 1_100,
  llmCallCount: 10,
  llmAverageLatencyMillis: 100,
  llmTimingCallCount: 10,
  llmAverageInputProcessingMillis: 30,
  llmAverageOutputProcessingMillis: 60,
  llmAverageInputTokensPerSecond: 100,
  llmAverageOutputTokensPerSecond: 50,
  llmLifecycleTimingCallCount: 10,
  llmAverageProviderTotalMillis: 90,
  llmAverageProviderLoadMillis: 10,
  llmMaximumProviderLoadMillis: 20,
  llmAverageEffectiveInputMillis: 20,
  llmAverageWarmInputMillis: 15,
  llmEffectiveInputTokensPerSecond: 110,
  llmWarmInputTokensPerSecond: 120,
  durationMillis: 1_000,
  totalScore,
  verdict: 'PASS',
  runType: 'BATCH',
  createdAt: '2026-08-01T00:00:00Z',
  startedAt: '2026-08-01T00:00:00Z',
  updatedAt: '2026-08-01T00:00:00Z',
  completedAt: '2026-08-01T00:00:00Z',
  statusUrl: `/runs/${runId}`,
  resultUrl: `/runs/${runId}`,
});

const evaluator = (
  code: string,
  score: number,
  tokens: number,
  coveragePercent = 100,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode: code,
  evaluatorName: code,
  evaluatorDescription: null,
  familyCode: 'STYLE',
  scoreGroupId: 'LANGUAGE_STYLE',
  expectedRows: 10,
  observedRows: 10,
  scoredRows: Math.round(coveragePercent / 10),
  notApplicableRows: 0,
  failedRows: 0,
  missingRows: 10 - Math.round(coveragePercent / 10),
  coveragePercent,
  averageScore: score,
  inputTokens: tokens,
  outputTokens: 0,
  processingDurationMillis: tokens,
  usageAvailable: true,
  status: coveragePercent < 100 ? 'PARTIAL' : 'COMPLETED',
});

describe('pushQualityEfficiencyModel', () => {
  it('estimates cost from input and output token roles', () => {
    expect(estimatePushCostUsd(1_000_000, 0)).toBeCloseTo(0.55, 4);
    expect(estimatePushCostUsd(0, 1_000_000)).toBeCloseTo(3.46, 4);
  });

  it('only chooses a baseline from the same server segment', () => {
    const runs = [run('a', 98), run('b', 99), run('c', 99.2)];
    const segments = new Map([['a', 's1'], ['b', 's2'], ['c', 's2']]);
    expect(previousComparableRunIndex(runs, 1, segments)).toBeNull();
    expect(previousComparableRunIndex(runs, 2, segments)).toBe(1);
  });

  it('does not manufacture delta across a segment boundary', () => {
    const runs = [run('a', 98), run('b', 99), run('c', 99.2)];
    const segments = new Map([['a', 's1'], ['b', 's2'], ['c', 's2']]);
    const lane = buildPushEfficiencyGroupLanes(runs, segments)[0];
    expect(lane.points[1]?.delta).toBeNull();
    expect(lane.points[2]?.delta).not.toBeNull();
  });

  it('keeps real zero-token evaluators in the quick view', () => {
    const current = [evaluator('llm', 98, 10_000), evaluator('rule', 100, 0)];
    const rows = buildPushEfficiencyEvaluatorRows(current, current);
    expect(filterPushEfficiencyRows(rows, 'zero-token').map(row => row.code))
      .toEqual(['rule']);
  });

  it('does not call an evaluator stable when no comparable baseline exists', () => {
    const rows = buildPushEfficiencyEvaluatorRows(
      [evaluator('tone', 99, 10_000)],
      [],
    );
    expect(rows[0]?.scoreDelta).toBeNull();
    expect(rows[0]?.flags.has('expensive-stable')).toBe(false);
  });

  it('marks a coverage regression without turning it into score zero', () => {
    const rows = buildPushEfficiencyEvaluatorRows(
      [evaluator('tone', 99, 5_000, 80)],
      [evaluator('tone', 99, 5_000, 100)],
    );
    expect(rows[0]?.score).toBe(99);
    expect(rows[0]?.coverageDelta).toBe(-20);
    expect(rows[0]?.flags.has('coverage-drop')).toBe(true);
  });
});
