import { describe, expect, it } from 'vitest';
import type {
  PushProfileForm as GeneratedPushProfileForm,
  PushScoreFormulaDefinition as GeneratedPushScoreFormulaDefinition,
} from './pushProfileApi';
import type {
  PushProfileFormV2 as PushProfileForm,
  PushScoreFormulaDefinitionV3 as PushScoreFormulaDefinition,
} from './pushProfileScoreFormula';
import {
  buildPushWeightRebalanceProposal,
  pushScoreTopLevelWeightTotal,
  canEqualizePushScoreFormulaWeights,
  createPushScoreGroupId,
  defaultPushScoreFormula,
  distributedPushWeights,
  equalizePushScoreFormulaWeights,
  normalizePushProfileFormForScoring,
  hydratePushProfileFormForReadOnly,
  pushScoreBandDefaults,
  pushScoreBandValuesFor,
  assignUnassignedPushScoreEvaluators,
  pushScoreFormulaWeightCapacityIssues,
  reconcilePushScoreFormulaPreservingWeights,
  removePushScoreFormulaMemberPreservingWeights,
  upsertPushScoreBandOverride,
} from './pushProfileScoreFormula';
import { defaultPushScoreDecisionPolicy } from './pushProfileDecisionPolicy';

const bindings = (suffix = 'v1'): PushProfileForm['evaluatorBindings'] => [
  { evaluatorCode: 'CORE', evaluatorVersionId: `core-${suffix}`, enabled: true },
  { evaluatorCode: 'BENEFIT', evaluatorVersionId: `benefit-${suffix}`, enabled: true },
  { evaluatorCode: 'LANGUAGE', evaluatorVersionId: `language-${suffix}`, enabled: true },
];

const formula = (): PushScoreFormulaDefinition => ({
  schemaVersion: 'push-profile-score-formula-v3',
  reducer: 'WEIGHTED_MEAN',
  groups: [
    { groupId: 'QUALITY', label: 'Качество', weight: 70, order: 0, enabled: true },
    { groupId: 'LANGUAGE', label: 'Язык', weight: 30, order: 1, enabled: true },
  ],
  evaluatorWeights: [
    { evaluatorCode: 'CORE', evaluatorVersionId: 'core-v1', groupId: 'QUALITY', weight: 60, enabled: true },
    { evaluatorCode: 'BENEFIT', evaluatorVersionId: 'benefit-v1', groupId: 'QUALITY', weight: 40, enabled: true },
    { evaluatorCode: 'LANGUAGE', evaluatorVersionId: 'language-v1', groupId: 'LANGUAGE', weight: 100, enabled: true },
  ],
  missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
  minimumCoverage: 0.9,
  displayBands: [
    { bandCode: 'LOW', label: 'Низкое', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
    { bandCode: 'HIGH', label: 'Высокое', lowerInclusive: 0.5, upperExclusive: 1, colorToken: 'success' },
  ],
  roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
});

const decisionPolicyFor = (
  scoreFormula: PushScoreFormulaDefinition,
  evaluatorBindings: PushProfileForm['evaluatorBindings'],
) => defaultPushScoreDecisionPolicy({
  scoreFormula: scoreFormula as unknown as GeneratedPushScoreFormulaDefinition,
  evaluatorBindings: evaluatorBindings as unknown as GeneratedPushProfileForm['evaluatorBindings'],
});

describe('push score formula structural edits', () => {
  it('proposes redistribution after excluding a group without changing its saved settings', () => {
    const source = formula();
    source.groups[0].participatesInCalculation = false;
    expect(pushScoreTopLevelWeightTotal(source)).toBe(30);
    const proposal = buildPushWeightRebalanceProposal(source)!;
    expect(proposal.changes).toEqual([{ scope: 'GROUP', id: 'LANGUAGE', from: 30, to: 100 }]);
    expect(proposal.formula.groups[0]).toEqual(source.groups[0]);
    expect(proposal.formula.evaluatorWeights).toEqual(source.evaluatorWeights);
    expect(pushScoreTopLevelWeightTotal(proposal.formula)).toBe(100);
    expect(buildPushWeightRebalanceProposal(proposal.formula)).toBeNull();
    proposal.formula.groups[0] = { ...source.groups[0], participatesInCalculation: true };
    expect(pushScoreTopLevelWeightTotal(proposal.formula)).toBe(170);
    expect(pushScoreTopLevelWeightTotal(buildPushWeightRebalanceProposal(proposal.formula)!.formula)).toBe(100);
  });

  it('generates opaque UUID-derived ids for new groups without collisions', () => {
    const first = createPushScoreGroupId();
    const second = createPushScoreGroupId([first]);

    expect(first).toMatch(/^GROUP_[A-Z0-9]+$/);
    expect(first.length).toBeLessThanOrEqual(80);
    expect(second).toMatch(/^GROUP_[A-Z0-9]+$/);
    expect(second).not.toBe(first);
  });

  it('preserves custom 70/30 and 60/40 weights during exact-version rebind', () => {
    const rebound = reconcilePushScoreFormulaPreservingWeights(formula(), bindings('v2'));

    expect(rebound.groups.map(group => group.weight)).toEqual([70, 30]);
    expect(rebound.evaluatorWeights.map(member => member.weight)).toEqual([60, 40, 100]);
    expect(rebound.evaluatorWeights.map(member => member.evaluatorVersionId))
      .toEqual(['core-v2', 'benefit-v2', 'language-v2']);
    expect(buildPushWeightRebalanceProposal(rebound)).toBeNull();
  });

  it('reads defaults and persists independent group/evaluator band overrides', () => {
    const source = formula();

    expect(pushScoreBandDefaults(source)).toEqual({
      redLowerInclusive: 0,
      yellowLowerInclusive: 0.5,
      greenLowerInclusive: 0.5,
    });
    const withGroup = upsertPushScoreBandOverride(
      source,
      'GROUP',
      'QUALITY',
      { redLowerInclusive: 0.1, yellowLowerInclusive: 0.4, greenLowerInclusive: 0.9 },
    );
    const withEvaluator = upsertPushScoreBandOverride(
      withGroup,
      'EVALUATOR',
      'CORE',
      { redLowerInclusive: 0.05, yellowLowerInclusive: 0.3, greenLowerInclusive: 0.8 },
    );

    expect(pushScoreBandValuesFor(withEvaluator, 'GROUP', 'QUALITY')).toEqual({
      redLowerInclusive: 0.1,
      yellowLowerInclusive: 0.4,
      greenLowerInclusive: 0.9,
    });
    expect(pushScoreBandValuesFor(withEvaluator, 'EVALUATOR', 'CORE')).toEqual({
      redLowerInclusive: 0.05,
      yellowLowerInclusive: 0.3,
      greenLowerInclusive: 0.8,
    });
    expect(pushScoreBandValuesFor(withEvaluator, 'EVALUATOR', 'LANGUAGE'))
      .toEqual(pushScoreBandDefaults(source));
  });

  it('keeps selected evaluators outside explicit groups as standalone participants', () => {
    const nextBindings = [
      ...bindings(),
      { evaluatorCode: 'NEW_LLM', evaluatorVersionId: 'new-v1', enabled: true },
    ];
    const materialized = assignUnassignedPushScoreEvaluators(
      formula(),
      nextBindings,
    );

    expect(materialized.groups.map(group => group.weight)).toEqual([69, 30]);
    expect(materialized.evaluatorWeights).toEqual(expect.arrayContaining([
      expect.objectContaining({
        evaluatorCode: 'NEW_LLM',
        groupId: null,
        weight: 1,
      }),
    ]));
    expect(assignUnassignedPushScoreEvaluators(formula(), nextBindings))
      .toEqual(materialized);

    const longCode = `LONG_${'X'.repeat(110)}`;
    const longResult = assignUnassignedPushScoreEvaluators(
      formula(),
      [...bindings(), { evaluatorCode: longCode, evaluatorVersionId: 'long-v1', enabled: true }],
    );
    expect(longResult.groups).toHaveLength(2);
    expect(longResult.evaluatorWeights.at(-1)?.groupId).toBeNull();
  });

  it('normalizes a profile form before preview and draft persistence', () => {
    const nextBindings = [
      ...bindings(),
      { evaluatorCode: 'NEW_LLM', evaluatorVersionId: 'new-v1', enabled: true },
    ];
    const source: PushProfileForm = {
      schemaVersion: 'push-evaluation-profile-v2',
      name: 'Профиль',
      description: null,
      preset: 'RECOMMENDED',
      evaluatorBindings: nextBindings,
      scoreFormula: formula(),
    };

    const normalized = normalizePushProfileFormForScoring(source);

    expect(normalized.evaluatorBindings).toEqual(source.evaluatorBindings);
    expect(normalized.schemaVersion).toBe('push-evaluation-profile-v2');
    expect(normalized.scoreFormula?.schemaVersion).toBe('push-profile-score-formula-v3');
    expect(normalized.evaluatorBindings.every(binding => typeof binding.enabled === 'boolean'))
      .toBe(true);
    expect(normalized.scoreFormula?.evaluatorWeights).toHaveLength(4);
    expect(normalized.scoreFormula?.groups).toHaveLength(2);
    expect(normalized.scoreFormula?.groups.every(group => typeof group.enabled === 'boolean'))
      .toBe(true);
    expect(normalized.scoreFormula?.evaluatorWeights.every(member => (
      typeof member.enabled === 'boolean'
    ))).toBe(true);
    expect(normalized.scoreFormula?.evaluatorWeights.at(-1)?.groupId).toBeNull();
  });

  it('hydrates missing historic status flags as enabled without changing snapshot participation', () => {
    const legacyFormula = {
      ...formula(),
      schemaVersion: 'push-profile-score-formula-v2',
      groups: formula().groups.map(({ enabled: _enabled, ...group }) => ({
        ...group,
        participatesInCalculation: true,
      })),
      evaluatorWeights: formula().evaluatorWeights.map(({ enabled: _enabled, ...member }) => ({
        ...member,
        participatesInCalculation: true,
      })),
    };
    const historical = {
      schemaVersion: 'push-evaluation-profile-v1',
      name: 'Исторический профиль',
      description: null,
      preset: 'RECOMMENDED',
      evaluatorBindings: bindings().map(({ enabled: _enabled, ...binding }) => binding),
      scoreFormula: legacyFormula,
    } as unknown as PushProfileForm;

    const editableDraft = normalizePushProfileFormForScoring(historical);
    const readOnlySnapshot = hydratePushProfileFormForReadOnly(historical);

    for (const hydrated of [editableDraft, readOnlySnapshot]) {
      expect(hydrated.schemaVersion).toBe('push-evaluation-profile-v2');
      expect(hydrated.scoreFormula?.schemaVersion).toBe('push-profile-score-formula-v3');
      expect(hydrated.evaluatorBindings.every(binding => binding.enabled)).toBe(true);
      expect(hydrated.scoreFormula?.groups.every(group => group.enabled)).toBe(true);
      expect(hydrated.scoreFormula?.evaluatorWeights.every(member => member.enabled)).toBe(true);
      expect(hydrated.scoreFormula?.groups.map(group => group.participatesInCalculation))
        .toEqual([true, true]);
    }
    expect(readOnlySnapshot.scoreFormula?.evaluatorWeights).toEqual(
      legacyFormula.evaluatorWeights.map(member => ({ ...member, enabled: true })),
    );
  });

  it('rebalances only enabled participating members and preserves every inactive configured weight', () => {
    const source = formula();
    source.evaluatorWeights[1] = {
      ...source.evaluatorWeights[1],
      enabled: false,
      weight: 40,
    };

    expect(pushScoreTopLevelWeightTotal(source)).toBe(100);
    const proposal = buildPushWeightRebalanceProposal(source);

    expect(proposal?.changes).toEqual([{
      scope: 'EVALUATOR',
      id: 'CORE',
      groupId: 'QUALITY',
      from: 60,
      to: 100,
    }]);
    expect(proposal?.formula.evaluatorWeights.find(member => member.evaluatorCode === 'CORE')?.weight)
      .toBe(100);
    expect(proposal?.formula.evaluatorWeights.find(member => member.evaluatorCode === 'BENEFIT'))
      .toMatchObject({ enabled: false, weight: 40 });
    expect(proposal?.formula.evaluatorWeights.find(member => member.evaluatorCode === 'LANGUAGE')?.weight)
      .toBe(100);

    const excludedGroup = {
      ...source,
      groups: source.groups.map(group => group.groupId === 'QUALITY'
        ? { ...group, enabled: false }
        : group),
    };
    const groupProposal = buildPushWeightRebalanceProposal(excludedGroup);
    expect(groupProposal?.changes).toEqual([{
      scope: 'GROUP', id: 'LANGUAGE', from: 30, to: 100,
    }]);
    expect(groupProposal?.formula.groups.find(group => group.groupId === 'QUALITY'))
      .toMatchObject({ enabled: false, weight: 70 });
    expect(groupProposal?.formula.evaluatorWeights.filter(member => (
      member.groupId === 'QUALITY'
    ))).toEqual(source.evaluatorWeights.filter(member => member.groupId === 'QUALITY'));
  });

  it('does not reinsert an explicitly excluded evaluator into the score formula', () => {
    const nextBindings = [
      ...bindings(),
      { evaluatorCode: 'NEW_ADVISORY', evaluatorVersionId: 'new-advisory-v1', enabled: true },
    ];
    const scoreFormula = formula();
    const basePolicy = decisionPolicyFor(scoreFormula, nextBindings);
    const source: PushProfileForm = {
      schemaVersion: 'push-evaluation-profile-v2',
      name: 'Профиль',
      description: null,
      preset: 'RECOMMENDED',
      evaluatorBindings: nextBindings,
      scoreFormula,
      decisionPolicy: {
        ...basePolicy,
        floorRules: [
          ...basePolicy.floorRules,
          {
            scope: 'EVALUATOR',
            targets: ['NEW_ADVISORY'],
            minimumScore: 0.75,
            operator: 'GREATER_THAN_OR_EQUAL',
            onBreach: 'REVIEW',
            allowAdvisory: true,
            hardGate: false,
          },
        ],
      },
    };

    const normalized = normalizePushProfileFormForScoring(source);

    expect(normalized.evaluatorBindings.map(binding => binding.evaluatorCode))
      .toContain('NEW_ADVISORY');
    expect(normalized.scoreFormula?.evaluatorWeights.map(member => member.evaluatorCode))
      .not.toContain('NEW_ADVISORY');
  });

  it('migrates an inactive legacy formula member into an excluded check without a weight', () => {
    const scoreFormula = {
      ...formula(),
      evaluatorWeights: formula().evaluatorWeights.map(member => (
        member.evaluatorCode === 'BENEFIT'
          ? { ...member, participatesInCalculation: false }
          : member
      )),
    };
    const source: PushProfileForm = {
      schemaVersion: 'push-evaluation-profile-v2',
      name: 'Профиль',
      description: null,
      preset: 'RECOMMENDED',
      evaluatorBindings: bindings(),
      scoreFormula,
      decisionPolicy: decisionPolicyFor(scoreFormula, bindings()),
    };

    const normalized = normalizePushProfileFormForScoring(source);

    expect(normalized.scoreFormula?.evaluatorWeights.map(member => member.evaluatorCode))
      .not.toContain('BENEFIT');
    expect(normalized.decisionPolicy?.floorRules.find(rule => (
      rule.scope === 'EVALUATOR' && rule.targets.includes('BENEFIT')
    ))).toMatchObject({
      allowAdvisory: true,
      hardGate: false,
    });
  });

  it('keeps a newly selected binding outside the formula until explicit score membership', () => {
    const nextBindings = [
      ...bindings(),
      { evaluatorCode: 'NEW_LLM', evaluatorVersionId: 'new-v1', enabled: true },
    ];
    const outsideFormula = reconcilePushScoreFormulaPreservingWeights(formula(), nextBindings);
    const scoring = reconcilePushScoreFormulaPreservingWeights(
      outsideFormula,
      nextBindings,
      { addEvaluatorCodes: ['NEW_LLM'] },
    );

    expect(outsideFormula.evaluatorWeights.map(member => member.evaluatorCode))
      .not.toContain('NEW_LLM');
    expect(scoring.evaluatorWeights).toEqual(expect.arrayContaining([
      expect.objectContaining({ evaluatorCode: 'CORE', weight: 60 }),
      expect.objectContaining({ evaluatorCode: 'BENEFIT', weight: 40 }),
      expect.objectContaining({ evaluatorCode: 'NEW_LLM', groupId: null, weight: 1 }),
    ]));

    // Reserving one percentage point from the heaviest top-level contributor
    // already produces a valid 69/30/1 formula, so no second rebalance is needed.
    expect(buildPushWeightRebalanceProposal(scoring)).toBeNull();
  });

  it('can add an active evaluator without enabling its calculation participation', () => {
    const nextBindings = [
      ...bindings(),
      { evaluatorCode: 'NEW_ACTIVE', evaluatorVersionId: 'new-active-v1', enabled: true },
    ];
    const activeButExcluded = reconcilePushScoreFormulaPreservingWeights(
      formula(),
      nextBindings,
      {
        addEvaluatorCodes: ['NEW_ACTIVE'],
        participatesInCalculation: false,
      },
    );

    expect(activeButExcluded.evaluatorWeights).toEqual(expect.arrayContaining([
      expect.objectContaining({
        evaluatorCode: 'NEW_ACTIVE',
        groupId: null,
        participatesInCalculation: false,
      }),
    ]));
  });

  it('keeps a status-activated evaluator excluded when the formula is created later', () => {
    const created = defaultPushScoreFormula(
      bindings(),
      { BENEFIT: false },
    );

    expect(created.evaluatorWeights.find(member => member.evaluatorCode === 'BENEFIT'))
      .toMatchObject({ participatesInCalculation: false });
    expect(created.evaluatorWeights.find(member => member.evaluatorCode === 'CORE'))
      .toMatchObject({ participatesInCalculation: true });
  });

  it('preserves surviving weights when a member moves and proposes a visible diff', () => {
    const moved = reconcilePushScoreFormulaPreservingWeights({
      ...formula(),
      evaluatorWeights: formula().evaluatorWeights.map(member => (
        member.evaluatorCode === 'BENEFIT'
          ? { ...member, groupId: 'LANGUAGE' }
          : member
      )),
    }, bindings());

    expect(moved.evaluatorWeights.find(member => member.evaluatorCode === 'CORE')?.weight).toBe(60);
    expect(moved.evaluatorWeights.find(member => member.evaluatorCode === 'BENEFIT')).toMatchObject({
      groupId: 'LANGUAGE', weight: 40,
    });
    const proposal = buildPushWeightRebalanceProposal(moved);
    expect(proposal).not.toBeNull();
    for (const group of proposal!.formula.groups) {
      expect(proposal!.formula.evaluatorWeights
        .filter(member => member.groupId === group.groupId)
        .reduce((sum, member) => sum + member.weight, 0)).toBe(100);
    }
  });

  it('removes a scoring member without resetting survivors or deleting its group', () => {
    const removedMember = removePushScoreFormulaMemberPreservingWeights(formula(), 'BENEFIT');

    expect(removedMember.groups.map(group => group.weight)).toEqual([70, 30]);
    expect(removedMember.evaluatorWeights).toEqual([
      expect.objectContaining({ evaluatorCode: 'CORE', weight: 60 }),
      expect.objectContaining({ evaluatorCode: 'LANGUAGE', weight: 100 }),
    ]);
    const memberProposal = buildPushWeightRebalanceProposal(removedMember);
    expect(memberProposal?.formula.evaluatorWeights).toEqual([
      expect.objectContaining({ evaluatorCode: 'CORE', weight: 100 }),
      expect.objectContaining({ evaluatorCode: 'LANGUAGE', weight: 100 }),
    ]);

    const removedGroup = removePushScoreFormulaMemberPreservingWeights(formula(), 'LANGUAGE');
    expect(removedGroup.groups).toEqual([
      { groupId: 'QUALITY', label: 'Качество', weight: 70, order: 0, enabled: true },
      { groupId: 'LANGUAGE', label: 'Язык', weight: 30, order: 1, enabled: true },
    ]);
    expect(removedGroup.evaluatorWeights.map(member => member.weight)).toEqual([60, 40]);
    expect(buildPushWeightRebalanceProposal(removedGroup)).toBeNull();
  });

  it('equalizes only current numeric weights and keeps the rest of the formula intact', () => {
    const source = formula();
    const equalized = equalizePushScoreFormulaWeights(source);

    expect(equalized.groups.map(group => group.weight)).toEqual([50, 50]);
    expect(equalized.evaluatorWeights.map(member => member.weight)).toEqual([50, 50, 100]);
    expect({
      ...equalized,
      groups: equalized.groups.map(group => ({ ...group, weight: 0 })),
      evaluatorWeights: equalized.evaluatorWeights.map(member => ({ ...member, weight: 0 })),
    }).toEqual({
      ...source,
      groups: source.groups.map(group => ({ ...group, weight: 0 })),
      evaluatorWeights: source.evaluatorWeights.map(member => ({ ...member, weight: 0 })),
    });
    expect(canEqualizePushScoreFormulaWeights(source)).toBe(true);
  });

  it('equalizes only participants and preserves excluded group and evaluator weights', () => {
    const source: PushScoreFormulaDefinition = {
      ...formula(),
      groups: [
        {
          ...formula().groups[0],
          weight: 80,
          participatesInCalculation: true,
        },
        {
          ...formula().groups[1],
          weight: 20,
          participatesInCalculation: true,
        },
        {
          groupId: 'EXCLUDED',
          label: 'Исключённая группа',
          weight: 10,
          order: 2,
          participatesInCalculation: false,
          enabled: true,
        },
      ],
      evaluatorWeights: [
        {
          ...formula().evaluatorWeights[0],
          weight: 50,
          participatesInCalculation: true,
        },
        {
          ...formula().evaluatorWeights[1],
          weight: 20,
          participatesInCalculation: false,
        },
        {
          evaluatorCode: 'EXTRA',
          evaluatorVersionId: 'extra-v1',
          groupId: 'QUALITY',
          weight: 30,
          participatesInCalculation: true,
          enabled: true,
        },
        {
          ...formula().evaluatorWeights[2],
          groupId: 'LANGUAGE',
          weight: 100,
          participatesInCalculation: true,
        },
        {
          evaluatorCode: 'EXCLUDED_CHECK',
          evaluatorVersionId: 'excluded-v1',
          groupId: 'EXCLUDED',
          weight: 100,
          participatesInCalculation: true,
          enabled: true,
        },
      ],
    };

    expect(canEqualizePushScoreFormulaWeights(source)).toBe(true);
    const equalized = equalizePushScoreFormulaWeights(source);

    expect(equalized.groups.map(group => group.weight)).toEqual([50, 50, 10]);
    expect(equalized.evaluatorWeights.map(member => member.weight)).toEqual([50, 20, 50, 100, 100]);
    expect(equalized.groups[2].participatesInCalculation).toBe(false);
    expect(equalized.evaluatorWeights[1].participatesInCalculation).toBe(false);
  });

  it('equalizes enabled entities only and preserves disabled group and check weights', () => {
    const source: PushScoreFormulaDefinition = {
      ...formula(),
      groups: [
        { ...formula().groups[0], weight: 70, enabled: true },
        { ...formula().groups[1], weight: 20, enabled: true },
        {
          groupId: 'DISABLED',
          label: 'Выключенная группа',
          weight: 41,
          order: 2,
          aggregation: 'AVERAGE',
          participatesInCalculation: true,
          enabled: false,
        },
      ],
      evaluatorWeights: [
        {
          ...formula().evaluatorWeights[0],
          weight: 50,
          enabled: true,
        },
        {
          ...formula().evaluatorWeights[1],
          weight: 37,
          enabled: false,
        },
        {
          evaluatorCode: 'EXTRA_ACTIVE',
          evaluatorVersionId: 'extra-active-v1',
          groupId: 'QUALITY',
          weight: 20,
          aggregation: 'AVERAGE',
          participatesInCalculation: true,
          enabled: true,
        },
        {
          ...formula().evaluatorWeights[2],
          groupId: 'LANGUAGE',
          weight: 100,
          enabled: true,
        },
        {
          evaluatorCode: 'DISABLED_CHILD',
          evaluatorVersionId: 'disabled-child-v1',
          groupId: 'DISABLED',
          weight: 83,
          aggregation: 'AVERAGE',
          participatesInCalculation: true,
          enabled: true,
        },
        {
          evaluatorCode: 'STANDALONE_ACTIVE',
          evaluatorVersionId: 'standalone-active-v1',
          groupId: null,
          weight: 10,
          aggregation: 'AVERAGE',
          participatesInCalculation: true,
          enabled: true,
        },
        {
          evaluatorCode: 'STANDALONE_DISABLED',
          evaluatorVersionId: 'standalone-disabled-v1',
          groupId: null,
          weight: 19,
          aggregation: 'AVERAGE',
          participatesInCalculation: true,
          enabled: false,
        },
      ],
    };

    expect(canEqualizePushScoreFormulaWeights(source)).toBe(true);
    const equalized = equalizePushScoreFormulaWeights(source);

    expect(equalized.groups.map(group => group.weight)).toEqual([34, 33, 41]);
    expect(equalized.evaluatorWeights.map(member => member.weight)).toEqual([
      50, 37, 50, 100, 83, 33, 19,
    ]);
    expect(equalized.groups.map(group => group.enabled)).toEqual([true, true, false]);
    expect(equalized.evaluatorWeights.map(member => member.enabled)).toEqual([
      true, false, true, true, true, true, false,
    ]);
  });

  it('does not enable equalization when every top-level participant is excluded', () => {
    const source = {
      ...formula(),
      groups: formula().groups.map(group => ({
        ...group,
        participatesInCalculation: false,
      })),
      evaluatorWeights: formula().evaluatorWeights.map(member => ({
        ...member,
        participatesInCalculation: false,
      })),
    } as PushScoreFormulaDefinition;

    expect(canEqualizePushScoreFormulaWeights(source)).toBe(false);
  });

  it('keeps all 95 highly skewed evaluator weights positive after rebalance', () => {
    const crowded: PushScoreFormulaDefinition = {
      ...formula(),
      groups: [{ groupId: 'QUALITY', label: 'Качество', weight: 100, order: 0, enabled: true }],
      evaluatorWeights: Array.from({ length: 95 }, (_, index) => ({
        evaluatorCode: `CHECK_${String(index).padStart(2, '0')}`,
        evaluatorVersionId: `version-${index}`,
        groupId: 'QUALITY',
        weight: index === 0 ? 10_000 : 1,
        enabled: true,
      })),
    };

    const proposal = buildPushWeightRebalanceProposal(crowded);

    expect(proposal).not.toBeNull();
    const rebalanced = proposal!.formula.evaluatorWeights.map(member => member.weight);
    expect(rebalanced).toHaveLength(95);
    expect(rebalanced.every(weight => Number.isInteger(weight) && weight >= 1)).toBe(true);
    expect(rebalanced.reduce((sum, weight) => sum + weight, 0)).toBe(100);
    expect(rebalanced[0]).toBe(6);
    expect(rebalanced.slice(1).every(weight => weight === 1)).toBe(true);
  });

  it('maintains the positive-integer invariant for every feasible group size', () => {
    for (let count = 1; count <= 100; count += 1) {
      const candidate: PushScoreFormulaDefinition = {
        ...formula(),
        groups: [{ groupId: 'QUALITY', label: 'Качество', weight: 100, order: 0, enabled: true }],
        evaluatorWeights: Array.from({ length: count }, (_, index) => ({
          evaluatorCode: `CHECK_${String(index).padStart(3, '0')}`,
          evaluatorVersionId: `version-${index}`,
          groupId: 'QUALITY',
          weight: index === 0 ? 10_000 : index % 7 + 1,
          enabled: true,
        })),
      };

      const proposal = buildPushWeightRebalanceProposal(candidate);
      expect(proposal, `expected repair for ${count} members`).not.toBeNull();
      const weights = proposal!.formula.evaluatorWeights.map(member => member.weight);
      expect(
        weights.every(weight => Number.isInteger(weight) && weight >= 1),
        `positive integers for ${count} members`,
      ).toBe(true);
      expect(weights.reduce((sum, weight) => sum + weight, 0), `sum for ${count} members`)
        .toBe(100);
    }
  });

  it('refuses to manufacture zero weights when one group exceeds the integer budget', () => {
    const crowded: PushScoreFormulaDefinition = {
      ...formula(),
      groups: [{ groupId: 'QUALITY', label: 'Качество', weight: 100, order: 0, enabled: true }],
      evaluatorWeights: Array.from({ length: 101 }, (_, index) => ({
        evaluatorCode: `CHECK_${String(index).padStart(3, '0')}`,
        evaluatorVersionId: `version-${index}`,
        groupId: 'QUALITY',
        weight: index < 100 ? 1 : 0,
        enabled: true,
      })),
    };

    expect(pushScoreFormulaWeightCapacityIssues(crowded)).toEqual([{
      groupId: 'QUALITY',
      groupLabel: 'Качество',
      memberCount: 101,
      maximumMembers: 100,
    }]);
    expect(buildPushWeightRebalanceProposal(crowded)).toBeNull();
    expect(canEqualizePushScoreFormulaWeights(crowded)).toBe(false);
    expect(() => equalizePushScoreFormulaWeights(crowded))
      .toThrow('PUSH_SCORE_WEIGHT_CAPACITY_EXCEEDED');
    expect(() => distributedPushWeights(101)).toThrow('PUSH_SCORE_WEIGHT_CAPACITY_EXCEEDED');
    expect(distributedPushWeights(100)).toEqual(Array.from({ length: 100 }, () => 1));
  });
});
