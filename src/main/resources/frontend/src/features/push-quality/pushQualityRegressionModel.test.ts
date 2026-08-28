import { describe, expect, it } from 'vitest';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummaryItem,
} from './types';
import {
  buildPushRegressionRows,
  buildPushWeightedContributions,
  previousComparablePushRunId,
} from './pushQualityRegressionModel';

const evaluator = (
  code: string,
  score: number,
  coveragePercent: number,
  failedRows = 0,
): PushEvaluatorResultSummaryItem => ({
  evaluatorCode: code,
  evaluatorName: code,
  evaluatorDescription: null,
  familyCode: 'STYLE',
  scoreGroupId: 'language',
  expectedRows: 10,
  observedRows: 10,
  scoredRows: 10 - failedRows,
  notApplicableRows: 0,
  failedRows,
  missingRows: 0,
  coveragePercent,
  averageScore: score,
  inputTokens: 10,
  outputTokens: 5,
  processingDurationMillis: 100,
  usageAvailable: true,
  status: failedRows ? 'PARTIAL' : 'COMPLETED',
});

describe('pushQualityRegressionModel', () => {
  it('never emits evaluator deltas for an incompatible pair', () => {
    const [row] = buildPushRegressionRows(
      [evaluator('tone', 99, 100)],
      [evaluator('tone', 91, 80, 2)],
      false,
      'ui-groups',
    );
    expect(row?.delta).toBeNull();
    expect(row?.coverageDelta).toBeNull();
  });

  it('classifies score and coverage regressions for compatible runs', () => {
    const [row] = buildPushRegressionRows(
      [evaluator('tone', 99, 100)],
      [evaluator('tone', 96, 90, 1)],
      true,
      'ui-groups',
    );
    expect(row).toMatchObject({
      delta: -3,
      coverageDelta: -10,
      state: 'REGRESSION',
    });
  });

  it('keeps waterfall unavailable when formula digests differ', () => {
    const baseline = {
      numericScore: {
        formulaDigest: 'formula-a',
        scoreState: 'COMPLETE' as const,
        groups: [{
          groupId: 'language',
          label: 'Язык',
          weightedContribution: 30,
        }],
      },
    };
    const candidate = {
      numericScore: {
        formulaDigest: 'formula-b',
        scoreState: 'COMPLETE' as const,
        groups: [{
          groupId: 'language',
          label: 'Язык',
          weightedContribution: 29,
        }],
      },
    };
    expect(buildPushWeightedContributions(baseline, candidate, true)).toEqual({
      available: false,
      reason: 'Формулы score различаются; вклад нельзя вычитать как одну шкалу.',
      items: [],
    });
  });

  it('builds honest weighted contribution deltas for the same formula', () => {
    const explanation = (value: number) => ({
      numericScore: {
        formulaDigest: 'formula-a',
        scoreState: 'COMPLETE' as const,
        groups: [{
          groupId: 'language',
          label: 'Язык',
          weightedContribution: value,
        }],
      },
    });
    expect(buildPushWeightedContributions(
      explanation(30),
      explanation(28.5),
      true,
    ).items[0]?.delta).toBe(-1.5);
  });

  it('finds only an earlier run in the same server segment', () => {
    const run = (runId: string, createdAt: string) => ({
      runId,
      createdAt,
      updatedAt: createdAt,
      completedAt: createdAt,
    } as PushEvaluationHistoryItem);
    const runs = [
      run('a', '2026-08-01T00:00:00Z'),
      run('b', '2026-08-02T00:00:00Z'),
      run('c', '2026-08-03T00:00:00Z'),
    ];
    expect(previousComparablePushRunId(
      runs,
      'c',
      new Map([['a', 's1'], ['b', 's2'], ['c', 's1']]),
    )).toBe('a');
  });
});
