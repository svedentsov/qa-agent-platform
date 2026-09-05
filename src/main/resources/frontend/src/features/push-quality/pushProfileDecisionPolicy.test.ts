import { describe, expect, it } from 'vitest';
import type {
  PushScoreDecisionPolicy,
  PushScoreFormulaDefinition,
} from './pushProfileApi';
import {
  buildPushDecisionBoundaryPreview,
  buildPushDecisionScenarioPreview,
  comparePushDecisionPolicyToMigratedBaseline,
  defaultPushScoreDecisionPolicy,
  matchesPushScoreThreshold,
  PUSH_SCORE_BATCH_ACTIONS,
  PUSH_SCORE_QUALITY_ZONES,
  PUSH_SCORE_ZONE_ACTIONS,
  PUSH_SCORE_ZONE_SCOPES,
  pushDecisionPolicyErrors,
  pushDecisionVerdictForScore,
  removePushScoreFloorRule,
  setPushScoreZoneAction,
  upsertPushScoreFloorRule,
} from './pushProfileDecisionPolicy';
import type { PushScoreZoneRule } from './pushQualityApiContract.generated';

const CORE_CODE = 'TOV_PART_COHERENCE';

const formula = (): PushScoreFormulaDefinition => ({
  schemaVersion: 'push-profile-score-formula-v2',
  reducer: 'WEIGHTED_MEAN',
  groups: [
    { groupId: 'QUALITY', label: 'Качество', weight: 70, order: 0 },
    { groupId: 'LANGUAGE', label: 'Язык', weight: 30, order: 1 },
  ],
  evaluatorWeights: [
    { evaluatorCode: CORE_CODE, evaluatorVersionId: 'version-core', groupId: 'QUALITY', weight: 60 },
    { evaluatorCode: 'TOV_BENEFIT', evaluatorVersionId: 'version-benefit', groupId: 'QUALITY', weight: 40 },
    { evaluatorCode: 'TOV_LANGUAGE', evaluatorVersionId: 'version-language', groupId: 'LANGUAGE', weight: 100 },
  ],
  missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
  minimumCoverage: 0.9,
  displayBands: [
    { bandCode: 'LOW', label: 'Низкое качество', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
    { bandCode: 'MEDIUM', label: 'Требует внимания', lowerInclusive: 0.5, upperExclusive: 0.8, colorToken: 'warning' },
    { bandCode: 'HIGH', label: 'Высокое качество', lowerInclusive: 0.8, upperExclusive: 1, colorToken: 'success' },
  ],
  roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
});

const policy = (): PushScoreDecisionPolicy => defaultPushScoreDecisionPolicy({
  scoreFormula: formula(),
  evaluatorBindings: [
    { evaluatorCode: CORE_CODE },
    { evaluatorCode: 'TOV_BENEFIT' },
    { evaluatorCode: 'TOV_LANGUAGE' },
  ],
});

const zoneRules = (): PushScoreZoneRule[] => PUSH_SCORE_ZONE_SCOPES.flatMap((scope, scopeIndex) => (
  PUSH_SCORE_QUALITY_ZONES.map((zone, zoneIndex) => ({
    scope,
    zone,
    action: PUSH_SCORE_ZONE_ACTIONS[(scopeIndex + zoneIndex) % PUSH_SCORE_ZONE_ACTIONS.length],
  }))
));

describe('push profile decision policy presentation model', () => {
  it('uses inclusive/exclusive row boundaries without conflating display bands', () => {
    const candidate = policy();

    expect(pushDecisionVerdictForScore(candidate, 0.6499)).toBe('REVIEW');
    expect(pushDecisionVerdictForScore(candidate, 0.65)).toBe('WARN');
    expect(pushDecisionVerdictForScore(candidate, 0.7999)).toBe('WARN');
    expect(pushDecisionVerdictForScore(candidate, 0.8)).toBe('PASS');
    expect(pushDecisionVerdictForScore(candidate, 1)).toBe('PASS');
    expect(buildPushDecisionBoundaryPreview(candidate, formula()).map(probe => probe.id))
      .toEqual(['zero', 'before-warn', 'warn', 'before-pass', 'pass', 'one']);
  });

  it('covers all nine plan scenarios and keeps LLM fractional scores out of BLOCK', () => {
    const scenarios = buildPushDecisionScenarioPreview(policy(), formula());
    const byId = new Map(scenarios.map(scenario => [scenario.id, scenario]));
    const required = [
      'all-one',
      'core-llm-074',
      'exact-one-guard',
      'one-real-zero-among-ones',
      'failures-5',
      'failures-10',
      'failures-over-10',
      'not-applicable',
      'failed-result',
      'real-zero',
      'fully-na-group',
      'platform-hard-gate',
      'unequal-weights',
    ];

    expect(Array.from(byId.keys())).toEqual(expect.arrayContaining(required));
    expect(byId.get('exact-one-guard')).toMatchObject({ score: 0.9999, verdict: 'PASS' });
    expect(byId.get('core-llm-074')).toMatchObject({
      displayBand: 'Высокое качество (HIGH)',
      verdict: 'REVIEW',
      source: 'FLOOR',
    });
    expect(byId.get('failures-5')?.verdict).toBe('PASS');
    expect(byId.get('failures-10')?.verdict).toBe('PASS');
    expect(byId.get('failures-over-10')).toMatchObject({
      state: 'INCOMPLETE', verdict: 'REVIEW', source: 'COMPLETENESS',
    });
    expect(byId.get('not-applicable')?.explanation).toContain('знаменателя');
    expect(byId.get('failed-result')?.coverage).toBeLessThan(0.9);
    expect(byId.get('real-zero')).toMatchObject({ score: 0, state: 'COMPLETE' });
    expect(byId.get('fully-na-group')).toMatchObject({ state: 'COMPLETE' });
    expect(byId.get('unequal-weights')).toMatchObject({
      score: 0.802,
      effectiveContributions: '0.252 + 0.280 + 0.270 = 0.802',
    });
    expect(byId.get('platform-hard-gate')).toMatchObject({
      verdict: 'BLOCK', source: 'PLATFORM_HARD_GATE',
    });
  });

  it('rejects exact-one, invalid hardgate values, and legacy BLOCK actions for profile-owned continuous floors', () => {
    const invalid = {
      ...policy(),
      floorRules: [{
        scope: 'EVALUATOR',
        targets: [CORE_CODE],
        minimumScore: 1,
        onBreach: 'BLOCK',
        allowAdvisory: false,
        hardGate: 'yes',
      }],
    } as unknown as PushScoreDecisionPolicy;

    expect(pushDecisionPolicyErrors(invalid, {
      scoreFormula: formula(),
      evaluatorBindings: [{ evaluatorCode: CORE_CODE }],
    })).toEqual(expect.arrayContaining([
      'Нижний порог непрерывной проверки должен быть от 0 до значения меньше 1.',
      'Нижний порог профиля может ухудшить решение до требования проверки (REVIEW); блокировка настраивается отдельно параметром «Блокирующая».',
      'Параметр «Блокирующая» нижнего порога должен иметь логическое значение.',
    ]));
  });

  it('accepts every configured batch action but rejects an unsafe PASS action', () => {
    const context = {
      scoreFormula: formula(),
      evaluatorBindings: [{ evaluatorCode: CORE_CODE }],
    };
    for (const action of PUSH_SCORE_BATCH_ACTIONS) {
      const candidate = {
        ...policy(),
        batchPolicy: {
          ...policy().batchPolicy,
          partialFailureAction: action,
          incompleteAuditAction: action,
          belowMinimumAction: action,
        },
      };
      expect(pushDecisionPolicyErrors(candidate, context)).toEqual([]);
    }

    const invalid = {
      ...policy(),
      batchPolicy: {
        ...policy().batchPolicy,
        partialFailureAction: 'PASS',
      },
    } as unknown as PushScoreDecisionPolicy;
    expect(pushDecisionPolicyErrors(invalid, context)).toContain(
      'Пакетная политика должна наследовать худшее решение по строке; для каждого события выберите «Предупреждение», «Требует проверки» или «Блокировать».',
    );

    const previewPolicy = {
      ...policy(),
      batchPolicy: {
        ...policy().batchPolicy,
        partialFailureAction: 'BLOCK' as const,
      },
    };
    const partial = buildPushDecisionScenarioPreview(previewPolicy, formula())
      .find(scenario => scenario.id === 'batch-partial');
    expect(partial).toMatchObject({ verdict: 'BLOCK', source: 'BATCH' });
    expect(partial?.explanation).toContain('Блокировать');
  });

  it('rejects row boundaries with more than five fractional digits', () => {
    const invalid = policy();
    invalid.rowVerdictBands = [
      { verdict: 'REVIEW', minInclusive: 0, maxExclusive: 0.6500000000004 },
      { verdict: 'WARN', minInclusive: 0.6500000000004, maxExclusive: 0.8 },
      { verdict: 'PASS', minInclusive: 0.8, maxInclusive: 1 },
    ];

    expect(pushDecisionPolicyErrors(invalid, {
      scoreFormula: formula(),
      evaluatorBindings: [{ evaluatorCode: CORE_CODE }],
    })).toContain('Границы решений должны содержать не более 5 знаков после запятой.');
  });

  it('requires exactly one upper-boundary field for every row band', () => {
    const invalid = policy();
    invalid.rowVerdictBands[2] = {
      ...invalid.rowVerdictBands[2],
      maxExclusive: 1,
      maxInclusive: 1,
    };

    expect(pushDecisionPolicyErrors(invalid, {
      scoreFormula: formula(),
      evaluatorBindings: [{ evaluatorCode: CORE_CODE }],
    })).toContain(
      'Диапазоны решений должны без разрывов покрывать [0, 1] в порядке REVIEW → WARN → PASS.',
    );
  });

  it('compares the whole migrated policy semantics and coverage', () => {
    const scoreFormula = formula();
    const evaluatorBindings = [
      { evaluatorCode: CORE_CODE },
      { evaluatorCode: 'TOV_BENEFIT' },
      { evaluatorCode: 'TOV_LANGUAGE' },
      { evaluatorCode: 'ADVISORY_CHECK' },
    ];
    const context = { scoreFormula, evaluatorBindings };
    const baseline = defaultPushScoreDecisionPolicy(context);
    expect(comparePushDecisionPolicyToMigratedBaseline(baseline, context)).toMatchObject({
      policyMatches: true,
      coverageMatches: true,
      matches: true,
      rowBandMatches: [true, true, true],
      floorRuleMatches: [true],
      batchPolicyMatches: true,
    });

    const candidates: PushScoreDecisionPolicy[] = [
      {
        ...baseline,
        rowVerdictBands: baseline.rowVerdictBands.map((band, index) => index === 0
          ? { ...band, maxExclusive: 0.64 }
          : index === 1 ? { ...band, minInclusive: 0.64 } : band),
      },
      {
        ...baseline,
        floorRules: [...baseline.floorRules, {
          scope: 'GROUP', targets: ['QUALITY'], minimumScore: 0.75,
          operator: 'GREATER_THAN_OR_EQUAL',
          onBreach: 'REVIEW', allowAdvisory: false,
        }],
      },
      {
        ...baseline,
        floorRules: [...baseline.floorRules, {
          scope: 'EVALUATOR', targets: ['ADVISORY_CHECK'], minimumScore: 0.75,
          operator: 'GREATER_THAN_OR_EQUAL',
          onBreach: 'REVIEW', allowAdvisory: true,
        }],
      },
      { ...baseline, floorRules: [] },
      {
        ...baseline,
        floorRules: [{
          scope: 'EVALUATOR', targets: ['TOV_BENEFIT'], minimumScore: 0.75,
          operator: 'GREATER_THAN_OR_EQUAL',
          onBreach: 'REVIEW', allowAdvisory: false,
        }],
      },
      {
        ...baseline,
        batchPolicy: { ...baseline.batchPolicy, minimumScore: 0.01 },
      },
      {
        ...baseline,
        batchPolicy: { ...baseline.batchPolicy, partialFailureAction: 'WARN' },
      },
      { ...baseline, incompleteResultAction: 'PASS' } as unknown as PushScoreDecisionPolicy,
      {
        ...baseline,
        platformHardGatePolicyVersion: 'push-hard-gates-v2',
      } as unknown as PushScoreDecisionPolicy,
    ];
    candidates.forEach(candidate => {
      expect(comparePushDecisionPolicyToMigratedBaseline(candidate, context).matches).toBe(false);
    });

    const changedCoverage = { ...scoreFormula, minimumCoverage: 0.8 };
    expect(comparePushDecisionPolicyToMigratedBaseline(baseline, {
      ...context,
      scoreFormula: changedCoverage,
    })).toMatchObject({ policyMatches: true, coverageMatches: false, matches: false });
  });

  it('normalizes floor order/grouping but marks a mixed baseline and custom rule changed', () => {
    const secondCore = 'TOV_MESSAGE_SPECIFICITY';
    const scoreFormula = {
      ...formula(),
      evaluatorWeights: [
        ...formula().evaluatorWeights,
        {
          evaluatorCode: secondCore,
          evaluatorVersionId: 'version-second-core',
          groupId: 'QUALITY',
          weight: 1,
        },
      ],
    };
    const context = {
      scoreFormula,
      evaluatorBindings: [
        { evaluatorCode: CORE_CODE },
        { evaluatorCode: secondCore },
        { evaluatorCode: 'TOV_BENEFIT' },
        { evaluatorCode: 'TOV_LANGUAGE' },
      ],
    };
    const baseline = defaultPushScoreDecisionPolicy(context);
    const baselineFloor = baseline.floorRules[0];
    const splitAndReordered = {
      ...baseline,
      floorRules: [...baselineFloor.targets].reverse().map(target => ({
        ...baselineFloor,
        targets: [target],
      })),
    };
    expect(comparePushDecisionPolicyToMigratedBaseline(splitAndReordered, context).matches)
      .toBe(true);

    const mixed = {
      ...baseline,
      floorRules: [{
        ...baselineFloor,
        targets: [baselineFloor.targets[0], 'TOV_BENEFIT'],
      }],
    };
    expect(comparePushDecisionPolicyToMigratedBaseline(mixed, context)).toMatchObject({
      policyMatches: false,
      matches: false,
      floorRuleMatches: [false],
    });

    const duplicated = {
      ...baseline,
      floorRules: [baselineFloor, { ...baselineFloor }],
    };
    expect(comparePushDecisionPolicyToMigratedBaseline(duplicated, context)).toMatchObject({
      policyMatches: false,
      floorSetMatches: false,
      floorRuleMatches: [false, false],
    });
  });

  it('does not create a non-advisory migrated floor for a binding outside formula membership', () => {
    const scoringFormula = formula();
    scoringFormula.evaluatorWeights = scoringFormula.evaluatorWeights.filter(member => (
      member.evaluatorCode !== CORE_CODE
    ));

    expect(defaultPushScoreDecisionPolicy({
      scoreFormula: scoringFormula,
      evaluatorBindings: [{ evaluatorCode: CORE_CODE }],
    }).floorRules).toEqual([]);
  });

  it('applies every threshold operator at the exact boundary', () => {
    expect(matchesPushScoreThreshold(0.75, 0.75, 'EQUAL')).toBe(true);
    expect(matchesPushScoreThreshold(0.74, 0.75, 'EQUAL')).toBe(false);
    expect(matchesPushScoreThreshold(0.75, 0.75, 'GREATER_THAN')).toBe(false);
    expect(matchesPushScoreThreshold(0.7501, 0.75, 'GREATER_THAN')).toBe(true);
    expect(matchesPushScoreThreshold(0.75, 0.75, 'GREATER_THAN_OR_EQUAL')).toBe(true);
    expect(matchesPushScoreThreshold(0.7499, 0.75, 'GREATER_THAN_OR_EQUAL')).toBe(false);
    expect(matchesPushScoreThreshold(0.75, 0.75, 'LESS_THAN')).toBe(false);
    expect(matchesPushScoreThreshold(0.7499, 0.75, 'LESS_THAN')).toBe(true);
    expect(matchesPushScoreThreshold(0.75, 0.75, 'LESS_THAN_OR_EQUAL')).toBe(true);
    expect(matchesPushScoreThreshold(0.7501, 0.75, 'LESS_THAN_OR_EQUAL')).toBe(false);
  });

  it('keeps hardgate separate from the review action and surfaces a blocking breach', () => {
    const blocking = upsertPushScoreFloorRule(
      policy(),
      'EVALUATOR',
      CORE_CODE,
      0.75,
      'GREATER_THAN_OR_EQUAL',
      true,
    );
    expect(blocking.floorRules).toEqual(expect.arrayContaining([
      expect.objectContaining({
        scope: 'EVALUATOR',
        targets: [CORE_CODE],
        onBreach: 'REVIEW',
        hardGate: true,
      }),
    ]));

    const blockingScenario = new Map(
      buildPushDecisionScenarioPreview(blocking, formula())
        .map(scenario => [scenario.id, scenario]),
    ).get('core-llm-074');
    expect(blockingScenario).toMatchObject({
      verdict: 'BLOCK',
      source: 'FLOOR',
    });
    expect(blockingScenario?.explanation).toContain('включённая блокировка');

    const reviewOnly = upsertPushScoreFloorRule(
      blocking,
      'EVALUATOR',
      CORE_CODE,
      0.75,
      'GREATER_THAN_OR_EQUAL',
      false,
    );
    expect(reviewOnly.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes(CORE_CODE)
    ))?.hardGate).toBe(false);
  });

  it('keeps the explicit advisory flag while an evaluator floor is configured and removes only that target', () => {
    const advisory = upsertPushScoreFloorRule(
      policy(),
      'EVALUATOR',
      'ADVISORY_CHECK',
      0.8,
      'GREATER_THAN_OR_EQUAL',
      true,
      true,
    );
    const withSecondAdvisory = upsertPushScoreFloorRule(
      advisory,
      'EVALUATOR',
      'SECOND_ADVISORY_CHECK',
      0.7,
      'LESS_THAN',
      false,
      true,
    );

    expect(advisory.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes('ADVISORY_CHECK')
    ))).toEqual(expect.objectContaining({
      allowAdvisory: true,
      minimumScore: 0.8,
      hardGate: true,
    }));

    const withoutFirstAdvisory = removePushScoreFloorRule(
      withSecondAdvisory,
      'EVALUATOR',
      'ADVISORY_CHECK',
    );
    expect(withoutFirstAdvisory.floorRules.some(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes('ADVISORY_CHECK')
    ))).toBe(false);
    expect(withoutFirstAdvisory.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes('SECOND_ADVISORY_CHECK')
    ))).toEqual(expect.objectContaining({
      allowAdvisory: true,
      operator: 'LESS_THAN',
    }));
  });

  it('upserts a group floor without dropping evaluator floors or creating duplicates', () => {
    const baseline = policy();
    const withGroupFloor = upsertPushScoreFloorRule(
      baseline,
      'GROUP',
      'QUALITY',
      0.55,
    );

    expect(withGroupFloor.floorRules).toEqual(expect.arrayContaining([
      expect.objectContaining({
        scope: 'EVALUATOR',
        targets: [CORE_CODE],
        minimumScore: 0.75,
      }),
      expect.objectContaining({
        scope: 'GROUP',
        targets: ['QUALITY'],
        minimumScore: 0.55,
        operator: 'GREATER_THAN_OR_EQUAL',
        onBreach: 'REVIEW',
        allowAdvisory: false,
      }),
    ]));

    const updated = upsertPushScoreFloorRule(
      withGroupFloor,
      'GROUP',
      'QUALITY',
      0.65,
    );
    expect(updated.floorRules.filter(rule => (
      rule.scope === 'GROUP' && rule.targets.includes('QUALITY')
    ))).toHaveLength(1);
    expect(updated.floorRules.find(rule => (
      rule.scope === 'GROUP' && rule.targets.includes('QUALITY')
    ))?.minimumScore).toBe(0.65);

    const lessThan = upsertPushScoreFloorRule(
      updated,
      'GROUP',
      'QUALITY',
      0.65,
      'LESS_THAN',
    );
    expect(lessThan.floorRules.find(rule => (
      rule.scope === 'GROUP' && rule.targets.includes('QUALITY')
    ))?.operator).toBe('LESS_THAN');
  });

  it('adds, replaces, and removes one common zone action without dropping other rules or fields', () => {
    const initial = {
      ...policy(),
      batchPolicy: { ...policy().batchPolicy, minimumScore: 0.25 },
      zoneRules: [
        { scope: 'ROW', zone: 'LOW', action: 'WARN' },
        { scope: 'GROUP', zone: 'HIGH', action: 'BLOCK' },
      ] satisfies PushScoreZoneRule[],
    };

    const changed = setPushScoreZoneAction(initial, 'ROW', 'LOW', 'REVIEW');
    expect(changed).toMatchObject({
      batchPolicy: initial.batchPolicy,
      zoneRules: [
        { scope: 'ROW', zone: 'LOW', action: 'REVIEW' },
        { scope: 'GROUP', zone: 'HIGH', action: 'BLOCK' },
      ],
    });
    expect(initial.zoneRules).toEqual([
      { scope: 'ROW', zone: 'LOW', action: 'WARN' },
      { scope: 'GROUP', zone: 'HIGH', action: 'BLOCK' },
    ]);

    const removed = setPushScoreZoneAction(changed, 'ROW', 'LOW', 'NONE');
    expect(removed.zoneRules).toEqual([
      { scope: 'GROUP', zone: 'HIGH', action: 'BLOCK' },
    ]);

    const empty = setPushScoreZoneAction(removed, 'GROUP', 'HIGH', 'NONE');
    const { zoneRules: _removedZoneRules, ...withoutZones } = initial;
    expect(empty).toEqual(withoutZones);
  });

  it('accepts the nine common cells but rejects a tenth and duplicate cells', () => {
    const context = { scoreFormula: formula(), evaluatorBindings: [{ evaluatorCode: CORE_CODE }] };
    const nine = zoneRules();
    expect(nine).toHaveLength(9);
    expect(pushDecisionPolicyErrors({ ...policy(), zoneRules: nine }, context)).toEqual([]);

    const duplicate = { ...policy(), zoneRules: [
      { scope: 'ROW', zone: 'LOW', action: 'WARN' },
      { scope: 'ROW', zone: 'LOW', action: 'BLOCK' },
    ] satisfies PushScoreZoneRule[] };
    expect(pushDecisionPolicyErrors(duplicate, context)).toContain(
      'Для каждой области и цветовой зоны допустимо только одно действие.',
    );

    const tenth = { ...policy(), zoneRules: [...nine, nine[0]] };
    expect(pushDecisionPolicyErrors(tenth, context)).toEqual(expect.arrayContaining([
      'Допустимо не более девяти действий по зонам.',
      'Для каждой области и цветовой зоны допустимо только одно действие.',
    ]));
  });

  it('rejects unknown zone enums and policies without all standard quality zones', () => {
    const context = { scoreFormula: formula(), evaluatorBindings: [{ evaluatorCode: CORE_CODE }] };
    const unknownEnum = {
      ...policy(),
      zoneRules: [{ scope: 'ROW', zone: 'LOW', action: 'ESCALATE' }],
    } as unknown as PushScoreDecisionPolicy;
    expect(pushDecisionPolicyErrors(unknownEnum, context)).toContain(
      'Выберите поддерживаемую область, цветовую зону и действие.',
    );

    const withoutGreen = {
      ...formula(),
      displayBands: formula().displayBands.filter(band => band.bandCode !== 'HIGH'),
    };
    const candidate = {
      ...policy(),
      zoneRules: [{ scope: 'ROW', zone: 'LOW', action: 'BLOCK' }],
    } satisfies PushScoreDecisionPolicy;
    expect(pushDecisionPolicyErrors(candidate, {
      scoreFormula: withoutGreen,
      evaluatorBindings: [{ evaluatorCode: CORE_CODE }],
    })).toContain(
      'Действия по зонам требуют трёх диапазонов качества: красного, жёлтого и зелёного.',
    );
    expect(pushDecisionPolicyErrors(candidate, {
      ...context,
      scoreFormula: {
        ...formula(),
        displayBands: [...formula().displayBands, {
          bandCode: 'CUSTOM', label: 'Другой диапазон',
          lowerInclusive: 0.9, upperExclusive: 1, colorToken: 'neutral',
        }],
      },
    })).toContain(
      'Действия по зонам требуют трёх диапазонов качества: красного, жёлтого и зелёного.',
    );
  });

  it('includes changed zone actions in baseline comparison while ignoring their order', () => {
    const context = { scoreFormula: formula(), evaluatorBindings: [{ evaluatorCode: CORE_CODE }] };
    const baseline = policy();
    const changedRules: PushScoreZoneRule[] = [
      { scope: 'ROW', zone: 'LOW', action: 'BLOCK' },
      { scope: 'GROUP', zone: 'MEDIUM', action: 'WARN' },
    ];
    const changed = { ...baseline, zoneRules: changedRules };
    const reordered = { ...baseline, zoneRules: [...changedRules].reverse() };

    expect(comparePushDecisionPolicyToMigratedBaseline(baseline, context)).toMatchObject({
      policyMatches: true,
      matches: true,
    });
    expect(comparePushDecisionPolicyToMigratedBaseline(changed, context)).toMatchObject({
      policyMatches: false,
      matches: false,
    });
    expect(comparePushDecisionPolicyToMigratedBaseline(changed, context))
      .toEqual(comparePushDecisionPolicyToMigratedBaseline(reordered, context));
  });
});
