import type {
  PushEvaluatorCostAttributionStatusV1,
  PushEvaluatorExecutionSummaryV1,
  PushEvaluatorUsageAttributionLineageV1,
  PushEvaluatorUsageAttributionSummaryV1,
} from './pushQualityAuditApiContract.generated';
import type { PushEvaluatorResultSummaryItem } from './pushQualityApiContract.generated';

const STATUS_LABELS: Record<PushEvaluatorCostAttributionStatusV1, string> = {
  EXACT: 'Точная',
  ALLOCATED: 'Распределённая',
  PARTIAL: 'Частичная',
  NOT_CONFIGURED: 'Тариф не настроен',
  UNAVAILABLE: 'Недоступна',
};

const ALLOCATION_METHOD_LABELS: Record<string, string> = {
  SINGLE: 'Один вызов — одна проверка',
  EQUAL_BY_BOUND_EVALUATOR_V1: 'Поровну между привязанными проверками',
};

export type PushEvaluatorAuthoritativeUsage = Pick<
  PushEvaluatorExecutionSummaryV1,
  'inputTokens' | 'outputTokens' | 'latencyMillis'
>;

const isAvailableUsageValue = (value: number): boolean => (
  Number.isFinite(value) && value >= 0
);

export const selectPushEvaluatorAuthoritativeUsage = (
  usageAvailable: boolean | null | undefined,
  execution: PushEvaluatorAuthoritativeUsage | null | undefined,
): PushEvaluatorAuthoritativeUsage | null => {
  if (!usageAvailable || !execution) return null;
  if (!isAvailableUsageValue(execution.inputTokens)
    || !isAvailableUsageValue(execution.outputTokens)
    || !isAvailableUsageValue(execution.latencyMillis)) {
    return null;
  }
  return {
    inputTokens: execution.inputTokens,
    outputTokens: execution.outputTokens,
    latencyMillis: execution.latencyMillis,
  };
};

export const formatPushEvaluatorAuthoritativeTokens = (
  usage: PushEvaluatorAuthoritativeUsage | null | undefined,
): string => usage
  ? (usage.inputTokens + usage.outputTokens).toLocaleString('ru-RU')
  : '—';

export const selectPushEvaluatorSummaryUsage = (
  summary: PushEvaluatorResultSummaryItem | null | undefined,
): PushEvaluatorAuthoritativeUsage | null => summary
  ? selectPushEvaluatorAuthoritativeUsage(summary.usageAvailable, {
      inputTokens: summary.inputTokens,
      outputTokens: summary.outputTokens,
      latencyMillis: summary.processingDurationMillis,
    })
  : null;

export const selectPushEvaluatorAuthoritativeCost = (
  usageAvailable: boolean | null | undefined,
  attributedCost: number | null | undefined,
): number | null => (
  usageAvailable
    && attributedCost != null
    && Number.isFinite(attributedCost)
    && attributedCost >= 0
    ? attributedCost
    : null
);

const formatDecimal = (value: number, maximumFractionDigits = 6): string => (
  new Intl.NumberFormat('ru-RU', {
    minimumFractionDigits: 0,
    maximumFractionDigits,
  }).format(value)
);

export const pushEvaluatorAttributionStatusLabel = (
  status: PushEvaluatorCostAttributionStatusV1 | null | undefined,
): string => status ? STATUS_LABELS[status] : 'Нет записи';

export const formatPushEvaluatorAttributedCost = (
  attribution: PushEvaluatorUsageAttributionSummaryV1 | null | undefined,
  usageAvailable: boolean | null | undefined,
): string => {
  if (!usageAvailable) return '—';
  if (!attribution) return 'Нет данных';
  const attributedCost = selectPushEvaluatorAuthoritativeCost(
    usageAvailable,
    attribution.attributedCost,
  );
  if (attributedCost == null) return 'Не рассчитана';
  const currencies = new Set(attribution.lineage.map(item => item.currency));
  if (currencies.size !== 1) return 'Валюта не подтверждена';
  const [currency] = currencies;
  return `${formatDecimal(attributedCost)} ${currency}`;
};

export const compactPushEvaluatorRateCardId = (
  rateCardVersionId: string | null | undefined,
): string => rateCardVersionId
  ? `${rateCardVersionId.slice(0, 8)}…${rateCardVersionId.slice(-4)}`
  : 'не привязан';

export const formatPushEvaluatorAllocation = (
  lineage: PushEvaluatorUsageAttributionLineageV1,
): string => {
  const method = lineage.allocationMethod
    ? ALLOCATION_METHOD_LABELS[lineage.allocationMethod]
      ?? lineage.allocationMethod
    : null;
  if (lineage.allocationFraction == null) {
    return method ?? 'Без распределения';
  }
  const percent = new Intl.NumberFormat('ru-RU', {
    style: 'percent',
    maximumFractionDigits: 2,
  }).format(lineage.allocationFraction);
  return method
    ? `${method} · ${percent}`
    : percent;
};

export const formatPushEvaluatorLineageUsage = (
  lineage: PushEvaluatorUsageAttributionLineageV1,
  usageAvailable: boolean,
): string => {
  if (!usageAvailable) return '—';
  const tokens = lineage.inputTokens + lineage.outputTokens;
  const attempts = new Intl.NumberFormat('ru-RU').format(lineage.attemptCount);
  return `${attempts} выз. · ${formatDecimal(tokens, 2)} токенов`;
};

export const formatPushEvaluatorLineageCost = (
  lineage: PushEvaluatorUsageAttributionLineageV1,
  usageAvailable: boolean | null | undefined,
): string => {
  if (!usageAvailable) return '—';
  const attributedCost = selectPushEvaluatorAuthoritativeCost(
    usageAvailable,
    lineage.attributedCost,
  );
  return attributedCost == null
    ? 'Стоимость не рассчитана'
    : `${formatDecimal(attributedCost)} ${lineage.currency}`;
};
