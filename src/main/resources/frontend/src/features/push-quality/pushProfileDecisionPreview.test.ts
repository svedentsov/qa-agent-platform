import { describe, expect, it } from 'vitest';
import type { PushScoreFormulaDefinition } from './pushProfileApi';
import { defaultPushScoreDecisionPolicy } from './pushProfileDecisionPolicy';
import {
  buildPushServerDecisionScenarios,
  requirePushDecisionScenarioPreview,
} from './pushProfileDecisionPreview';
import type { PushScoreFormulaPreview } from './pushQualityApiContract.generated';

const formula: PushScoreFormulaDefinition = {
  schemaVersion: 'push-profile-score-formula-v2',
  reducer: 'WEIGHTED_MEAN',
  groups: [
    { groupId: 'QUALITY', label: 'Качество', weight: 70, order: 0 },
    { groupId: 'LANGUAGE', label: 'Язык', weight: 30, order: 1 },
  ],
  evaluatorWeights: [
    { evaluatorCode: 'TOV_PART_COHERENCE', evaluatorVersionId: 'version-core', groupId: 'QUALITY', weight: 60 },
    { evaluatorCode: 'TOV_USER_BENEFIT', evaluatorVersionId: 'version-benefit', groupId: 'QUALITY', weight: 40 },
    { evaluatorCode: 'TOV_RUSSIAN_SYNTAX', evaluatorVersionId: 'version-language', groupId: 'LANGUAGE', weight: 100 },
  ],
  missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
  minimumCoverage: 0.9,
  displayBands: [
    { bandCode: 'LOW', label: 'Низкое', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
    { bandCode: 'HIGH', label: 'Высокое', lowerInclusive: 0.5, upperExclusive: 1, colorToken: 'success' },
  ],
  roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
};

const evaluatorBindings = formula.evaluatorWeights.map(member => ({
  evaluatorCode: member.evaluatorCode,
  evaluatorVersionId: member.evaluatorVersionId,
}));

describe('generated server decision preview scenario adapter', () => {
  it('probes the real group and check boundaries without using excluded members as zone targets', () => {
    const configured: PushScoreFormulaDefinition = {
      ...formula,
      groups: formula.groups.map(group => ({ ...group, participatesInCalculation: group.groupId !== 'LANGUAGE' })),
      evaluatorWeights: formula.evaluatorWeights.map(member => ({
        ...member, participatesInCalculation: member.evaluatorCode !== 'TOV_PART_COHERENCE',
      })),
      displayBands: [
        { bandCode: 'LOW', label: 'Низкое', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
        { bandCode: 'MEDIUM', label: 'Среднее', lowerInclusive: 0.5, upperExclusive: 0.8, colorToken: 'warning' },
        { bandCode: 'HIGH', label: 'Высокое', lowerInclusive: 0.8, upperExclusive: 1, colorToken: 'success' },
      ],
      scoreBandOverrides: [
        { scope: 'GROUP', target: 'QUALITY', redLowerInclusive: 0, yellowLowerInclusive: 0.4, greenLowerInclusive: 0.7 },
        { scope: 'EVALUATOR', target: 'TOV_USER_BENEFIT', redLowerInclusive: 0, yellowLowerInclusive: 0.2, greenLowerInclusive: 0.9 },
      ],
    };
    const policy = defaultPushScoreDecisionPolicy({ scoreFormula: configured, evaluatorBindings });
    policy.zoneRules = ['ROW', 'GROUP', 'EVALUATOR'].map(scope => ({
      scope: scope as 'ROW' | 'GROUP' | 'EVALUATOR', zone: 'LOW', action: 'BLOCK',
    }));
    const scenarios = buildPushServerDecisionScenarios(configured, policy, new Set(), evaluatorBindings)
      .filter(scenario => scenario.id.startsWith('server-zone-'));
    expect(scenarios).toHaveLength(18);
    for (const scope of ['row', 'group', 'evaluator']) {
      const cells = scenarios.filter(scenario => scenario.id.startsWith(`server-zone-${scope}-`))
        .map(scenario => scenario.request.evaluatorResults);
      const values = cells.map(row => row.find(cell => cell.evaluatorCode === 'TOV_USER_BENEFIT')?.rawScore);
      const thresholds = scope === 'row' ? [0.4999, 0.5, 0.7999, 0.8]
        : scope === 'group' ? [0.3999, 0.4, 0.6999, 0.7] : [0.1999, 0.2, 0.8999, 0.9];
      expect(values).toEqual([0, ...thresholds, 1]);
      for (const row of cells) {
        expect(row.every(cell => cell.rawScore == null
          || cell.rawScore === Number(cell.rawScore.toFixed(4)))).toBe(true);
        expect(row.filter(cell => cell.evaluatorCode !== 'TOV_USER_BENEFIT')
          .every(cell => cell.rawScore === 1)).toBe(true);
      }
    }
  });

  it('builds every §7.3 case with typed execution states and hard-gate evidence', () => {
    const policy = defaultPushScoreDecisionPolicy({ scoreFormula: formula, evaluatorBindings });
    const scenarios = buildPushServerDecisionScenarios(
      formula,
      policy,
      new Set(['TOV_PART_COHERENCE', 'TOV_USER_BENEFIT']),
      evaluatorBindings,
    );
    const byId = new Map(scenarios.map(scenario => [scenario.id, scenario]));

    expect(scenarios).toHaveLength(13);
    expect(byId.get('server-llm-09999')?.request.evaluatorResults).toEqual(
      expect.arrayContaining([expect.objectContaining({
        evaluatorCode: 'TOV_PART_COHERENCE',
        executionState: 'COMPLETED',
        rawScore: 0.9999,
      })]),
    );
    expect(byId.get('server-not-applicable')?.request.evaluatorResults)
      .toEqual(expect.arrayContaining([expect.objectContaining({
        executionState: 'NOT_APPLICABLE',
      })]));
    expect(byId.get('server-failed')?.request.evaluatorResults)
      .toEqual(expect.arrayContaining([expect.objectContaining({
        executionState: 'MODEL_ERROR',
      })]));
    expect(byId.get('server-hard-gate')?.request.signals).toMatchObject({
      maximumSeverity: 'CRITICAL',
      deterministicCriticalHardGate: true,
      evidencePresent: true,
    });
    expect(byId.get('server-fully-na-group')?.request.evaluatorResults)
      .toEqual(expect.arrayContaining([expect.objectContaining({
        evaluatorCode: 'TOV_RUSSIAN_SYNTAX',
        executionState: 'NOT_APPLICABLE',
      })]));
    expect(byId.get('server-unequal-weights')?.title).toContain('группы QUALITY 70% / LANGUAGE 30%');
    expect(byId.get('server-unequal-weights')?.title).toContain('QUALITY 60/40%');
    for (const scenario of scenarios) {
      expect(scenario.request.evaluatorResults).toHaveLength(formula.evaluatorWeights.length);
      expect(scenario.request.evaluatorResults.every(cell => Boolean(cell.evaluatorVersionId)))
        .toBe(true);
    }
  });

  it('includes a non-scoring check in server scenarios only when its blocking rule is enabled', () => {
    const nonScoringBinding = {
      evaluatorCode: 'TOV_QUESTION_MARK',
      evaluatorVersionId: 'version-non-scoring',
    };
    const basePolicy = defaultPushScoreDecisionPolicy({ scoreFormula: formula, evaluatorBindings });
    const policy = {
      ...basePolicy,
      floorRules: [...basePolicy.floorRules, {
        scope: 'EVALUATOR' as const,
        targets: [nonScoringBinding.evaluatorCode],
        minimumScore: 0.75,
        operator: 'GREATER_THAN_OR_EQUAL' as const,
        onBreach: 'REVIEW' as const,
        allowAdvisory: true,
        hardGate: true,
      }],
    };
    const scenarios = buildPushServerDecisionScenarios(
      formula,
      policy,
      new Set(['TOV_PART_COHERENCE']),
      [...evaluatorBindings, nonScoringBinding],
    );
    const byId = new Map(scenarios.map(scenario => [scenario.id, scenario]));

    expect(scenarios).toHaveLength(16);
    for (const scenario of scenarios) {
      expect(scenario.request.evaluatorResults).toEqual(expect.arrayContaining([
        expect.objectContaining({
          evaluatorCode: nonScoringBinding.evaluatorCode,
          evaluatorVersionId: nonScoringBinding.evaluatorVersionId,
        }),
      ]));
      expect(scenario.request.evaluatorResults).toHaveLength(formula.evaluatorWeights.length + 1);
    }
    expect(byId.get('server-non-scoring-hard-gate-not-applicable')?.request.evaluatorResults)
      .toEqual(expect.arrayContaining([expect.objectContaining({
        evaluatorCode: nonScoringBinding.evaluatorCode,
        executionState: 'NOT_APPLICABLE',
      })]));
    expect(byId.get('server-non-scoring-hard-gate-breached')?.request.evaluatorResults)
      .toEqual(expect.arrayContaining([expect.objectContaining({
        evaluatorCode: nonScoringBinding.evaluatorCode,
        executionState: 'COMPLETED',
        rawScore: 0,
      })]));
    expect(byId.get('server-non-scoring-hard-gate-failed')?.request.evaluatorResults)
      .toEqual(expect.arrayContaining([expect.objectContaining({
        evaluatorCode: nonScoringBinding.evaluatorCode,
        executionState: 'MODEL_ERROR',
      })]));
  });

  it('includes a neutral non-scoring check so the server can validate it while blocking is disabled', () => {
    const nonScoringBinding = {
      evaluatorCode: 'TOV_QUESTION_MARK',
      evaluatorVersionId: 'version-non-scoring',
    };
    const basePolicy = defaultPushScoreDecisionPolicy({ scoreFormula: formula, evaluatorBindings });
    const policy = {
      ...basePolicy,
      floorRules: [...basePolicy.floorRules, {
        scope: 'EVALUATOR' as const,
        targets: [nonScoringBinding.evaluatorCode],
        minimumScore: 0.75,
        operator: 'GREATER_THAN_OR_EQUAL' as const,
        onBreach: 'REVIEW' as const,
        allowAdvisory: true,
        hardGate: false,
      }],
    };

    const scenarios = buildPushServerDecisionScenarios(
      formula,
      policy,
      new Set(['TOV_PART_COHERENCE']),
      [...evaluatorBindings, nonScoringBinding],
    );

    expect(scenarios).toHaveLength(13);
    expect(scenarios.every(scenario => scenario.request.evaluatorResults.some(
      result => result.evaluatorCode === nonScoringBinding.evaluatorCode
        && result.evaluatorVersionId === nonScoringBinding.evaluatorVersionId,
    ))).toBe(true);
    expect(scenarios.every(scenario => scenario.request.evaluatorResults.length === (
      formula.evaluatorWeights.length + 1
    ))).toBe(true);
    expect(scenarios.find(scenario => (
      scenario.id === 'server-non-scoring-hard-gate-not-applicable'
    ))).toBeUndefined();
  });

  it('accepts nullable coverage for a server-authoritative fully N/A result', () => {
    const preview: PushScoreFormulaPreview = {
      contractVersion: 'push-score-decision-policy-preview-v1',
      engineVersion: 'push-weighted-group-score-v1',
      formulaDigest: 'formula-digest',
      score: null,
      displayScore: null,
      bandCode: null,
      groups: [],
      evaluators: [],
      scoreState: 'UNAVAILABLE',
      coverage: null,
      finalVerdict: 'REVIEW',
      decisionPolicyOutcome: {
        policySnapshotVersion: 'push-score-decision-policy-snapshot-v1',
        policyDigest: 'policy-digest',
        observedScore: null,
        scoreBandVerdict: null,
        policyVerdict: 'REVIEW',
        incompleteActionApplied: true,
        floorEvaluations: [],
        firedFloors: [],
        decisionSources: ['INCOMPLETE_RESULT'],
      },
      reasonCodes: ['SCORE_UNAVAILABLE'],
      decisionPolicyVersion: 'push-score-decision-policy-v1',
      decisionPolicyDigest: 'policy-digest',
    };

    const narrowed = requirePushDecisionScenarioPreview(preview);
    expect(narrowed.coverage).toBeNull();
    expect(narrowed.decisionPolicyVersion).toBe('push-score-decision-policy-v1');
    expect(narrowed.decisionPolicyOutcome.policySnapshotVersion)
      .toBe('push-score-decision-policy-snapshot-v1');
  });

  it('normalizes omitted nullable coverage from the server wire response', () => {
    const preview = {
      contractVersion: 'push-score-decision-policy-preview-v1',
      engineVersion: 'push-weighted-group-score-v1',
      formulaDigest: 'formula-digest',
      score: null,
      displayScore: null,
      bandCode: null,
      groups: [],
      evaluators: [],
      scoreState: 'UNAVAILABLE' as const,
      finalVerdict: 'REVIEW' as const,
      decisionPolicyOutcome: {
        policySnapshotVersion: 'push-score-decision-policy-snapshot-v1' as const,
        policyDigest: 'policy-digest',
        observedScore: null,
        scoreBandVerdict: null,
        policyVerdict: 'REVIEW' as const,
        incompleteActionApplied: true,
        floorEvaluations: [],
        firedFloors: [],
        decisionSources: ['INCOMPLETE_RESULT' as const],
      },
      reasonCodes: ['SCORE_UNAVAILABLE'],
      decisionPolicyVersion: 'push-score-decision-policy-v1' as const,
      decisionPolicyDigest: 'policy-digest',
    } satisfies Omit<PushScoreFormulaPreview, 'coverage'>;

    const narrowed = requirePushDecisionScenarioPreview(preview);

    expect(narrowed.coverage).toBeNull();
  });
});
