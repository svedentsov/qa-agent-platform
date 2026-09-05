import type {
  PreviewPushScoreFormulaRequest,
  PreviewPushScoreScenario,
  PreviewPushScoreScenarioEvaluatorCell,
  PreviewPushScoreScenarioExecutionState,
  PreviewPushScoreScenarioSignals,
  PushRowDecisionPolicyOutcome,
  PushScoreDecisionPolicy,
  PushScoreFormulaDefinition,
  PushScoreFormulaPreview,
} from './pushQualityApiContract.generated';
import { PUSH_SCORE_ZONE_SCOPES, PUSH_SCORE_ZONE_SCOPE_LABELS } from './pushProfileDecisionPolicy';
import { pushScoreBandDefaults, pushScoreBandValuesFor } from './pushProfileScoreFormula';

export type PushDecisionScenarioExecutionState = PreviewPushScoreScenarioExecutionState;

export type PushDecisionScenarioEvaluatorInput = PreviewPushScoreScenarioEvaluatorCell & {
  evaluatorVersionId: string;
};

export type PushDecisionScenarioSignals = PreviewPushScoreScenarioSignals;

export type PushDecisionScenarioRequest = Omit<PreviewPushScoreScenario, 'evaluatorResults'> & {
  evaluatorResults: PushDecisionScenarioEvaluatorInput[];
};

export interface PushDecisionScenarioDefinition {
  id: string;
  title: string;
  request: PushDecisionScenarioRequest;
}

/** Narrows optional union-response fields for the generated scenario branch. */
export type PushDecisionScenarioPreview = PushScoreFormulaPreview & {
  contractVersion: 'push-score-decision-policy-preview-v1';
  scoreState: 'COMPLETE' | 'INCOMPLETE' | 'UNAVAILABLE';
  coverage: number | null;
  finalVerdict: 'PASS' | 'WARN' | 'REVIEW' | 'BLOCK';
  decisionPolicyOutcome: PushRowDecisionPolicyOutcome;
  reasonCodes: string[];
  decisionPolicyVersion: 'push-score-decision-policy-v1';
  decisionPolicyDigest: string;
};

export type PushDecisionScenarioPreviewRequest = Extract<
  PreviewPushScoreFormulaRequest,
  { decisionPolicy: PushScoreDecisionPolicy }
> & { scenario: PushDecisionScenarioRequest };

export const requirePushDecisionScenarioPreview = (
  preview: PushScoreFormulaPreview,
): PushDecisionScenarioPreview => {
  // The server omits nullable `coverage` when the whole result is unavailable
  // (the JSON contract marks this field as optional). Normalize that wire form
  // before narrowing the response so a valid fully-N/A scenario is not treated
  // as a broken server response.
  const normalizedPreview: PushScoreFormulaPreview = preview.coverage === undefined
    ? { ...preview, coverage: null }
    : preview;
  if (normalizedPreview.contractVersion !== 'push-score-decision-policy-preview-v1'
    || normalizedPreview.scoreState === undefined
    || normalizedPreview.coverage === undefined
    || normalizedPreview.finalVerdict === undefined
    || normalizedPreview.decisionPolicyOutcome === undefined
    || normalizedPreview.reasonCodes === undefined
    || normalizedPreview.decisionPolicyVersion === undefined
    || normalizedPreview.decisionPolicyDigest === undefined) {
    throw new Error('PUSH_SCORE_DECISION_POLICY_PREVIEW_CONTRACT_INCOMPLETE');
  }
  return normalizedPreview as PushDecisionScenarioPreview;
};

const noSignals = (): PushDecisionScenarioSignals => ({
  semanticIncomplete: false,
  requiresHumanReview: false,
  deterministicCriticalHardGate: false,
  evidencePresent: false,
});

const completedCells = (
  formula: PushScoreFormulaDefinition,
  score = 1,
): PushDecisionScenarioEvaluatorInput[] => formula.evaluatorWeights.map(weight => ({
  evaluatorCode: weight.evaluatorCode,
  evaluatorVersionId: weight.evaluatorVersionId,
  executionState: 'COMPLETED',
  rawScore: score,
}));

const replaceCell = (
  cells: PushDecisionScenarioEvaluatorInput[],
  evaluatorCode: string,
  replacement: Pick<PushDecisionScenarioEvaluatorInput, 'executionState' | 'rawScore'>,
): PushDecisionScenarioEvaluatorInput[] => cells.map(cell => (
  cell.evaluatorCode === evaluatorCode
    ? {
      evaluatorCode: cell.evaluatorCode,
      evaluatorVersionId: cell.evaluatorVersionId,
      executionState: replacement.executionState,
      ...(replacement.rawScore === undefined ? {} : { rawScore: replacement.rawScore }),
    }
    : cell
));

const failureScenario = (
  formula: PushScoreFormulaDefinition,
  baseCells: PushDecisionScenarioEvaluatorInput[],
  fraction: number,
): PushDecisionScenarioRequest => {
  const failureCount = Math.max(1, Math.ceil(formula.evaluatorWeights.length * fraction));
  const failed = new Set(
    formula.evaluatorWeights.slice(0, failureCount).map(weight => weight.evaluatorCode),
  );
  return {
    evaluatorResults: baseCells.map(cell => failed.has(cell.evaluatorCode)
      ? {
        evaluatorCode: cell.evaluatorCode,
        evaluatorVersionId: cell.evaluatorVersionId,
        executionState: 'TIMED_OUT',
      }
      : cell),
    signals: noSignals(),
  };
};

export const buildPushServerDecisionScenarios = (
  formula: PushScoreFormulaDefinition,
  policy: PushScoreDecisionPolicy,
  semanticEvaluatorCodes: ReadonlySet<string>,
  evaluatorBindings: ReadonlyArray<{
    evaluatorCode: string;
    evaluatorVersionId: string;
  }>,
): PushDecisionScenarioDefinition[] => {
  if (formula.evaluatorWeights.length === 0) return [];
  const formulaCodes = new Set(formula.evaluatorWeights.map(weight => weight.evaluatorCode));
  const bindingsByCode = new Map(evaluatorBindings.map(binding => (
    [binding.evaluatorCode, binding] as const
  )));
  // The preview request itself is the only typed evidence of selected
  // non-scoring checks. Include a neutral completed cell for every such
  // policy target so the server can validate profile lineage. The decision
  // evaluator ignores it while its blocking rule is switched off.
  const nonScoringFloorCodes = Array.from(new Set(policy.floorRules.flatMap(rule => (
    rule.scope === 'EVALUATOR' && rule.allowAdvisory
      ? rule.targets.filter(target => !formulaCodes.has(target))
      : []
  ))));
  const nonScoringFloorCells = nonScoringFloorCodes.flatMap(evaluatorCode => {
    const binding = bindingsByCode.get(evaluatorCode);
    return binding ? [{
      evaluatorCode,
      evaluatorVersionId: binding.evaluatorVersionId,
      executionState: 'COMPLETED' as const,
      rawScore: 1,
    }] : [];
  });
  const nonScoringHardGateCodes = new Set(policy.floorRules.flatMap(rule => (
    rule.scope === 'EVALUATOR' && rule.allowAdvisory && rule.hardGate
      ? rule.targets.filter(target => !formulaCodes.has(target))
      : []
  )));
  const nonScoringHardGateCells = nonScoringFloorCells.filter(cell => (
    nonScoringHardGateCodes.has(cell.evaluatorCode)
  ));
  const allOne = [...completedCells(formula), ...nonScoringFloorCells];
  const first = formula.evaluatorWeights[0];
  const coreTarget = policy.floorRules.find(rule => rule.scope === 'EVALUATOR')
    ?.targets.find(target => formula.evaluatorWeights.some(weight => weight.evaluatorCode === target))
    ?? first.evaluatorCode;
  const semanticTarget = formula.evaluatorWeights.find(weight => (
    semanticEvaluatorCodes.has(weight.evaluatorCode)
  ))?.evaluatorCode ?? first.evaluatorCode;
  const naGroup = formula.groups.at(-1)?.groupId ?? first.groupId;
  const naGroupCodes = new Set(formula.evaluatorWeights
    .filter(weight => weight.groupId === naGroup)
    .map(weight => weight.evaluatorCode));
  const groupWeightSummary = formula.groups.map(group => `${group.groupId} ${group.weight}%`).join(' / ');
  const evaluatorWeightSummary = formula.groups.map(group => {
    const weights = formula.evaluatorWeights.filter(member => member.groupId === group.groupId);
    return `${group.groupId} ${weights.map(member => member.weight).join('/')}%`;
  }).join(' · ');
  const unequalGroups = new Set(formula.groups.map(group => group.weight)).size > 1;
  const unequalEvaluators = formula.groups.some(group => {
    const members = formula.evaluatorWeights.filter(member => member.groupId === group.groupId);
    return members.length > 1 && new Set(members.map(member => member.weight)).size > 1;
  });
  const unequalWeightsTitle = unequalGroups && unequalEvaluators
    ? `Неравные фактические веса · группы ${groupWeightSummary} · проверки ${evaluatorWeightSummary}`
    : `Фактические новые веса · ${groupWeightSummary} · ${evaluatorWeightSummary} · случай неравных весов не настроен`;
  const scenario = (
    id: string,
    title: string,
    evaluatorResults: PushDecisionScenarioEvaluatorInput[],
    signals: PushDecisionScenarioSignals = noSignals(),
  ): PushDecisionScenarioDefinition => ({ id, title, request: { evaluatorResults, signals } });

  // Inputs only: all verdicts and fired zone rules are calculated by the server.
  const participatingGroups = formula.groups.filter(group => group.participatesInCalculation !== false);
  const participatingMembers = formula.evaluatorWeights.filter(member => (
    member.participatesInCalculation !== false
    && (member.groupId === null || participatingGroups.some(group => group.groupId === member.groupId))
  ));
  const zoneScenarios = PUSH_SCORE_ZONE_SCOPES.flatMap(scope => {
    if (!policy.zoneRules?.some(rule => rule.scope === scope)) return [];
    const group = participatingGroups.find(candidate => participatingMembers.some(member => member.groupId === candidate.groupId));
    const member = participatingMembers[0];
    if ((scope === 'GROUP' && !group) || (scope === 'EVALUATOR' && !member)) return [];
    const bounds = scope === 'ROW'
      ? pushScoreBandDefaults(formula)
      : pushScoreBandValuesFor(formula, scope, scope === 'GROUP' ? group!.groupId : member!.evaluatorCode);
    // Native evaluator inputs accept four decimal places. Probe the nearest
    // representable values on each side even for finer aggregate boundaries.
    const atOrAbove = (boundary: number) => Math.ceil(boundary * 10000 - 1e-8) / 10000;
    const yellow = atOrAbove(bounds.yellowLowerInclusive);
    const green = atOrAbove(bounds.greenLowerInclusive);
    const probes = Array.from(new Set([
      0, yellow - 0.0001, yellow, green - 0.0001, green, 1,
    ].filter(value => value >= 0 && value <= 1).map(value => Number(value.toFixed(4)))));
    const targets = new Set(participatingMembers.filter(candidate => (
      scope === 'ROW'
      || (scope === 'GROUP' ? candidate.groupId === group!.groupId : candidate.evaluatorCode === member!.evaluatorCode)
    )).map(candidate => candidate.evaluatorCode));
    return probes.map((probe, index) => scenario(
      `server-zone-${scope.toLowerCase()}-${index}`,
      `${PUSH_SCORE_ZONE_SCOPE_LABELS[scope]} · границы зон · ${probe.toLocaleString('ru-RU', { maximumFractionDigits: 4 })}`,
      allOne.map(cell => targets.has(cell.evaluatorCode) ? { ...cell, rawScore: probe } : cell),
    ));
  });

  return [
    ...zoneScenarios,
    scenario('server-all-one', 'Все применимые результаты = 1', allOne),
    scenario(
      'server-core-074',
      'Одна ключевая проверка языковой моделью = 0,74',
      replaceCell(allOne, coreTarget, { executionState: 'COMPLETED', rawScore: 0.74 }),
    ),
    scenario(
      'server-llm-09999',
      'Непрерывная проверка языковой моделью = 0,9999',
      replaceCell(allOne, semanticTarget, { executionState: 'COMPLETED', rawScore: 0.9999 }),
    ),
    scenario(
      'server-real-zero-among-one',
      'Одна применимая оценка = 0, остальные = 1',
      replaceCell(allOne, first.evaluatorCode, { executionState: 'COMPLETED', rawScore: 0 }),
    ),
    { id: 'server-failures-5', title: '5% ошибок выполнения', request: failureScenario(formula, allOne, 0.05) },
    { id: 'server-failures-10', title: '10% ошибок выполнения', request: failureScenario(formula, allOne, 0.1) },
    { id: 'server-failures-over-10', title: 'Более 10% ошибок выполнения', request: failureScenario(formula, allOne, 0.11) },
    scenario(
      'server-not-applicable',
      'Проверка неприменима',
      replaceCell(allOne, first.evaluatorCode, { executionState: 'NOT_APPLICABLE' }),
    ),
    scenario(
      'server-failed',
      'Ошибка выполнения модели',
      replaceCell(allOne, first.evaluatorCode, { executionState: 'MODEL_ERROR' }),
    ),
    scenario(
      'server-real-zero',
      'Фактическая оценка = 0',
      [...completedCells(formula, 0), ...nonScoringFloorCells],
    ),
    scenario(
      'server-fully-na-group',
      'Одна группа полностью неприменима',
      allOne.map(cell => naGroupCodes.has(cell.evaluatorCode)
        ? {
          evaluatorCode: cell.evaluatorCode,
          evaluatorVersionId: cell.evaluatorVersionId,
          executionState: 'NOT_APPLICABLE',
        }
        : cell),
    ),
    scenario(
      'server-hard-gate',
      'Подтверждённое критическое детерминированное системное ограничение',
      allOne,
      {
        semanticIncomplete: false,
        requiresHumanReview: false,
        maximumSeverity: 'CRITICAL',
        deterministicCriticalHardGate: true,
        evidencePresent: true,
      },
    ),
    scenario(
      'server-unequal-weights',
      unequalWeightsTitle,
      allOne.map((cell, index) => ({ ...cell, rawScore: index % 2 === 0 ? 0.6 : 1 })),
    ),
    ...nonScoringHardGateCells.slice(0, 1).flatMap(nonScoringCheck => [
      scenario(
        'server-non-scoring-hard-gate-breached',
        `Блокирующая неучитываемая проверка ${nonScoringCheck.evaluatorCode} · порог нарушен`,
        replaceCell(allOne, nonScoringCheck.evaluatorCode, {
          executionState: 'COMPLETED',
          rawScore: 0,
        }),
      ),
      scenario(
        'server-non-scoring-hard-gate-not-applicable',
        `Блокирующая неучитываемая проверка ${nonScoringCheck.evaluatorCode} · проверка неприменима`,
        replaceCell(allOne, nonScoringCheck.evaluatorCode, { executionState: 'NOT_APPLICABLE' }),
      ),
      scenario(
        'server-non-scoring-hard-gate-failed',
        `Блокирующая неучитываемая проверка ${nonScoringCheck.evaluatorCode} · ошибка модели`,
        replaceCell(allOne, nonScoringCheck.evaluatorCode, { executionState: 'MODEL_ERROR' }),
      ),
    ]),
  ];
};
