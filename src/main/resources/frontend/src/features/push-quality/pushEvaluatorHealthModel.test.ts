import { describe, expect, it } from 'vitest';
import {
  buildPushEvaluatorGroupHealth,
  buildPushEvaluatorHealthRows,
  summarizePushEvaluatorHealth,
} from './pushEvaluatorHealthModel';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';

const run = (runId: string, createdAt: string): PushEvaluationHistoryItem => ({
  runId,
  sourceSha256: runId,
  sourceState: 'AVAILABLE',
  status: 'COMPLETED',
  progress: 100,
  totalRows: 10,
  processedRows: 10,
  completedChecks: 10,
  totalChecks: 10,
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
  durationMillis: 0,
  totalScore: 100,
  verdict: 'PASS',
  runType: 'BATCH',
  createdAt,
  startedAt: createdAt,
  updatedAt: createdAt,
  completedAt: createdAt,
  statusUrl: '',
  resultUrl: '',
});

const item = (
  evaluatorCode: string,
  averageScore: number | null,
  overrides: Partial<PushEvaluatorResultSummaryItem> = {},
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode,
  evaluatorName: evaluatorCode,
  evaluatorDescription: null,
  familyCode: 'LENGTH',
  scoreGroupId: 'structure',
  expectedRows: 10,
  observedRows: 10,
  scoredRows: averageScore === null ? 0 : 10,
  notApplicableRows: 0,
  failedRows: 0,
  missingRows: 0,
  coveragePercent: averageScore === null ? 0 : 100,
  averageScore,
  inputTokens: 100,
  outputTokens: 20,
  processingDurationMillis: 1000,
  usageAvailable: true,
  status: averageScore === null ? 'NOT_CALCULATED' : 'COMPLETED',
  ...overrides,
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

describe('pushEvaluatorHealthModel', () => {
  it('compares scores only inside the same evaluator version', () => {
    const runs = [run('run-1', '2026-01-01T00:00:00Z'), run('run-2', '2026-01-02T00:00:00Z')];
    const summaries = new Map([
      ['run-1', summary('run-1', [item('CHECK', 99)])],
      ['run-2', summary('run-2', [item('CHECK', 90)])],
    ]);
    const versions = new Map([
      ['run-1', new Map([['CHECK', 1]])],
      ['run-2', new Map([['CHECK', 2]])],
    ]);

    const [row] = buildPushEvaluatorHealthRows(runs, summaries, versions);

    expect(row.latestPoint.versionChanged).toBe(true);
    expect(row.latestPoint.delta).toBeNull();
    expect(row.state).toBe('version-changed');
  });

  it('marks a comparable one-point drop as a regression', () => {
    const runs = [run('run-1', '2026-01-01T00:00:00Z'), run('run-2', '2026-01-02T00:00:00Z')];
    const summaries = new Map([
      ['run-1', summary('run-1', [item('CHECK', 98)])],
      ['run-2', summary('run-2', [item('CHECK', 96.8)])],
    ]);
    const versions = new Map([
      ['run-1', new Map([['CHECK', 3]])],
      ['run-2', new Map([['CHECK', 3]])],
    ]);

    const [row] = buildPushEvaluatorHealthRows(runs, summaries, versions);

    expect(row.latestPoint.delta).toBeCloseTo(-1.2);
    expect(row.state).toBe('regressed');
  });

  it('prioritizes incomplete coverage over a score delta', () => {
    const runs = [run('run-1', '2026-01-01T00:00:00Z'), run('run-2', '2026-01-02T00:00:00Z')];
    const summaries = new Map([
      ['run-1', summary('run-1', [item('CHECK', 99)])],
      ['run-2', summary('run-2', [item('CHECK', 92, {
        status: 'PARTIAL',
        coveragePercent: 70,
        scoredRows: 7,
        missingRows: 3,
      })])],
    ]);

    const [row] = buildPushEvaluatorHealthRows(runs, summaries);
    const counts = summarizePushEvaluatorHealth([row]);

    expect(row.state).toBe('incomplete');
    expect(counts.incomplete).toBe(1);
    expect(counts.regressed).toBe(0);
  });

  it('tracks instability as an orthogonal signal without hiding health totals', () => {
    const runs = [
      run('run-1', '2026-01-01T00:00:00Z'),
      run('run-2', '2026-01-02T00:00:00Z'),
      run('run-3', '2026-01-03T00:00:00Z'),
      run('run-4', '2026-01-04T00:00:00Z'),
    ];
    const summaries = new Map([
      ['run-1', summary('run-1', [item('CHECK', 100)])],
      ['run-2', summary('run-2', [item('CHECK', 100)])],
      ['run-3', summary('run-3', [item('CHECK', 40)])],
      ['run-4', summary('run-4', [item('CHECK', 100)])],
    ]);

    const [row] = buildPushEvaluatorHealthRows(runs, summaries);
    const counts = summarizePushEvaluatorHealth([row]);

    expect(row.state).toBe('stable');
    expect(row.unstable).toBe(true);
    expect(counts).toMatchObject({ total: 1, stable: 1, unstable: 1 });
  });

  it('weights group score by the number of scored rows', () => {
    const runs = [run('run-1', '2026-01-01T00:00:00Z')];
    const summaries = new Map([
      ['run-1', summary('run-1', [
        item('A', 100, { scoredRows: 9, expectedRows: 9 }),
        item('B', 0, { scoredRows: 1, expectedRows: 1 }),
      ])],
    ]);
    const rows = buildPushEvaluatorHealthRows(runs, summaries);
    const structure = buildPushEvaluatorGroupHealth(runs, rows).find(
      group => group.groupCode === 'STRUCTURE',
    );

    expect(structure?.points[0]?.score).toBe(90);
    expect(structure?.points[0]?.coverage).toBe(100);
  });
});
