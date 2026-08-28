import { describe, expect, it } from 'vitest';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import {
  buildFormulaGroupLanes,
  buildUiGroupLanes,
  pushDynamicsCheckDelta,
  pushDynamicsDelta,
  pushDynamicsRunDelta,
} from './pushQualityDynamicsModel';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';

const run = (runId: string, completedAt: string): PushEvaluationHistoryItem => ({
  runId,
  status: 'COMPLETED',
  completedAt,
  updatedAt: completedAt,
  createdAt: completedAt,
} as PushEvaluationHistoryItem);

const evaluator = (
  evaluatorCode: string,
  averageScore: number,
  scoredRows: number,
  expectedRows: number,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode,
  evaluatorName: evaluatorCode,
  evaluatorDescription: null,
  familyCode: 'LENGTH',
  scoreGroupId: 'CONTENT',
  expectedRows,
  observedRows: scoredRows,
  scoredRows,
  notApplicableRows: 0,
  failedRows: 0,
  missingRows: expectedRows - scoredRows,
  coveragePercent: (scoredRows / expectedRows) * 100,
  averageScore,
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
  totalRows: 50,
  totalEvaluators: items.length,
  items,
});

describe('pushQualityDynamicsModel', () => {
  it('weights group score by scored rows and coverage by expected rows', () => {
    const runs = [run('run-1', '2026-08-01T10:00:00Z')];
    const summaries = new Map([
      ['run-1', summary('run-1', [
        evaluator('length', 80, 10, 50),
        evaluator('composition', 100, 30, 50),
      ])],
    ]);

    const structure = buildUiGroupLanes(
      runs,
      summaries,
      new Map([['run-1', 'segment-a']]),
    ).find(lane => lane.id === 'STRUCTURE');

    expect(structure?.points[0]?.score).toBe(95);
    expect(structure?.points[0]?.coverage).toBe(40);
    expect(structure?.points[0]?.checkCount).toBe(2);
    expect(structure?.points[0]?.scoredRows).toBe(40);
    expect(structure?.points[0]?.expectedRows).toBe(100);
    expect(structure?.points[0]?.statusCounts).toEqual({
      COMPLETED: 2,
      PARTIAL: 0,
      NOT_CALCULATED: 0,
    });
  });

  it('does not calculate a delta across comparability segments', () => {
    const runs = [
      run('run-1', '2026-08-01T10:00:00Z'),
      run('run-2', '2026-08-02T10:00:00Z'),
    ];
    const summaries = new Map([
      ['run-1', summary('run-1', [evaluator('length', 90, 50, 50)])],
      ['run-2', summary('run-2', [evaluator('length', 80, 50, 50)])],
    ]);
    const structure = buildUiGroupLanes(
      runs,
      summaries,
      new Map([['run-1', 'segment-a'], ['run-2', 'segment-b']]),
    ).find(lane => lane.id === 'STRUCTURE')!;

    expect(pushDynamicsDelta(structure.points, 1)).toBeNull();
  });

  it('does not calculate a delta when both server segments are missing', () => {
    const runs = [
      run('run-1', '2026-08-01T10:00:00Z'),
      run('run-2', '2026-08-02T10:00:00Z'),
    ];
    const summaries = new Map([
      ['run-1', summary('run-1', [evaluator('length', 90, 50, 50)])],
      ['run-2', summary('run-2', [evaluator('length', 80, 50, 50)])],
    ]);
    const structure = buildUiGroupLanes(runs, summaries, new Map())
      .find(lane => lane.id === 'STRUCTURE')!;

    expect(pushDynamicsDelta(structure.points, 1)).toBeNull();
    expect(pushDynamicsRunDelta(runs, 1, new Map())).toBeNull();
  });

  it('calculates the run delta only for an explicit matching server segment', () => {
    const runs = [
      { ...run('run-1', '2026-08-01T10:00:00Z'), totalScore: 96 },
      { ...run('run-2', '2026-08-02T10:00:00Z'), totalScore: 92 },
    ];

    expect(pushDynamicsRunDelta(
      runs,
      1,
      new Map([['run-1', 'segment-a'], ['run-2', 'segment-a']]),
    )).toBe(-4);
    expect(pushDynamicsRunDelta(
      runs,
      1,
      new Map([['run-1', 'segment-a'], ['run-2', 'segment-b']]),
    )).toBeNull();
  });

  it('calculates evaluator delta only inside a comparable server segment', () => {
    const first = evaluator('length', 96, 50, 50);
    const second = evaluator('length', 92, 50, 50);
    const runs = [
      run('run-1', '2026-08-01T10:00:00Z'),
      run('run-2', '2026-08-02T10:00:00Z'),
    ];
    const summaries = new Map([
      ['run-1', summary('run-1', [first])],
      ['run-2', summary('run-2', [second])],
    ]);
    const structure = buildUiGroupLanes(
      runs,
      summaries,
      new Map([['run-1', 'segment-a'], ['run-2', 'segment-a']]),
    ).find(lane => lane.id === 'STRUCTURE')!;

    expect(pushDynamicsCheckDelta(structure, 1, 'length')).toBe(-4);
  });

  it('builds dynamic formula lanes and normalizes fractional coverage', () => {
    const runs = [run('run-1', '2026-08-01T10:00:00Z')];
    const explanation = {
      numericScore: {
        groups: [{
          groupId: 'CONTENT',
          label: 'Контент',
          configuredWeightPercent: 60,
          displayScore: 92,
          score: 92,
          coverage: 0.98,
        }],
      },
    } as PushScoreExplanationV1;

    const lanes = buildFormulaGroupLanes(
      runs,
      new Map([['run-1', explanation]]),
      new Map([['run-1', summary('run-1', [evaluator('length', 92, 49, 50)])]]),
      new Map([['run-1', 'segment-a']]),
    );

    expect(lanes).toHaveLength(1);
    expect(lanes[0]?.label).toBe('Контент');
    expect(lanes[0]?.points[0]?.coverage).toBe(98);
    expect(lanes[0]?.points[0]?.configuredWeightPercent).toBe(60);
  });
});
