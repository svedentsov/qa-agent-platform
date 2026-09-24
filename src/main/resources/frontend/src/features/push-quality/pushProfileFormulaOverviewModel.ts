import type {
  PushProfileFormV2,
  PushScoreFormulaDefinitionV3,
} from './pushProfileScoreFormula';

/** The single selection shared by the formula and both profile tables. */
export type FormulaSelection =
  | { kind: 'GROUP'; groupId: string }
  | { kind: 'EVALUATOR'; evaluatorCode: string }
  | null;

export type FormulaOverviewKind = 'GROUP' | 'EVALUATOR';

export type FormulaOverviewTermLevel = 'TOP_LEVEL' | 'GROUP_MEMBER' | 'ORPHAN';

/** Why a configured term is not an effective numeric participant. */
export type FormulaOverviewExclusionReason =
  | 'DISABLED'
  | 'OUTSIDE_NUMERIC_SCORE'
  | 'GROUP_DISABLED'
  | 'GROUP_OUTSIDE_NUMERIC_SCORE'
  | 'GROUP_MISSING';

export type PushScoreAggregation =
  PushScoreFormulaDefinitionV3['groups'][number]['aggregation'];

export type FormulaOverviewWeightScope = 'TOP_LEVEL' | 'GROUP';

export interface FormulaOverviewAggregationDetails {
  code: PushScoreAggregation;
  label: string;
  expression: string;
  description: string;
  usesConfiguredWeights: boolean;
}

/**
 * Human-readable names and expressions for the server's six supported
 * aggregation operations. The expression describes structure only; it does
 * not contain a score from a run.
 */
export const PUSH_SCORE_AGGREGATION_DETAILS: Readonly<
  Record<PushScoreAggregation, FormulaOverviewAggregationDetails>
> = {
  MAXIMUM: {
    code: 'MAXIMUM',
    label: 'Максимум',
    expression: 'G = max(sᵢ)',
    description: 'Оценка группы равна максимальной оценке её проверок.',
    usesConfiguredWeights: false,
  },
  AVERAGE: {
    code: 'AVERAGE',
    label: 'Среднее с учётом весов',
    expression: 'G = Σ(vᵢ × sᵢ) / Σ(vᵢ)',
    description: 'Оценка группы — среднее с учётом весов допустимых результатов.',
    usesConfiguredWeights: true,
  },
  MINIMUM: {
    code: 'MINIMUM',
    label: 'Минимум',
    expression: 'G = min(sᵢ)',
    description: 'Оценка группы равна минимальной оценке её проверок.',
    usesConfiguredWeights: false,
  },
  P50: {
    code: 'P50',
    label: 'Перцентиль P50',
    expression: 'G = P50(sᵢ)',
    description: 'Перцентиль рассчитывается на сервере по правилу ближайшего ранга.',
    usesConfiguredWeights: false,
  },
  P95: {
    code: 'P95',
    label: 'Перцентиль P95',
    expression: 'G = P95(sᵢ)',
    description: 'Перцентиль рассчитывается на сервере по правилу ближайшего ранга.',
    usesConfiguredWeights: false,
  },
  P99: {
    code: 'P99',
    label: 'Перцентиль P99',
    expression: 'G = P99(sᵢ)',
    description: 'Перцентиль рассчитывается на сервере по правилу ближайшего ранга.',
    usesConfiguredWeights: false,
  },
};

export type FormulaOverviewCoveragePolicy =
  PushScoreFormulaDefinitionV3['missingResultPolicy'];

export interface FormulaOverviewCoverage {
  policy: FormulaOverviewCoveragePolicy | null;
  policyLabel: string | null;
  minimumCoverage: number | null;
  basis: 'WEIGHTED_APPLICABLE_RESULTS' | null;
  description: string;
}

export interface FormulaOverviewDenominator {
  label: string;
  configuredWeight: number;
  runtimeWeight: null;
  description: string;
}

/**
 * One visible summand or one child of a disclosed group. A group and a
 * standalone evaluator appear in `topLevelTerms`; a grouped evaluator appears
 * only in its group's `children`, so it cannot be counted twice.
 */
export interface FormulaOverviewTerm {
  kind: FormulaOverviewKind;
  id: string;
  label: string;
  evaluatorCode: string | null;
  groupId: string | null;
  level: FormulaOverviewTermLevel;
  selection: Exclude<FormulaSelection, null>;

  /** The configured integer percentage in its own scope. */
  weight: number;
  configuredWeight: number;
  configuredSharePercent: number;
  configuredShareFraction: number;
  /** Alias used by compact formula views; still a configured value. */
  configuredShare: number;
  /** Full-score share is defined only for top-level terms and weighted-average children. */
  fullCompositionShare: number | null;
  weightScope: FormulaOverviewWeightScope;

  /** Own flags copied from the formula/member. */
  enabled: boolean;
  participatesInCalculation: boolean;
  /** Parent flags are true for groups and standalone evaluators. */
  parentEnabled: boolean;
  parentParticipatesInCalculation: boolean;
  effectiveEnabled: boolean;
  active: boolean;
  effectiveParticipation: boolean;
  reason: FormulaOverviewExclusionReason | null;
  reasonLabel: string | null;

  aggregation: PushScoreAggregation;
  aggregationLabel: string;
  aggregationExpression: string;
  aggregationDescription: string;
  usesConfiguredWeights: boolean;

  /** Groups own children; all other terms expose an empty array. */
  children: FormulaOverviewTerm[];
  childrenConfiguredWeightTotal: number | null;
  childrenParticipatingWeightTotal: number | null;

  /** Runtime results are intentionally outside this structure-only model. */
  actualContribution: null;
}

export interface FormulaOverviewModel {
  hasFormula: boolean;
  reducer: PushScoreFormulaDefinitionV3['reducer'] | null;
  topLevelExpression: string | null;
  topLevelTerms: FormulaOverviewTerm[];
  /** Effective top-level participants; children are deliberately excluded. */
  participatingTerms: FormulaOverviewTerm[];
  /** Every configured term with `active === false`, including group children. */
  excludedTerms: FormulaOverviewTerm[];
  groups: FormulaOverviewTerm[];
  standaloneEvaluators: FormulaOverviewTerm[];
  orphanEvaluators: FormulaOverviewTerm[];
  /** Flat structural view with every configured term exactly once. */
  allTerms: FormulaOverviewTerm[];

  topLevelConfiguredWeightTotal: number;
  topLevelParticipatingWeightTotal: number;
  topLevelExcludedWeightTotal: number;
  /** Aliases keep the view contract explicit without hiding the two totals. */
  configuredWeightTotal: number;
  topLevelWeight: number;
  formulaConfigured: boolean;
  missingResultPolicy: FormulaOverviewCoveragePolicy | null;
  minimumCoverage: number | null;
  configuredWeightBudget: 100;
  denominator: FormulaOverviewDenominator;
  coverage: FormulaOverviewCoverage;
  /** No run result is available while rendering the profile editor. */
  actualScore: null;
  operationLabels: Readonly<Record<PushScoreAggregation, string>>;
}

const REASON_LABELS: Readonly<Record<FormulaOverviewExclusionReason, string>> = {
  DISABLED: 'Выключена',
  OUTSIDE_NUMERIC_SCORE: 'Вне числовой оценки',
  GROUP_DISABLED: 'Группа выключена',
  GROUP_OUTSIDE_NUMERIC_SCORE: 'Группа вне числовой оценки',
  GROUP_MISSING: 'Группа не найдена',
};

const TOP_LEVEL_EXPRESSION =
  'S = (Σ(Wg × Gg) + Σ(wⱼ × sⱼ)) / Σ(участвующие веса с оценкой)';

const NO_FORMULA_COVERAGE: FormulaOverviewCoverage = {
  policy: null,
  policyLabel: null,
  minimumCoverage: null,
  basis: null,
  description: 'Формула оценки не настроена.',
};

const emptyModel = (): FormulaOverviewModel => ({
  hasFormula: false,
  reducer: null,
  topLevelExpression: null,
  topLevelTerms: [],
  participatingTerms: [],
  excludedTerms: [],
  groups: [],
  standaloneEvaluators: [],
  orphanEvaluators: [],
  allTerms: [],
  topLevelConfiguredWeightTotal: 0,
  topLevelParticipatingWeightTotal: 0,
  topLevelExcludedWeightTotal: 0,
  configuredWeightTotal: 0,
  topLevelWeight: 0,
  formulaConfigured: false,
  missingResultPolicy: null,
  minimumCoverage: null,
  configuredWeightBudget: 100,
  denominator: {
    label: 'Сумма весов участников с оценкой',
    configuredWeight: 0,
    runtimeWeight: null,
    description: 'Фактический знаменатель появится только после получения результатов.',
  },
  coverage: NO_FORMULA_COVERAGE,
  actualScore: null,
  operationLabels: Object.fromEntries(
    Object.entries(PUSH_SCORE_AGGREGATION_DETAILS).map(([code, detail]) => [
      code,
      detail.label,
    ]),
  ) as Record<PushScoreAggregation, string>,
});

const displayLabel = (
  code: string,
  labels: ReadonlyMap<string, string> | undefined,
): string => {
  const label = labels?.get(code)?.trim();
  return label || code;
};

const aggregationDetailsFor = (
  aggregation: PushScoreAggregation | undefined,
): FormulaOverviewAggregationDetails => (
  PUSH_SCORE_AGGREGATION_DETAILS[aggregation ?? 'AVERAGE']
);

const reasonLabel = (
  reason: FormulaOverviewExclusionReason | null,
): string | null => (reason ? REASON_LABELS[reason] : null);

const groupReason = (
  group: PushScoreFormulaDefinitionV3['groups'][number],
): FormulaOverviewExclusionReason | null => {
  if (group.enabled === false) return 'DISABLED';
  if (group.participatesInCalculation === false) return 'OUTSIDE_NUMERIC_SCORE';
  return null;
};

const evaluatorReason = (options: {
  enabled: boolean;
  participatesInCalculation: boolean;
  parentEnabled: boolean;
  parentParticipatesInCalculation: boolean;
  groupExists: boolean;
}): FormulaOverviewExclusionReason | null => {
  if (!options.enabled) return 'DISABLED';
  if (!options.participatesInCalculation) return 'OUTSIDE_NUMERIC_SCORE';
  if (!options.groupExists) return 'GROUP_MISSING';
  if (!options.parentEnabled) return 'GROUP_DISABLED';
  if (!options.parentParticipatesInCalculation) return 'GROUP_OUTSIDE_NUMERIC_SCORE';
  return null;
};

const sumWeights = (terms: FormulaOverviewTerm[]): number => (
  terms.reduce((sum, term) => sum + term.configuredWeight, 0)
);

const buildEvaluatorTerm = (
  member: PushScoreFormulaDefinitionV3['evaluatorWeights'][number],
  labels: ReadonlyMap<string, string> | undefined,
  parent: PushScoreFormulaDefinitionV3['groups'][number] | null,
  level: FormulaOverviewTermLevel,
): FormulaOverviewTerm => {
  const parentEnabled = parent?.enabled !== false;
  const parentParticipatesInCalculation = parent?.participatesInCalculation !== false;
  const enabled = member.enabled !== false;
  const participatesInCalculation = member.participatesInCalculation !== false;
  const groupExists = parent !== null || member.groupId === null;
  const reason = evaluatorReason({
    enabled,
    participatesInCalculation,
    parentEnabled,
    parentParticipatesInCalculation,
    groupExists,
  });
  const aggregation = member.aggregation ?? 'AVERAGE';
  const details = aggregationDetailsFor(aggregation);
  const effectiveEnabled = enabled && parentEnabled && groupExists;
  const active = effectiveEnabled
    && participatesInCalculation
    && parentParticipatesInCalculation;

  return {
    kind: 'EVALUATOR',
    id: member.evaluatorCode,
    label: displayLabel(member.evaluatorCode, labels),
    evaluatorCode: member.evaluatorCode,
    groupId: member.groupId,
    level,
    selection: { kind: 'EVALUATOR', evaluatorCode: member.evaluatorCode },
    weight: member.weight,
    configuredWeight: member.weight,
    configuredSharePercent: member.weight,
    configuredShareFraction: member.weight / 100,
    configuredShare: member.weight,
    fullCompositionShare: parent?.aggregation === 'AVERAGE'
      ? parent.weight * member.weight / 100
      : null,
    weightScope: member.groupId === null ? 'TOP_LEVEL' : 'GROUP',
    enabled,
    participatesInCalculation,
    parentEnabled,
    parentParticipatesInCalculation,
    effectiveEnabled,
    active,
    effectiveParticipation: active,
    reason,
    reasonLabel: reasonLabel(reason),
    aggregation,
    aggregationLabel: details.label,
    aggregationExpression: details.expression,
    aggregationDescription: details.description,
    usesConfiguredWeights: details.usesConfiguredWeights,
    children: [],
    childrenConfiguredWeightTotal: null,
    childrenParticipatingWeightTotal: null,
    actualContribution: null,
  };
};

const buildGroupTerm = (
  group: PushScoreFormulaDefinitionV3['groups'][number],
  members: PushScoreFormulaDefinitionV3['evaluatorWeights'][number][],
  labels: ReadonlyMap<string, string> | undefined,
): FormulaOverviewTerm => {
  const enabled = group.enabled !== false;
  const participatesInCalculation = group.participatesInCalculation !== false;
  const reason = groupReason(group);
  const aggregation = group.aggregation ?? 'AVERAGE';
  const details = aggregationDetailsFor(aggregation);
  const children = members.map(member => buildEvaluatorTerm(
    member,
    labels,
    group,
    'GROUP_MEMBER',
  ));
  const active = enabled && participatesInCalculation;

  return {
    kind: 'GROUP',
    id: group.groupId,
    label: group.label,
    evaluatorCode: null,
    groupId: group.groupId,
    level: 'TOP_LEVEL',
    selection: { kind: 'GROUP', groupId: group.groupId },
    weight: group.weight,
    configuredWeight: group.weight,
    configuredSharePercent: group.weight,
    configuredShareFraction: group.weight / 100,
    configuredShare: group.weight,
    fullCompositionShare: group.weight,
    weightScope: 'TOP_LEVEL',
    enabled,
    participatesInCalculation,
    parentEnabled: true,
    parentParticipatesInCalculation: true,
    effectiveEnabled: enabled,
    active,
    effectiveParticipation: active,
    reason,
    reasonLabel: reasonLabel(reason),
    aggregation,
    aggregationLabel: details.label,
    aggregationExpression: details.expression,
    aggregationDescription: details.description,
    usesConfiguredWeights: details.usesConfiguredWeights,
    children,
    childrenConfiguredWeightTotal: sumWeights(children),
    childrenParticipatingWeightTotal: sumWeights(children.filter(child => child.active)),
    actualContribution: null,
  };
};

const coverageFor = (
  formula: PushScoreFormulaDefinitionV3,
): FormulaOverviewCoverage => formula.missingResultPolicy === 'EXCLUDE_WITH_COVERAGE'
  ? {
    policy: formula.missingResultPolicy,
    policyLabel: 'Исключать отсутствующие результаты и учитывать покрытие',
    minimumCoverage: formula.minimumCoverage,
    basis: 'WEIGHTED_APPLICABLE_RESULTS',
    description: 'Покрытие рассчитывается по настроенным весам применимых и полученных результатов.',
  }
  : {
    policy: formula.missingResultPolicy,
    policyLabel: 'Не рассчитывать итог при неполном покрытии',
    minimumCoverage: formula.minimumCoverage,
    basis: 'WEIGHTED_APPLICABLE_RESULTS',
    description: 'Неполное покрытие подавляет числовой итог; числовой ноль остаётся допустимой оценкой.',
  };

/**
 * Builds the structure shown in the profile Overview section. This function
 * intentionally never evaluates scores: runtime contribution and final score
 * remain null until the server returns a concrete run result.
 */
export const buildPushProfileFormulaOverviewModel = (
  form: PushProfileFormV2,
  labels?: ReadonlyMap<string, string>,
): FormulaOverviewModel => {
  const formula = form.scoreFormula;
  if (!formula) return emptyModel();

  const membersByGroup = new Map<string, PushScoreFormulaDefinitionV3['evaluatorWeights'][number][]>();
  formula.evaluatorWeights.forEach(member => {
    if (member.groupId === null) return;
    const members = membersByGroup.get(member.groupId) ?? [];
    members.push(member);
    membersByGroup.set(member.groupId, members);
  });

  const orderedGroups = formula.groups
    .map((group, index) => ({ group, index }))
    .sort((left, right) => left.group.order - right.group.order || left.index - right.index)
    .map(({ group }) => group);
  const groups = orderedGroups.map(group => buildGroupTerm(
    group,
    membersByGroup.get(group.groupId) ?? [],
    labels,
  ));
  const knownGroupIds = new Set(formula.groups.map(group => group.groupId));
  const standaloneEvaluators = formula.evaluatorWeights
    .filter(member => member.groupId === null)
    .map(member => buildEvaluatorTerm(member, labels, null, 'TOP_LEVEL'));
  const orphanEvaluators = formula.evaluatorWeights
    .filter(member => member.groupId !== null && !knownGroupIds.has(member.groupId))
    .map(member => buildEvaluatorTerm(member, labels, null, 'ORPHAN'));
  const topLevelTerms = [...groups, ...standaloneEvaluators];
  const allTerms = [
    ...groups,
    ...groups.flatMap(group => group.children),
    ...standaloneEvaluators,
    ...orphanEvaluators,
  ];
  const participatingTerms = topLevelTerms.filter(term => term.active);
  const excludedTerms = allTerms.filter(term => !term.active);
  const topLevelConfiguredWeightTotal = sumWeights(topLevelTerms);
  const topLevelParticipatingWeightTotal = sumWeights(participatingTerms);
  const topLevelExcludedWeightTotal = sumWeights(
    topLevelTerms.filter(term => !term.active),
  );

  return {
    hasFormula: true,
    reducer: formula.reducer,
    topLevelExpression: TOP_LEVEL_EXPRESSION,
    topLevelTerms,
    participatingTerms,
    excludedTerms,
    groups,
    standaloneEvaluators,
    orphanEvaluators,
    allTerms,
    topLevelConfiguredWeightTotal,
    topLevelParticipatingWeightTotal,
    topLevelExcludedWeightTotal,
    configuredWeightTotal: topLevelConfiguredWeightTotal,
    topLevelWeight: topLevelParticipatingWeightTotal,
    formulaConfigured: true,
    missingResultPolicy: formula.missingResultPolicy,
    minimumCoverage: formula.minimumCoverage,
    configuredWeightBudget: 100,
    denominator: {
      label: 'Сумма весов участников с оценкой',
      configuredWeight: topLevelParticipatingWeightTotal,
      runtimeWeight: null,
      description: 'При полном составе сумма настроенных весов равна 100%; при неполном составе знаменатель определяется сервером по допустимым результатам.',
    },
    coverage: coverageFor(formula),
    actualScore: null,
    operationLabels: Object.fromEntries(
      Object.entries(PUSH_SCORE_AGGREGATION_DETAILS).map(([code, details]) => [
        code,
        details.label,
      ]),
    ) as Record<PushScoreAggregation, string>,
  };
};
