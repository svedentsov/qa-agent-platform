import {
  pushMachineValueLabel,
  pushReasonLabel,
} from './pushQualityLabels';
import {
  formatPushScore,
  humanizePushEvaluatorReason,
} from './pushQualityFormatting';
import type {
  PushRowDetail,
  PushSemanticStageDetail,
} from './types';

export type V2EvaluatorStatus =
  | 'COMPLETED'
  | 'ABSTAINED'
  | 'SKIPPED'
  | 'UNAVAILABLE'
  | 'FAILED';

export type V2EvaluatorOutcome =
  | 'COMPLIANT'
  | 'MINOR_DEVIATION'
  | 'MAJOR_DEVIATION'
  | 'VIOLATION'
  | 'REVIEW'
  | 'ABSTAIN';

export type V2EvaluatorCategory =
  | 'scored'
  | 'violation'
  | 'review'
  | 'abstain'
  | 'compliant';

export type V2EvaluatorResult = {
  evaluatorCode: string;
  evaluatorVersionId: string;
  evaluatorVersion: number;
  definitionDigest: string;
  familyCode: string;
  taskType: string;
  status: V2EvaluatorStatus;
  applicable: boolean;
  resultSchemaVersion:
    | 'push-evaluator-result-envelope-v1'
    | 'push-evaluator-result-envelope-v2';
  outcomeCode: V2EvaluatorOutcome | null;
  safeSummaryCode: string;
  score: number | null;
  scoreContribution: number | null;
  penaltyContribution: number | null;
  decisionAuthority: string;
  rawScore: number | null;
  reason: string | null;
  reasonRedacted: boolean;
  evidence: Array<{
    field: string;
    quote: string;
    occurrence: number;
  }>;
  evidenceRedacted: boolean;
  scoreScaleVersion: string | null;
  applicability: 'APPLICABLE' | 'NOT_APPLICABLE';
  applicabilityRedacted: boolean;
  executionStatus:
    | 'COMPLETED'
    | 'NOT_CALLED'
    | 'TIMED_OUT'
    | 'MODEL_ERROR'
    | 'INVALID_RESPONSE'
    | 'CANCELLED';
  executionStatusRedacted: boolean;
  scoreGroupId: string | null;
  configuredFormulaWeight: number | null;
  effectiveFormulaWeight: number | null;
  weightedFormulaContribution: number | null;
};

export type V2EvaluatorCounts = Record<V2EvaluatorCategory, number> & {
  total: number;
  attention: number;
};

export type V2EvaluatorParseResult = {
  results: V2EvaluatorResult[];
  rejectedCount: number;
};

export type V2EvaluatorWithStages = {
  result: V2EvaluatorResult;
  stages: PushSemanticStageDetail[];
};

export type V2VerdictTone =
  | 'compliant'
  | 'review'
  | 'violation'
  | 'neutral';

export type V2VerdictPresentation = {
  code: string;
  label: string;
  title: string;
  summary: string;
  nextStep: string;
  tone: V2VerdictTone;
  isFinal: boolean;
  isOverridden: boolean;
  requiresAttention: boolean;
  contributesToBatchVerdict: boolean;
};

export const V2_EVALUATOR_CATEGORY_ORDER: readonly V2EvaluatorCategory[] = [
  'scored',
  'violation',
  'review',
  'abstain',
  'compliant',
] as const;

export const V2_EVALUATOR_CATEGORY_LABELS: Record<
V2EvaluatorCategory,
string
> = {
  scored: 'Числовая оценка',
  violation: 'Нарушения',
  review: 'Требуют проверки',
  abstain: 'Без решения',
  compliant: 'Соответствуют',
};

const EVALUATOR_STATUSES = new Set<V2EvaluatorStatus>([
  'COMPLETED',
  'ABSTAINED',
  'SKIPPED',
  'UNAVAILABLE',
  'FAILED',
]);

const EVALUATOR_OUTCOMES = new Set<V2EvaluatorOutcome>([
  'COMPLIANT',
  'MINOR_DEVIATION',
  'MAJOR_DEVIATION',
  'VIOLATION',
  'REVIEW',
  'ABSTAIN',
]);

const CATEGORY_PRIORITY = new Map(
  V2_EVALUATOR_CATEGORY_ORDER.map((category, index) => [category, index]),
);

const nullableFraction = (value: unknown): number | null | undefined => {
  if (value == null) return null;
  return typeof value === 'number'
    && Number.isFinite(value)
    && value >= 0
    && value <= 1
    ? value
    : undefined;
};

const nullableBoundedText = (
  value: unknown,
  maximumCodePoints: number,
): string | null | undefined => {
  if (value == null) return null;
  if (typeof value !== 'string' || !value.trim()
    || [...value].length > maximumCodePoints) return undefined;
  return value;
};

const OUTCOME_PRIORITY: Record<V2EvaluatorOutcome, number> = {
  VIOLATION: 0,
  MAJOR_DEVIATION: 1,
  MINOR_DEVIATION: 2,
  REVIEW: 3,
  ABSTAIN: 4,
  COMPLIANT: 5,
};

const STATUS_PRIORITY: Record<V2EvaluatorStatus, number> = {
  FAILED: 0,
  UNAVAILABLE: 1,
  COMPLETED: 2,
  ABSTAINED: 3,
  SKIPPED: 4,
};

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const SHA_256_PATTERN = /^[0-9a-f]{64}$/;
const MACHINE_CODE_PATTERN = /^[A-Z][A-Z0-9_]{0,79}$/;
const EVALUATOR_CODE_PATTERN = /^[A-Z][A-Z0-9_]{0,119}$/;

const asRecord = (value: unknown): Record<string, unknown> | null => (
  typeof value === 'object' && value !== null && !Array.isArray(value)
    ? value as Record<string, unknown>
    : null
);

const isBoundedCode = (
  value: unknown,
  pattern: RegExp = MACHINE_CODE_PATTERN,
): value is string => typeof value === 'string' && pattern.test(value);

const nullablePercentage = (value: unknown): number | null | undefined => {
  if (value == null) return null;
  return typeof value === 'number'
    && Number.isFinite(value)
    && value >= 0
    && value <= 100
    ? value
    : undefined;
};

const optionalRedactionFlag = (value: unknown): boolean | undefined => {
  if (value == null) return false;
  return typeof value === 'boolean' ? value : undefined;
};

const parseV2EvaluatorResult = (
  value: unknown,
): V2EvaluatorResult | null => {
  const item = asRecord(value);
  if (!item) return null;

  if (!isBoundedCode(item.evaluatorCode, EVALUATOR_CODE_PATTERN)
    || typeof item.evaluatorVersionId !== 'string'
    || !UUID_PATTERN.test(item.evaluatorVersionId)
    || typeof item.evaluatorVersion !== 'number'
    || !Number.isInteger(item.evaluatorVersion)
    || item.evaluatorVersion < 1
    || typeof item.definitionDigest !== 'string'
    || !SHA_256_PATTERN.test(item.definitionDigest)
    || !isBoundedCode(item.familyCode)
    || !isBoundedCode(item.taskType)
    || typeof item.status !== 'string'
    || !EVALUATOR_STATUSES.has(item.status as V2EvaluatorStatus)
    || typeof item.applicable !== 'boolean'
    || (item.resultSchemaVersion !== 'push-evaluator-result-envelope-v1'
      && item.resultSchemaVersion !== 'push-evaluator-result-envelope-v2')
    || !isBoundedCode(item.safeSummaryCode)
    || !isBoundedCode(item.decisionAuthority)) {
    return null;
  }

  const status = item.status as V2EvaluatorStatus;
  if ((status === 'SKIPPED') !== !item.applicable) return null;

  const outcomeCode = item.outcomeCode == null
    ? null
    : typeof item.outcomeCode === 'string'
      && EVALUATOR_OUTCOMES.has(item.outcomeCode as V2EvaluatorOutcome)
      ? item.outcomeCode as V2EvaluatorOutcome
      : undefined;
  if (outcomeCode === undefined) return null;

  const score = nullablePercentage(item.score);
  const scoreContribution = nullablePercentage(item.scoreContribution);
  const penaltyContribution = nullablePercentage(item.penaltyContribution);
  if (score === undefined
    || scoreContribution === undefined
    || penaltyContribution === undefined) {
    return null;
  }

  if (status !== 'COMPLETED') {
    if (score !== null
      || scoreContribution !== null
      || penaltyContribution !== null) {
      return null;
    }
    if (status !== 'ABSTAINED' && outcomeCode !== null) return null;
  }

  const numeric = item.resultSchemaVersion
    === 'push-evaluator-result-envelope-v2';
  const rawScore = nullableFraction(item.rawScore);
  const reason = nullableBoundedText(item.reason, 1_000);
  const reasonRedacted = optionalRedactionFlag(item.reasonRedacted);
  const evidenceRedacted = optionalRedactionFlag(item.evidenceRedacted);
  const applicabilityRedacted = optionalRedactionFlag(item.applicabilityRedacted);
  const executionStatusRedacted = optionalRedactionFlag(item.executionStatusRedacted);
  const scoreScaleVersion = item.scoreScaleVersion == null
    ? null
    : isBoundedCode(item.scoreScaleVersion, /^[a-z][a-z0-9-]{0,159}$/)
      ? item.scoreScaleVersion
      : undefined;
  const applicability = item.applicability == null
    ? item.applicable ? 'APPLICABLE' : 'NOT_APPLICABLE'
    : item.applicability === 'APPLICABLE'
      || item.applicability === 'NOT_APPLICABLE'
      ? item.applicability
      : undefined;
  const executionStatus = item.executionStatus == null
    ? status === 'COMPLETED' || status === 'ABSTAINED'
      ? 'COMPLETED'
      : status === 'SKIPPED' ? 'NOT_CALLED' : 'MODEL_ERROR'
    : typeof item.executionStatus === 'string'
      && new Set([
        'COMPLETED', 'NOT_CALLED', 'TIMED_OUT', 'MODEL_ERROR',
        'INVALID_RESPONSE', 'CANCELLED',
      ]).has(item.executionStatus)
      ? item.executionStatus as V2EvaluatorResult['executionStatus']
      : undefined;
  const scoreGroupId = item.scoreGroupId == null
    ? null
    : isBoundedCode(item.scoreGroupId) ? item.scoreGroupId : undefined;
  const configuredFormulaWeight = nullableFraction(item.configuredFormulaWeight);
  const effectiveFormulaWeight = nullableFraction(item.effectiveFormulaWeight);
  const weightedFormulaContribution = nullableFraction(item.weightedFormulaContribution);
  const evidence = item.evidence == null
    ? []
    : Array.isArray(item.evidence) && item.evidence.length <= 4
    ? item.evidence.flatMap(candidate => {
      const record = asRecord(candidate);
      const field = typeof record?.field === 'string'
        ? record.field.toUpperCase()
        : null;
      const quoteRedacted = optionalRedactionFlag(record?.quoteRedacted);
      if (!record
        || (field !== 'TITLE' && field !== 'DESCRIPTION')
        || quoteRedacted === undefined
        || quoteRedacted
        || typeof record.quote !== 'string'
        || !record.quote
        || [...record.quote].length > 1_024
        || typeof record.occurrence !== 'number'
        || !Number.isInteger(record.occurrence)
        || record.occurrence < 1
        || record.occurrence > 32) return [];
      return [{
        field,
        quote: record.quote,
        occurrence: record.occurrence,
      }];
    })
    : undefined;
  if (rawScore === undefined || reason === undefined
    || reasonRedacted === undefined || evidenceRedacted === undefined
    || applicabilityRedacted === undefined
    || executionStatusRedacted === undefined
    || scoreScaleVersion === undefined || applicability === undefined
    || executionStatus === undefined || scoreGroupId === undefined
    || configuredFormulaWeight === undefined
    || effectiveFormulaWeight === undefined
    || weightedFormulaContribution === undefined
    || evidence === undefined) return null;
  if (numeric && (outcomeCode !== null
    || status === 'COMPLETED' && (
      rawScore === null || reason === null && !reasonRedacted
      || scoreScaleVersion === null
      || executionStatus !== 'COMPLETED'
    )
    || status !== 'COMPLETED' && (
      rawScore !== null || reason !== null || reasonRedacted
      || evidence.length > 0
      || scoreScaleVersion !== null
    ))) return null;
  if (!numeric && (rawScore !== null || reason !== null
    || evidence.length > 0 || scoreScaleVersion !== null
    || scoreGroupId !== null || configuredFormulaWeight !== null
    || effectiveFormulaWeight !== null
    || weightedFormulaContribution !== null)) return null;

  return {
    evaluatorCode: item.evaluatorCode,
    evaluatorVersionId: item.evaluatorVersionId,
    evaluatorVersion: item.evaluatorVersion,
    definitionDigest: item.definitionDigest,
    familyCode: item.familyCode,
    taskType: item.taskType,
    status,
    applicable: item.applicable,
    resultSchemaVersion: item.resultSchemaVersion,
    outcomeCode,
    safeSummaryCode: item.safeSummaryCode,
    score,
    scoreContribution,
    penaltyContribution,
    decisionAuthority: item.decisionAuthority,
    rawScore,
    reason,
    reasonRedacted,
    evidence,
    evidenceRedacted,
    scoreScaleVersion,
    applicability,
    applicabilityRedacted,
    executionStatus,
    executionStatusRedacted,
    scoreGroupId,
    configuredFormulaWeight,
    effectiveFormulaWeight,
    weightedFormulaContribution,
  };
};

export const parseV2EvaluatorResultsWithDiagnostics = (
  displayMetrics: Record<string, unknown> | null | undefined,
): V2EvaluatorParseResult => {
  const raw = displayMetrics?.evaluatorResults;
  if (!Array.isArray(raw)) return { results: [], rejectedCount: 0 };

  const results: V2EvaluatorResult[] = [];
  let rejectedCount = 0;
  raw.forEach((value) => {
    const parsed = parseV2EvaluatorResult(value);
    if (parsed) results.push(parsed);
    else rejectedCount += 1;
  });
  return { results, rejectedCount };
};

export const parseV2EvaluatorResults = (
  displayMetrics: Record<string, unknown> | null | undefined,
): V2EvaluatorResult[] => (
  parseV2EvaluatorResultsWithDiagnostics(displayMetrics).results
);

export const v2EvaluatorCategory = (
  result: V2EvaluatorResult,
): V2EvaluatorCategory => {
  if (result.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
    && result.status === 'COMPLETED') return 'scored';
  if (result.status === 'ABSTAINED'
    || result.status === 'SKIPPED'
    || result.outcomeCode === 'ABSTAIN') {
    return 'abstain';
  }
  if (result.status === 'FAILED'
    || result.status === 'UNAVAILABLE'
    || result.outcomeCode === 'REVIEW'
    || result.outcomeCode === null) {
    return 'review';
  }
  if (result.outcomeCode === 'COMPLIANT') return 'compliant';
  return 'violation';
};

export const v2EvaluatorNeedsAttention = (
  result: V2EvaluatorResult,
): boolean => result.status !== 'SKIPPED'
  && v2EvaluatorCategory(result) !== 'compliant'
  && v2EvaluatorCategory(result) !== 'scored';

export const countV2EvaluatorCategories = (
  results: readonly V2EvaluatorResult[],
): V2EvaluatorCounts => {
  const counts: V2EvaluatorCounts = {
    total: results.length,
    attention: 0,
    scored: 0,
    violation: 0,
    review: 0,
    abstain: 0,
    compliant: 0,
  };
  results.forEach((result) => {
    counts[v2EvaluatorCategory(result)] += 1;
  });
  counts.attention = results.filter(v2EvaluatorNeedsAttention).length;
  return counts;
};

export const sortV2EvaluatorResults = (
  results: readonly V2EvaluatorResult[],
): V2EvaluatorResult[] => [...results].sort((left, right) => {
  const categoryDelta = (CATEGORY_PRIORITY.get(v2EvaluatorCategory(left)) ?? 0)
    - (CATEGORY_PRIORITY.get(v2EvaluatorCategory(right)) ?? 0);
  if (categoryDelta !== 0) return categoryDelta;

  const statusDelta = STATUS_PRIORITY[left.status]
    - STATUS_PRIORITY[right.status];
  if (statusDelta !== 0) return statusDelta;

  if (left.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
    && right.resultSchemaVersion === 'push-evaluator-result-envelope-v2') {
    const scoreDelta = (left.rawScore ?? Number.POSITIVE_INFINITY)
      - (right.rawScore ?? Number.POSITIVE_INFINITY);
    if (scoreDelta !== 0) return scoreDelta;
  }

  const outcomeDelta = (left.outcomeCode
    ? OUTCOME_PRIORITY[left.outcomeCode]
    : Number.MAX_SAFE_INTEGER) - (right.outcomeCode
    ? OUTCOME_PRIORITY[right.outcomeCode]
    : Number.MAX_SAFE_INTEGER);
  if (outcomeDelta !== 0) return outcomeDelta;

  const penaltyDelta = (right.penaltyContribution ?? -1)
    - (left.penaltyContribution ?? -1);
  if (penaltyDelta !== 0) return penaltyDelta;

  return left.evaluatorCode.localeCompare(right.evaluatorCode, 'en');
});

export const v2EvaluatorKey = (result: V2EvaluatorResult): string => [
  result.evaluatorCode,
  result.evaluatorVersionId,
  result.evaluatorVersion,
].join(':');

const v2SemanticStageEvaluatorKey = (
  stage: PushSemanticStageDetail,
): string | null => {
  if (!stage.evaluatorCode
    || !stage.evaluatorVersionId
    || stage.evaluatorVersion == null) {
    return null;
  }
  return [
    stage.evaluatorCode,
    stage.evaluatorVersionId,
    stage.evaluatorVersion,
  ].join(':');
};

export const matchV2EvaluatorStages = (
  result: V2EvaluatorResult,
  stages: readonly PushSemanticStageDetail[],
): PushSemanticStageDetail[] => {
  const key = v2EvaluatorKey(result);
  return stages.filter(stage => v2SemanticStageEvaluatorKey(stage) === key);
};

export const pairV2EvaluatorsWithStages = (
  results: readonly V2EvaluatorResult[],
  stages: readonly PushSemanticStageDetail[],
): V2EvaluatorWithStages[] => sortV2EvaluatorResults(results).map(result => ({
  result,
  stages: matchV2EvaluatorStages(result, stages),
}));

export const v2EvaluatorOutcomeLabel = (
  result: V2EvaluatorResult,
): string => result.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
  && result.rawScore !== null
  ? `Оценка ${(result.rawScore * 100).toLocaleString('ru-RU', {
    maximumFractionDigits: 1,
  })} из 100`
  : result.outcomeCode
  ? pushMachineValueLabel(result.outcomeCode)
  : v2EvaluatorStatusLabel(result);

export const v2EvaluatorStatusLabel = (
  result: V2EvaluatorResult,
): string => ({
  COMPLETED: 'Рассчитано',
  ABSTAINED: 'Модель воздержалась',
  SKIPPED: 'Не применялась',
  UNAVAILABLE: 'Результат недоступен',
  FAILED: 'Ошибка выполнения',
}[result.status]);

export const v2EvaluatorSummary = (
  result: V2EvaluatorResult,
): string => {
  const reason = humanizePushEvaluatorReason(result.reason);
  if (reason) return reason;
  if (result.reasonRedacted) return 'Объяснение оценки недоступно.';
  const summary = pushReasonLabel(result.safeSummaryCode);
  return summary === 'Диагностическая причина'
    ? v2EvaluatorOutcomeLabel(result)
    : summary;
};

export const v2EvaluatorScore = (result: V2EvaluatorResult): string => {
  if (!result.applicable || result.status === 'SKIPPED') {
    return 'Не участвует';
  }
  if (result.score === null) return 'Не рассчитан';
  return result.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
    ? `${formatPushScore(result.score)} / 100`
    : formatPushScore(result.score);
};

export const formatV2Metric = (value: number | null): string => (
  typeof value === 'number' && Number.isFinite(value)
    ? value.toLocaleString('ru-RU', { maximumFractionDigits: 3 })
    : '—'
);

export const formatV2Date = (value: string | null): string => {
  if (!value) return '—';
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return '—';
  try {
    return new Intl.DateTimeFormat('ru-RU', {
      dateStyle: 'medium',
      timeStyle: 'short',
    }).format(date);
  } catch {
    return '—';
  }
};

export const jsonV2 = (value: unknown): string => {
  try {
    return JSON.stringify(value ?? {}, null, 2) ?? '{}';
  } catch {
    return '{}';
  }
};

export const shortV2Fingerprint = (value: string | null): string => {
  if (typeof value !== 'string' || value.length === 0) return '—';
  if (value.length <= 24) return value;
  return `${value.slice(0, 12)}…${value.slice(-8)}`;
};

const batchImpactText = (detail: PushRowDetail): string => (
  detail.contributesToBatchVerdict
    ? 'Результат участвует в итоговой оценке файла.'
    : 'Эта отдельная версия не меняет вердикт исходного файла.'
);

const verdict = (
  detail: PushRowDetail,
  presentation: Omit<
  V2VerdictPresentation,
  | 'code'
  | 'label'
  | 'isOverridden'
  | 'contributesToBatchVerdict'
  >,
): V2VerdictPresentation => {
  const code = (detail.effectiveVerdict ?? detail.evaluationStatus)
    .toUpperCase();
  return {
    ...presentation,
    code,
    label: pushMachineValueLabel(code),
    isOverridden: Boolean(
      detail.systemVerdict
      && detail.effectiveVerdict
      && detail.systemVerdict !== detail.effectiveVerdict
    ),
    contributesToBatchVerdict: detail.contributesToBatchVerdict,
  };
};

export const v2VerdictPresentation = (
  detail: PushRowDetail,
): V2VerdictPresentation => {
  const evaluationStatus = detail.evaluationStatus.toUpperCase();
  const effectiveVerdict = (detail.effectiveVerdict ?? '').toUpperCase();
  const batchImpact = batchImpactText(detail);

  if (evaluationStatus === 'FAILED') {
    return verdict(detail, {
      title: 'Оценку строки не удалось завершить',
      summary: `Технический этап завершился с ошибкой. ${batchImpact}`,
      nextStep: 'Проверьте технические данные и доступность повторного запуска.',
      tone: 'violation',
      isFinal: true,
      requiresAttention: true,
    });
  }
  if (evaluationStatus === 'CANCELLED') {
    return verdict(detail, {
      title: 'Оценка строки отменена',
      summary: `Расчёт для этой версии остановлен. ${batchImpact}`,
      nextStep: 'Откройте рабочую версию страницы, чтобы проверить доступные действия.',
      tone: 'neutral',
      isFinal: true,
      requiresAttention: false,
    });
  }
  if (evaluationStatus !== 'COMPLETED') {
    return verdict(detail, {
      title: 'Оценка строки выполняется',
      summary: `Итоговый вердикт появится после завершения расчёта. ${batchImpact}`,
      nextStep: 'Дождитесь завершения оценки.',
      tone: 'neutral',
      isFinal: false,
      requiresAttention: false,
    });
  }
  if (['BLOCK', 'BLOCKED', 'FAIL'].includes(effectiveVerdict)) {
    return verdict(detail, {
      title: 'Строка заблокирована',
      summary: `Обнаружено нарушение, препятствующее выпуску. ${batchImpact}`,
      nextStep: 'Проверьте результаты evaluators и подтверждающие замечания.',
      tone: 'violation',
      isFinal: true,
      requiresAttention: true,
    });
  }
  if (effectiveVerdict === 'REVIEW' || detail.requiresManualReview) {
    return verdict(detail, {
      title: 'Строка требует ручной проверки',
      summary: `Автоматических данных недостаточно для окончательного решения. ${batchImpact}`,
      nextStep: 'Проверьте спорные результаты и примите решение на рабочей странице.',
      tone: 'review',
      isFinal: true,
      requiresAttention: true,
    });
  }
  if (effectiveVerdict === 'WARN') {
    return verdict(detail, {
      title: 'В строке есть предупреждения',
      summary: `Блокирующих нарушений нет, но часть результатов требует внимания. ${batchImpact}`,
      nextStep: 'Просмотрите результаты evaluators и замечания.',
      tone: 'review',
      isFinal: true,
      requiresAttention: true,
    });
  }
  if (['PASS', 'READY', 'APPROVED'].includes(effectiveVerdict)) {
    return verdict(detail, {
      title: 'Строка прошла проверку',
      summary: detail.contributesToBatchVerdict
        ? 'Без блокирующих нарушений · учтено в оценке файла.'
        : 'Без блокирующих нарушений · версия не меняет вердикт файла.',
      nextStep: 'Дополнительных действий по этой версии не требуется.',
      tone: 'compliant',
      isFinal: true,
      requiresAttention: false,
    });
  }
  return verdict(detail, {
    title: 'Итоговый вердикт не сформирован',
    summary: `Расчёт завершён без распознанного итогового решения. ${batchImpact}`,
    nextStep: 'Проверьте результаты evaluators и технические данные.',
    tone: 'neutral',
    isFinal: true,
    requiresAttention: true,
  });
};
