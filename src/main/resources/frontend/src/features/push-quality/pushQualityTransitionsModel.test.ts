import { describe, expect, it } from 'vitest';
import {
  buildPushTransitionEvidence,
  buildPushTransitionMatchedRows,
  buildPushTransitionSnapshot,
  pushTransitionCell,
  pushTransitionColumnTotal,
  pushTransitionDirection,
  pushTransitionImpact,
  pushTransitionPairCandidates,
  pushTransitionRowTotal,
  resolvePushTransitionPair,
} from './pushQualityTransitionsModel';
import type {
  PushCompareResponse,
  PushEvaluationHistoryItem,
} from './types';

const historyRun = (
  runId: string,
  totalRows: number,
): PushEvaluationHistoryItem => ({
  runId,
  totalRows,
} as PushEvaluationHistoryItem);

const compareResponse = (
  baselineRunId: string,
  candidateRunId: string,
  compatible: boolean,
): PushCompareResponse => ({
  projectId: 'project-1',
  baselineRunId,
  candidateRunId,
  populationCompatibilityStatus: compatible ? 'COMPATIBLE' : 'DIFFERENT',
  populationReasons: compatible ? [] : ['TOTAL_POPULATION_DIFFERS'],
  metrics: [{
    metricKey: 'batch_quality_score',
    comparabilityStatus: compatible ? 'COMPARABLE' : 'INCOMPATIBLE',
    reasons: compatible ? [] : ['CONFIG_FINGERPRINT_MISMATCH'],
    baseline: {} as never,
    candidate: {} as never,
    delta: compatible ? 0.4 : null,
  }],
});

describe('pushQualityTransitionsModel', () => {
  it('keeps verdict transitions and matching states in separate populations', () => {
    const snapshot = buildPushTransitionSnapshot('system-verdict');

    expect(snapshot.matchedPopulation).toBe(62);
    expect(snapshot.baselinePopulation).toBe(65);
    expect(snapshot.candidatePopulation).toBe(67);
    expect(snapshot.onlyBaseline).toBe(2);
    expect(snapshot.onlyCandidate).toBe(4);
    expect(snapshot.unmatched).toBe(1);
    expect(pushTransitionRowTotal(snapshot, 'PASS')).toBe(58);
    expect(pushTransitionColumnTotal(snapshot, 'PASS')).toBe(59);
  });

  it('classifies movement by semantic rank rather than color', () => {
    const snapshot = buildPushTransitionSnapshot('system-verdict');

    expect(pushTransitionDirection('REVIEW', 'PASS', snapshot.categories))
      .toBe('improved');
    expect(pushTransitionDirection('PASS', 'REVIEW', snapshot.categories))
      .toBe('regressed');
    expect(pushTransitionDirection('REVIEW', 'REVIEW', snapshot.categories))
      .toBe('stable');
    expect(pushTransitionImpact(snapshot)).toMatchObject({
      improved: 2,
      regressed: 1,
      stable: 59,
      net: 1,
      resolvedProblems: 1,
      unchangedProblems: 2,
    });
  });

  it('uses only row-result outcome vocabulary in evaluator outcome mode', () => {
    const snapshot = buildPushTransitionSnapshot('evaluator-outcome');

    expect(snapshot.categories.map(category => category.id)).toEqual([
      'COMPLETED',
      'ABSTAINED',
      'SKIPPED',
      'UNAVAILABLE',
      'FAILED',
      'NOT_CALCULATED',
    ]);
    expect(snapshot.candidatePopulation).toBe(5494);
    expect(snapshot.categories.some(category => category.id === 'PARTIAL')).toBe(false);
  });

  it('applies UI, formula and evaluator scopes independently', () => {
    const all = buildPushTransitionSnapshot('system-verdict');
    const ui = buildPushTransitionSnapshot('system-verdict', {
      uiGroup: 'language',
      formulaGroup: 'all',
      evaluator: 'all',
    });
    const formula = buildPushTransitionSnapshot('system-verdict', {
      uiGroup: 'all',
      formulaGroup: 'content-quality',
      evaluator: 'all',
    });
    const evaluator = buildPushTransitionSnapshot('system-verdict', {
      uiGroup: 'all',
      formulaGroup: 'all',
      evaluator: 'clarity',
    });

    expect(ui.matchedPopulation).toBeLessThan(all.matchedPopulation);
    expect(formula.matchedPopulation).toBeLessThan(ui.matchedPopulation);
    expect(evaluator.matchedPopulation).toBeLessThan(formula.matchedPopulation);
    expect(evaluator.baselinePopulation).toBe(
      evaluator.matchedPopulation + evaluator.onlyBaseline + evaluator.unmatched,
    );
  });

  it('builds matched row drill-down and lazy evidence from the selected cell', () => {
    const snapshot = buildPushTransitionSnapshot('system-verdict');
    const cell = pushTransitionCell(snapshot, 'REVIEW', 'PASS');
    const rows = buildPushTransitionMatchedRows(snapshot, cell);

    expect(rows).toHaveLength(1);
    expect(rows[0]).toMatchObject({
      baselineState: 'REVIEW',
      candidateState: 'PASS',
      baselineSystemVerdict: 'REVIEW',
      candidateSystemVerdict: 'PASS',
    });
    expect(rows[0].candidateScore).toBeGreaterThan(rows[0].baselineScore);
    expect(buildPushTransitionEvidence(rows[0])).toMatchObject({
      rowId: rows[0].stableRowId,
    });
  });

  it('prioritizes equal-population pairs and skips the nearer false segment match', () => {
    const runs = [
      historyRun('baseline-67', 67),
      historyRun('nearer-174', 174),
      historyRun('candidate-67', 67),
      historyRun('latest-holdout-20', 20),
    ];
    const segments = new Map([
      ['baseline-67', 'segment-a'],
      ['nearer-174', 'segment-a'],
      ['candidate-67', 'segment-a'],
      ['latest-holdout-20', 'segment-b'],
    ]);

    expect(pushTransitionPairCandidates(runs, segments)).toEqual([{
      baselineRunId: 'baseline-67',
      candidateRunId: 'candidate-67',
    }]);
  });

  it('accepts a recommended pair only after compare API confirms it', async () => {
    const candidates = [
      { baselineRunId: 'nearer', candidateRunId: 'candidate' },
      { baselineRunId: 'confirmed', candidateRunId: 'candidate' },
    ];
    const probes: string[] = [];

    const result = await resolvePushTransitionPair(candidates, async (baseline, candidate) => {
      probes.push(baseline);
      return compareResponse(baseline, candidate, baseline === 'confirmed');
    });

    expect(probes).toEqual(['nearer', 'confirmed']);
    expect(result).toMatchObject({
      baselineRunId: 'confirmed',
      candidateRunId: 'candidate',
      compare: { populationCompatibilityStatus: 'COMPATIBLE' },
    });
  });

  it('allocates the bounded probe budget across candidates before alternatives', async () => {
    const runs = Array.from({ length: 6 }, (_, index) => historyRun(`run-${index}`, 20));
    const candidates = pushTransitionPairCandidates(runs, new Map(), null, 5);

    expect(candidates).toEqual([
      { baselineRunId: 'run-4', candidateRunId: 'run-5' },
      { baselineRunId: 'run-3', candidateRunId: 'run-4' },
      { baselineRunId: 'run-2', candidateRunId: 'run-3' },
      { baselineRunId: 'run-1', candidateRunId: 'run-2' },
      { baselineRunId: 'run-0', candidateRunId: 'run-1' },
    ]);

    const resolved = await resolvePushTransitionPair(candidates, async (baseline, candidate) => (
      compareResponse(baseline, candidate, baseline === 'run-0' && candidate === 'run-1')
    ));
    expect(resolved).toMatchObject({
      baselineRunId: 'run-0',
      candidateRunId: 'run-1',
    });
  });
});
