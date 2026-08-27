import type {
  PushEvaluatorQualityComparisonStatusV1,
  PushEvaluatorQualityHumanVerdictV1,
  PushEvaluatorQualityMetricCodeV1,
  PushEvaluatorQualityMetricEstimateV2,
  PushEvaluatorQualityRecommendationV1,
} from './pushEvaluatorQualityApiContract.generated';
import type { PushStatusTone } from './PushQualityPlatformUi';

export const PUSH_EVALUATOR_QUALITY_METRIC_LABELS:
Record<PushEvaluatorQualityMetricCodeV1, string> = {
  TRUE_POSITIVES: 'True positives',
  FALSE_POSITIVES: 'False positives',
  TRUE_NEGATIVES: 'True negatives',
  FALSE_NEGATIVES: 'False negatives',
  ABSTAINED: 'Abstained',
  ACCURACY: 'Accuracy',
  PRECISION: 'Precision',
  RECALL: 'Recall',
  SPECIFICITY: 'Specificity',
  F1: 'F1',
  F_BETA: 'Fβ',
  FALSE_POSITIVE_RATE: 'False positive',
  FALSE_NEGATIVE_RATE: 'False negative',
  FALSE_DISCOVERY_RATE: 'False discovery',
  AGREEMENT: 'Согласие reviewers',
  MANUAL_AGREEMENT: 'Согласие с разметкой',
  KRIPPENDORFF_ALPHA: 'Krippendorff α',
  COVERAGE: 'Coverage',
  DECISION_COVERAGE: 'Decision coverage',
  ABSTAIN_RATE: 'Abstain',
  ERROR_RATE: 'Ошибки',
  MISSING_RATE: 'Пропуски',
  LATENCY_P50_MS: 'Latency p50',
  LATENCY_P95_MS: 'Latency p95',
  LATENCY_P99_MS: 'Latency p99',
  LATENCY_TOTAL_MS: 'Latency total',
  INPUT_TOKENS: 'Input tokens',
  OUTPUT_TOKENS: 'Output tokens',
  CACHED_TOKENS: 'Cached tokens',
  REASONING_TOKENS: 'Reasoning tokens',
  TOTAL_TOKENS: 'Total tokens',
  COST: 'Стоимость',
};

const RECOMMENDATION_LABELS: Record<
PushEvaluatorQualityRecommendationV1,
string
> = {
  INITIAL_BASELINE_READY: 'Готово как первый baseline',
  INCOMPARABLE: 'Несопоставимо',
  LABEL_QUALITY_BLOCKED: 'Заблокировано качеством разметки',
  TECHNICAL_BLOCKED: 'Техническая блокировка',
  INSUFFICIENT_EVIDENCE: 'Недостаточно доказательств',
  QUALITY_BELOW_FLOOR: 'Качество ниже порога',
  REGRESSION_LIKELY: 'Вероятна регрессия',
  IMPROVEMENT_LIKELY: 'Вероятно улучшение',
  NO_MATERIAL_CHANGE: 'Значимого изменения нет',
  INCONCLUSIVE_OR_MIXED: 'Смешанный результат',
};

const RECOMMENDATION_TONES: Record<
PushEvaluatorQualityRecommendationV1,
PushStatusTone
> = {
  INITIAL_BASELINE_READY: 'informative',
  INCOMPARABLE: 'neutral',
  LABEL_QUALITY_BLOCKED: 'danger',
  TECHNICAL_BLOCKED: 'danger',
  INSUFFICIENT_EVIDENCE: 'warning',
  QUALITY_BELOW_FLOOR: 'danger',
  REGRESSION_LIKELY: 'danger',
  IMPROVEMENT_LIKELY: 'success',
  NO_MATERIAL_CHANGE: 'success',
  INCONCLUSIVE_OR_MIXED: 'warning',
};

export const pushEvaluatorQualityRecommendationLabel = (
  value: PushEvaluatorQualityRecommendationV1 | null | undefined,
): string => value ? RECOMMENDATION_LABELS[value] : 'Рекомендация рассчитывается';

export const pushEvaluatorQualityRecommendationTone = (
  value: PushEvaluatorQualityRecommendationV1 | null | undefined,
): PushStatusTone => value ? RECOMMENDATION_TONES[value] : 'neutral';

export const pushEvaluatorQualityStatusLabel = (
  value: PushEvaluatorQualityComparisonStatusV1,
): string => ({
  REQUESTED: 'Запрошено',
  VALIDATING: 'Проверяем lineage',
  RUN_SLOTS_RESERVED: 'Слоты зарезервированы',
  EVIDENCE_RUNS_QUEUED: 'Evidence в очереди',
  EVIDENCE_RUNNING: 'Evidence выполняется',
  OBSERVATIONS_PROJECTING: 'Проецируем наблюдения',
  CALCULATING: 'Считаем метрики',
  READY: 'Готово к решению',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменено',
  STALE: 'Устарело',
}[value]);

export const pushEvaluatorQualityHumanVerdictLabel = (
  value: PushEvaluatorQualityHumanVerdictV1,
): string => ({
  APPROVE: 'Одобрено',
  REJECT: 'Отклонено',
  NEEDS_MORE_EVIDENCE: 'Нужно больше данных',
  OVERRIDE_APPROVE: 'Одобрено с override',
  OVERRIDE_REJECT: 'Отклонено с override',
  REVOKE: 'Одобрение отозвано',
}[value]);

export const formatPushEvaluatorQualityMetric = (
  metric: PushEvaluatorQualityMetricEstimateV2 | undefined,
): string => {
  if (!metric || metric.status !== 'DEFINED' || metric.value == null) {
    return ({
      UNDEFINED: 'не определено',
      UNAVAILABLE: 'нет данных',
      INSUFFICIENT_EVIDENCE: 'недостаточно данных',
      DEFINED: '—',
    } as const)[metric?.status ?? 'UNAVAILABLE'];
  }
  if (metric.unit === 'ratio') {
    return new Intl.NumberFormat('ru-RU', {
      style: 'percent',
      maximumFractionDigits: 1,
    }).format(metric.value);
  }
  if (metric.unit === 'ms') {
    return `${new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 0 }).format(metric.value)} мс`;
  }
  if (metric.unit === 'tokens') {
    return new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 0 }).format(metric.value);
  }
  if (metric.unit === 'RUB') {
    return new Intl.NumberFormat('ru-RU', {
      style: 'currency',
      currency: 'RUB',
      maximumFractionDigits: 1,
    }).format(metric.value);
  }
  return new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 3 }).format(metric.value);
};

export const formatPushEvaluatorQualityDateTime = (value: string): string => (
  new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value))
);
