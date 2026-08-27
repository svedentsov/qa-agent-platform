import { describe, expect, it } from 'vitest';
import {
  buildPushCheckMatrixHierarchy,
  buildPushCheckMatrixRows,
  pushCheckMatrixCellDisplayKind,
  pushCheckMatrixCellTone,
  pushCheckMatrixStatusMatches,
} from './pushCheckRunMatrixModel';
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
  totalScore: 99,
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

describe('pushCheckRunMatrixModel', () => {
  it('computes delta only against an earlier run in the same server segment', () => {
    const runs = [
      run('run-1', '2026-01-01T00:00:00Z'),
      run('run-2', '2026-01-02T00:00:00Z'),
      run('run-3', '2026-01-03T00:00:00Z'),
    ];
    const summaries = new Map([
      ['run-1', summary('run-1', [item('CHECK', 99)])],
      ['run-2', summary('run-2', [item('CHECK', 98.5)])],
      ['run-3', summary('run-3', [item('CHECK', 97)])],
    ]);
    const segments = new Map([
      ['run-1', 'segment-a'],
      ['run-2', 'segment-a'],
      ['run-3', 'segment-b'],
    ]);

    const [row] = buildPushCheckMatrixRows(runs, summaries, segments);

    expect(row.points[1]).toMatchObject({ baselineRunId: 'run-1', delta: -0.5 });
    expect(row.points[2]).toMatchObject({ baselineRunId: null, delta: null });
  });

  it('keeps missing evaluator results explicit and never converts them to zero', () => {
    const runs = [
      run('run-1', '2026-01-01T00:00:00Z'),
      run('run-2', '2026-01-02T00:00:00Z'),
    ];
    const summaries = new Map([
      ['run-1', summary('run-1', [item('CHECK', 100)])],
      ['run-2', summary('run-2', [])],
    ]);

    const [row] = buildPushCheckMatrixRows(runs, summaries, new Map());

    expect(row.points[1]).toMatchObject({ summary: null, state: 'missing', delta: null });
    expect(pushCheckMatrixCellDisplayKind(row.points[1], 'delta')).toBe('missing-result');
    expect(pushCheckMatrixCellTone(row.points[1], 'score')).toBe('missing');
  });

  it('distinguishes an absent baseline from failed and not-calculated results', () => {
    const runs = [
      run('baseline', '2026-01-01T00:00:00Z'),
      run('failed', '2026-01-02T00:00:00Z'),
      run('not-calculated', '2026-01-03T00:00:00Z'),
    ];
    const summaries = new Map([
      ['baseline', summary('baseline', [item('CHECK', 99)])],
      ['failed', summary('failed', [item('CHECK', null, {
        failedRows: 10,
        status: 'NOT_CALCULATED',
      })])],
      ['not-calculated', summary('not-calculated', [item('CHECK', null)])],
    ]);
    const [row] = buildPushCheckMatrixRows(runs, summaries, new Map([
      ['baseline', 'segment-a'],
      ['failed', 'segment-a'],
      ['not-calculated', 'segment-a'],
    ]));

    expect(pushCheckMatrixCellDisplayKind(row.points[0], 'delta')).toBe('no-baseline');
    expect(pushCheckMatrixCellDisplayKind(row.points[1], 'delta')).toBe('failed');
    expect(pushCheckMatrixCellDisplayKind(row.points[2], 'delta')).toBe('not-calculated');
  });

  it('surfaces partial coverage as state while retaining its score', () => {
    const runs = [run('run-1', '2026-01-01T00:00:00Z')];
    const summaries = new Map([
      ['run-1', summary('run-1', [item('CHECK', 98, {
        status: 'PARTIAL',
        observedRows: 9,
        scoredRows: 8,
        missingRows: 1,
        coveragePercent: 80,
      })])],
    ]);

    const [row] = buildPushCheckMatrixRows(runs, summaries, new Map());

    expect(row.latestPoint.state).toBe('partial');
    expect(row.latestPoint.summary?.averageScore).toBe(98);
    expect(pushCheckMatrixStatusMatches(row, 'partial')).toBe(true);
    expect(pushCheckMatrixCellTone(row.latestPoint, 'state')).toBe('watch');
  });

  it('builds the macrogroup and family hierarchy from all evaluator rows', () => {
    const runs = [run('run-1', '2026-01-01T00:00:00Z')];
    const summaries = new Map([
      ['run-1', summary('run-1', [
        item('A', 100, { familyCode: 'LENGTH' }),
        item('B', 99, { familyCode: 'COMPOSITION' }),
      ])],
    ]);
    const rows = buildPushCheckMatrixRows(runs, summaries, new Map());
    const hierarchy = buildPushCheckMatrixHierarchy(rows);
    const structure = hierarchy.find(group => group.groupCode === 'STRUCTURE');

    expect(structure?.count).toBe(2);
    expect(structure?.families.map(family => family.familyCode)).toEqual([
      'COMPOSITION',
      'LENGTH',
    ]);
  });
});
