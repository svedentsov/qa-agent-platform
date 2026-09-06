import type {
  PushProfileForm as GeneratedPushProfileForm,
  PushScoreBandOverride,
  PushScoreBandScope,
  PushScoreFormulaDefinition as GeneratedPushScoreFormulaDefinition,
} from './pushProfileApi';

type PushScoreFormulaInput = Omit<
  GeneratedPushScoreFormulaDefinition,
  'schemaVersion' | 'groups' | 'evaluatorWeights'
> & {
  schemaVersion: GeneratedPushScoreFormulaDefinition['schemaVersion']
    | 'push-profile-score-formula-v3';
  groups: Array<GeneratedPushScoreFormulaDefinition['groups'][number] & {
    enabled?: boolean;
  }>;
  evaluatorWeights: Array<GeneratedPushScoreFormulaDefinition['evaluatorWeights'][number] & {
    enabled?: boolean;
  }>;
};

type PushProfileFormInput = Omit<
  GeneratedPushProfileForm,
  'schemaVersion' | 'evaluatorBindings' | 'scoreFormula'
> & {
  schemaVersion: GeneratedPushProfileForm['schemaVersion'] | 'push-evaluation-profile-v2';
  evaluatorBindings: Array<GeneratedPushProfileForm['evaluatorBindings'][number] & {
    enabled?: boolean;
  }>;
  scoreFormula?: PushScoreFormulaInput;
};

export type PushScoreFormulaDefinitionV3 = Omit<
  PushScoreFormulaInput,
  'schemaVersion' | 'groups' | 'evaluatorWeights'
> & {
  schemaVersion: 'push-profile-score-formula-v3';
  groups: Array<Omit<PushScoreFormulaInput['groups'][number], 'enabled'> & {
    enabled: boolean;
  }>;
  evaluatorWeights: Array<Omit<PushScoreFormulaInput['evaluatorWeights'][number], 'enabled'> & {
    enabled: boolean;
  }>;
};

export type PushProfileFormV2 = Omit<
  PushProfileFormInput,
  'schemaVersion' | 'evaluatorBindings' | 'scoreFormula'
> & {
  schemaVersion: 'push-evaluation-profile-v2';
  evaluatorBindings: Array<Omit<PushProfileFormInput['evaluatorBindings'][number], 'enabled'> & {
    enabled: boolean;
  }>;
  scoreFormula?: PushScoreFormulaDefinitionV3;
};

type PushScoreFormulaDefinition = PushScoreFormulaDefinitionV3;
type PushProfileForm = PushProfileFormV2;

export const isPushScoreEntityActive = (
  entity: { enabled?: boolean; participatesInCalculation?: boolean },
): boolean => entity.enabled !== false && entity.participatesInCalculation !== false;

export interface PushWeightRebalanceChange {
  scope: 'GROUP' | 'EVALUATOR';
  id: string;
  groupId?: string;
  from: number;
  to: number;
}

export interface PushWeightRebalanceProposal {
  formula: PushScoreFormulaDefinition;
  changes: PushWeightRebalanceChange[];
}

export const PUSH_SCORE_WEIGHT_BUDGET = 100;
export const PUSH_SCORE_GROUP_LIMIT = 20;
export const PUSH_SCORE_EVALUATOR_LIMIT = 120;

/** Excluded groups keep their settings, but do not reserve any scoring budget. */
export const pushScoreTopLevelWeightTotal = (
  formula: Pick<PushScoreFormulaInput, 'groups' | 'evaluatorWeights'>,
): number => formula.groups
  .filter(isPushScoreEntityActive)
  .reduce((sum, group) => sum + group.weight, 0)
  + formula.evaluatorWeights.filter(member => (
    member.groupId === null && isPushScoreEntityActive(member)
  ))
    .reduce((sum, member) => sum + member.weight, 0);

export interface PushScoreBandBoundaryValues {
  redLowerInclusive: number;
  yellowLowerInclusive: number;
  greenLowerInclusive: number;
}

const defaultBandLowerBound = (
  formula: PushScoreFormulaInput,
  bandCode: string,
  fallback: number,
): number => formula.displayBands.find(band => band.bandCode === bandCode)?.lowerInclusive
  ?? fallback;

export const pushScoreBandDefaults = (
  formula: PushScoreFormulaInput,
): PushScoreBandBoundaryValues => ({
  redLowerInclusive: defaultBandLowerBound(formula, 'LOW', 0),
  yellowLowerInclusive: defaultBandLowerBound(formula, 'MEDIUM', 0.5),
  greenLowerInclusive: defaultBandLowerBound(formula, 'HIGH', 0.8),
});

export const pushScoreBandValuesFor = (
  formula: PushScoreFormulaInput,
  scope: PushScoreBandScope,
  target: string,
): PushScoreBandBoundaryValues => {
  const override = formula.scoreBandOverrides?.find(item => (
    item.scope === scope && item.target === target
  ));
  return override
    ? {
      redLowerInclusive: override.redLowerInclusive,
      yellowLowerInclusive: override.yellowLowerInclusive,
      greenLowerInclusive: override.greenLowerInclusive,
    }
    : pushScoreBandDefaults(formula);
};

export const upsertPushScoreBandOverride = (
  formula: PushScoreFormulaDefinition,
  scope: PushScoreBandScope,
  target: string,
  values: PushScoreBandBoundaryValues,
): PushScoreFormulaDefinition => {
  const nextOverride: PushScoreBandOverride = {
    scope,
    target,
    ...values,
  };
  return {
    ...formula,
    scoreBandOverrides: [
      ...(formula.scoreBandOverrides ?? []).filter(item => (
        item.scope !== scope || item.target !== target
      )),
      nextOverride,
    ],
  };
};

const retainKnownPushScoreBandOverrides = (
  formula: PushScoreFormulaDefinition,
): PushScoreFormulaDefinition => {
  const groupIds = new Set(formula.groups.map(group => group.groupId));
  const evaluatorCodes = new Set(
    formula.evaluatorWeights.map(member => member.evaluatorCode),
  );
  return {
    ...formula,
    scoreBandOverrides: (formula.scoreBandOverrides ?? []).filter(override => (
      override.scope === 'GROUP'
        ? groupIds.has(override.target)
        : evaluatorCodes.has(override.target)
    )),
  };
};

type TopLevelContributor =
  | { kind: 'GROUP'; index: number; weight: number }
  | { kind: 'EVALUATOR'; index: number; weight: number };

const heaviestReducibleContributor = (
  groups: PushScoreFormulaInput['groups'],
  evaluatorWeights: PushScoreFormulaInput['evaluatorWeights'],
): TopLevelContributor | null => {
  let best: TopLevelContributor | null = null;
  groups.forEach((group, index) => {
    if (!isPushScoreEntityActive(group) || group.weight <= 1
      || (best && group.weight <= best.weight)) return;
    best = { kind: 'GROUP', index, weight: group.weight };
  });
  evaluatorWeights.forEach((member, index) => {
    if (member.groupId !== null || member.weight <= 1
      || !isPushScoreEntityActive(member)
      || (best && member.weight <= best.weight)) return;
    if (!best) best = { kind: 'EVALUATOR', index, weight: member.weight };
  });
  return best;
};

const nextGroupOrder = (
  groups: PushScoreFormulaDefinition['groups'],
): number => {
  const usedOrders = new Set(groups.map(group => group.order));
  for (let order = 0; order <= 99; order += 1) {
    if (!usedOrders.has(order)) return order;
  }
  throw new RangeError('PUSH_SCORE_GROUP_ORDER_EXCEEDED');
};

/**
 * Creates an opaque machine identifier for a newly added score group.
 * The API accepts machine codes rather than hyphenated UUIDs, so the UUID is
 * normalized without exposing it in the editor UI.
 */
export const createPushScoreGroupId = (usedIds: Iterable<string> = []): string => {
  const used = new Set(usedIds);
  let groupId = '';
  do {
    const uuid = globalThis.crypto?.randomUUID?.()
      ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
    groupId = `GROUP_${uuid.replace(/[^A-Za-z0-9]/g, '').toUpperCase()}`;
  } while (used.has(groupId));
  return groupId;
};

export interface PushScoreWeightCapacityIssue {
  groupId: string;
  groupLabel: string;
  memberCount: number;
  maximumMembers: number;
}

export const pushScoreFormulaWeightCapacityIssues = (
  formula: PushScoreFormulaInput,
): PushScoreWeightCapacityIssue[] => formula.groups.flatMap(group => {
  if (!isPushScoreEntityActive(group)) return [];
  const memberCount = formula.evaluatorWeights.filter(weight => (
    weight.groupId === group.groupId && isPushScoreEntityActive(weight)
  )).length;
  return memberCount > PUSH_SCORE_WEIGHT_BUDGET ? [{
    groupId: group.groupId,
    groupLabel: group.label,
    memberCount,
    maximumMembers: PUSH_SCORE_WEIGHT_BUDGET,
  }] : [];
});

const distributedPushWeightsWithinBudget = (count: number, budget: number): number[] => {
  if (count < 1) return [];
  if (!Number.isInteger(budget) || budget < count || budget > PUSH_SCORE_WEIGHT_BUDGET) {
    throw new RangeError('PUSH_SCORE_WEIGHT_CAPACITY_EXCEEDED');
  }
  const base = Math.floor(budget / count);
  return Array.from({ length: count }, (_, index) => (
    base + (index < budget - base * count ? 1 : 0)
  ));
};

export const distributedPushWeights = (count: number): number[] => (
  distributedPushWeightsWithinBudget(count, PUSH_SCORE_WEIGHT_BUDGET)
);

export const defaultPushScoreFormula = (
  bindings: PushProfileForm['evaluatorBindings'],
  evaluatorParticipationDefaults: Readonly<Record<string, boolean>> = {},
): PushScoreFormulaDefinition => {
  const groupId = createPushScoreGroupId();
  return {
    schemaVersion: 'push-profile-score-formula-v3',
    reducer: 'WEIGHTED_MEAN',
    groups: [{
      groupId,
      label: 'Общее качество',
      weight: 100,
      order: 0,
      aggregation: 'AVERAGE',
      participatesInCalculation: true,
      enabled: true,
    }],
    evaluatorWeights: bindings.map((binding, index) => ({
      evaluatorCode: binding.evaluatorCode,
      evaluatorVersionId: binding.evaluatorVersionId,
      groupId,
      weight: distributedPushWeights(bindings.length)[index],
      aggregation: 'AVERAGE',
      participatesInCalculation: evaluatorParticipationDefaults[binding.evaluatorCode] ?? true,
      enabled: binding.enabled ?? true,
    })),
    missingResultPolicy: 'EXCLUDE_WITH_COVERAGE',
    minimumCoverage: 0.9,
    displayBands: [
      { bandCode: 'LOW', label: 'Низкое качество', lowerInclusive: 0, upperExclusive: 0.5, colorToken: 'danger' },
      { bandCode: 'MEDIUM', label: 'Требует внимания', lowerInclusive: 0.5, upperExclusive: 0.8, colorToken: 'warning' },
      { bandCode: 'HIGH', label: 'Высокое качество', lowerInclusive: 0.8, upperExclusive: 1, colorToken: 'success' },
    ],
    roundingPolicy: { mode: 'HALF_UP', displayScale: 1 },
    scoreBandOverrides: [],
  };
};

/**
 * Adds selected evaluators without explicit group membership as standalone
 * top-level formula participants. A standalone member keeps its own score and
 * percentage weight; it never becomes a visible or persisted group.
 */
export const assignUnassignedPushScoreEvaluators = (
  formula: PushScoreFormulaDefinition,
  bindings: PushProfileForm['evaluatorBindings'],
): PushScoreFormulaDefinition => {
  const hydratedFormula: PushScoreFormulaDefinition = {
    ...formula,
    groups: formula.groups.map(group => ({
      ...group,
      participatesInCalculation: group.participatesInCalculation ?? true,
    })),
    evaluatorWeights: formula.evaluatorWeights.map(member => ({
      ...member,
      participatesInCalculation: member.participatesInCalculation ?? true,
    })),
  };
  const retiredSingletons = hydratedFormula.groups.filter(group => (
    group.groupId.startsWith('SINGLETON_') && group.enabled
  ));
  const retiredSingletonIds = new Set(retiredSingletons.map(group => group.groupId));
  const normalizedFormula = retiredSingletons.length === 0
    ? hydratedFormula
    : {
      ...hydratedFormula,
      groups: hydratedFormula.groups.filter(group => !retiredSingletonIds.has(group.groupId)),
      evaluatorWeights: hydratedFormula.evaluatorWeights.map(member => {
        const retiredGroup = retiredSingletons.find(group => group.groupId === member.groupId);
        return retiredGroup
          ? {
            ...member,
            groupId: null,
            weight: retiredGroup.weight,
            participatesInCalculation: member.participatesInCalculation
              && retiredGroup.participatesInCalculation,
          }
          : { ...member };
      }),
    };
  const formulaCodes = new Set(
    normalizedFormula.evaluatorWeights.map(member => member.evaluatorCode),
  );
  const unassigned = bindings.filter(binding => !formulaCodes.has(binding.evaluatorCode));
  if (unassigned.length === 0) {
    return retainKnownPushScoreBandOverrides(normalizedFormula);
  }
  if (normalizedFormula.evaluatorWeights.length + unassigned.length > PUSH_SCORE_EVALUATOR_LIMIT) {
    throw new RangeError('PUSH_SCORE_EVALUATOR_LIMIT_EXCEEDED');
  }

  const groups = normalizedFormula.groups.map(group => ({ ...group }));
  const evaluatorWeights = normalizedFormula.evaluatorWeights.map(member => ({ ...member }));
  unassigned.forEach(binding => {
    const source = heaviestReducibleContributor(groups, evaluatorWeights);
    if (!source) {
      throw new RangeError('PUSH_SCORE_STANDALONE_WEIGHT_RESERVATION_FAILED');
    }
    if (source.kind === 'GROUP') {
      groups[source.index] = {
        ...groups[source.index],
        weight: groups[source.index].weight - 1,
      };
    } else {
      evaluatorWeights[source.index] = {
        ...evaluatorWeights[source.index],
        weight: evaluatorWeights[source.index].weight - 1,
      };
    }
    evaluatorWeights.push({
      evaluatorCode: binding.evaluatorCode,
      evaluatorVersionId: binding.evaluatorVersionId,
      groupId: null,
      weight: 1,
      aggregation: 'AVERAGE',
      participatesInCalculation: true,
      enabled: binding.enabled,
    });
  });
  return retainKnownPushScoreBandOverrides({
    ...normalizedFormula,
    groups,
    evaluatorWeights,
  });
};

/** Normalizes a profile form before preview, dirty-state comparison and save. */
export const normalizePushProfileFormForScoring = (
  input: PushProfileFormInput | PushProfileForm,
): PushProfileForm => {
  const form: PushProfileForm = {
    ...input,
    schemaVersion: 'push-evaluation-profile-v2',
    evaluatorBindings: input.evaluatorBindings.map(binding => ({
      ...binding,
      enabled: binding.enabled ?? true,
    })),
    scoreFormula: input.scoreFormula
      ? {
        ...input.scoreFormula,
        schemaVersion: 'push-profile-score-formula-v3',
        groups: input.scoreFormula.groups.map(group => ({
          ...group,
          enabled: group.enabled ?? true,
        })),
        evaluatorWeights: input.scoreFormula.evaluatorWeights.map(member => ({
          ...member,
          enabled: member.enabled ?? true,
        })),
      }
      : undefined,
  };
  const normalizedMembership = normalizeNonScoringEvaluatorMembership(form);
  if (!normalizedMembership.scoreFormula) return normalizedMembership;
  const excludedEvaluatorCodes = new Set(
    (normalizedMembership.decisionPolicy?.floorRules ?? []).flatMap(rule => (
      rule.scope === 'EVALUATOR' && rule.allowAdvisory ? rule.targets : []
    )),
  );
  return {
    ...normalizedMembership,
    scoreFormula: assignUnassignedPushScoreEvaluators(
      normalizedMembership.scoreFormula,
      normalizedMembership.evaluatorBindings.filter(binding => (
        !excludedEvaluatorCodes.has(binding.evaluatorCode)
      )),
    ),
  };
};

/** Adds explicit enabled fields for a historical profile shown in read-only UI. */
export const hydratePushProfileFormForReadOnly = (
  form: PushProfileFormInput | PushProfileForm,
): PushProfileForm => ({
  ...form,
  schemaVersion: 'push-evaluation-profile-v2',
  evaluatorBindings: form.evaluatorBindings.map(binding => ({
    ...binding,
    enabled: binding.enabled ?? true,
  })),
  scoreFormula: form.scoreFormula
    ? {
      ...form.scoreFormula,
      schemaVersion: 'push-profile-score-formula-v3',
      groups: form.scoreFormula.groups.map(group => ({
        ...group,
        enabled: group.enabled ?? true,
      })),
      evaluatorWeights: form.scoreFormula.evaluatorWeights.map(member => ({
        ...member,
        enabled: member.enabled ?? true,
      })),
    }
    : undefined,
});

/**
 * A check that is selected for execution but excluded from calculation has no
 * formula member or weight. The decision-policy marker keeps that state stable
 * across draft normalization and retains the optional blocking threshold.
 *
 * Older drafts used an inactive formula member for the same state. Normalize
 * it at the editor boundary so the next ordinary draft save persists the
 * single current representation without a separate migration path.
 */
const normalizeNonScoringEvaluatorMembership = (
  form: PushProfileForm,
): PushProfileForm => {
  const formula = form.scoreFormula;
  const policy = form.decisionPolicy;
  if (!formula || !policy) return form;

  const excludedEvaluatorCodes = new Set([
    ...formula.evaluatorWeights
      .filter(member => member.participatesInCalculation === false)
      .map(member => member.evaluatorCode),
    ...policy.floorRules.flatMap(rule => (
      rule.scope === 'EVALUATOR' && rule.allowAdvisory ? rule.targets : []
    )),
  ]);
  if (excludedEvaluatorCodes.size === 0) return form;

  const floorRules: typeof policy.floorRules = policy.floorRules.flatMap(rule => {
    if (rule.scope !== 'EVALUATOR') return [rule];
    const excludedTargets = rule.targets.filter(target => (
      excludedEvaluatorCodes.has(target)
    ));
    if (excludedTargets.length === 0) return [rule];
    const scoringTargets = rule.targets.filter(target => (
      !excludedEvaluatorCodes.has(target)
    ));
    return [
      ...(scoringTargets.length > 0 ? [{
        ...rule,
        targets: scoringTargets,
        allowAdvisory: false,
      }] : []),
      ...excludedTargets.map(target => ({
        ...rule,
        targets: [target],
        allowAdvisory: true,
      })),
    ];
  });
  const floorTargets = new Set(floorRules.flatMap(rule => (
    rule.scope === 'EVALUATOR' ? rule.targets : []
  )));
  const missingMarkers = Array.from(excludedEvaluatorCodes).flatMap(target => (
    floorTargets.has(target) ? [] : [{
      scope: 'EVALUATOR' as const,
      targets: [target],
      minimumScore: 0.75,
      operator: 'GREATER_THAN_OR_EQUAL' as const,
      onBreach: 'REVIEW' as const,
      allowAdvisory: true,
      hardGate: false,
    }]
  ));

  return {
    ...form,
    scoreFormula: {
      ...formula,
      evaluatorWeights: formula.evaluatorWeights.filter(member => (
        !excludedEvaluatorCodes.has(member.evaluatorCode)
      )),
    },
    decisionPolicy: {
      ...policy,
      floorRules: [...floorRules, ...missingMarkers],
    },
  };
};

/** Adds an empty group while keeping the positive group-weight budget intact. */
export const appendPushScoreFormulaGroup = (
  formula: PushScoreFormulaDefinition,
): PushScoreFormulaDefinition => {
  if (formula.groups.length >= PUSH_SCORE_GROUP_LIMIT) return formula;

  const groupId = createPushScoreGroupId(formula.groups.map(group => group.groupId));
  const source = heaviestReducibleContributor(formula.groups, formula.evaluatorWeights);
  if (!source) return formula;
  const groups = formula.groups.map((group, index) => (
    source.kind === 'GROUP' && index === source.index
      ? { ...group, weight: group.weight - 1 }
      : group
  ));
  const evaluatorWeights = formula.evaluatorWeights.map((member, index) => (
    source.kind === 'EVALUATOR' && index === source.index
      ? { ...member, weight: member.weight - 1 }
      : member
  ));

  return {
    ...formula,
    groups: [...groups, {
      groupId,
      label: `Группа ${formula.groups.length + 1}`,
      weight: 1,
      order: nextGroupOrder(formula.groups),
      aggregation: 'AVERAGE',
      participatesInCalculation: true,
      enabled: true,
    }],
    evaluatorWeights,
  };
};

/**
 * Reconciles exact evaluator pins and removes stale membership without touching
 * any surviving custom weight. A newly added standalone evaluator reserves its
 * one percentage point from the heaviest existing top-level contributor.
 * Membership changes inside an explicit group retain the existing repair flow.
 */
export const reconcilePushScoreFormulaPreservingWeights = (
  formula: PushScoreFormulaDefinition,
  bindings: PushProfileForm['evaluatorBindings'],
  options: {
    addEvaluatorCodes?: Iterable<string>;
    participatesInCalculation?: boolean;
    targetGroupId?: string;
    preserveEmptyGroups?: boolean;
  } = {},
): PushScoreFormulaDefinition => {
  const exactByCode = new Map(bindings.map((binding) => [binding.evaluatorCode, binding]));
  const retainedWeights = formula.evaluatorWeights.flatMap((weight) => {
    const exact = exactByCode.get(weight.evaluatorCode);
    if (!exact) return [];
    return [{ ...weight, evaluatorVersionId: exact.evaluatorVersionId }];
  });
  const retainedCodes = new Set(retainedWeights.map((weight) => weight.evaluatorCode));
  const requestedAdditions = new Set(options.addEvaluatorCodes ?? []);
  const fallbackGroupId = options.targetGroupId ?? null;
  let additionCount = 0;
  const additions = bindings.flatMap((binding) => {
    if (!requestedAdditions.has(binding.evaluatorCode)
      || retainedCodes.has(binding.evaluatorCode)) return [];
    const weight = retainedWeights.length === 0 && additionCount === 0 ? 100 : 1;
    additionCount += 1;
    return [{
      evaluatorCode: binding.evaluatorCode,
      evaluatorVersionId: binding.evaluatorVersionId,
      groupId: fallbackGroupId,
      weight,
      aggregation: 'AVERAGE' as const,
      participatesInCalculation: options.participatesInCalculation ?? true,
      enabled: binding.enabled,
    }];
  });
  const evaluatorWeights = [...retainedWeights, ...additions];
  const groups = formula.groups.map(group => ({ ...group }));
  additions.forEach(addition => {
    if (addition.groupId !== null || addition.weight !== 1) return;
    const source = heaviestReducibleContributor(groups, evaluatorWeights);
    if (!source) throw new RangeError('PUSH_SCORE_STANDALONE_WEIGHT_RESERVATION_FAILED');
    if (source.kind === 'GROUP') {
      groups[source.index] = {
        ...groups[source.index],
        weight: groups[source.index].weight - 1,
      };
    } else {
      evaluatorWeights[source.index] = {
        ...evaluatorWeights[source.index],
        weight: evaluatorWeights[source.index].weight - 1,
      };
    }
  });
  const occupiedIds = new Set(
    evaluatorWeights.flatMap((weight) => weight.groupId ? [weight.groupId] : []),
  );
  let retainedGroups = options.preserveEmptyGroups
    ? groups
    : groups.filter((group) => occupiedIds.has(group.groupId));
  const validGroupIds = new Set(retainedGroups.map((group) => group.groupId));
  const safeWeights = evaluatorWeights.map((weight) => (
    weight.groupId === null || validGroupIds.has(weight.groupId)
      ? weight
      : { ...weight, groupId: null }
  ));
  const safelyOccupied = new Set(
    safeWeights.flatMap((weight) => weight.groupId ? [weight.groupId] : []),
  );
  retainedGroups = (options.preserveEmptyGroups
    ? retainedGroups
    : retainedGroups.filter((group, index) => safelyOccupied.has(group.groupId) || index === 0))
    .map((group, order) => ({ ...group, order }));
  return retainKnownPushScoreBandOverrides({
    ...formula,
    groups: retainedGroups,
    evaluatorWeights: safeWeights,
  });
};

/**
 * Removes only score membership. The exact profile binding lives outside the
 * formula and is intentionally left to the caller unchanged. Empty groups are
 * retained so excluding a check never deletes a group the user created.
 * Surviving custom weights are not normalized here: the editor must show an
 * explicit repair proposal before changing them.
 */
export const removePushScoreFormulaMemberPreservingWeights = (
  formula: PushScoreFormulaDefinition,
  evaluatorCode: string,
): PushScoreFormulaDefinition => {
  const evaluatorWeights = formula.evaluatorWeights.filter(member => (
    member.evaluatorCode !== evaluatorCode
  ));
  if (evaluatorWeights.length === formula.evaluatorWeights.length) return formula;

  const groups = formula.groups.map((group, order) => ({ ...group, order }));
  return retainKnownPushScoreBandOverrides({
    ...formula,
    groups,
    evaluatorWeights,
  });
};

export const canEqualizePushScoreFormulaWeights = (
  formula: PushScoreFormulaDefinition,
): boolean => {
  if (formula.groups.length > PUSH_SCORE_GROUP_LIMIT
    || formula.evaluatorWeights.length < 1
    || formula.evaluatorWeights.length > PUSH_SCORE_EVALUATOR_LIMIT
    || new Set(formula.groups.map(group => group.groupId)).size !== formula.groups.length
    || new Set(formula.evaluatorWeights.map(member => member.evaluatorCode)).size
      !== formula.evaluatorWeights.length) return false;
  const knownGroupIds = new Set(formula.groups.map(group => group.groupId));
  if (formula.evaluatorWeights.some(member => (
    member.groupId !== null && !knownGroupIds.has(member.groupId)
  ))) return false;
  const standaloneMembers = formula.evaluatorWeights.filter(member => (
    member.groupId === null && isPushScoreEntityActive(member)
  ));
  const activeGroups = formula.groups.filter(isPushScoreEntityActive);
  if (activeGroups.length + standaloneMembers.length > PUSH_SCORE_WEIGHT_BUDGET) return false;
  const topLevelWeight = pushScoreTopLevelWeightTotal(formula);
  if (topLevelWeight !== PUSH_SCORE_WEIGHT_BUDGET) return false;
  const topLevelParticipants = [...activeGroups, ...standaloneMembers];
  if (topLevelParticipants.length === 0
    || topLevelParticipants.length > PUSH_SCORE_WEIGHT_BUDGET) return false;
  return activeGroups.every(group => {
    const members = formula.evaluatorWeights.filter(member => (
      member.groupId === group.groupId && isPushScoreEntityActive(member)
    ));
    if (members.length === 0) return true;
    return members.length <= PUSH_SCORE_WEIGHT_BUDGET
      && canDistributeParticipatingWeights(members);
  });
};

type PushParticipationAwareWeight = {
  weight: number;
  enabled?: boolean;
  participatesInCalculation?: boolean;
};

const canDistributeParticipatingWeights = (
  items: PushParticipationAwareWeight[],
): boolean => {
  const activeCount = items.filter(isPushScoreEntityActive).length;
  return activeCount <= PUSH_SCORE_WEIGHT_BUDGET;
};

const equalizedParticipatingWeights = (
  items: PushParticipationAwareWeight[],
): number[] => {
  const activeIndexes = items.flatMap((item, index) => (
    isPushScoreEntityActive(item) ? [index] : []
  ));
  if (activeIndexes.length === 0) return items.map(item => item.weight);
  const distributed = distributedPushWeightsWithinBudget(
    activeIndexes.length,
    PUSH_SCORE_WEIGHT_BUDGET,
  );
  const nextWeights = items.map(item => item.weight);
  activeIndexes.forEach((itemIndex, index) => {
    nextWeights[itemIndex] = distributed[index];
  });
  return nextWeights;
};

/** Equalizes participating group/member weights and preserves excluded weights and all other policy input. */
export const equalizePushScoreFormulaWeights = (
  formula: PushScoreFormulaDefinition,
): PushScoreFormulaDefinition => {
  if (!canEqualizePushScoreFormulaWeights(formula)) {
    throw new RangeError('PUSH_SCORE_WEIGHT_CAPACITY_EXCEEDED');
  }
  const membersByGroup = new Map(formula.groups.map(group => [
    group.groupId,
    formula.evaluatorWeights.filter(member => member.groupId === group.groupId),
  ]));

  const standaloneMembers = formula.evaluatorWeights.filter(member => member.groupId === null);
  const topLevelWeights = equalizedParticipatingWeights([
    ...formula.groups,
    ...standaloneMembers,
  ]);
  const groupWeights = topLevelWeights.slice(0, formula.groups.length);
  const standaloneWeights = topLevelWeights.slice(formula.groups.length);
  const memberWeights = new Map<string, number>();
  formula.groups.forEach(group => {
    const members = membersByGroup.get(group.groupId) ?? [];
    const nextWeights = !isPushScoreEntityActive(group)
      ? members.map(member => member.weight)
      : equalizedParticipatingWeights(members);
    nextWeights.forEach((weight, index) => {
      memberWeights.set(members[index].evaluatorCode, weight);
    });
  });
  return {
    ...formula,
    groups: formula.groups.map((group, index) => ({
      ...group,
      weight: groupWeights[index],
    })),
    evaluatorWeights: formula.evaluatorWeights.map(member => ({
      ...member,
      weight: member.groupId === null
        ? standaloneWeights[standaloneMembers.findIndex(candidate => (
          candidate.evaluatorCode === member.evaluatorCode
        ))]
        : memberWeights.get(member.evaluatorCode)!,
    })),
  };
};

const proportionalIntegerWeights = (weights: number[]): number[] => {
  if (weights.length === 0) return [];
  if (weights.length > PUSH_SCORE_WEIGHT_BUDGET) {
    throw new RangeError('PUSH_SCORE_WEIGHT_CAPACITY_EXCEEDED');
  }
  const safe = weights.map((weight) => (
    Number.isFinite(weight) && weight > 0 ? weight : 0
  ));
  const total = safe.reduce((sum, weight) => sum + weight, 0);
  if (total <= 0) return distributedPushWeights(weights.length);

  // Constrained largest-remainder apportionment. Every backend formula weight
  // is a positive integer, so very small members are frozen at 1 before the
  // remaining capacity is redistributed among the still-active members.
  const result = Array.from({ length: weights.length }, () => 0);
  let active = safe.map((_, index) => index);
  let available = PUSH_SCORE_WEIGHT_BUDGET;
  while (active.length > 0) {
    const activeTotal = active.reduce((sum, index) => sum + safe[index], 0);
    if (activeTotal <= 0) {
      const distributed = distributedPushWeights(active.length);
      active.forEach((memberIndex, index) => {
        result[memberIndex] = distributed[index];
      });
      break;
    }
    const exact = new Map(active.map(index => [
      index,
      safe[index] * available / activeTotal,
    ]));
    const belowMinimum = active.filter(index => exact.get(index)! < 1);
    if (belowMinimum.length > 0) {
      belowMinimum.forEach(index => {
        result[index] = 1;
      });
      available -= belowMinimum.length;
      const frozen = new Set(belowMinimum);
      active = active.filter(index => !frozen.has(index));
      continue;
    }

    active.forEach(index => {
      result[index] = Math.floor(exact.get(index)!);
    });
    let remainder = available - active.reduce((sum, index) => (
      sum + result[index]
    ), 0);
    const priority = active.map(index => ({
      index,
      fraction: exact.get(index)! - Math.floor(exact.get(index)!),
    })).sort((left, right) => (
      right.fraction - left.fraction || left.index - right.index
    ));
    for (let index = 0; index < priority.length && remainder > 0; index += 1) {
      result[priority[index].index] += 1;
      remainder -= 1;
    }
    break;
  }
  return result;
};

export const buildPushWeightRebalanceProposal = (
  formula: PushScoreFormulaDefinition,
): PushWeightRebalanceProposal | null => {
  const participatingGroups = formula.groups.filter(isPushScoreEntityActive);
  const standaloneIndexes = formula.evaluatorWeights.flatMap((weight, index) => (
    weight.groupId === null && isPushScoreEntityActive(weight) ? [index] : []
  ));
  if (participatingGroups.length + standaloneIndexes.length > PUSH_SCORE_WEIGHT_BUDGET
    || pushScoreFormulaWeightCapacityIssues(formula).length > 0) {
    return null;
  }
  const topLevelWeights = proportionalIntegerWeights([
    ...participatingGroups.map((group) => group.weight),
    ...standaloneIndexes.map(index => formula.evaluatorWeights[index].weight),
  ]);
  const groupWeights = new Map(participatingGroups.map((group, index) => [group.groupId, topLevelWeights[index]]));
  const changes: PushWeightRebalanceChange[] = [];
  const groups = formula.groups.map((group) => {
    if (!isPushScoreEntityActive(group)) return group;
    const nextWeight = groupWeights.get(group.groupId)!;
    if (nextWeight !== group.weight) {
      changes.push({
        scope: 'GROUP', id: group.groupId, from: group.weight, to: nextWeight,
      });
    }
    return { ...group, weight: nextWeight };
  });
  const evaluatorWeights = formula.evaluatorWeights.map((weight) => ({ ...weight }));
  for (const group of groups) {
    if (!isPushScoreEntityActive(group)) continue;
    const indexes = evaluatorWeights.flatMap((weight, index) => (
      weight.groupId === group.groupId && isPushScoreEntityActive(weight) ? [index] : []
    ));
    const nextWeights = proportionalIntegerWeights(indexes.map((index) => evaluatorWeights[index].weight));
    indexes.forEach((memberIndex, index) => {
      const member = evaluatorWeights[memberIndex];
      const nextWeight = nextWeights[index];
      if (nextWeight !== member.weight) {
        changes.push({
          scope: 'EVALUATOR',
          id: member.evaluatorCode,
          groupId: group.groupId,
          from: member.weight,
          to: nextWeight,
        });
      }
      evaluatorWeights[memberIndex] = { ...member, weight: nextWeight };
    });
  }
  const standaloneWeights = topLevelWeights.slice(participatingGroups.length);
  standaloneIndexes.forEach((memberIndex, index) => {
    const member = evaluatorWeights[memberIndex];
    const nextWeight = standaloneWeights[index];
    if (nextWeight !== member.weight) {
      changes.push({
        scope: 'EVALUATOR',
        id: member.evaluatorCode,
        from: member.weight,
        to: nextWeight,
      });
    }
    evaluatorWeights[memberIndex] = { ...member, weight: nextWeight };
  });
  return changes.length > 0 ? {
    formula: { ...formula, groups, evaluatorWeights },
    changes,
  } : null;
};
