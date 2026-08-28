import { describe, expect, it } from 'vitest';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
} from './types';
import {
  buildPushCoverageLossReasons,
  buildPushCoverageTrust,
  buildPushFormulaGroupRows,
  prioritizePushCoverageEvaluators,
  pushCoveragePercent,
} from './pushCoverageDebuggerModel';

const run = {
  status: 'COMPLETED',
  completedChecks: 80,
  totalChecks: 82,
} as PushEvaluationHistoryItem;

const explanation = {
  totalsMatch: true,
  versionsConsistent: true,
  numericScore: {
    scoreState: 'INCOMPLETE',
    coverage: 0.946,
    minimumCoverage: 0.9,
    groups: [
      {
        groupId: 'LANGUAGE_STYLE',
        label: 'Язык и стиль',
        configuredWeightPercent: 20,
        effectiveWeight: 0.2,
        score: 98,
        displayScore: 98,
        weightedContribution: 19.6,
        coverage: 0.95,
        applicableWeight: 0.196,
        completedWeight: 0.19,
        failedWeight: 0.004,
        notApplicableWeight: 0.004,
        scoredRowCount: 64,
      },
    ],
  },
} as PushScoreExplanationV1;

const summary = {
  totalEvaluators: 2,
  items: [
    {
      evaluatorCode: 'STABLE',
      evaluatorName: 'Стабильная',
      expectedRows: 67,
      observedRows: 67,
      scoredRows: 67,
      notApplicableRows: 0,
      failedRows: 0,
      missingRows: 0,
      coveragePercent: 100,
      averageScore: 99,
      status: 'COMPLETED',
    },
    {
      evaluatorCode: 'PARTIAL',
      evaluatorName: 'Неполная',
      expectedRows: 67,
      observedRows: 65,
      scoredRows: 62,
      notApplicableRows: 2,
      failedRows: 1,
      missingRows: 2,
      coveragePercent: 92.5,
      averageScore: 98,
      status: 'PARTIAL',
    },
  ],
} as PushEvaluatorResultSummary;

describe('pushCoverageDebuggerModel', () => {
  it('normalizes fractional and already-percent values', () => {
    expect(pushCoveragePercent(0.946)).toBeCloseTo(94.6);
    expect(pushCoveragePercent(94.6)).toBeCloseTo(94.6);
    expect(pushCoveragePercent(null)).toBeNull();
  });

  it('keeps incomplete coverage as a warning even for a high score', () => {
    const trust = buildPushCoverageTrust(run, explanation, summary);
    expect(trust.tone).toBe('warning');
    expect(trust.label).toBe('Доверять с оговорками');
    expect(trust.warningCount).toBeGreaterThan(0);
  });

  it('explains every denominator loss with the correct population', () => {
    const reasons = buildPushCoverageLossReasons(summary);
    expect(reasons.find(reason => reason.id === 'not-applicable')).toMatchObject({
      count: 2,
      denominator: 134,
    });
    expect(reasons.find(reason => reason.id === 'partial')).toMatchObject({
      count: 1,
      denominator: 2,
    });
  });

  it('marks formula groups partial without converting failed weight to score zero', () => {
    expect(buildPushFormulaGroupRows(explanation.numericScore)[0]).toMatchObject({
      state: 'PARTIAL',
      failedWeight: 0.004,
      score: 98,
    });
  });

  it('puts incomplete evaluators before stable ones', () => {
    expect(prioritizePushCoverageEvaluators(summary.items)[0]?.evaluatorCode)
      .toBe('PARTIAL');
  });
});
