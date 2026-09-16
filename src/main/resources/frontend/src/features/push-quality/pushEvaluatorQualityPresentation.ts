import type {
  PushEvaluatorQualityComparisonStatusV1,
  PushEvaluatorQualityCostStatusV1,
  PushEvaluatorQualityEvidenceRevisionV1,
  PushEvaluatorQualityHumanVerdictV1,
  PushEvaluatorQualityMetricCodeV1,
  PushEvaluatorQualityMetricEstimateV2,
  PushEvaluatorQualityRecommendationV1,
  PushEvaluatorQualitySourceV1,
  PushEvaluatorQualityTechnicalGateV1,
} from './pushEvaluatorQualityApiContract.generated';
import type { PushStatusTone } from './PushQualityPlatformUi';

export const PUSH_EVALUATOR_QUALITY_METRIC_LABELS:
Record<PushEvaluatorQualityMetricCodeV1, string> = {
  TRUE_POSITIVES: 'Истинно-положительные',
  FALSE_POSITIVES: 'Ложноположительные',
  TRUE_NEGATIVES: 'Истинно-отрицательные',
  FALSE_NEGATIVES: 'Ложноотрицательные',
  ABSTAINED: 'Без решения',
  ACCURACY: 'Точность',
  PRECISION: 'Точность положительных ответов',
  RECALL: 'Полнота',
  SPECIFICITY: 'Специфичность',
  F1: 'F1',
  F_BETA: 'Fβ',
  FALSE_POSITIVE_RATE: 'Доля ложноположительных',
  FALSE_NEGATIVE_RATE: 'Доля ложноотрицательных',
  FALSE_DISCOVERY_RATE: 'Доля ложных обнаружений',
  AGREEMENT: 'Согласие проверяющих',
  MANUAL_AGREEMENT: 'Согласие с разметкой',
  KRIPPENDORFF_ALPHA: 'Альфа Криппендорфа',
  COVERAGE: 'Охват',
  DECISION_COVERAGE: 'Охват решений',
  ABSTAIN_RATE: 'Доля ответов без решения',
  ERROR_RATE: 'Ошибки',
  MISSING_RATE: 'Пропуски',
  LATENCY_P50_MS: 'Задержка p50',
  LATENCY_P95_MS: 'Задержка p95',
  LATENCY_P99_MS: 'Задержка p99',
  LATENCY_TOTAL_MS: 'Общее время',
  INPUT_TOKENS: 'Входные токены',
  OUTPUT_TOKENS: 'Выходные токены',
  CACHED_TOKENS: 'Токены из кеша',
  REASONING_TOKENS: 'Токены рассуждения',
  TOTAL_TOKENS: 'Всего токенов',
  COST: 'Стоимость',
};

const RECOMMENDATION_LABELS: Record<
PushEvaluatorQualityRecommendationV1,
string
> = {
  INITIAL_BASELINE_READY: 'Готово как первая базовая версия',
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
): string => value
  ? RECOMMENDATION_LABELS[value] ?? `Неизвестная рекомендация (${value})`
  : 'Рекомендация рассчитывается';

export const pushEvaluatorQualityRecommendationTone = (
  value: PushEvaluatorQualityRecommendationV1 | null | undefined,
): PushStatusTone => value
  ? RECOMMENDATION_TONES[value] ?? 'neutral'
  : 'neutral';

export const pushEvaluatorQualityStatusLabel = (
  value: PushEvaluatorQualityComparisonStatusV1,
): string => ({
  REQUESTED: 'Запрошено',
  VALIDATING: 'Проверяем происхождение данных',
  RUN_SLOTS_RESERVED: 'Слоты зарезервированы',
  EVIDENCE_RUNS_QUEUED: 'Проверки доказательств в очереди',
  EVIDENCE_RUNNING: 'Проверяем доказательства',
  OBSERVATIONS_PROJECTING: 'Проецируем наблюдения',
  CALCULATING: 'Считаем метрики',
  READY: 'Готово к решению',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменено',
  STALE: 'Устарело',
}[value] ?? `Неизвестный статус (${value})`);

export const pushEvaluatorQualityHumanVerdictLabel = (
  value: PushEvaluatorQualityHumanVerdictV1,
): string => ({
  APPROVE: 'Одобрено',
  REJECT: 'Отклонено',
  NEEDS_MORE_EVIDENCE: 'Нужно больше данных',
  OVERRIDE_APPROVE: 'Одобрено с переопределением',
  OVERRIDE_REJECT: 'Отклонено с переопределением',
  REVOKE: 'Одобрение отозвано',
}[value] ?? `Неизвестный вердикт (${value})`);

export const pushEvaluatorQualityOracleAuthorityLabel = (
  value: PushEvaluatorQualityEvidenceRevisionV1['oracleAuthorityModel'],
): string => ({
  HUMAN_INDEPENDENT: 'Человек · независимая разметка',
  AI_OPERATED: 'ИИ · управляемая эталонная оценка',
  UNKNOWN: 'Источник не подтверждён',
}[value] ?? `Источник не подтверждён (${value})`);

export const pushEvaluatorQualityEvidenceSourceLabel = (
  value: PushEvaluatorQualitySourceV1,
): string => ({
  GOLDEN: 'Эталонные данные',
  PRODUCTION: 'Рабочие данные',
}[value] ?? `Неизвестный источник (${value})`);

export const pushEvaluatorQualityTechnicalGateStatusLabel = (
  value: PushEvaluatorQualityTechnicalGateV1['status'],
): string => ({
  PASS: 'Пройдено',
  WARN: 'Предупреждение',
  BLOCK: 'Блокирует',
  UNAVAILABLE: 'Недоступно',
}[value] ?? `Неизвестный статус (${value})`);

export const pushEvaluatorQualityCostStatusLabel = (
  value: PushEvaluatorQualityCostStatusV1,
): string => ({
  EXACT: 'точно учтена',
  ALLOCATED: 'распределена',
  PARTIAL: 'учтена частично',
  NOT_CONFIGURED: 'расчёт не настроен',
  UNAVAILABLE: 'недоступна',
}[value] ?? `Неизвестный статус (${value})`);

const REASON_LABELS: Record<string, string> = {
  QUALITY_WITHIN_POLICY: 'Качество соответствует политике',
  TECHNICAL_GATES_PASSED: 'Обязательные технические проверки пройдены',
  PREFLIGHT_ELIGIBLE: 'Предварительная проверка разрешает запуск',
  NO_APPROVED_BASELINE: 'Одобренная базовая версия отсутствует',
  INITIAL_BASELINE_ELIGIBLE: 'Можно создать первую базовую версию',
  POPULATION_FINGERPRINT_MISMATCH: 'Состав сравниваемых данных различается',
  DOUBLE_REVIEW_DISAGREEMENT_TOO_HIGH: 'Слишком много расхождений независимой разметки',
  COVERAGE_BELOW_FLOOR: 'Охват ниже допустимого порога',
  DECISION_COVERAGE_BELOW_FLOOR: 'Охват решений ниже допустимого порога',
  TARGET_SAMPLE_NOT_REACHED: 'Не достигнут требуемый размер выборки',
  F1_REGRESSION_EXCEEDS_MDE: 'Снижение F1 превышает значимый порог',
  F1_IMPROVEMENT_EXCEEDS_MDE: 'Рост F1 превышает значимый порог',
  SOURCE_EFFECTS_CONFLICT: 'Источники данных дают противоречивый результат',
  RATE_CARD_PARTIAL: 'Стоимость рассчитана не для всех вызовов',
  RATE_CARD_NOT_CONFIGURED: 'Тарифы для расчёта стоимости не настроены',
  ACTIVE_BASELINE_CHANGED: 'Активная базовая версия изменилась',
  DECISION_PROJECTION_PENDING: 'Записанное решение ещё обновляет представление данных',
  EVIDENCE_RUNS_IN_PROGRESS: 'Проверка доказательств ещё выполняется',
  CANDIDATE_PRODUCTION_SLOT_FAILED: 'Задание проверяемой версии на рабочих данных завершилось ошибкой',
  MANUAL_RUN_REPLAY_ON_SHARED_REVISIONS: 'Нужен повтор запуска обеих версий на одних данных',
  SAVED_VERSION_COMPARISON_EXPLORATORY_ONLY: 'Сохранённую версию можно сравнивать только в исследовательском режиме',
};

export const pushEvaluatorQualityReasonLabel = (value: string): string => (
  REASON_LABELS[value] ?? (value.trim()
    ? `Техническая причина: ${value}`
    : 'Причина не указана')
);

export const formatPushEvaluatorQualityMetric = (
  metric: PushEvaluatorQualityMetricEstimateV2 | undefined,
): string => {
  if (!metric || metric.status !== 'DEFINED' || metric.value == null) {
    return ({
      UNDEFINED: 'не определено',
      UNAVAILABLE: 'нет данных',
      INSUFFICIENT_EVIDENCE: 'недостаточно данных',
      DEFINED: '—',
    } as Record<string, string>)[metric?.status ?? 'UNAVAILABLE']
      ?? `неизвестный статус (${metric?.status ?? 'не указан'})`;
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

export const formatPushEvaluatorQualityDateTime = (value: string): string => {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'Дата неизвестна';
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};
