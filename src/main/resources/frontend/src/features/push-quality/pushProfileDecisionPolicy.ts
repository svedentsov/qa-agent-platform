import type {
  PushBatchDecisionPolicy,
  PushRowVerdictBand,
  PushScoreDecisionPolicy,
  PushScoreDecisionPolicySnapshot,
  PushScoreFloorRule,
  PushScoreFormulaDefinition,
  PushScoreThresholdOperator,
  PushScoreZoneRule,
} from './pushQualityApiContract.generated';

export type PushScoreDecisionVerdict = PushRowVerdictBand['verdict'];
export type PushScoreFloorScope = PushScoreFloorRule['scope'];
export type PushScoreReviewAction = PushScoreFloorRule['onBreach'];
export type PushScoreBatchDecisionAction =
  PushBatchDecisionPolicy['partialFailureAction'];
export type { PushScoreThresholdOperator };
export type {
  PushBatchDecisionPolicy,
  PushRowVerdictBand,
  PushScoreDecisionPolicy,
  PushScoreDecisionPolicySnapshot,
  PushScoreFloorRule,
};

export interface PushDecisionPolicyContext {
  scoreFormula?: PushScoreFormulaDefinition;
  evaluatorBindings: Array<{ evaluatorCode: string }>;
}

export interface PushDecisionBoundaryProbe {
  id: string;
  score: number;
  displayBand: string;
  verdict: PushScoreDecisionVerdict;
  explanation: string;
}

export interface PushDecisionScenario {
  id: string;
  title: string;
  score: number | null;
  coverage: number;
  state: 'COMPLETE' | 'INCOMPLETE' | 'UNAVAILABLE' | 'PARTIAL';
  displayBand: string;
  verdict: PushScoreDecisionVerdict | 'BLOCK';
  source: 'ROW_BAND' | 'COMPLETENESS' | 'FLOOR' | 'BATCH' | 'PLATFORM_HARD_GATE';
  floors?: string;
  effectiveContributions?: string;
  explanation: string;
}

export const PUSH_SCORE_DECISION_POLICY_VERSION = 'push-score-decision-policy-v1' as const;
export const PUSH_PLATFORM_HARD_GATE_POLICY_VERSION = 'push-hard-gates-v1' as const;

export const PUSH_SCORE_ZONE_SCOPES = ['ROW', 'GROUP', 'EVALUATOR'] as const;
export const PUSH_SCORE_QUALITY_ZONES = ['LOW', 'MEDIUM', 'HIGH'] as const;
export const PUSH_SCORE_ZONE_ACTIONS = ['WARN', 'REVIEW', 'BLOCK'] as const;
export const PUSH_SCORE_BATCH_ACTIONS = ['WARN', 'REVIEW', 'BLOCK'] as const satisfies readonly PushScoreBatchDecisionAction[];
export const PUSH_SCORE_ZONE_SCOPE_LABELS = {
  ROW: 'Итоговая оценка', GROUP: 'Группы проверок', EVALUATOR: 'Проверки',
} as const;
export const PUSH_SCORE_QUALITY_ZONE_LABELS = {
  LOW: 'Красная зона', MEDIUM: 'Жёлтая зона', HIGH: 'Зелёная зона',
} as const;
export const PUSH_SCORE_ZONE_ACTION_LABELS = {
  NONE: 'Без действия',
  WARN: 'Предупреждение', REVIEW: 'Требует проверки', BLOCK: 'Блокировать',
} as const;
export const PUSH_SCORE_BATCH_ACTION_LABELS: Record<
  PushScoreBatchDecisionAction,
  string
> = {
  WARN: 'Предупреждение',
  REVIEW: 'Требует проверки',
  BLOCK: 'Блокировать',
};

export const setPushScoreZoneAction = (
  policy: PushScoreDecisionPolicy,
  scope: PushScoreZoneRule['scope'],
  zone: PushScoreZoneRule['zone'],
  action: PushScoreZoneRule['action'] | 'NONE',
): PushScoreDecisionPolicy => {
  const zoneRules = (policy.zoneRules ?? []).filter(rule => rule.scope !== scope || rule.zone !== zone);
  if (action !== 'NONE') zoneRules.push({ scope, zone, action });
  zoneRules.sort((a, b) => PUSH_SCORE_ZONE_SCOPES.indexOf(a.scope) - PUSH_SCORE_ZONE_SCOPES.indexOf(b.scope)
    || PUSH_SCORE_QUALITY_ZONES.indexOf(a.zone) - PUSH_SCORE_QUALITY_ZONES.indexOf(b.zone));
  const { zoneRules: removed, ...rest } = policy;
  return zoneRules.length ? { ...rest, zoneRules } : rest;
};

export const PUSH_SCORE_THRESHOLD_OPERATORS = [
  'EQUAL',
  'GREATER_THAN',
  'GREATER_THAN_OR_EQUAL',
  'LESS_THAN',
  'LESS_THAN_OR_EQUAL',
] as const satisfies readonly PushScoreThresholdOperator[];

export const DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR: PushScoreThresholdOperator =
  'GREATER_THAN_OR_EQUAL';

export const PUSH_SCORE_THRESHOLD_OPERATOR_LABELS: Record<
  PushScoreThresholdOperator,
  string
> = {
  EQUAL: 'Равно (=)',
  GREATER_THAN: 'Больше (>)',
  GREATER_THAN_OR_EQUAL: 'Больше или равно (≥)',
  LESS_THAN: 'Меньше (<)',
  LESS_THAN_OR_EQUAL: 'Меньше или равно (≤)',
};

export const PUSH_SCORE_THRESHOLD_OPERATOR_SYMBOLS: Record<
  PushScoreThresholdOperator,
  string
> = {
  EQUAL: '=',
  GREATER_THAN: '>',
  GREATER_THAN_OR_EQUAL: '≥',
  LESS_THAN: '<',
  LESS_THAN_OR_EQUAL: '≤',
};

export const normalizePushScoreThresholdOperator = (
  operator: PushScoreThresholdOperator | null | undefined,
): PushScoreThresholdOperator => (
  operator && (PUSH_SCORE_THRESHOLD_OPERATORS as readonly string[]).includes(operator)
    ? operator
    : DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR
);

export const pushScoreThresholdOperatorLabel = (
  operator: PushScoreThresholdOperator | null | undefined,
): string => PUSH_SCORE_THRESHOLD_OPERATOR_LABELS[
  normalizePushScoreThresholdOperator(operator)
];

export const pushScoreThresholdOperatorSymbol = (
  operator: PushScoreThresholdOperator | null | undefined,
): string => PUSH_SCORE_THRESHOLD_OPERATOR_SYMBOLS[
  normalizePushScoreThresholdOperator(operator)
];

export const matchesPushScoreThreshold = (
  observed: number,
  threshold: number,
  operator: PushScoreThresholdOperator | null | undefined = DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR,
): boolean => {
  const difference = observed - threshold;
  switch (normalizePushScoreThresholdOperator(operator)) {
    case 'EQUAL':
      return difference === 0;
    case 'GREATER_THAN':
      return difference > 0;
    case 'GREATER_THAN_OR_EQUAL':
      return difference >= 0;
    case 'LESS_THAN':
      return difference < 0;
    case 'LESS_THAN_OR_EQUAL':
      return difference <= 0;
    default:
      return false;
  }
};

export const PUSH_MIGRATED_CORE_FLOOR_TARGETS = [
  'TOV_MESSAGE_SPECIFICITY',
  'TOV_PART_COHERENCE',
  'TOV_PART_INDEPENDENCE',
  'TOV_METAPHOR_NATURALNESS',
  'TOV_SEMANTIC_REDUNDANCY',
  'TOV_PRAGMATIC_APPROPRIATENESS',
  'TOV_RUSSIAN_ORTHOGRAPHY',
  'TOV_RUSSIAN_SYNTAX',
  'TOV_RUSSIAN_GOVERNMENT',
  'TOV_RUSSIAN_AGREEMENT',
  'TOV_RUSSIAN_COLLOCATION',
] as const;

export const defaultPushScoreDecisionPolicy = (
  context?: PushDecisionPolicyContext,
): PushScoreDecisionPolicy => {
  const selected = new Set(context?.evaluatorBindings.map((item) => item.evaluatorCode) ?? []);
  const scoring = new Set(
    context?.scoreFormula?.evaluatorWeights.map(item => item.evaluatorCode) ?? [],
  );
  const migratedTargets = PUSH_MIGRATED_CORE_FLOOR_TARGETS.filter((target) => (
    selected.has(target) && scoring.has(target)
  ));
  return ({
  schemaVersion: PUSH_SCORE_DECISION_POLICY_VERSION,
  rowVerdictBands: [
    { verdict: 'REVIEW', minInclusive: 0, maxExclusive: 0.65 },
    { verdict: 'WARN', minInclusive: 0.65, maxExclusive: 0.8 },
    { verdict: 'PASS', minInclusive: 0.8, maxInclusive: 1 },
  ],
  floorRules: migratedTargets.length > 0 ? [{
    scope: 'EVALUATOR',
    targets: migratedTargets,
    minimumScore: 0.75,
    operator: DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR,
    onBreach: 'REVIEW',
    allowAdvisory: false,
    hardGate: false,
  }] : [],
  incompleteResultAction: 'REVIEW',
  batchPolicy: {
    inheritWorstRowVerdict: true,
    partialFailureAction: 'REVIEW',
    incompleteAuditAction: 'REVIEW',
    minimumScore: 0,
    belowMinimumAction: 'REVIEW',
  },
  platformHardGatePolicyVersion: PUSH_PLATFORM_HARD_GATE_POLICY_VERSION,
  });
};

/** Keep one editable floor per target while preserving the rest of the policy. */
export const upsertPushScoreFloorRule = (
  policy: PushScoreDecisionPolicy,
  scope: PushScoreFloorScope,
  target: string,
  minimumScore: number,
  operator: PushScoreThresholdOperator = DEFAULT_PUSH_SCORE_THRESHOLD_OPERATOR,
  hardGate?: boolean,
  allowAdvisory?: boolean,
): PushScoreDecisionPolicy => {
  const nextMinimumScore = Math.min(1, Math.max(0, minimumScore));
  const nextOperator = normalizePushScoreThresholdOperator(operator);
  let template: PushScoreFloorRule | undefined;
  const floorRules = policy.floorRules.flatMap(rule => {
    if (rule.scope !== scope || !rule.targets.includes(target)) return [rule];
    template ??= rule;
    const remainingTargets = rule.targets.filter(candidate => candidate !== target);
    return remainingTargets.length > 0
      ? [{ ...rule, targets: remainingTargets }]
      : [];
  });
  floorRules.push({
    ...(template ?? {
      scope,
      targets: [],
      onBreach: 'REVIEW',
      allowAdvisory: false,
    }),
    targets: [target],
    minimumScore: nextMinimumScore,
    operator: nextOperator,
    hardGate: hardGate ?? template?.hardGate ?? false,
    allowAdvisory: scope === 'EVALUATOR'
      ? allowAdvisory ?? template?.allowAdvisory ?? false
      : false,
  });
  return { ...policy, floorRules };
};

/** Removes one floor target without affecting the other independently configured floors. */
export const removePushScoreFloorRule = (
  policy: PushScoreDecisionPolicy,
  scope: PushScoreFloorScope,
  target: string,
): PushScoreDecisionPolicy => ({
  ...policy,
  floorRules: policy.floorRules.flatMap(rule => {
    if (rule.scope !== scope || !rule.targets.includes(target)) return [rule];
    const targets = rule.targets.filter(candidate => candidate !== target);
    return targets.length > 0 ? [{ ...rule, targets }] : [];
  }),
});

interface CanonicalPushFloorEntry {
  scope: PushScoreFloorScope;
  target: string;
  minimumScore: number;
  operator: PushScoreThresholdOperator;
  onBreach: PushScoreReviewAction;
  allowAdvisory: boolean;
  hardGate: boolean;
}

export interface PushDecisionPolicyBaselineComparison {
  policyMatches: boolean;
  coverageMatches: boolean;
  matches: boolean;
  rowBandMatches: boolean[];
  rowBandSetMatches: boolean;
  floorRuleMatches: boolean[];
  floorSetMatches: boolean;
  batchPolicyMatches: boolean;
  incompleteActionMatches: boolean;
  hardGatePolicyMatches: boolean;
}

const canonicalFloorEntries = (
  floorRules: PushScoreFloorRule[],
): CanonicalPushFloorEntry[] => floorRules.flatMap(rule => (
  rule.targets.map(target => ({
    scope: rule.scope,
    target,
    minimumScore: rule.minimumScore,
    operator: normalizePushScoreThresholdOperator(rule.operator),
    onBreach: rule.onBreach,
    allowAdvisory: rule.scope === 'EVALUATOR' && rule.allowAdvisory,
    hardGate: rule.hardGate ?? false,
  }))
)).sort((left, right) => (
  left.scope.localeCompare(right.scope)
  || left.target.localeCompare(right.target)
  || left.minimumScore - right.minimumScore
  || left.operator.localeCompare(right.operator)
  || left.onBreach.localeCompare(right.onBreach)
  || Number(left.allowAdvisory) - Number(right.allowAdvisory)
  || Number(left.hardGate) - Number(right.hardGate)
));

const canonicalPolicy = (policy: PushScoreDecisionPolicy) => ({
  schemaVersion: policy.schemaVersion,
  rowVerdictBands: policy.rowVerdictBands.map(band => ({
    verdict: band.verdict,
    minInclusive: band.minInclusive,
    maxExclusive: band.maxExclusive ?? null,
    maxInclusive: band.maxInclusive ?? null,
  })),
  floorEntries: canonicalFloorEntries(policy.floorRules),
  zoneRules: [...(policy.zoneRules ?? [])].sort((a, b) => (
    a.scope.localeCompare(b.scope) || a.zone.localeCompare(b.zone)
  )),
  incompleteResultAction: policy.incompleteResultAction,
  batchPolicy: {
    inheritWorstRowVerdict: policy.batchPolicy.inheritWorstRowVerdict,
    partialFailureAction: policy.batchPolicy.partialFailureAction,
    incompleteAuditAction: policy.batchPolicy.incompleteAuditAction,
    minimumScore: policy.batchPolicy.minimumScore,
    belowMinimumAction: policy.batchPolicy.belowMinimumAction,
  },
  platformHardGatePolicyVersion: policy.platformHardGatePolicyVersion,
});

const sameCanonicalValue = (left: unknown, right: unknown): boolean => (
  JSON.stringify(left) === JSON.stringify(right)
);

/** Semantic comparison is insensitive to floor rule grouping and target order. */
export const comparePushDecisionPolicyToMigratedBaseline = (
  policy: PushScoreDecisionPolicy,
  context: PushDecisionPolicyContext,
): PushDecisionPolicyBaselineComparison => {
  const baseline = defaultPushScoreDecisionPolicy(context);
  const baselineFloorEntries = canonicalFloorEntries(baseline.floorRules);
  const candidateFloorEntries = canonicalFloorEntries(policy.floorRules);
  const floorEntryCounts = (entries: CanonicalPushFloorEntry[]) => entries.reduce(
    (counts, entry) => {
      const key = JSON.stringify(entry);
      counts.set(key, (counts.get(key) ?? 0) + 1);
      return counts;
    },
    new Map<string, number>(),
  );
  const baselineFloorCounts = floorEntryCounts(baselineFloorEntries);
  const candidateFloorCounts = floorEntryCounts(candidateFloorEntries);
  const policyMatches = sameCanonicalValue(canonicalPolicy(policy), canonicalPolicy(baseline));
  const coverageMatches = context.scoreFormula?.minimumCoverage === 0.9;
  return {
    policyMatches,
    coverageMatches,
    matches: policyMatches && coverageMatches,
    rowBandMatches: policy.rowVerdictBands.map((band, index) => (
      sameCanonicalValue(
        canonicalPolicy({ ...policy, rowVerdictBands: [band] }).rowVerdictBands[0],
        baseline.rowVerdictBands[index]
          ? canonicalPolicy({ ...baseline, rowVerdictBands: [baseline.rowVerdictBands[index]] })
            .rowVerdictBands[0]
          : null,
      )
    )),
    rowBandSetMatches: sameCanonicalValue(
      canonicalPolicy(policy).rowVerdictBands,
      canonicalPolicy(baseline).rowVerdictBands,
    ),
    floorRuleMatches: policy.floorRules.map(rule => {
      const entries = canonicalFloorEntries([rule]);
      return entries.length > 0
        && entries.every(entry => {
          const key = JSON.stringify(entry);
          return (candidateFloorCounts.get(key) ?? 0) <= (baselineFloorCounts.get(key) ?? 0);
        });
    }),
    floorSetMatches: sameCanonicalValue(
      candidateFloorEntries,
      baselineFloorEntries,
    ),
    batchPolicyMatches: sameCanonicalValue(
      canonicalPolicy(policy).batchPolicy,
      canonicalPolicy(baseline).batchPolicy,
    ),
    incompleteActionMatches: policy.incompleteResultAction === baseline.incompleteResultAction,
    hardGatePolicyMatches: policy.platformHardGatePolicyVersion
      === baseline.platformHardGatePolicyVersion,
  };
};

const upperBoundary = (band: PushRowVerdictBand): number => (
  band.maxExclusive ?? band.maxInclusive ?? Number.NaN
);

const validFraction = (value: number): boolean => (
  Number.isFinite(value) && value >= 0 && value <= 1
);

const hasAtMostFiveFractionalDigits = (value: number): boolean => {
  if (!Number.isFinite(value)) return false;
  return value === Number(value.toFixed(5));
};

export const pushDecisionVerdictForScore = (
  policy: PushScoreDecisionPolicy,
  score: number,
): PushScoreDecisionVerdict => policy.rowVerdictBands.find((band) => (
  score >= band.minInclusive
  && (band.maxExclusive !== undefined
    ? score < band.maxExclusive
    : score <= (band.maxInclusive ?? Number.NEGATIVE_INFINITY))
))?.verdict ?? 'REVIEW';

export const pushDisplayBandForScore = (
  formula: PushScoreFormulaDefinition,
  score: number | null,
): string => {
  if (score === null) return 'Нет итоговой оценки';
  const band = formula.displayBands.find((candidate) => (
    score >= candidate.lowerInclusive && score <= 1
    && (score < candidate.upperExclusive || candidate.upperExclusive === 1)
  ));
  return band ? `${band.label} (${band.bandCode})` : 'Диапазон не определён';
};

export const reconcilePushScoreDecisionPolicy = (
  policy: PushScoreDecisionPolicy,
  context: PushDecisionPolicyContext,
): PushScoreDecisionPolicy => {
  const selectedEvaluators = new Set(
    context.evaluatorBindings.map((binding) => binding.evaluatorCode),
  );
  const validGroups = new Set(context.scoreFormula?.groups.map((group) => group.groupId) ?? []);
  const claimed = new Set<string>();
  const floorRules = policy.floorRules.flatMap((rule) => {
    const validTargets = rule.targets.filter((target) => (
      rule.scope === 'GROUP' ? validGroups.has(target) : selectedEvaluators.has(target)
    )).filter((target) => {
      const key = `${rule.scope}:${target}`;
      if (claimed.has(key)) return false;
      claimed.add(key);
      return true;
    });
    if (validTargets.length === 0) return [];
    return [{
      ...rule,
      targets: validTargets,
      allowAdvisory: rule.scope === 'EVALUATOR' && rule.allowAdvisory,
    }];
  });
  return { ...policy, floorRules };
};

export const pushDecisionPolicyErrors = (
  policy: PushScoreDecisionPolicy | undefined,
  context: PushDecisionPolicyContext,
): string[] => {
  if (!context.scoreFormula) {
    return policy ? ['Политика решения требует настроенную формулу оценки.'] : [];
  }
  if (!policy) return ['Добавьте политику решения для числовой формулы.'];

  const errors: string[] = [];
  if (policy.schemaVersion !== PUSH_SCORE_DECISION_POLICY_VERSION) {
    errors.push('Версия схемы политики решения не поддерживается.');
  }
  const expectedVerdicts: PushScoreDecisionVerdict[] = ['REVIEW', 'WARN', 'PASS'];
  let expectedLower = 0;
  if (policy.rowVerdictBands.length !== expectedVerdicts.length) {
    errors.push('Нужны три диапазона решений: требует проверки (REVIEW), предупреждение (WARN) и пройдено (PASS).');
  } else {
    policy.rowVerdictBands.forEach((band, index) => {
      const upper = upperBoundary(band);
      const terminal = index === policy.rowVerdictBands.length - 1;
      const boundaryShapeValid = terminal
        ? band.maxInclusive !== undefined && band.maxExclusive === undefined
        : band.maxExclusive !== undefined && band.maxInclusive === undefined;
      if (band.verdict !== expectedVerdicts[index]
        || band.minInclusive !== expectedLower
        || !validFraction(band.minInclusive)
        || !validFraction(upper)
        || upper <= band.minInclusive
        || !boundaryShapeValid) {
        errors.push('Диапазоны решений должны без разрывов покрывать [0, 1] в порядке REVIEW → WARN → PASS.');
      }
      expectedLower = upper;
    });
    if (policy.rowVerdictBands.some(band => (
      !hasAtMostFiveFractionalDigits(band.minInclusive)
      || !hasAtMostFiveFractionalDigits(upperBoundary(band))
    ))) {
      errors.push('Границы решений должны содержать не более 5 знаков после запятой.');
    }
    if (expectedLower !== 1) {
      errors.push('Последний диапазон решений должен включать значение 1.');
    }
  }

  const selectedEvaluators = new Set(context.evaluatorBindings.map((item) => item.evaluatorCode));
  const zoneRules = policy.zoneRules ?? [];
  const zoneKeys = new Set<string>();
  if (zoneRules.length > 9) errors.push('Допустимо не более девяти действий по зонам.');
  for (const rule of zoneRules) {
    if (!(PUSH_SCORE_ZONE_SCOPES as readonly string[]).includes(rule.scope)
      || !(PUSH_SCORE_QUALITY_ZONES as readonly string[]).includes(rule.zone)
      || !(PUSH_SCORE_ZONE_ACTIONS as readonly string[]).includes(rule.action)) {
      errors.push('Выберите поддерживаемую область, цветовую зону и действие.');
    }
    const key = `${rule.scope}:${rule.zone}`;
    if (zoneKeys.has(key)) errors.push('Для каждой области и цветовой зоны допустимо только одно действие.');
    zoneKeys.add(key);
  }
  if (zoneRules.length && (context.scoreFormula.displayBands.length !== 3
    || !PUSH_SCORE_QUALITY_ZONES.every(zone => (
      context.scoreFormula!.displayBands.some(band => band.bandCode === zone)
    )))) {
    errors.push('Действия по зонам требуют трёх диапазонов качества: красного, жёлтого и зелёного.');
  }
  const scoringEvaluators = new Set(
    context.scoreFormula.evaluatorWeights.map((item) => item.evaluatorCode),
  );
  const groups = new Set(context.scoreFormula.groups.map((item) => item.groupId));
  const claimed = new Set<string>();
  for (const rule of policy.floorRules) {
    if (rule.targets.length === 0) errors.push('Каждый нижний порог должен содержать хотя бы одну цель.');
    if (!validFraction(rule.minimumScore) || rule.minimumScore >= 1) {
      errors.push('Нижний порог непрерывной проверки должен быть от 0 до значения меньше 1.');
    }
    if (rule.operator !== undefined
      && !(PUSH_SCORE_THRESHOLD_OPERATORS as readonly string[]).includes(rule.operator)) {
      errors.push('Условие нижнего порога должно быть одним из поддерживаемых вариантов сравнения.');
    }
    if (rule.onBreach !== 'REVIEW') {
      errors.push('Нижний порог профиля может ухудшить решение до требования проверки (REVIEW); блокировка настраивается отдельно параметром «Блокирующая».');
    }
    if (typeof rule.hardGate !== 'boolean') {
      errors.push('Параметр «Блокирующая» нижнего порога должен иметь логическое значение.');
    }
    if (rule.scope === 'GROUP' && rule.allowAdvisory) {
      errors.push('Нижний порог группы не может включать рекомендательные проверки.');
    }
    for (const target of rule.targets) {
      const key = `${rule.scope}:${target}`;
      if (claimed.has(key)) errors.push(`Нижний порог для ${target} задан больше одного раза.`);
      claimed.add(key);
      if (rule.scope === 'GROUP' && !groups.has(target)) {
        errors.push(`Группа нижнего порога ${target} отсутствует в формуле.`);
      }
      if (rule.scope === 'EVALUATOR' && !selectedEvaluators.has(target)) {
        errors.push(`Проверка нижнего порога ${target} не выбрана в профиле.`);
      }
      if (rule.scope === 'EVALUATOR'
        && !scoringEvaluators.has(target)
        && !rule.allowAdvisory) {
        errors.push(`Рекомендательная проверка ${target} требует явного разрешения нижнего порога.`);
      }
    }
  }

  if (policy.incompleteResultAction !== 'REVIEW') {
    errors.push('Неполный расчёт должен требовать проверки (REVIEW).');
  }
  const batch = policy.batchPolicy;
  if (!batch.inheritWorstRowVerdict
    || !(PUSH_SCORE_BATCH_ACTIONS as readonly string[]).includes(batch.partialFailureAction)
    || !(PUSH_SCORE_BATCH_ACTIONS as readonly string[]).includes(batch.incompleteAuditAction)
    || !(PUSH_SCORE_BATCH_ACTIONS as readonly string[]).includes(batch.belowMinimumAction)
    || !validFraction(batch.minimumScore)) {
    errors.push('Пакетная политика должна наследовать худшее решение по строке; для каждого события выберите «Предупреждение», «Требует проверки» или «Блокировать».');
  }
  if (policy.platformHardGatePolicyVersion !== PUSH_PLATFORM_HARD_GATE_POLICY_VERSION) {
    errors.push('Обязательные системные ограничения должны быть закреплены в поддерживаемой версии.');
  }
  return Array.from(new Set(errors));
};

const roundedProbe = (value: number): number => Number(value.toFixed(4));

const pushScoreThresholdBreachProbe = (
  threshold: number,
  operator: PushScoreThresholdOperator | null | undefined,
): number | null => {
  const normalizedOperator = normalizePushScoreThresholdOperator(operator);
  switch (normalizedOperator) {
    case 'EQUAL':
      return roundedProbe(threshold <= 0.5
        ? Math.min(1, threshold + 0.01)
        : Math.max(0, threshold - 0.01));
    case 'GREATER_THAN':
      return roundedProbe(threshold);
    case 'GREATER_THAN_OR_EQUAL':
      return threshold > 0
        ? roundedProbe(Math.max(0, threshold - 0.01))
        : null;
    case 'LESS_THAN':
      return roundedProbe(threshold);
    case 'LESS_THAN_OR_EQUAL':
      return roundedProbe(Math.min(1, threshold + 0.01));
    default:
      return roundedProbe(threshold);
  }
};

export const buildPushDecisionBoundaryPreview = (
  policy: PushScoreDecisionPolicy,
  formula: PushScoreFormulaDefinition,
): PushDecisionBoundaryProbe[] => {
  const reviewUpper = upperBoundary(policy.rowVerdictBands[0]);
  const warnUpper = upperBoundary(policy.rowVerdictBands[1]);
  const probes = [
    { id: 'zero', score: 0, explanation: 'Нижняя граница «требует проверки» (REVIEW) включена.' },
    { id: 'before-warn', score: roundedProbe(Math.max(0, reviewUpper - 0.0001)), explanation: 'Верхняя граница «требует проверки» (REVIEW) не включена.' },
    { id: 'warn', score: reviewUpper, explanation: 'Точная граница переходит в «предупреждение» (WARN).' },
    { id: 'before-pass', score: roundedProbe(Math.max(reviewUpper, warnUpper - 0.0001)), explanation: 'Верхняя граница «предупреждение» (WARN) не включена.' },
    { id: 'pass', score: warnUpper, explanation: 'Точная граница переходит в «пройдено» (PASS).' },
    { id: 'one', score: 1, explanation: 'Финальная граница «пройдено» (PASS) включает 1.' },
  ];
  return probes.map((probe) => ({
    ...probe,
    displayBand: pushDisplayBandForScore(formula, probe.score),
    verdict: pushDecisionVerdictForScore(policy, probe.score),
  }));
};

export const buildPushDecisionScenarioPreview = (
  policy: PushScoreDecisionPolicy,
  formula: PushScoreFormulaDefinition,
): PushDecisionScenario[] => {
  const passStart = policy.rowVerdictBands.find((band) => band.verdict === 'PASS')?.minInclusive ?? 0.8;
  const healthyScore = Math.min(0.95, Math.max(passStart, 0.8));
  const exactOneGuardScore = 0.9999;
  const firstMember = formula.evaluatorWeights[0];
  const firstMemberGroup = firstMember
    ? formula.groups.find((group) => group.groupId === firstMember.groupId)
    : undefined;
  const zeroContribution = firstMember && firstMemberGroup
    ? firstMember.weight / 100 * firstMemberGroup.weight / 100
    : 1;
  const oneRealZeroScore = roundedProbe(Math.max(0, 1 - zeroContribution));
  const coreTarget = PUSH_MIGRATED_CORE_FLOOR_TARGETS.find((target) => (
    formula.evaluatorWeights.some((weight) => weight.evaluatorCode === target)
  )) ?? PUSH_MIGRATED_CORE_FLOOR_TARGETS[0];
  const coreFloor = policy.floorRules.find((rule) => (
    rule.scope === 'EVALUATOR' && rule.targets.includes(coreTarget)
  ));
  const coreFloorBreached = coreFloor !== undefined
    && !matchesPushScoreThreshold(
      0.74,
      coreFloor.minimumScore,
      coreFloor.operator,
    );
  const coreFloorHardGateBreached = coreFloorBreached
    && coreFloor?.hardGate === true;
  const unequalIllustrativeScore = roundedProbe(
    0.7 * (0.6 * 0.6 + 0.4 * 1) + 0.3 * 0.9,
  );
  const scenarios: PushDecisionScenario[] = [
    {
      id: 'all-one',
      title: 'Все применимые результаты = 1',
      score: 1,
      coverage: 1,
      state: 'COMPLETE',
      displayBand: pushDisplayBandForScore(formula, 1),
      verdict: pushDecisionVerdictForScore(policy, 1),
      source: 'ROW_BAND',
      explanation: 'Полное выполнение использует конечный диапазон «пройдено»; нижний порог не нарушен.',
    },
    {
      id: 'core-llm-074',
      title: 'Одна ключевая проверка языковой моделью = 0,74',
      score: healthyScore,
      coverage: 1,
      state: 'COMPLETE',
      displayBand: pushDisplayBandForScore(formula, healthyScore),
      verdict: coreFloor && coreFloorBreached
        ? coreFloorHardGateBreached ? 'BLOCK' : coreFloor.onBreach
        : pushDecisionVerdictForScore(policy, healthyScore),
      source: coreFloor && coreFloorBreached ? 'FLOOR' : 'ROW_BAND',
      explanation: coreFloor
        ? `${coreTarget}: оценка 0,74 не соответствует условию ${pushScoreThresholdOperatorSymbol(coreFloor.operator)} ${coreFloor.minimumScore}: ${coreFloorHardGateBreached ? 'включённая блокировка переводит итог в «Заблокирован».' : 'итог понижается до требования проверки.'}`
        : `${coreTarget} не закреплён нижним порогом в новых правилах. Предварительный расчёт показывает риск размывания; блокировка не включена.`,
    },
    {
      id: 'exact-one-guard',
      title: 'Непрерывная проверка языковой моделью = 0,9999',
      score: exactOneGuardScore,
      coverage: 1,
      state: 'COMPLETE',
      displayBand: pushDisplayBandForScore(formula, exactOneGuardScore),
      verdict: pushDecisionVerdictForScore(policy, exactOneGuardScore),
      source: 'ROW_BAND',
      explanation: 'Дробное отклонение от 1 не является обязательным ограничением и само по себе никогда не блокирует результат.',
    },
    {
      id: 'one-real-zero-among-ones',
      title: 'Одна применимая оценка = 0, остальные = 1',
      score: oneRealZeroScore,
      coverage: 1,
      state: 'COMPLETE',
      displayBand: pushDisplayBandForScore(formula, oneRealZeroScore),
      verdict: pushDecisionVerdictForScore(policy, oneRealZeroScore),
      source: 'ROW_BAND',
      explanation: firstMember
        ? `${firstMember.evaluatorCode} теряет свой фактический вклад; техническая ошибка не подставляется вместо нуля.`
        : 'В формуле нет проверок, влияющих на оценку: публикация должна быть запрещена.',
    },
    ...([0.95, 0.9, 0.89] as const).map((coverage, index): PushDecisionScenario => {
      const incomplete = coverage < formula.minimumCoverage;
      const visibleScore = incomplete && formula.missingResultPolicy === 'NO_SCORE_IF_INCOMPLETE'
        ? null
        : healthyScore;
      return {
        id: ['failures-5', 'failures-10', 'failures-over-10'][index],
        title: ['5% ошибок выполнения', '10% ошибок выполнения', 'Более 10% ошибок выполнения'][index],
        score: visibleScore,
        coverage,
        state: incomplete ? 'INCOMPLETE' : 'COMPLETE',
        displayBand: pushDisplayBandForScore(formula, visibleScore),
        verdict: incomplete
          ? policy.incompleteResultAction
          : pushDecisionVerdictForScore(policy, healthyScore),
        source: incomplete ? 'COMPLETENESS' : 'ROW_BAND',
        explanation: incomplete
          ? `Покрытие ${coverage} ниже минимума профиля ${formula.minimumCoverage}: автоматическое прохождение запрещено.`
          : `Покрытие ${coverage} достигает минимума профиля ${formula.minimumCoverage}; решение берётся из диапазона строки.`,
      };
    }),
    {
      id: 'not-applicable',
      title: 'Проверка неприменима',
      score: healthyScore,
      coverage: 1,
      state: 'COMPLETE',
      displayBand: pushDisplayBandForScore(formula, healthyScore),
      verdict: pushDecisionVerdictForScore(policy, healthyScore),
      source: 'ROW_BAND',
      explanation: 'Неприменимый результат исключается из знаменателя: он не добавляет бесплатную единицу и не считается ошибкой выполнения.',
    },
    {
      id: 'failed-result',
      title: 'Ошибка выполнения или тайм-аут',
      score: formula.missingResultPolicy === 'NO_SCORE_IF_INCOMPLETE' ? null : healthyScore,
      coverage: roundedProbe(Math.max(0, formula.minimumCoverage - 0.01)),
      state: 'INCOMPLETE',
      displayBand: pushDisplayBandForScore(
        formula,
        formula.missingResultPolicy === 'NO_SCORE_IF_INCOMPLETE' ? null : healthyScore,
      ),
      verdict: policy.incompleteResultAction,
      source: 'COMPLETENESS',
      explanation: 'Ошибка уменьшает покрытие. Даже высокая предварительная оценка не даёт автоматического прохождения.',
    },
    {
      id: 'real-zero',
      title: 'Фактическая оценка = 0',
      score: 0,
      coverage: 1,
      state: 'COMPLETE',
      displayBand: pushDisplayBandForScore(formula, 0),
      verdict: pushDecisionVerdictForScore(policy, 0),
      source: 'ROW_BAND',
      explanation: 'Ноль остаётся измеренным результатом и не маскируется как техническая ошибка.',
    },
    {
      id: 'fully-na-group',
      title: 'Одна группа полностью неприменима',
      score: formula.groups.length > 1 ? healthyScore : null,
      coverage: 1,
      state: formula.groups.length > 1 ? 'COMPLETE' : 'UNAVAILABLE',
      displayBand: pushDisplayBandForScore(formula, formula.groups.length > 1 ? healthyScore : null),
      verdict: formula.groups.length > 1
        ? pushDecisionVerdictForScore(policy, healthyScore)
        : policy.incompleteResultAction,
      source: formula.groups.length > 1 ? 'ROW_BAND' : 'COMPLETENESS',
      explanation: formula.groups.length > 1
        ? 'Неприменимая группа исключается без бесплатной единицы; итог строится по применимым группам.'
        : 'Если единственная группа полностью неприменима, авторитетная оценка недоступна и требуется проверка.',
    },
    {
      id: 'batch-partial',
      title: 'Частично обработанный пакет',
      score: healthyScore,
      coverage: 1,
      state: 'PARTIAL',
      displayBand: pushDisplayBandForScore(formula, healthyScore),
      verdict: policy.batchPolicy.partialFailureAction,
      source: 'BATCH',
      explanation: `Пакет наследует худшее решение по строке; при частичном сбое применяется действие «${PUSH_SCORE_BATCH_ACTION_LABELS[policy.batchPolicy.partialFailureAction]}».`,
    },
    {
      id: 'unequal-weights',
      title: 'Неравные веса: 70/30 и 60/40',
      score: unequalIllustrativeScore,
      coverage: 1,
      state: 'COMPLETE',
      displayBand: pushDisplayBandForScore(formula, unequalIllustrativeScore),
      verdict: pushDecisionVerdictForScore(policy, unequalIllustrativeScore),
      source: 'ROW_BAND',
      effectiveContributions: '0.252 + 0.280 + 0.270 = 0.802',
      explanation: 'Локальная проверка чувствительности: группы 70/30; внутри первой группы проверки 60/40. Промежуточного округления нет.',
    },
    {
      id: 'platform-hard-gate',
      title: 'Подтверждённое детерминированное системное ограничение',
      score: 1,
      coverage: 1,
      state: 'COMPLETE',
      displayBand: pushDisplayBandForScore(formula, 1),
      verdict: 'BLOCK',
      source: 'PLATFORM_HARD_GATE',
      explanation: 'Блокировка приходит только от неизменяемой системной политики: критическая серьёзность, обязательное ограничение и точное доказательство.',
    },
  ];
  const floor = policy.floorRules[0];
  if (floor) {
    const observed = pushScoreThresholdBreachProbe(
      floor.minimumScore,
      floor.operator,
    );
    if (observed !== null) {
      const operator = normalizePushScoreThresholdOperator(floor.operator);
      scenarios.splice(3, 0, {
        id: 'floor-breach',
        title: `Пороговое условие ${floor.scope === 'GROUP' ? 'группы' : 'проверки'}`,
        score: healthyScore,
        coverage: 1,
        state: 'COMPLETE',
        displayBand: pushDisplayBandForScore(formula, healthyScore),
        verdict: floor.hardGate ? 'BLOCK' : floor.onBreach,
        source: 'FLOOR',
        explanation: `${floor.targets.join(', ')} = ${observed}; условие ${pushScoreThresholdOperatorSymbol(operator)} ${floor.minimumScore} нарушено. ${floor.hardGate ? 'Включена блокировка: итоговый вердикт — «Заблокирован».' : 'Итог понижается до требования проверки.'}`,
      });
    }
  }
  const configuredFloorSummary = policy.floorRules.length === 0
    ? 'Нижние пороги не настроены'
    : policy.floorRules.map((rule) => (
      `${rule.scope}:${rule.targets.join('+')} ${pushScoreThresholdOperatorSymbol(rule.operator)} ${rule.minimumScore} → ${rule.hardGate ? 'BLOCK' : rule.onBreach}`
    )).join(' · ');
  return scenarios.map((scenario) => ({
    ...scenario,
    floors: scenario.source === 'FLOOR'
      ? configuredFloorSummary
      : scenario.source === 'PLATFORM_HARD_GATE'
        ? 'Нижние пороги профиля не применяются'
        : 'Нарушение нижнего порога не смоделировано',
    effectiveContributions: scenario.effectiveContributions
      ?? (scenario.id === 'one-real-zero-among-ones' && firstMember
        ? `${firstMember.evaluatorCode}: фактический вес ${roundedProbe(zeroContribution)} → вклад 0`
        : scenario.score === null
          ? 'Недоступны: авторитетная оценка отсутствует'
          : `Локальный итог ${scenario.score}; точные вклады возвращает серверный расчёт формулы`),
  }));
};
