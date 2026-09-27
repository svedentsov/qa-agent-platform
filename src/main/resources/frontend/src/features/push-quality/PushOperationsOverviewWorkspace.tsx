import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  CircleCheck,
  CircleX,
  Eye,
  EyeOff,
  RefreshCw,
  TriangleAlert,
} from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import {
  CartesianGrid,
  Line,
  LineChart,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import tooltipStyles from '../../components/shared/tooltip.module.css';
import { Tooltip as InfoTooltip } from '../../components/Tooltip';
import { useRouter } from '../../hooks/useRouter';
import { useCspStyleAttributeBridge } from '../../security/useCspStyleAttributeBridge';
import {
  formatCompactTableNumber,
  formatCompactTableUsd,
} from '../../utils/formatters';
import { agentOpsGovernanceMetricRiskDashboardApi } from '../agentops/governance/api/agentOpsGovernanceMetricRiskDashboardApi';
import type { MetricRiskDashboardResponse } from '../agentops/governance/types';
import { observabilityApi } from '../agentops/observability/api/observabilityApi';
import type {
  KpiCardDto,
  ObservabilityGranularity,
  SemanticUsageTrendPointDto,
  TrendPointDto,
} from '../agentops/observability/types';
import { getSystemSettings } from '../models/api/modelsApi';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushOperationalDashboard,
  listPushEvaluationProjects,
} from './api';
import {
  buildPushOperationalSummary,
  formatOperationalDate,
  formatOperationalDateTime,
  russianCount,
  type PushOperationalSummaryModel,
} from './pushOperationalPresentation';
import {
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
  pushMachineValueLabel,
  pushOperationalGroupLabel,
  pushOperationalMetricLabel,
  pushReasonLabel,
  pushUnitLabel,
} from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { getPreparedPushQualityWindowTo } from './pushQualityRoutePreparation';
import type {
  PushOperationalDashboardResponse,
  PushOperationalGroup,
  PushOperationalObservation,
} from './types';
import styles from './PushOperationsOverview.module.css';

const WINDOWS = [7, 30, 90] as const;
type WindowDays = (typeof WINDOWS)[number];

const CANONICAL_GRANULARITIES = ['5m', '15m', 'hour', 'day', 'week'] as const;
type CanonicalGranularity = (typeof CANONICAL_GRANULARITIES)[number];

const COMPARISON_MODES = ['prevPeriod', 'none'] as const;
type ComparisonMode = (typeof COMPARISON_MODES)[number];

const LLM_MODEL_SETTING_KEYS = [
  'app.llm.fallback-model',
  'app.llm.models.FASTEST',
  'app.llm.models.FAST_RELIABLE',
  'app.llm.models.BALANCED',
  'app.llm.models.VISION',
  'app.llm.openai.default-model',
  'app.llm.openai.models.FASTEST',
  'app.llm.openai.models.FAST_RELIABLE',
  'app.llm.openai.models.BALANCED',
  'app.llm.openai.models.VISION',
] as const;

const CANONICAL_GRANULARITY_CODES: Record<CanonicalGranularity, string> = {
  '5m': '5m',
  '15m': '15m',
  hour: '1h',
  day: '1d',
  week: '1w',
};

const GRANULARITY_LABELS: Record<CanonicalGranularity, string> = {
  '5m': '5 минут',
  '15m': '15 минут',
  hour: '1 час',
  day: '1 день',
  week: '1 неделя',
};

const projectEconomicsGranularityFor = (
  granularity: CanonicalGranularity,
): ObservabilityGranularity => (
  granularity
);

const CHART_MARGIN = { top: 8, right: 8, bottom: 8, left: 8 } as const;

const QUALITY_AGENT = 'push-content-quality-gate';
const SEMANTIC_AGENT = 'push-message-semantic-evaluator';

type RiskPoint = {
  timestamp: string;
  label: string;
  value: number | null;
  movingAverage: number | null;
  sampleCount: number;
};

type SemanticPoint = {
  timestamp: string;
  label: string;
  calls: number | null;
  tokens: number | null;
};

type CostPoint = {
  timestamp: string;
  label: string;
  value: number | null;
  compareValue: number | null;
};

type LatencyPoint = {
  timestamp: string;
  label: string;
  value: number | null;
  p95: number | null;
};

type DurationPoint = {
  stage: string;
  p50: number | null;
  p95: number | null;
};

const finiteNumber = (value: unknown): number | null => (
  typeof value === 'number' && Number.isFinite(value) ? value : null
);

const formatNumber = (
  value: number | null | undefined,
  maximumFractionDigits = 1,
): string => value == null
  ? 'Нет данных'
  : value.toLocaleString('ru-RU', { maximumFractionDigits });

const formatCompactNumber = (value: number): string => (
  new Intl.NumberFormat('ru-RU', {
    notation: 'compact',
    maximumFractionDigits: 1,
  }).format(value)
);

const formatCurrency = (value: number): string => formatCompactTableUsd(value);

const formatDetailCurrency = (value: number): string => (
  formatCompactTableUsd(value)
);

const isTokenUnit = (unit: string): boolean => unit === 'tokens';

const isUsdUnit = (unit: string): boolean => unit.toUpperCase() === 'USD';

const isCompactCostUnit = (unit: string): boolean => (
  unit.includes('cost') || unit.includes('currency')
);

const OVERVIEW_KPI_DEFINITIONS = [
  { key: 'total_cost', label: 'Общая стоимость', betterWhen: 'down' },
  { key: 'avg_cost', label: 'Стоимость за запуск', betterWhen: 'down' },
  { key: 'total_tokens', label: 'Всего токенов', betterWhen: 'neutral' },
  { key: 'input_tokens', label: 'Входные токены', betterWhen: 'neutral' },
  { key: 'output_tokens', label: 'Выходные токены', betterWhen: 'neutral' },
  { key: 'avg_latency', label: 'Средняя задержка', betterWhen: 'down' },
  { key: 'success_rate', label: 'Успех', betterWhen: 'up' },
  { key: 'failed_exec', label: 'Нарушения SLA', betterWhen: 'down' },
] as const;

type OverviewKpiDefinition = (typeof OVERVIEW_KPI_DEFINITIONS)[number];
type KpiDeltaTone = 'positive' | 'negative' | 'neutral';

const hasBrokenEncoding = (value: string): boolean => /[ÐÑ�]/.test(value);

const overviewKpiValue = (kpi: KpiCardDto | undefined): string => {
  if (!kpi || !Number.isFinite(kpi.value)) return '—';
  if (isUsdUnit(kpi.unit)) return formatCompactTableUsd(kpi.value);
  if (isTokenUnit(kpi.unit) || kpi.key.includes('token')) {
    return formatCompactTableNumber(kpi.value);
  }
  const formatted = kpi.formattedValue?.trim();
  if (formatted && !hasBrokenEncoding(formatted)) return formatted;
  if (kpi.unit === 'percent') return `${formatNumber(kpi.value)}%`;
  if (kpi.unit === 'seconds') return `${formatNumber(kpi.value, 2)} с`;
  return formatCompactNumber(kpi.value);
};

const overviewKpiExactValue = (kpi: KpiCardDto | undefined): string | undefined => {
  if (!kpi || !Number.isFinite(kpi.value)) return undefined;
  if (isUsdUnit(kpi.unit)) return `Значение: ${formatDetailCurrency(kpi.value)}`;
  if (isTokenUnit(kpi.unit) || kpi.key.includes('token')) {
    return `Значение: ${formatCompactTableNumber(kpi.value)}`;
  }
  return undefined;
};

const overviewKpiSecondary = (kpi: KpiCardDto | undefined): string | null => {
  const value = kpi?.secondaryValue?.trim();
  if (!value || hasBrokenEncoding(value)) return null;
  const label = kpi?.secondaryLabel?.trim();
  return label && !hasBrokenEncoding(label) ? `${label}: ${value}` : value;
};

const overviewKpiDelta = (
  definition: OverviewKpiDefinition,
  kpi: KpiCardDto | undefined,
  comparisonMode: ComparisonMode,
  loading: boolean,
  error: unknown,
): { text: string; tone: KpiDeltaTone } | null => {
  if (!kpi) {
    if (loading) return { text: 'Загружаем…', tone: 'neutral' };
    if (error) return { text: 'Данные недоступны', tone: 'negative' };
    return { text: 'Нет данных за период', tone: 'neutral' };
  }
  if (comparisonMode === 'none') {
    return null;
  }
  if (!Number.isFinite(kpi.deltaPercent)) {
    return null;
  }

  const delta = kpi.deltaPercent ?? 0;
  const sign = delta > 0 ? '+' : '';
  const text = `${sign}${delta.toLocaleString('ru-RU', {
    maximumFractionDigits: 1,
  })}% к предыдущему периоду`;
  if (delta === 0 || definition.betterWhen === 'neutral') {
    return { text, tone: 'neutral' };
  }
  const improved = definition.betterWhen === 'up' ? delta > 0 : delta < 0;
  return { text, tone: improved ? 'positive' : 'negative' };
};

const formatCurrencyTick = (value: number): string => {
  return formatCompactTableUsd(value);
};

const formatDay = (value: string): string => {
  const date = new Date(value);
  return Number.isFinite(date.getTime())
    ? date.toLocaleDateString('ru-RU', { day: '2-digit', month: 'short' })
    : '—';
};

const formatRiskBucket = (
  value: string,
  granularity: CanonicalGranularity,
): string => {
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return '—';
  if (granularity === '5m' || granularity === '15m' || granularity === 'hour') {
    return date.toLocaleString('ru-RU', {
      day: '2-digit',
      month: 'short',
      hour: '2-digit',
      minute: '2-digit',
    });
  }
  return date.toLocaleDateString('ru-RU', { day: '2-digit', month: 'short' });
};

const windowDaysFromSearch = (search: string): WindowDays => {
  const requested = Number(new URLSearchParams(search).get('windowDays'));
  return WINDOWS.find(value => value === requested) ?? 90;
};

const canonicalGranularityFromSearch = (search: string): CanonicalGranularity => {
  const requested = new URLSearchParams(search).get('granularity');
  return CANONICAL_GRANULARITIES.find(value => value === requested) ?? 'day';
};

const comparisonModeFromSearch = (search: string): ComparisonMode => {
  const requested = new URLSearchParams(search).get('compare');
  return COMPARISON_MODES.find(value => value === requested) ?? 'prevPeriod';
};

const modelNameFromSearch = (search: string): string => (
  new URLSearchParams(search).get('model')?.trim() ?? ''
);

const riskPoints = (
  data: MetricRiskDashboardResponse | undefined,
  granularity: CanonicalGranularity,
): RiskPoint[] => (data?.trend ?? [])
  .map((point): RiskPoint | null => {
    const timestamp = point.timestamp ?? '';
    if (!timestamp || !Number.isFinite(Date.parse(timestamp))) return null;
    const value = finiteNumber(point.value);
    const movingAverage = finiteNumber(point.movingAverageValue);
    if (value == null && movingAverage == null) return null;
    return {
      timestamp,
      label: formatRiskBucket(timestamp, granularity),
      value,
      movingAverage,
      sampleCount: finiteNumber(point.sampleCount) ?? 0,
    };
  })
  .filter((point): point is RiskPoint => point !== null)
  .sort((left, right) => Date.parse(left.timestamp) - Date.parse(right.timestamp));

const latestRiskValue = (data: MetricRiskDashboardResponse | undefined): number | null => {
  const latestTrendValue = (data?.trend ?? [])
    .map(point => ({
      timestamp: point.timestamp ?? '',
      value: finiteNumber(point.value),
    }))
    .filter(point => point.value != null && Number.isFinite(Date.parse(point.timestamp)))
    .sort((left, right) => Date.parse(left.timestamp) - Date.parse(right.timestamp))
    .at(-1)?.value;

  return latestTrendValue ?? finiteNumber(data?.summary?.currentValue);
};

const semanticPoints = (
  dashboard: PushOperationalDashboardResponse,
  granularity: CanonicalGranularity,
  usageTrend?: SemanticUsageTrendPointDto[],
): SemanticPoint[] => {
  if (usageTrend) {
    return usageTrend
      .map((point): SemanticPoint | null => {
        if (!point.timestamp || !Number.isFinite(Date.parse(point.timestamp))) return null;
        return {
          timestamp: point.timestamp,
          label: formatRiskBucket(point.timestamp, granularity),
          calls: finiteNumber(point.calls),
          tokens: finiteNumber(point.tokens),
        };
      })
      .filter((point): point is SemanticPoint => point !== null)
      .sort((left, right) => Date.parse(left.timestamp) - Date.parse(right.timestamp));
  }
  // Operational-dashboard observations are explicitly daily. Reusing them for
  // a sub-day step makes a freshly selected 5m/15m/hour view look unchanged
  // while its dedicated time series is loading.
  if (granularity !== 'day') return [];
  const observations = dashboard.groups.find(group => group.groupKey === 'LLM')
    ?.observations.filter(observation => (
      observation.kind === 'TIME_SERIES'
      && observation.status === 'AVAILABLE'
      && observation.bucketStart
      && (observation.metricKey === 'llm_calls_per_day'
        || observation.metricKey === 'llm_tokens_per_day')
      && finiteNumber(observation.value) != null
    )) ?? [];
  const byTimestamp = new Map<string, SemanticPoint>();

  observations.forEach((observation) => {
    const timestamp = observation.bucketStart ?? '';
    if (!timestamp || !Number.isFinite(Date.parse(timestamp))) return;
    const point = byTimestamp.get(timestamp) ?? {
      timestamp,
      label: formatRiskBucket(timestamp, granularity),
      calls: null,
      tokens: null,
    };
    if (observation.metricKey === 'llm_calls_per_day') {
      point.calls = finiteNumber(observation.value);
    }
    if (observation.metricKey === 'llm_tokens_per_day') {
      point.tokens = finiteNumber(observation.value);
    }
    byTimestamp.set(timestamp, point);
  });

  return [...byTimestamp.values()].sort(
    (left, right) => Date.parse(left.timestamp) - Date.parse(right.timestamp),
  );
};

const costPoints = (
  points: TrendPointDto[],
  granularity: CanonicalGranularity,
): CostPoint[] => points
  .map((point): CostPoint | null => {
    if (!point.timestamp || !Number.isFinite(Date.parse(point.timestamp))) return null;
    const value = finiteNumber(point.value);
    const compareValue = finiteNumber(point.compareValue);
    if (value == null && compareValue == null) return null;
    return {
      timestamp: point.timestamp,
      label: formatRiskBucket(point.timestamp, granularity),
      value,
      compareValue,
    };
  })
  .filter((point): point is CostPoint => point !== null)
  .sort((left, right) => Date.parse(left.timestamp) - Date.parse(right.timestamp));

const latencyPoints = (
  points: TrendPointDto[],
  granularity: CanonicalGranularity,
): LatencyPoint[] => points
  .map((point): LatencyPoint | null => {
    if (!point.timestamp || !Number.isFinite(Date.parse(point.timestamp))) return null;
    const value = finiteNumber(point.value);
    const p95 = finiteNumber(point.secondaryValue);
    if (value == null && p95 == null) return null;
    return {
      timestamp: point.timestamp,
      label: formatRiskBucket(point.timestamp, granularity),
      value,
      p95,
    };
  })
  .filter((point): point is LatencyPoint => point !== null)
  .sort((left, right) => Date.parse(left.timestamp) - Date.parse(right.timestamp));

const statusPresentation = (status: string | null | undefined): {
  label: string;
  tone: 'ready' | 'limited' | 'attention' | 'empty';
} => {
  switch ((status ?? '').toUpperCase()) {
    case 'AVAILABLE':
    case 'OK':
    case 'READY':
    case 'HEALTHY':
    case 'SUCCESS':
    case 'TARGET':
      return { label: 'Доступно', tone: 'ready' };
    case 'PARTIAL':
    case 'WARNING':
    case 'WARN':
      return { label: 'Частично', tone: 'limited' };
    case 'CRITICAL':
    case 'ERROR':
    case 'NOT_AVAILABLE':
      return { label: 'Недоступно', tone: 'attention' };
    case 'EMPTY':
      return { label: 'Нет наблюдений', tone: 'empty' };
    default:
      return { label: 'Нет данных', tone: 'empty' };
  }
};

const riskPresentation = (status: string | null | undefined): {
  label: string;
  tone: 'ready' | 'limited' | 'attention' | 'empty';
} => {
  switch ((status ?? '').toLowerCase()) {
    case 'ok':
    case 'healthy':
    case 'target':
    case 'success':
      return { label: 'В целевом диапазоне', tone: 'ready' };
    case 'warning':
    case 'warn':
      return { label: 'Требует внимания', tone: 'limited' };
    case 'critical':
    case 'error':
      return { label: 'Критический риск', tone: 'attention' };
    default:
      return { label: 'Нет оценки', tone: 'empty' };
  }
};

const StatusIcon: React.FC<{ tone: string }> = ({ tone }) => {
  if (tone === 'ready') return <CircleCheck aria-hidden="true" />;
  if (tone === 'attention') return <CircleX aria-hidden="true" />;
  return <TriangleAlert aria-hidden="true" />;
};

const groupCoverage = (group: PushOperationalGroup): number => {
  if (group.observations.length === 0) return 0;
  const available = group.observations.filter(
    observation => observation.status === 'AVAILABLE',
  ).length;
  return Math.round((available / group.observations.length) * 100);
};

const observationValue = (
  group: PushOperationalGroup | undefined,
  metricKey: string,
): number | null => {
  const candidates = group?.observations.filter(observation => (
    observation.metricKey === metricKey
    && observation.status === 'AVAILABLE'
    && finiteNumber(observation.value) != null
  )) ?? [];
  const aggregate = candidates.find(observation => observation.kind !== 'TIME_SERIES');
  return finiteNumber((aggregate ?? candidates.at(-1))?.value);
};

const semanticTotals = (
  dashboard: PushOperationalDashboardResponse,
  points: SemanticPoint[],
): { calls: number | null; tokens: number | null; errorRate: number | null } => {
  const llmGroup = dashboard.groups.find(group => group.groupKey === 'LLM');
  const callPoints = points
    .map(point => point.calls)
    .filter((value): value is number => value != null);
  const tokenPoints = points
    .map(point => point.tokens)
    .filter((value): value is number => value != null);
  const inputTokens = observationValue(llmGroup, 'llm_input_tokens_total');
  const outputTokens = observationValue(llmGroup, 'llm_output_tokens_total');

  return {
    calls: observationValue(llmGroup, 'llm_calls_total')
      ?? (callPoints.length > 0 ? callPoints.reduce((sum, value) => sum + value, 0) : null),
    tokens: tokenPoints.length > 0
      ? tokenPoints.reduce((sum, value) => sum + value, 0)
      : inputTokens != null && outputTokens != null ? inputTokens + outputTokens : null,
    errorRate: observationValue(llmGroup, 'llm_failure_rate'),
  };
};

const observationFor = (
  group: PushOperationalGroup | undefined,
  metricKey: string,
  category?: string,
): PushOperationalObservation | undefined => {
  const candidates = group?.observations.filter(observation => (
    observation.metricKey === metricKey
    && (category == null || observation.category === category)
  )) ?? [];
  return candidates.find(observation => (
    observation.status === 'AVAILABLE'
    && finiteNumber(observation.value) != null
    && observation.kind !== 'TIME_SERIES'
  )) ?? candidates.find(observation => (
    observation.status === 'AVAILABLE'
    && finiteNumber(observation.value) != null
  )) ?? candidates[0];
};

type OperationalSliceMetric = {
  label: string;
  value: string;
  exactValue?: string;
  href: string;
  available: boolean;
};

const formatOperationalValue = (
  observation: PushOperationalObservation | undefined,
  format: 'count' | 'ratio' | 'seconds',
): string => {
  const value = observation?.status === 'AVAILABLE'
    ? finiteNumber(observation.value)
    : null;
  if (value == null) return 'Нет данных';
  if (format === 'ratio') return `${formatNumber(value * 100)}%`;
  if (format === 'seconds') return `${formatNumber(value)} с`;
  return formatNumber(value, 0);
};

const OperationalSliceModule: React.FC<{
  title: string;
  description: string;
  metrics: OperationalSliceMetric[];
}> = ({ title, description, metrics }) => (
  <article className={styles.operationalModule}>
    <header>
      <h3>{title}</h3>
      <p>{description}</p>
    </header>
    <dl>
      {metrics.map(metric => (
        <div key={metric.label}>
          <dt><a href={metric.href}>{metric.label}</a></dt>
          <dd
            data-empty={metric.available ? undefined : 'true'}
            title={metric.exactValue}
          >
            {metric.value}
          </dd>
        </div>
      ))}
    </dl>
  </article>
);

const OperationalSlice: React.FC<{
  dashboard: PushOperationalDashboardResponse;
  detailBase: string;
}> = ({ dashboard, detailBase }) => {
  const groups = new Map(dashboard.groups.map(group => [group.groupKey, group]));
  const metric = (
    groupKey: string,
    metricKey: string,
    label: string,
    format: 'count' | 'ratio' | 'seconds',
    category?: string,
  ): OperationalSliceMetric => {
    const observation = observationFor(groups.get(groupKey), metricKey, category);
    const available = observation?.status === 'AVAILABLE'
      && finiteNumber(observation.value) != null;
    return {
      label,
      value: formatOperationalValue(observation, format),
      href: `${detailBase}#push-ops-${groupKey}`,
      available,
    };
  };

  const inputTokens = observationFor(groups.get('LLM'), 'llm_input_tokens_total');
  const outputTokens = observationFor(groups.get('LLM'), 'llm_output_tokens_total');
  const tokenValues = [inputTokens, outputTokens].map(observation => (
    observation?.status === 'AVAILABLE' ? finiteNumber(observation.value) : null
  ));
  const tokenPairAvailable = tokenValues.every(value => value != null);
  const tokenPair: OperationalSliceMetric = {
    label: 'Токены: вход / выход',
    value: tokenPairAvailable
      ? `${formatCompactTableNumber(tokenValues[0] ?? 0)} / ${
        formatCompactTableNumber(tokenValues[1] ?? 0)
      }`
      : 'Нет данных',
    exactValue: tokenPairAvailable
      ? `Значение: ${formatCompactTableNumber(tokenValues[0] ?? 0)} / ${
        formatCompactTableNumber(tokenValues[1] ?? 0)
      }`
      : undefined,
    href: `${detailBase}#push-ops-LLM`,
    available: tokenPairAvailable,
  };

  return (
    <section className={styles.operationalSlice} aria-labelledby="push-overview-operational-slice-title">
      <header className={styles.sectionHeader}>
        <h2 id="push-overview-operational-slice-title">Операционный срез</h2>
        <p>Ключевые сигналы за период; названия раскрывают исходные группы ниже.</p>
      </header>
      <div className={styles.operationalSliceGrid}>
        <OperationalSliceModule
          title="Поток"
          description="Объём и завершение"
          metrics={[
            metric('THROUGHPUT', 'runs_total', 'Запуски за период', 'count'),
            metric('THROUGHPUT', 'completed_runs_total', 'Завершённые запуски', 'count'),
            metric('THROUGHPUT', 'rows_processed_total', 'Обработанные строки', 'count'),
            metric('UPLOAD_PREFLIGHT', 'abandoned_drafts_total', 'Незапущенные черновики', 'count'),
          ]}
        />
        <OperationalSliceModule
          title="Надёжность"
          description="Сбои и отмены"
          metrics={[
            metric('FAILURES', 'failed_runs_total', 'Неуспешные запуски', 'count'),
            metric('FAILURES', 'cancelled_runs_total', 'Отменённые запуски', 'count'),
            metric('FAILURES', 'terminal_run_failure_rate', 'Ошибки завершённых', 'ratio'),
            metric('ROW_REEVALUATION', 'row_evaluation_failure_rate', 'Ошибки проверки строк', 'ratio'),
          ]}
        />
        <OperationalSliceModule
          title="Время выполнения"
          description="P50 / P95 за период"
          metrics={[
            metric('LATENCY', 'run_duration', 'Запуск · P50', 'seconds', 'P50'),
            metric('LATENCY', 'run_duration', 'Запуск · P95', 'seconds', 'P95'),
            metric('LATENCY', 'row_evaluation_duration', 'Проверка строки · P50', 'seconds', 'P50'),
            metric('LATENCY', 'row_evaluation_duration', 'Проверка строки · P95', 'seconds', 'P95'),
          ]}
        />
        <OperationalSliceModule
          title="Эффективность"
          description="Запросы, кеш и LLM"
          metrics={[
            metric('DASHBOARD_HEALTH', 'dashboard_query_success_rate', 'Успех запросов сводки', 'ratio'),
            metric('DASHBOARD_HEALTH', 'dashboard_cache_hit_rate', 'Кеш сводки', 'ratio'),
            metric('CACHE', 'semantic_cache_hit_rate', 'Семантический кеш', 'ratio'),
            metric('LLM', 'llm_failure_rate', 'Ошибки LLM', 'ratio'),
            tokenPair,
          ]}
        />
      </div>
    </section>
  );
};

const detailObservationValue = (
  observation: PushOperationalObservation,
): string => {
  const value = observation.status === 'AVAILABLE'
    ? finiteNumber(observation.value)
    : null;
  if (value == null) return 'Нет данных';
  if (observation.unit === 'ratio') return `${formatNumber(value * 100, 2)}%`;
  if (isUsdUnit(observation.unit)) return formatCompactTableUsd(value);
  if (isTokenUnit(observation.unit) || isCompactCostUnit(observation.unit)) {
    return formatCompactTableNumber(value);
  }
  return formatNumber(value, 3);
};

const detailObservationTitle = (
  observation: PushOperationalObservation,
): string | undefined => {
  const value = observation.status === 'AVAILABLE'
    ? finiteNumber(observation.value)
    : null;
  if (value == null) return undefined;
  if (isUsdUnit(observation.unit)) {
    return `Значение: ${formatDetailCurrency(value)}`;
  }
  if (isTokenUnit(observation.unit) || isCompactCostUnit(observation.unit)) {
    return `Значение: ${formatCompactTableNumber(value)}`;
  }
  return undefined;
};

const detailObservationSlice = (
  observation: PushOperationalObservation,
): string => {
  if (observation.category) return pushMachineValueLabel(observation.category);
  if (observation.bucketStart) return formatOperationalDate(observation.bucketStart);
  return pushMachineValueLabel(observation.kind);
};

const DetailObservationRow: React.FC<{
  observation: PushOperationalObservation;
  showMetricIdentity?: boolean;
}> = ({ observation, showMetricIdentity = true }) => {
  const status = statusPresentation(observation.status);
  const reason = observation.reasonCode
    ? pushReasonLabel(observation.reasonCode)
    : null;

  return (
    <li
      className={styles.detailObservation}
      data-compact={showMetricIdentity ? undefined : 'true'}
    >
      <div className={styles.detailObservationIdentity}>
        {showMetricIdentity && (
          <strong>{pushOperationalMetricLabel(observation.metricKey, observation.label)}</strong>
        )}
        {showMetricIdentity && <code>{observation.metricKey}</code>}
      </div>
      <span className={styles.detailObservationSlice}>{detailObservationSlice(observation)}</span>
      <span
        className={styles.detailObservationValue}
        data-empty={observation.status === 'AVAILABLE' ? undefined : 'true'}
        title={detailObservationTitle(observation)}
      >
        {detailObservationValue(observation)}
        {observation.status === 'AVAILABLE' && observation.unit !== 'ratio' && (
          <small>{pushUnitLabel(observation.unit, observation.value)}</small>
        )}
      </span>
      <span className={styles.statusText} data-tone={status.tone}>
        <i aria-hidden="true" />{status.label}
      </span>
      {reason && <p>{reason}</p>}
    </li>
  );
};

const groupSeries = (
  observations: PushOperationalObservation[],
): Map<string, PushOperationalObservation[]> => {
  const result = new Map<string, PushOperationalObservation[]>();
  observations
    .filter(observation => observation.kind === 'TIME_SERIES')
    .forEach((observation) => {
      const points = result.get(observation.metricKey) ?? [];
      points.push(observation);
      result.set(observation.metricKey, points);
    });
  result.forEach(points => points.sort((left, right) => (
    (left.bucketStart ?? '').localeCompare(right.bucketStart ?? '')
  )));
  return result;
};

const OperationalDetailBody: React.FC<{
  group: PushOperationalGroup;
}> = ({ group }) => {
  const observations = group.observations.filter(
    observation => observation.kind !== 'TIME_SERIES',
  );
  const series = groupSeries(group.observations);

  return (
    <div className={styles.detailGroupBody}>
      {observations.length > 0 && (
        <ul className={styles.detailObservationList}>
          {observations.map((observation, index) => (
            <DetailObservationRow
              key={[
                observation.metricKey,
                observation.kind,
                observation.category ?? '',
                observation.bucketStart ?? '',
                index,
              ].join(':')}
              observation={observation}
            />
          ))}
        </ul>
      )}
      {[...series.entries()].map(([metricKey, points]) => {
        const latest = points.at(-1);
        return (
          <details className={styles.detailSeries} key={metricKey}>
            <summary>
              <span>
                <strong>{pushOperationalMetricLabel(metricKey, latest?.label)}</strong>
                <small>{russianCount(points.length, ['точка', 'точки', 'точек'])}</small>
              </span>
              <span
                data-empty={latest?.status === 'AVAILABLE' ? undefined : 'true'}
                title={latest ? detailObservationTitle(latest) : undefined}
              >
                {latest ? detailObservationValue(latest) : 'Нет данных'}
              </span>
            </summary>
            <ol>
              {points.map((observation, index) => (
                <DetailObservationRow
                  key={`${observation.bucketStart ?? index}:${index}`}
                  observation={observation}
                  showMetricIdentity={false}
                />
              ))}
            </ol>
          </details>
        );
      })}
      {group.observations.length === 0 && (
        <p className={styles.detailEmpty}>За выбранный период наблюдений нет.</p>
      )}
    </div>
  );
};

const OperationalTechnicalTooltipContent: React.FC<{
  dashboard: PushOperationalDashboardResponse;
}> = ({ dashboard }) => (
  <div className={`${tooltipStyles.tooltipSection} ${styles.readinessTooltip}`}>
    <span className={tooltipStyles.tooltipTitle}>Период и версии сводки</span>
    <div className={tooltipStyles.tooltipRow}>
      <span className={tooltipStyles.tooltipLabel}>Каталог:</span>
      <code className={`${tooltipStyles.tooltipValue} ${styles.readinessTooltipValue}`}>
        {dashboard.operationalCatalogVersion}
      </code>
    </div>
    <div className={tooltipStyles.tooltipRow}>
      <span className={tooltipStyles.tooltipLabel}>Сводка:</span>
      <code className={`${tooltipStyles.tooltipValue} ${styles.readinessTooltipValue}`}>
        {dashboard.rollupVersion}
      </code>
    </div>
    <div className={tooltipStyles.tooltipRow}>
      <span className={tooltipStyles.tooltipLabel}>Модель чтения:</span>
      <code className={`${tooltipStyles.tooltipValue} ${styles.readinessTooltipValue}`}>
        {dashboard.readModelVersion}
      </code>
    </div>
    <div className={tooltipStyles.tooltipRow}>
      <span className={tooltipStyles.tooltipLabel}>Схема:</span>
      <code className={`${tooltipStyles.tooltipValue} ${styles.readinessTooltipValue}`}>
        {dashboard.schemaVersion}
      </code>
    </div>
    <div className={tooltipStyles.tooltipDivider} />
    <div className={tooltipStyles.tooltipRow}>
      <span className={tooltipStyles.tooltipLabel}>Период:</span>
      <span className={`${tooltipStyles.tooltipValue} ${styles.readinessTooltipValue}`}>
        <time dateTime={dashboard.from}>{formatOperationalDateTime(dashboard.from)}</time>
        {' — '}
        <time dateTime={dashboard.to}>{formatOperationalDateTime(dashboard.to)}</time>
      </span>
    </div>
    <div className={tooltipStyles.tooltipRow}>
      <span className={tooltipStyles.tooltipLabel}>Сформировано:</span>
      <span className={`${tooltipStyles.tooltipValue} ${styles.readinessTooltipValue}`}>
        <time dateTime={dashboard.generatedAt}>{formatOperationalDateTime(dashboard.generatedAt)}</time>
      </span>
    </div>
  </div>
);

const READINESS_TECHNICAL_TOOLTIP_ID = 'push-overview-readiness-technical-tooltip';
const readinessCoverageTooltipId = (groupKey: string) => (
  `push-overview-readiness-${groupKey}-tooltip`
);

const ReadinessGroupTooltipContent: React.FC<{
  group: PushOperationalGroup;
  groupLabel: string;
  coverage: number;
}> = ({ group, groupLabel, coverage }) => {
  const observations = group.observations.filter(
    observation => observation.kind !== 'TIME_SERIES',
  );
  const series = [...groupSeries(group.observations).entries()];

  return (
    <div className={`${tooltipStyles.tooltipSection} ${styles.readinessGroupTooltip}`}>
      <span className={tooltipStyles.tooltipTitle}>{groupLabel} · {coverage}%</span>
      <div className={styles.readinessGroupTooltipMetrics}>
        {observations.map((observation, index) => {
          const status = statusPresentation(observation.status);
          const reason = observation.reasonCode
            ? pushReasonLabel(observation.reasonCode)
            : null;
          return (
            <div
              className={styles.readinessGroupTooltipMetric}
              key={[
                observation.metricKey,
                observation.kind,
                observation.category ?? '',
                observation.bucketStart ?? '',
                index,
              ].join(':')}
            >
              <span className={styles.readinessGroupTooltipIdentity}>
                <strong>{pushOperationalMetricLabel(observation.metricKey, observation.label)}</strong>
                <code>{observation.metricKey}</code>
                <small>{detailObservationSlice(observation)} · {status.label}</small>
                {reason && <small>{reason}</small>}
              </span>
              <span
                className={styles.readinessGroupTooltipMetricValue}
                data-empty={observation.status === 'AVAILABLE' ? undefined : 'true'}
                title={detailObservationTitle(observation)}
              >
                {detailObservationValue(observation)}
                {observation.status === 'AVAILABLE' && observation.unit !== 'ratio' && (
                  <small>{pushUnitLabel(observation.unit, observation.value)}</small>
                )}
              </span>
            </div>
          );
        })}
        {series.map(([metricKey, points]) => {
          const latest = points.at(-1);
          if (!latest) return null;
          const status = statusPresentation(latest.status);
          const reason = latest.reasonCode ? pushReasonLabel(latest.reasonCode) : null;
          return (
            <div className={styles.readinessGroupTooltipMetric} key={metricKey}>
              <span className={styles.readinessGroupTooltipIdentity}>
                <strong>{pushOperationalMetricLabel(metricKey, latest.label)}</strong>
                <code>{metricKey}</code>
                <small>
                  {russianCount(points.length, ['точка', 'точки', 'точек'])} · {status.label}
                </small>
                {reason && <small>{reason}</small>}
              </span>
              <span
                className={styles.readinessGroupTooltipMetricValue}
                data-empty={latest.status === 'AVAILABLE' ? undefined : 'true'}
                title={detailObservationTitle(latest)}
              >
                {detailObservationValue(latest)}
                {latest.status === 'AVAILABLE' && latest.unit !== 'ratio' && (
                  <small>{pushUnitLabel(latest.unit, latest.value)}</small>
                )}
              </span>
            </div>
          );
        })}
        {group.observations.length === 0 && (
          <span className={styles.readinessGroupTooltipEmpty}>
            За выбранный период наблюдений нет.
          </span>
        )}
      </div>
    </div>
  );
};

const CanonicalTrendPanel: React.FC<{
  data?: MetricRiskDashboardResponse;
  granularity: CanonicalGranularity;
  loading: boolean;
  error: unknown;
  onRetry: () => void;
}> = ({ data, granularity, loading, error, onRetry }) => {
  const points = useMemo(() => riskPoints(data, granularity), [data, granularity]);
  const currentValue = [...points].reverse().find(point => point.value != null)?.value
    ?? finiteNumber(data?.summary?.currentValue);
  const target = finiteNumber(data?.thresholds?.target);
  const warning = finiteNumber(data?.thresholds?.warning);
  const critical = finiteNumber(data?.thresholds?.critical);
  const sampleCount = points.reduce((sum, point) => sum + point.sampleCount, 0);
  const maxValue = Math.max(
    100,
    target ?? 0,
    warning ?? 0,
    critical ?? 0,
    ...points.flatMap(point => [point.value ?? 0, point.movingAverage ?? 0]),
  );
  const domainMax = Math.ceil(maxValue / 10) * 10;
  const summary = points.length > 0
    ? `Канонический балл ${formatNumber(currentValue)}. ${russianCount(points.length, ['точка', 'точки', 'точек'])} за выбранный период.`
    : `Канонический балл ${formatNumber(currentValue)}. Временного ряда за выбранный период нет.`;

  return (
    <section className={styles.primaryPanel} aria-labelledby="push-overview-canonical-title">
      <header className={`${styles.panelHeader} ${styles.graphHeader}`}>
        <div>
          <h2 id="push-overview-canonical-title">Канонический балл</h2>
          <code>{QUALITY_AGENT}</code>
        </div>
        {!loading && !error && (
          <dl
            className={`${styles.metricSummary} ${styles.canonicalMetricSummary}`}
            aria-label="Сводка канонического балла"
          >
            <div><dt>Балл</dt><dd>{formatNumber(currentValue)}</dd></div>
            <div><dt>Цель</dt><dd>{formatNumber(target)}</dd></div>
            <div><dt>Измерения</dt><dd>{formatNumber(sampleCount, 0)}</dd></div>
          </dl>
        )}
      </header>

      {loading && (
        <div className={styles.panelState} aria-busy="true">
          <PushSpinner size="small" label="Загружаем канонический балл…" />
        </div>
      )}
      {!loading && error && (
        <PushFeedbackBanner intent="warning" className={styles.panelState}>
          <PushFeedbackBody>
            {pushErrorText(error, 'Не удалось загрузить канонический балл')}
            <PushButton appearance="transparent" onClick={onRetry}>Повторить</PushButton>
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {!loading && !error && points.length === 0 && (
        <div className={styles.panelState}>Нет измерений канонического балла за выбранный период.</div>
      )}
      {!loading && !error && points.length > 0 && (
        <>
          <div className={styles.canonicalChart} role="img" aria-label={summary}>
            <ResponsiveContainer
              key={`${granularity}:${points.at(0)?.timestamp ?? ''}:${points.at(-1)?.timestamp ?? ''}:${points.length}`}
              width="100%"
              height="100%"
              minWidth={1}
              minHeight={240}
              initialDimension={{ width: 720, height: 300 }}
            >
              <LineChart data={points} margin={CHART_MARGIN}>
                <CartesianGrid stroke="hsl(var(--border-subtle))" vertical={false} />
                <XAxis
                  dataKey="label"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickMargin={8}
                  minTickGap={32}
                  interval="preserveStartEnd"
                />
                <YAxis
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickMargin={8}
                  width={38}
                  domain={[0, domainMax]}
                />
                <Tooltip
                  labelFormatter={label => `Интервал: ${String(label)}`}
                  formatter={(value: number, name: string) => [
                    formatNumber(value),
                    name === 'movingAverage' ? 'Скользящее среднее' : 'Фактический балл',
                  ]}
                />
                {target != null && (
                  <ReferenceLine y={target} stroke="hsl(var(--success))" strokeDasharray="4 5" />
                )}
                {warning != null && (
                  <ReferenceLine y={warning} stroke="hsl(var(--warning))" strokeDasharray="3 5" />
                )}
                {critical != null && (
                  <ReferenceLine y={critical} stroke="hsl(var(--destructive))" strokeDasharray="3 5" />
                )}
                <Line
                  type="linear"
                  dataKey="value"
                  stroke="hsl(var(--primary))"
                  strokeWidth={2}
                  dot={points.length <= 14 ? { r: 2.5, strokeWidth: 0 } : false}
                  activeDot={{ r: 4 }}
                  connectNulls
                  isAnimationActive={false}
                />
                <Line
                  type="linear"
                  dataKey="movingAverage"
                  stroke="hsl(var(--success))"
                  strokeWidth={2}
                  strokeDasharray="5 4"
                  dot={false}
                  activeDot={{ r: 4 }}
                  connectNulls
                  isAnimationActive={false}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
          <div className={styles.chartLegend} aria-label="Легенда канонического балла">
            <span data-series="actual"><i />Фактический балл</span>
            <span data-series="average"><i />Скользящее среднее</span>
            {target != null && <span data-series="target"><i />Цель {formatNumber(target)}</span>}
            {warning != null && <span data-series="warning"><i />Порог внимания {formatNumber(warning)}</span>}
            {critical != null && <span data-series="critical"><i />Критический порог {formatNumber(critical)}</span>}
          </div>
          <table className={styles.visuallyHidden}>
            <caption>Данные графика канонического балла в обзоре</caption>
            <thead><tr><th>Интервал</th><th>Балл</th><th>Среднее</th><th>Измерения</th></tr></thead>
            <tbody>
              {points.map(point => (
                <tr key={point.timestamp}>
                  <th>{point.label}</th>
                  <td>{formatNumber(point.value)}</td>
                  <td>{formatNumber(point.movingAverage)}</td>
                  <td>{formatNumber(point.sampleCount, 0)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </section>
  );
};

const SemanticTrendPanel: React.FC<{
  dashboard: PushOperationalDashboardResponse;
  granularity: CanonicalGranularity;
  usageTrend?: SemanticUsageTrendPointDto[];
}> = ({ dashboard, granularity, usageTrend }) => {
  const points = useMemo(
    () => semanticPoints(dashboard, granularity, usageTrend),
    [dashboard, granularity, usageTrend],
  );
  const { calls, tokens, errorRate } = semanticTotals(dashboard, points);
  const hasTotals = calls != null || tokens != null || errorRate != null;
  const errorLabel = errorRate == null ? 'Нет данных' : `${formatNumber(errorRate * 100)}%`;
  const summary = points.length > 0
    ? `Нагрузка семантической проверки. За период: ${formatNumber(calls, 0)} обращений, ${tokens == null ? 'Нет данных' : formatCompactTableNumber(tokens)} токенов, ошибки ${errorLabel}. ${russianCount(points.length, ['точка', 'точки', 'точек'])} на графике.`
    : 'Нагрузка семантической проверки. За выбранный период нет временного ряда обращений и токенов.';

  return (
    <section className={styles.semanticPanel} aria-labelledby="push-overview-semantic-title">
      <header className={`${styles.panelHeader} ${styles.graphHeader}`}>
        <div>
          <h2 id="push-overview-semantic-title">Нагрузка семантической проверки</h2>
          <code>{SEMANTIC_AGENT}</code>
        </div>
        {hasTotals && (
          <dl className={styles.metricSummary} aria-label="Сводка семантической проверки">
            <div><dt>Обращения</dt><dd>{formatNumber(calls, 0)}</dd></div>
            <div>
              <dt>Токены</dt>
              <dd title={tokens == null ? undefined : `Токены: ${formatCompactTableNumber(tokens)}`}>
                {tokens == null ? 'Нет данных' : formatCompactTableNumber(tokens)}
              </dd>
            </div>
            <div><dt>Ошибки</dt><dd>{errorLabel}</dd></div>
          </dl>
        )}
      </header>

      {points.length === 0 ? (
        <div className={styles.panelState}>
          Нет проектного временного ряда обращений и токенов за выбранный период.
        </div>
      ) : (
        <>
          <div className={styles.semanticChart} role="img" aria-label={summary}>
            <ResponsiveContainer
              key={`${granularity}:${points.at(0)?.timestamp ?? ''}:${points.at(-1)?.timestamp ?? ''}:${points.length}`}
              width="100%"
              height="100%"
              minWidth={1}
              minHeight={220}
              initialDimension={{ width: 960, height: 260 }}
            >
              <LineChart data={points} margin={CHART_MARGIN}>
                <CartesianGrid stroke="hsl(var(--border-subtle))" vertical={false} />
                <XAxis
                  dataKey="label"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickMargin={8}
                  minTickGap={32}
                  interval="preserveStartEnd"
                />
                <YAxis
                  yAxisId="calls"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickFormatter={(value: number) => formatCompactNumber(value)}
                  tickMargin={8}
                  width={42}
                  allowDecimals={false}
                  domain={[0, (dataMax: number) => Math.max(1, Math.ceil(dataMax * 1.1))]}
                />
                <YAxis
                  yAxisId="tokens"
                  orientation="right"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 11, fill: 'hsl(var(--muted-foreground))' }}
                  tickFormatter={(value: number) => formatCompactTableNumber(value)}
                  tickMargin={8}
                  width={50}
                  allowDecimals={false}
                  domain={[0, (dataMax: number) => Math.max(1, Math.ceil(dataMax * 1.1))]}
                />
                <Tooltip
                  labelFormatter={label => `Интервал: ${String(label)}`}
                  formatter={(value: number, name: string) => [
                    name === 'tokens'
                      ? formatCompactTableNumber(value)
                      : formatNumber(value, 0),
                    name === 'tokens' ? 'Токены' : 'Обращения',
                  ]}
                />
                <Line
                  yAxisId="calls"
                  type="linear"
                  dataKey="calls"
                  stroke="hsl(var(--primary))"
                  strokeWidth={2}
                  dot={points.length <= 14 ? {
                    r: 3,
                    fill: 'hsl(var(--primary))',
                    strokeWidth: 0,
                  } : false}
                  activeDot={{ r: 4 }}
                  connectNulls
                  isAnimationActive={false}
                />
                <Line
                  yAxisId="tokens"
                  type="linear"
                  dataKey="tokens"
                  stroke="hsl(var(--success))"
                  strokeWidth={2}
                  strokeDasharray="5 4"
                  dot={points.length <= 14 ? {
                    r: 3,
                    fill: 'hsl(var(--success))',
                    strokeWidth: 0,
                  } : false}
                  activeDot={{ r: 4 }}
                  connectNulls
                  isAnimationActive={false}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
          <div className={styles.chartLegend} aria-label="Легенда нагрузки семантической проверки">
            <span data-series="calls"><i />Обращения · левая шкала</span>
            <span data-series="tokens"><i />Токены · правая шкала</span>
          </div>
          <table className={styles.visuallyHidden}>
            <caption>Данные графика нагрузки семантической проверки</caption>
            <thead><tr><th>Интервал</th><th>Обращения</th><th>Токены</th></tr></thead>
            <tbody>
              {points.map(point => (
                <tr key={point.timestamp}>
                  <th>{point.label}</th>
                  <td>{formatNumber(point.calls, 0)}</td>
                  <td>{point.tokens == null
                    ? 'Нет данных'
                    : formatCompactTableNumber(point.tokens)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </section>
  );
};

const ReadinessMatrix: React.FC<{
  dashboard: PushOperationalDashboardResponse;
  summary: PushOperationalSummaryModel;
}> = ({ dashboard, summary }) => {
  const groupKeys = useMemo(
    () => new Set(summary.orderedGroups.map(group => group.groupKey)),
    [summary.orderedGroups],
  );
  const [openGroupKeys, setOpenGroupKeys] = useState<Set<string>>(() => new Set());
  const allGroupsOpen = summary.orderedGroups.length > 0
    && summary.orderedGroups.every(group => openGroupKeys.has(group.groupKey));

  const revealGroup = useCallback((groupKey: string) => {
    setOpenGroupKeys((current) => {
      if (current.has(groupKey)) return current;
      const next = new Set(current);
      next.add(groupKey);
      return next;
    });
    globalThis.requestAnimationFrame(() => {
      const groupSummary = document.getElementById(`push-ops-${groupKey}`);
      if (typeof groupSummary?.scrollIntoView === 'function') {
        groupSummary.scrollIntoView({ behavior: 'smooth', block: 'start' });
      }
      groupSummary?.focus({ preventScroll: true });
    });
  }, []);

  const revealGroupFromHash = useCallback(() => {
    const match = globalThis.location.hash.match(/^#push-ops-([A-Z0-9_]+)$/);
    const groupKey = match?.[1];
    if (!groupKey || !groupKeys.has(groupKey)) return;
    revealGroup(groupKey);
  }, [groupKeys, revealGroup]);

  useEffect(() => {
    const handleMetricLinkClick = (event: MouseEvent) => {
      if (
        event.button !== 0
        || event.metaKey
        || event.ctrlKey
        || event.shiftKey
        || event.altKey
        || !(event.target instanceof Element)
      ) return;
      const link = event.target.closest<HTMLAnchorElement>('a[href]');
      if (!link) return;
      const target = new URL(link.href, globalThis.location.href);
      if (
        target.pathname !== globalThis.location.pathname
        || target.search !== globalThis.location.search
        || target.hash !== globalThis.location.hash
      ) return;
      const match = target.hash.match(/^#push-ops-([A-Z0-9_]+)$/);
      const groupKey = match?.[1];
      if (groupKey && groupKeys.has(groupKey)) revealGroup(groupKey);
    };

    revealGroupFromHash();
    globalThis.addEventListener('hashchange', revealGroupFromHash);
    document.addEventListener('click', handleMetricLinkClick);
    return () => {
      globalThis.removeEventListener('hashchange', revealGroupFromHash);
      document.removeEventListener('click', handleMetricLinkClick);
    };
  }, [groupKeys, revealGroup, revealGroupFromHash]);

  const toggleAllGroups = () => {
    setOpenGroupKeys(allGroupsOpen
      ? new Set()
      : new Set(summary.orderedGroups.map(group => group.groupKey)));
  };

  return (
    <section className={styles.readinessPanel} aria-labelledby="push-overview-readiness-title">
      <header className={styles.panelHeader}>
        <div>
          <InfoTooltip
            id={READINESS_TECHNICAL_TOOLTIP_ID}
            content={<OperationalTechnicalTooltipContent dashboard={dashboard} />}
            contentClassName={styles.readinessTooltipSurface}
          >
            <h2
              id="push-overview-readiness-title"
              className={styles.readinessTitleHint}
              tabIndex={0}
              aria-describedby={READINESS_TECHNICAL_TOOLTIP_ID}
            >
              Операционная готовность
            </h2>
          </InfoTooltip>
        </div>
        <PushButton
          type="button"
          appearance="transparent"
          className={styles.readinessToggleAll}
          icon={allGroupsOpen
            ? <EyeOff aria-hidden="true" />
            : <Eye aria-hidden="true" />}
          onClick={toggleAllGroups}
          aria-expanded={allGroupsOpen}
          aria-label={allGroupsOpen
            ? 'Скрыть все группы операционной готовности'
            : 'Показать все группы операционной готовности'}
        >
          <span>{allGroupsOpen ? 'Скрыть всё' : 'Показать всё'}</span>
        </PushButton>
      </header>
      <div className={styles.readinessHeader} aria-hidden="true">
        <span>Группа метрик</span><span>Статус</span><span>Покрытие</span>
      </div>
      <ol className={styles.readinessList}>
        {summary.orderedGroups.map((group) => {
          const status = statusPresentation(group.status);
          const coverage = groupCoverage(group);
          const groupLabel = pushOperationalGroupLabel(group.groupKey, group.label);
          return (
            <li key={group.groupKey}>
              <details
                className={styles.readinessGroup}
                data-tone={status.tone}
                open={openGroupKeys.has(group.groupKey)}
                onToggle={(event) => {
                  const isOpen = event.currentTarget.open;
                  setOpenGroupKeys((current) => {
                    const isTrackedAsOpen = current.has(group.groupKey);
                    if (isTrackedAsOpen === isOpen) return current;
                    const next = new Set(current);
                    if (isOpen) next.add(group.groupKey);
                    else next.delete(group.groupKey);
                    return next;
                  });
                }}
              >
                <summary id={`push-ops-${group.groupKey}`}>
                  <span className={styles.readinessGroupName}>
                    <span>{groupLabel}</span>
                  </span>
                  <span className={styles.statusText} data-tone={status.tone}>
                    <i aria-hidden="true" />{status.label}
                  </span>
                  <span className={styles.coverage}>
                    <meter
                      min={0}
                      max={100}
                      low={40}
                      high={80}
                      optimum={100}
                      value={coverage}
                      aria-label={`Покрытие группы ${groupLabel}: ${coverage}%`}
                    >
                      {coverage}%
                    </meter>
                    <InfoTooltip
                      id={readinessCoverageTooltipId(group.groupKey)}
                      content={(
                        <ReadinessGroupTooltipContent
                          group={group}
                          groupLabel={groupLabel}
                          coverage={coverage}
                        />
                      )}
                      contentClassName={styles.readinessGroupTooltipSurface}
                      inline
                      triggerClassName={styles.coverageTooltipTrigger}
                    >
                      <span
                        className={styles.coverageValue}
                        tabIndex={0}
                        aria-label={`Покрытие группы ${groupLabel}: ${coverage}%. Подробности метрик`}
                        aria-describedby={readinessCoverageTooltipId(group.groupKey)}
                        onClick={event => event.stopPropagation()}
                        onKeyDown={(event) => {
                          if (event.key === 'Enter' || event.key === ' ') {
                            event.preventDefault();
                            event.stopPropagation();
                          }
                        }}
                      >
                        {coverage}%
                      </span>
                    </InfoTooltip>
                  </span>
                </summary>
                <OperationalDetailBody group={group} />
              </details>
            </li>
          );
        })}
      </ol>
    </section>
  );
};

const CostTrendPanel: React.FC<{
  points: TrendPointDto[];
  granularity: CanonicalGranularity;
  loading: boolean;
  error: unknown;
  emptyMessage: string;
  systemScope?: boolean;
  onRetry: () => void;
}> = ({
  points: sourcePoints,
  granularity,
  loading,
  error,
  emptyMessage,
  systemScope = false,
  onRetry,
}) => {
  const points = useMemo(
    () => costPoints(sourcePoints, granularity),
    [granularity, sourcePoints],
  );
  const currentValues = points
    .map(point => point.value)
    .filter((value): value is number => value != null);
  const firstValue = currentValues.at(0);
  const lastValue = currentValues.at(-1);
  const minimumValue = currentValues.length > 0 ? Math.min(...currentValues) : null;
  const maximumValue = currentValues.length > 0 ? Math.max(...currentValues) : null;
  const direction = firstValue != null && lastValue != null
    ? lastValue > firstValue
      ? 'выросла'
      : lastValue < firstValue
        ? 'снизилась'
        : 'не изменилась'
    : null;
  const summary = firstValue == null || lastValue == null
    ? 'В текущем периоде нет значений стоимости.'
    : `Стоимость ${direction}: с ${formatCurrency(firstValue)} до ${formatCurrency(lastValue)}. `
      + `Минимум ${formatCurrency(minimumValue ?? firstValue)}, `
      + `максимум ${formatCurrency(maximumValue ?? lastValue)}.`;
  const detailSummary = firstValue == null || lastValue == null
    ? summary
    : `Значения: с ${formatDetailCurrency(firstValue)} до ${formatDetailCurrency(lastValue)}. `
      + `Минимум ${formatDetailCurrency(minimumValue ?? firstValue)}, `
      + `максимум ${formatDetailCurrency(maximumValue ?? lastValue)}.`;

  return (
    <article className={styles.metricChartPanel}>
      <header className={`${styles.metricChartHeader} ${styles.graphHeader}`}>
        <div>
          <h2>Стоимость</h2>
          <p>{systemScope ? 'Системный' : 'Проектный'} AgentOps-срез · USD</p>
        </div>
      </header>
      {loading && points.length === 0 && (
        <div className={styles.metricChartState} aria-busy="true">
          <PushSpinner size="tiny" label="Загружаем стоимость…" />
        </div>
      )}
      {!loading && error && points.length === 0 && (
        <div className={styles.metricChartState} data-tone="error">
          <p>{pushErrorText(error, 'Не удалось загрузить проектный ряд стоимости')}</p>
          <PushButton appearance="subtle" onClick={onRetry}>Повторить</PushButton>
        </div>
      )}
      {!loading && !error && points.length === 0 && (
        <div className={styles.metricChartState}>
          <p>{emptyMessage}</p>
          <small>Нулевые значения не подставляются.</small>
        </div>
      )}
      {points.length > 0 && (
        <>
          <p className={styles.metricChartSummary} title={detailSummary}>{summary}</p>
          <div
            className={styles.metricChartCanvas}
            role="img"
            aria-label={`Линейный график стоимости. ${summary}`}
          >
            <ResponsiveContainer
              key={`${granularity}:${points.at(0)?.timestamp ?? ''}:${points.at(-1)?.timestamp ?? ''}:${points.length}`}
              width="100%"
              height="100%"
              minWidth={1}
              minHeight={146}
              initialDimension={{ width: 560, height: 164 }}
            >
              <LineChart data={points} margin={CHART_MARGIN}>
                <CartesianGrid stroke="hsl(var(--border-subtle))" vertical={false} />
                <XAxis
                  dataKey="label"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 10, fill: 'hsl(var(--muted-foreground))' }}
                  tickMargin={8}
                  minTickGap={20}
                />
                <YAxis
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 10, fill: 'hsl(var(--muted-foreground))' }}
                  tickFormatter={formatCurrencyTick}
                  tickMargin={6}
                  width={50}
                />
                <Tooltip
                  labelFormatter={label => `Период: ${String(label)}`}
                  formatter={(value: number, name: string) => [
                    formatCurrency(value),
                    name === 'compareValue' ? 'Предыдущий период' : 'Текущий период',
                  ]}
                />
                <Line
                  type="linear"
                  dataKey="value"
                  stroke="hsl(var(--primary))"
                  strokeWidth={2}
                  dot={points.length <= 14 ? { r: 2.5, strokeWidth: 0 } : false}
                  connectNulls
                  isAnimationActive={false}
                />
                <Line
                  type="linear"
                  dataKey="compareValue"
                  stroke="hsl(var(--success))"
                  strokeWidth={2}
                  strokeDasharray="5 4"
                  dot={false}
                  connectNulls
                  isAnimationActive={false}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
          <div className={styles.metricChartLegend} aria-hidden="true">
            <span><i data-series="cost" />Текущий период</span>
            <span><i data-series="compare" />Предыдущий период</span>
          </div>
          <table className={styles.visuallyHidden} aria-label="Данные графика стоимости">
            <thead><tr><th>Период</th><th>Стоимость</th><th>Предыдущий период</th></tr></thead>
            <tbody>
              {points.map(point => (
                <tr key={point.timestamp}>
                  <th>{point.label}</th>
                  <td>{point.value == null ? 'Нет данных' : formatCurrency(point.value)}</td>
                  <td>{point.compareValue == null ? 'Нет данных' : formatCurrency(point.compareValue)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </article>
  );
};

const DurationChartPanel: React.FC<{
  dashboard?: PushOperationalDashboardResponse;
  points: TrendPointDto[];
  granularity: CanonicalGranularity;
  loading: boolean;
  error: unknown;
  onRetry: () => void;
}> = ({ dashboard, points: sourcePoints, granularity, loading, error, onRetry }) => {
  const scopeLabel = dashboard ? 'проектный' : 'системный';
  const trendPoints = useMemo(
    () => latencyPoints(sourcePoints, granularity),
    [granularity, sourcePoints],
  );
  const latencyGroup = dashboard?.groups.find(group => group.groupKey === 'LATENCY');
  const percentile = (metricKey: string, category: 'P50' | 'P95'): number | null => {
    const point = observationFor(latencyGroup, metricKey, category);
    return point?.status === 'AVAILABLE' ? finiteNumber(point.value) : null;
  };
  const stagePoints: DurationPoint[] = [
    {
      stage: 'Запуск',
      p50: percentile('run_duration', 'P50'),
      p95: percentile('run_duration', 'P95'),
    },
    {
      stage: 'Проверка строки',
      p50: percentile('row_evaluation_duration', 'P50'),
      p95: percentile('row_evaluation_duration', 'P95'),
    },
  ].filter(point => point.p50 != null || point.p95 != null);
  const usesTimeSeries = trendPoints.length > 0;
  const points = usesTimeSeries
    ? trendPoints.map(point => ({
        key: point.timestamp,
        label: point.label,
        value: point.value,
        p95: point.p95,
      }))
    : granularity === 'day'
      ? stagePoints.map(point => ({
          key: point.stage,
          label: point.stage,
          value: point.p50,
          p95: point.p95,
        }))
      : [];
  const primaryValues = points.map(point => point.value).filter(
    (value): value is number => value != null,
  );
  const p95Values = points.map(point => point.p95).filter(
    (value): value is number => value != null,
  );
  const stageSummary = stagePoints.map((point) => {
    const percentiles = [
      point.p50 == null ? null : `P50 ${formatNumber(point.p50)} с`,
      point.p95 == null ? null : `P95 ${formatNumber(point.p95)} с`,
    ].filter((value): value is string => value != null);
    return `${point.stage}: ${percentiles.join(', ')}`;
  }).join('. ');
  const firstValue = primaryValues.at(0);
  const lastValue = primaryValues.at(-1);
  const direction = firstValue != null && lastValue != null
    ? lastValue > firstValue
      ? 'выросло'
      : lastValue < firstValue
        ? 'снизилось'
        : 'не изменилось'
    : null;
  const trendSummary = firstValue != null && lastValue != null
    ? `Среднее время выполнения ${direction}: с ${formatNumber(firstValue, 2)} с `
      + `до ${formatNumber(lastValue, 2)} с.`
      + (p95Values.length > 0
        ? ` Максимум с учётом P95 — ${formatNumber(Math.max(...p95Values), 2)} с.`
        : '')
    : p95Values.length > 0
      ? `Среднее время выполнения недоступно. Максимум P95 — ${formatNumber(Math.max(...p95Values), 2)} с.`
      : 'В текущем периоде нет значений времени выполнения.';
  const summary = usesTimeSeries
    ? trendSummary
    : stageSummary
      ? `${stageSummary}.`
        + (p95Values.length > 0
          ? ` Максимум P95 — ${formatNumber(Math.max(...p95Values))} с.`
          : '')
      : 'В текущем периоде нет значений времени выполнения.';

  return (
    <article className={styles.metricChartPanel}>
      <header className={`${styles.metricChartHeader} ${styles.graphHeader}`}>
        <div>
          <h2>Время выполнения</h2>
          <p>{usesTimeSeries
            ? `Среднее значение и P95 · ${scopeLabel} AgentOps-срез`
            : dashboard
              ? 'P50 и P95 · проектный Push Quality-срез'
              : 'Среднее значение и P95 · системный AgentOps-срез'}</p>
        </div>
      </header>
      {loading && points.length === 0 && (
        <div className={styles.metricChartState} aria-busy="true">
          <PushSpinner size="tiny" label="Загружаем время выполнения…" />
        </div>
      )}
      {!loading && error && points.length === 0 && (
        <div className={styles.metricChartState} data-tone="error">
          <p>{pushErrorText(
            error,
            `Не удалось загрузить ${scopeLabel} ряд времени выполнения`,
          )}</p>
          <PushButton appearance="subtle" onClick={onRetry}>Повторить</PushButton>
        </div>
      )}
      {!loading && !error && points.length === 0 && (
        <div className={styles.metricChartState}>
          <p>Нет {scopeLabel === 'проектный' ? 'проектных' : 'системных'} наблюдений P50/P95 за выбранный период.</p>
          <small>Нулевые значения не подставляются.</small>
        </div>
      )}
      {points.length > 0 && (
        <>
          <p className={styles.metricChartSummary}>{summary}</p>
          <div
            className={styles.metricChartCanvas}
            role="img"
            aria-label={`Линейный график времени выполнения. ${summary}`}
          >
            <ResponsiveContainer
              key={`${granularity}:${usesTimeSeries ? 'trend' : 'stages'}:${points.at(0)?.key ?? ''}:${points.at(-1)?.key ?? ''}:${points.length}`}
              width="100%"
              height="100%"
              minWidth={1}
              minHeight={146}
              initialDimension={{ width: 560, height: 164 }}
            >
              <LineChart data={points} margin={CHART_MARGIN}>
                <CartesianGrid stroke="hsl(var(--border-subtle))" vertical={false} />
                <XAxis
                  dataKey="label"
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 10, fill: 'hsl(var(--muted-foreground))' }}
                  tickMargin={8}
                  minTickGap={20}
                />
                <YAxis
                  axisLine={false}
                  tickLine={false}
                  tick={{ fontSize: 10, fill: 'hsl(var(--muted-foreground))' }}
                  tickFormatter={value => `${formatNumber(Number(value), 0)} с`}
                  tickMargin={6}
                  width={46}
                  domain={[0, 'auto']}
                />
                <Tooltip
                  labelFormatter={label => `${usesTimeSeries ? 'Период' : 'Этап'}: ${String(label)}`}
                  formatter={(value: number, name: string) => [
                    `${formatNumber(value)} с`,
                    name === 'p95' ? 'P95' : usesTimeSeries ? 'Среднее время' : 'P50',
                  ]}
                />
                <Line
                  type="linear"
                  dataKey="value"
                  stroke="hsl(var(--primary))"
                  strokeWidth={2}
                  dot={points.length <= 14 ? { r: 2.5, strokeWidth: 0 } : false}
                  connectNulls
                  isAnimationActive={false}
                />
                <Line
                  type="linear"
                  dataKey="p95"
                  stroke="hsl(var(--success))"
                  strokeWidth={2}
                  strokeDasharray="5 4"
                  dot={points.length <= 14 ? {
                    r: 2.5,
                    fill: 'hsl(var(--card))',
                    stroke: 'hsl(var(--success))',
                    strokeWidth: 1.5,
                  } : false}
                  connectNulls
                  isAnimationActive={false}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
          <div className={styles.metricChartLegend} aria-hidden="true">
            <span><i data-series="p50" />{usesTimeSeries ? 'Среднее время' : 'P50'}</span>
            <span><i data-series="p95" />P95</span>
          </div>
          <table className={styles.visuallyHidden} aria-label="Данные графика времени выполнения">
            <thead><tr>
              <th>{usesTimeSeries ? 'Период' : 'Этап'}</th>
              <th>{usesTimeSeries ? 'Среднее время' : 'P50'}</th>
              <th>P95</th>
            </tr></thead>
            <tbody>
              {points.map(point => (
                <tr key={point.key}>
                  <th>{point.label}</th>
                  <td>{point.value == null ? 'Нет данных' : `${formatNumber(point.value)} с`}</td>
                  <td>{point.p95 == null ? 'Нет данных' : `${formatNumber(point.p95)} с`}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </article>
  );
};

const OperationalCharts: React.FC<{
  dashboard: PushOperationalDashboardResponse;
  costTrend: TrendPointDto[];
  latencyTrend: TrendPointDto[];
  granularity: CanonicalGranularity;
  loading: boolean;
  error: unknown;
  onRetry: () => void;
}> = ({ dashboard, costTrend, latencyTrend, granularity, loading, error, onRetry }) => {
  const costObservation = dashboard.groups
    .find(group => group.groupKey === 'LLM')
    ?.observations.find(observation => (
      observation.metricKey === 'llm_cost_units_total'
      || observation.metricKey === 'llm_cost_minor_units'
    ));
  const emptyCostMessage = costObservation?.reasonCode
    ? pushReasonLabel(costObservation.reasonCode)
    : 'Нет проектных данных по стоимости за выбранный период.';

  return (
    <section className={styles.metricCharts} aria-label="Стоимость и время выполнения">
      <CostTrendPanel
        points={costTrend}
        granularity={granularity}
        loading={loading}
        error={error}
        emptyMessage={emptyCostMessage}
        onRetry={onRetry}
      />
      <DurationChartPanel
        dashboard={dashboard}
        points={latencyTrend}
        granularity={granularity}
        loading={loading}
        error={error}
        onRetry={onRetry}
      />
    </section>
  );
};

type SystemScopeMetric = {
  label: string;
  value: string;
  exactValue?: string;
  detail?: string | null;
};

const SystemScopePanel: React.FC<{
  metrics: SystemScopeMetric[];
  loading: boolean;
}> = ({ metrics, loading }) => (
  <section
    className={`${styles.readinessPanel} ${styles.systemScopePanel}`}
    aria-labelledby="push-overview-system-scope-title"
  >
    <header className={styles.panelHeader}>
      <div>
        <h2 id="push-overview-system-scope-title">Срез по всей системе</h2>
      </div>
      {loading && <PushSpinner size="tiny" aria-label="Обновляем системные показатели" />}
    </header>
    <div className={styles.systemScopeHeader} aria-hidden="true">
      <span>Показатель</span><span>Значение</span>
    </div>
    <dl className={styles.systemScopeList}>
      {metrics.map(metric => (
        <div key={metric.label}>
          <dt>
            <span>{metric.label}</span>
            {metric.detail && <small>{metric.detail}</small>}
          </dt>
          <dd title={metric.exactValue}>{metric.value}</dd>
        </div>
      ))}
    </dl>
  </section>
);

const OverviewKpiBand: React.FC<{
  kpis: KpiCardDto[];
  loading: boolean;
  error: unknown;
  comparisonMode: ComparisonMode;
  onRetry: () => void;
}> = ({ kpis, loading, error, comparisonMode, onRetry }) => {
  const kpisByKey = new Map(kpis.map(kpi => [kpi.key, kpi]));
  const hasData = kpis.length > 0;
  const hasComparableKpi = OVERVIEW_KPI_DEFINITIONS.some(definition => (
    Number.isFinite(kpisByKey.get(definition.key)?.deltaPercent)
  ));
  const comparisonUnavailable = comparisonMode === 'prevPeriod'
    && hasData
    && !loading
    && !error
    && !hasComparableKpi;

  return (
    <section
      className={styles.kpiPanel}
      aria-label="Ключевые показатели"
      aria-busy={loading}
    >
      {(loading || (error && !hasData)) && (
        <div className={styles.kpiPanelStatus}>
          {loading && <PushSpinner size="tiny" aria-label="Обновляем ключевые показатели" />}
          {error && !hasData && (
            <PushButton appearance="transparent" size="small" onClick={onRetry}>
              Повторить
            </PushButton>
          )}
        </div>
      )}
      {comparisonUnavailable && (
        <p className={styles.kpiComparisonNotice} role="status">
          Для предыдущего периода нет данных, поэтому динамика пока не рассчитана.
        </p>
      )}
      <dl className={styles.kpiGrid}>
        {OVERVIEW_KPI_DEFINITIONS.map((definition) => {
          const kpi = kpisByKey.get(definition.key);
          const secondary = overviewKpiSecondary(kpi);
          const delta = overviewKpiDelta(
            definition,
            kpi,
            comparisonMode,
            loading,
            error,
          );
          return (
            <div
              className={styles.kpiItem}
              data-kpi-key={definition.key}
              data-state={kpi ? 'value' : loading ? 'loading' : error ? 'error' : 'empty'}
              key={definition.key}
            >
              <dt>{definition.label}</dt>
              <dd title={overviewKpiExactValue(kpi)}>{overviewKpiValue(kpi)}</dd>
              {(delta || secondary) && (
                <div className={styles.kpiItemFooter}>
                  {delta && (
                    <span
                      className={styles.kpiDelta}
                      data-kpi-comparison
                      data-tone={delta.tone}
                      title={delta.text}
                    >
                      {delta.text}
                    </span>
                  )}
                  {secondary && (
                    <span className={styles.kpiSecondary} title={secondary}>
                      {secondary}
                    </span>
                  )}
                </div>
              )}
            </div>
          );
        })}
      </dl>
    </section>
  );
};

export const PushOperationsOverviewWorkspace: React.FC = () => {
  useCspStyleAttributeBridge(
    '[data-push-operations-overview]',
    '#recharts_measurement_span',
  );
  const { pathname, search, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const requestedAllProjects = useMemo(
    () => new URLSearchParams(search).get('scope') === 'all',
    [search],
  );
  const requestedWindowDays = useMemo(() => windowDaysFromSearch(search), [search]);
  const requestedCanonicalGranularity = useMemo(
    () => canonicalGranularityFromSearch(search),
    [search],
  );
  const requestedComparisonMode = useMemo(() => comparisonModeFromSearch(search), [search]);
  const requestedModelName = useMemo(() => modelNameFromSearch(search), [search]);
  const [projectId, setProjectId] = useState(
    requestedAllProjects ? '' : requestedProjectId || storedProjectId || '',
  );
  const [windowDays, setWindowDays] = useState<WindowDays>(requestedWindowDays);
  const [canonicalGranularity, setCanonicalGranularity] = useState<CanonicalGranularity>(
    requestedCanonicalGranularity,
  );
  const [comparisonMode, setComparisonMode] = useState<ComparisonMode>(requestedComparisonMode);
  const [modelName, setModelName] = useState(requestedModelName);
  const [windowTo, setWindowTo] = useState(() => (
    getPreparedPushQualityWindowTo('overview', pathname, search)
  ));
  const projectEconomicsGranularity = projectEconomicsGranularityFor(canonicalGranularity);

  const dateWindow = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - windowDays);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowDays, windowTo]);
  const compareWindow = useMemo(() => {
    const duration = Date.parse(dateWindow.to) - Date.parse(dateWindow.from);
    const to = new Date(dateWindow.from);
    return {
      from: new Date(to.getTime() - duration).toISOString(),
      to: to.toISOString(),
    };
  }, [dateWindow.from, dateWindow.to]);

  const replaceFilters = useCallback((
    nextProjectId: string,
    nextWindowDays: WindowDays,
    nextCanonicalGranularity: CanonicalGranularity,
    nextComparisonMode: ComparisonMode,
    nextModelName: string,
  ) => {
    const params = new URLSearchParams(search);
    if (nextProjectId) {
      params.set('projectId', nextProjectId);
      params.delete('scope');
    } else {
      params.delete('projectId');
      if (requestedAllProjects) params.set('scope', 'all');
      else params.delete('scope');
    }
    params.set('windowDays', String(nextWindowDays));
    params.set('compare', nextComparisonMode);
    params.set('granularity', nextCanonicalGranularity);
    if (nextModelName.trim()) params.set('model', nextModelName.trim());
    else params.delete('model');
    replace(`${pathname}?${params.toString()}${globalThis.location.hash}`);
  }, [pathname, replace, requestedAllProjects, search]);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });
  const modelSettings = useQuery({
    queryKey: ['systemSettings'],
    queryFn: getSystemSettings,
  });
  const dashboard = useQuery({
    queryKey: pushQualityKeys.operationalDashboard(projectId, dateWindow.from, dateWindow.to),
    queryFn: () => getPushOperationalDashboard(projectId, dateWindow.from, dateWindow.to),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const metricsScopeKey = requestedAllProjects ? 'all-projects' : projectId;
  const loadCanonicalRisk = (nextModelName: string) => (
    agentOpsGovernanceMetricRiskDashboardApi.getMetricRiskDashboard(
      'push_content_canonical_score',
      {
        ...(projectId ? { projectId } : {}),
        agentName: QUALITY_AGENT,
        start: dateWindow.from,
        end: dateWindow.to,
        ...(comparisonMode === 'prevPeriod' ? {
          compareStart: compareWindow.from,
          compareEnd: compareWindow.to,
        } : {}),
        ...(nextModelName ? { modelName: nextModelName } : {}),
        granularity: CANONICAL_GRANULARITY_CODES[canonicalGranularity],
        limit: Math.max(20, windowDays + 1),
      },
    )
  );
  const canonicalRiskAllModels = useQuery({
    queryKey: [
      'push-quality-agentops-risk',
      'push_content_canonical_score',
      metricsScopeKey,
      dateWindow.from,
      dateWindow.to,
      canonicalGranularity,
      comparisonMode,
      'all-models',
    ],
    queryFn: () => loadCanonicalRisk(''),
    enabled: Boolean(projectId || requestedAllProjects),
    ...pushIdentityQuery,
  });
  const canonicalRiskForModel = useQuery({
    queryKey: [
      'push-quality-agentops-risk',
      'push_content_canonical_score',
      metricsScopeKey,
      dateWindow.from,
      dateWindow.to,
      canonicalGranularity,
      comparisonMode,
      modelName,
    ],
    queryFn: () => loadCanonicalRisk(modelName),
    enabled: Boolean((projectId || requestedAllProjects) && modelName),
    ...pushIdentityQuery,
  });
  const canonicalRisk = modelName ? canonicalRiskForModel : canonicalRiskAllModels;

  const loadProjectEconomics = (nextModelName: string) => (
    observabilityApi.getCostPerformanceDashboard({
      start: dateWindow.from,
      end: dateWindow.to,
      ...(comparisonMode === 'prevPeriod' ? {
        compareStart: compareWindow.from,
        compareEnd: compareWindow.to,
      } : {}),
      granularity: projectEconomicsGranularity,
      ...(projectId ? { projectId } : {}),
      ...(requestedAllProjects ? { scope: 'push-quality' } : {}),
      ...(nextModelName ? { model: nextModelName } : {}),
    })
  );
  const projectEconomicsAllModels = useQuery({
    queryKey: [
      'push-quality-overview-economics',
      metricsScopeKey,
      dateWindow.from,
      dateWindow.to,
      projectEconomicsGranularity,
      comparisonMode,
      'all-models',
    ],
    queryFn: () => loadProjectEconomics(''),
    enabled: Boolean(projectId || requestedAllProjects),
    ...pushIdentityQuery,
  });
  const projectEconomicsForModel = useQuery({
    queryKey: [
      'push-quality-overview-economics',
      metricsScopeKey,
      dateWindow.from,
      dateWindow.to,
      projectEconomicsGranularity,
      comparisonMode,
      modelName,
    ],
    queryFn: () => loadProjectEconomics(modelName),
    enabled: Boolean((projectId || requestedAllProjects) && modelName),
    ...pushIdentityQuery,
  });
  const projectEconomics = modelName ? projectEconomicsForModel : projectEconomicsAllModels;
  const systemScopeMetrics = useMemo<SystemScopeMetric[]>(() => {
    const economics = projectEconomics.data;
    const kpi = (key: string) => economics?.kpis.find(item => item.key === key);
    const executions = economics?.agentGroupCost.reduce(
      (total, group) => total + group.executions,
      0,
    );
    return [
      {
        label: 'Доступные проекты',
        value: projects.data
          ? projects.data.length.toLocaleString('ru-RU')
          : '—',
        detail: 'в текущем контуре доступа',
      },
      {
        label: 'Запуски агентов',
        value: executions == null ? '—' : executions.toLocaleString('ru-RU'),
        detail: kpi('total_cost')?.secondaryValue,
      },
      {
        label: 'Успешность',
        value: kpi('success_rate')?.formattedValue ?? '—',
        detail: kpi('success_rate')?.secondaryValue,
      },
      {
        label: 'Всего токенов',
        value: overviewKpiValue(kpi('total_tokens')),
        exactValue: overviewKpiExactValue(kpi('total_tokens')),
        detail: kpi('total_tokens')?.secondaryValue,
      },
      {
        label: 'Общая стоимость',
        value: overviewKpiValue(kpi('total_cost')),
        exactValue: overviewKpiExactValue(kpi('total_cost')),
        detail: 'за выбранный период',
      },
      {
        label: 'Средняя задержка',
        value: kpi('avg_latency')?.formattedValue ?? '—',
        detail: kpi('avg_latency')?.secondaryValue,
      },
      {
        label: 'Модели в срезе',
        value: economics
          ? economics.modelComparison.length.toLocaleString('ru-RU')
          : '—',
        detail: modelName || 'все модели',
      },
    ];
  }, [modelName, projectEconomics.data, projects.data]);

  const modelOptions = useMemo(() => {
    const options = new Set<string>();
    const add = (value: string | null | undefined) => {
      const normalized = value?.trim();
      if (normalized) options.add(normalized);
    };
    canonicalRiskAllModels.data?.modelBreakdown?.forEach(row => add(row.name ?? row.code));
    canonicalRiskAllModels.data?.latestRuns.forEach(run => add(run.modelName));
    projectEconomicsAllModels.data?.modelComparison.forEach(row => add(row.modelName));
    projectEconomicsAllModels.data?.runs.forEach(run => add(run.modelName));
    LLM_MODEL_SETTING_KEYS.forEach(key => add(modelSettings.data?.[key]));
    add(modelName);
    return [...options].sort((left, right) => left.localeCompare(right, 'ru'));
  }, [
    canonicalRiskAllModels.data,
    modelName,
    modelSettings.data,
    projectEconomicsAllModels.data,
  ]);

  const displayedDashboard = dashboard.data?.projectId === projectId
    && Date.parse(dashboard.data.from) === Date.parse(dateWindow.from)
    && Date.parse(dashboard.data.to) === Date.parse(dateWindow.to)
    ? dashboard.data
    : undefined;
  const riskProjectMatches = !canonicalRisk.data?.headerMeta?.projectId
    || canonicalRisk.data.headerMeta.projectId === projectId;
  const riskGranularityMatches = !canonicalRisk.data?.headerMeta?.granularity
    || canonicalRisk.data.headerMeta.granularity
      === CANONICAL_GRANULARITY_CODES[canonicalGranularity];
  const displayedRisk = riskProjectMatches && riskGranularityMatches
    ? canonicalRisk.data
    : undefined;
  const displayedCanonicalValue = latestRiskValue(displayedRisk);
  const summary = useMemo(
    () => displayedDashboard ? buildPushOperationalSummary(displayedDashboard) : null,
    [displayedDashboard],
  );

  useEffect(() => {
    if (requestedAllProjects) {
      if (projectId) {
        setProjectId('');
        setWindowTo(new Date().toISOString());
      }
      return;
    }
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) {
      setProjectId(next);
      setWindowTo(new Date().toISOString());
    }
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      replaceFilters(next, windowDays, canonicalGranularity, comparisonMode, modelName);
    }
  }, [
    projectId,
    projects.data,
    replaceFilters,
    requestedAllProjects,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
    windowDays,
    canonicalGranularity,
    comparisonMode,
    modelName,
  ]);

  useEffect(() => {
    if (requestedWindowDays === windowDays) return;
    setWindowDays(requestedWindowDays);
    setWindowTo(new Date().toISOString());
  }, [requestedWindowDays, windowDays]);

  useEffect(() => {
    if (requestedCanonicalGranularity === canonicalGranularity) return;
    setCanonicalGranularity(requestedCanonicalGranularity);
  }, [canonicalGranularity, requestedCanonicalGranularity]);

  useEffect(() => {
    if (requestedComparisonMode === comparisonMode) return;
    setComparisonMode(requestedComparisonMode);
  }, [comparisonMode, requestedComparisonMode]);

  useEffect(() => {
    if (requestedModelName === modelName) return;
    setModelName(requestedModelName);
  }, [modelName, requestedModelName]);

  const changeProject = (next: string) => {
    setProjectId(next);
    if (next) setStoredProjectId(next);
    setWindowTo(new Date().toISOString());
    replaceFilters(next, windowDays, canonicalGranularity, comparisonMode, modelName);
  };
  const changeWindow = (next: WindowDays) => {
    setWindowDays(next);
    setWindowTo(new Date().toISOString());
    replaceFilters(projectId, next, canonicalGranularity, comparisonMode, modelName);
  };
  const changeCanonicalGranularity = (next: CanonicalGranularity) => {
    setCanonicalGranularity(next);
    replaceFilters(projectId, windowDays, next, comparisonMode, modelName);
  };
  const changeComparisonMode = (next: ComparisonMode) => {
    setComparisonMode(next);
    replaceFilters(projectId, windowDays, canonicalGranularity, next, modelName);
  };
  const changeModelName = (next: string) => {
    setModelName(next);
    replaceFilters(projectId, windowDays, canonicalGranularity, comparisonMode, next);
  };
  const refresh = () => {
    const nextWindowTo = new Date().toISOString();
    if (nextWindowTo === windowTo) {
      if (projectId) {
        void Promise.all([
          dashboard.refetch(),
          canonicalRisk.refetch(),
          projectEconomics.refetch(),
        ]);
      } else {
        void Promise.all([
          canonicalRisk.refetch(),
          projectEconomics.refetch(),
        ]);
      }
    } else {
      setWindowTo(nextWindowTo);
    }
  };

  const detailParams = new URLSearchParams();
  if (projectId) detailParams.set('projectId', projectId);
  if (requestedAllProjects) detailParams.set('scope', 'all');
  detailParams.set('windowDays', String(windowDays));
  detailParams.set('compare', comparisonMode);
  detailParams.set('granularity', canonicalGranularity);
  if (modelName) detailParams.set('model', modelName);
  const detailBase = `${pathname}?${detailParams.toString()}`;

  const riskStatus = riskPresentation(displayedRisk?.summary?.status ?? displayedRisk?.status);
  const verdictTone = requestedAllProjects
    ? riskStatus.tone === 'attention' ? 'limited' : riskStatus.tone
    : riskStatus.tone === 'attention'
      || riskStatus.tone === 'limited'
      || summary?.tone === 'attention'
      || summary?.tone === 'limited'
      ? 'limited'
      : summary?.tone === 'ready' ? 'ready' : 'empty';
  const verdictTitle = verdictTone === 'ready'
    ? 'Операционная сводка готова'
    : verdictTone === 'empty'
      ? 'Недостаточно данных для оценки'
      : 'Качество требует внимания';
  const displayedVerdictTitle = requestedAllProjects
    ? verdictTone === 'ready'
      ? 'Системная сводка готова'
      : verdictTone === 'empty'
        ? 'Недостаточно системных данных для оценки'
        : 'Качество по системе требует внимания'
    : verdictTitle;
  const partialCount = (summary?.partialGroupCount ?? 0)
    + (summary?.unavailableGroupCount ?? 0)
    + (summary?.emptyGroupCount ?? 0);
  const refreshing = dashboard.isFetching
    || canonicalRisk.isFetching
    || projectEconomics.isFetching;
  const systemExecutionCount = projectEconomics.data?.agentGroupCost.reduce(
    (total, group) => total + group.executions,
    0,
  );

  return (
    <PushQualitySectionShell
      activeSection="overview"
      title="Обзор"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div className={styles.page} data-push-operations-overview>
        <div className={styles.inner}>
          {(projectId || requestedAllProjects) && (
            <section className={styles.toolbar} aria-label="Управление обзором">
              <div className={styles.toolbarFilters}>
                <FilterField label="Период" className={styles.periodField}>
                  <FilterSelect
                    aria-label="Период"
                    value={windowDays}
                    onChange={event => changeWindow(Number(event.target.value) as WindowDays)}
                  >
                    {WINDOWS.map(days => (
                      <option key={days} value={days}>
                        {days === 90 ? 'Последние 3 месяца' : `Последние ${days} дней`}
                      </option>
                    ))}
                  </FilterSelect>
                </FilterField>
                <FilterField label="Сравнение" className={styles.comparisonField}>
                  <FilterSelect
                    aria-label="Сравнение"
                    value={comparisonMode}
                    onChange={event => changeComparisonMode(event.target.value as ComparisonMode)}
                  >
                    <option value="prevPeriod">Предыдущий период</option>
                    <option value="none">Без сравнения</option>
                  </FilterSelect>
                </FilterField>
                <FilterField label="Шаг" className={styles.stepField}>
                  <FilterSelect
                    aria-label="Шаг"
                    title={`Шаг временных рядов: ${GRANULARITY_LABELS[canonicalGranularity]}`}
                    value={canonicalGranularity}
                    onChange={event => changeCanonicalGranularity(
                      event.target.value as CanonicalGranularity,
                    )}
                  >
                    <option value="5m">5 минут</option>
                    <option value="15m">15 минут</option>
                    <option value="hour">1 час</option>
                    <option value="day">1 день</option>
                    <option value="week">1 неделя</option>
                  </FilterSelect>
                </FilterField>
                <FilterField label="Модель" className={styles.modelField}>
                  <FilterSelect
                    aria-label="Модель"
                    value={modelName}
                    onChange={event => changeModelName(event.target.value)}
                  >
                    <option value="">Все модели</option>
                    {modelOptions.map(option => (
                      <option key={option} value={option}>{option}</option>
                    ))}
                  </FilterSelect>
                </FilterField>
              </div>
              <div className={styles.toolbarMeta}>
                <PushButton
                  appearance="secondary"
                  className={styles.refreshButton}
                  icon={<RefreshCw />}
                  aria-busy={refreshing}
                  aria-label={refreshing ? 'Обновление данных' : 'Обновить данные'}
                  title={refreshing ? 'Обновление данных' : 'Обновить данные'}
                  disabled={refreshing}
                  onClick={refresh}
                />
              </div>
            </section>
          )}

          {!projectId && !requestedAllProjects && projects.isFetching && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Загружаем список проектов…" />
            </div>
          )}
          {!projectId && !requestedAllProjects && projects.isError && (
            <PushFeedbackBanner intent="error" className={styles.pageState}>
              <PushFeedbackBody>
                {pushErrorText(projects.error, 'Не удалось загрузить список проектов')}
                <PushButton appearance="transparent" onClick={() => void projects.refetch()}>Повторить</PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {!projectId && !requestedAllProjects
            && projects.isSuccess && projects.data.length === 0 && (
            <PushFeedbackBanner intent="info" className={styles.pageState}>
              <PushFeedbackBody>Проектов для push-аудита пока нет.</PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && dashboard.isFetching && !displayedDashboard && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Собираем операционный обзор…" />
            </div>
          )}
          {projectId && dashboard.isError && (
            <PushFeedbackBanner
              intent={displayedDashboard ? 'warning' : 'error'}
              className={styles.pageState}
            >
              <PushFeedbackBody>
                {displayedDashboard
                  ? PUSH_STALE_DATA_MESSAGE
                  : `${pushErrorText(dashboard.error, 'Не удалось загрузить операционный обзор')} Период: ${formatOperationalDate(dateWindow.from)} — ${formatOperationalDate(dateWindow.to)}.`}
                <PushButton appearance="transparent" onClick={() => void dashboard.refetch()}>Повторить</PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}

          {requestedAllProjects && (
            <>
              <section
                className={styles.verdictBand}
                data-tone={verdictTone === 'empty' ? 'limited' : verdictTone}
                data-scope="all-projects"
                aria-labelledby="push-overview-system-verdict-title"
              >
                <StatusIcon tone={verdictTone} />
                <div className={styles.verdictCopy}>
                  <h2 id="push-overview-system-verdict-title">
                    {displayedVerdictTitle}
                  </h2>
                  <p>
                    Файлы и метрики агрегированы по всем доступным проектам
                    {' '}за выбранный период.
                  </p>
                </div>
                <dl className={styles.verdictMetrics}>
                  <div>
                    <dt>Канонический балл</dt>
                    <dd>{formatNumber(displayedCanonicalValue)}<span>/100</span></dd>
                  </div>
                  <div>
                    <dt>Проекты</dt>
                    <dd>{projects.data
                      ? projects.data.length.toLocaleString('ru-RU')
                      : '—'}</dd>
                  </div>
                  <div>
                    <dt>Запуски агентов</dt>
                    <dd>{formatNumber(systemExecutionCount, 0)}</dd>
                  </div>
                </dl>
              </section>

              <OverviewKpiBand
                kpis={projectEconomics.data?.kpis ?? []}
                loading={projectEconomics.isFetching}
                error={projectEconomics.error}
                comparisonMode={comparisonMode}
                onRetry={() => void projectEconomics.refetch()}
              />

              <div className={styles.cockpitGrid}>
                <CanonicalTrendPanel
                  data={displayedRisk}
                  granularity={canonicalGranularity}
                  loading={canonicalRisk.isLoading}
                  error={canonicalRisk.error}
                  onRetry={() => void canonicalRisk.refetch()}
                />
                <SystemScopePanel
                  metrics={systemScopeMetrics}
                  loading={projectEconomics.isFetching && !projectEconomics.data}
                />
              </div>

              <section
                className={styles.metricCharts}
                aria-label="Системная стоимость и время выполнения"
              >
                <CostTrendPanel
                  points={projectEconomics.data?.costTrend ?? []}
                  granularity={projectEconomicsGranularity}
                  loading={projectEconomics.isFetching && !projectEconomics.data}
                  error={projectEconomics.error}
                  emptyMessage="Нет системных данных по стоимости за выбранный период."
                  systemScope
                  onRetry={() => void projectEconomics.refetch()}
                />
                <DurationChartPanel
                  points={projectEconomics.data?.latencyTrend ?? []}
                  granularity={projectEconomicsGranularity}
                  loading={projectEconomics.isFetching && !projectEconomics.data}
                  error={projectEconomics.error}
                  onRetry={() => void projectEconomics.refetch()}
                />
              </section>
            </>
          )}

          {displayedDashboard && summary && (
            <>
              <section className={styles.verdictBand} data-tone={verdictTone} aria-labelledby="push-overview-verdict-title">
                <StatusIcon tone={verdictTone} />
                <div className={styles.verdictCopy}>
                  <h2 id="push-overview-verdict-title">{displayedVerdictTitle}</h2>
                  <p>{partialCount > 0
                    ? `${partialCount} из ${displayedDashboard.presentedGroupCount} групп доступны не полностью.`
                    : summary.description}</p>
                </div>
                <dl className={styles.verdictMetrics}>
                  <div><dt>Текущий балл</dt><dd>{formatNumber(displayedCanonicalValue)}<span>/100</span></dd></div>
                  <div><dt>Целевой балл</dt><dd>{formatNumber(finiteNumber(displayedRisk?.thresholds?.target))}<span>/100</span></dd></div>
                  <div><dt>Группы метрик</dt><dd>{displayedDashboard.presentedGroupCount}<span>/{displayedDashboard.registeredGroupCount}</span></dd></div>
                </dl>
              </section>

              <OverviewKpiBand
                kpis={projectEconomics.data?.kpis ?? []}
                loading={projectEconomics.isFetching}
                error={projectEconomics.error}
                comparisonMode={comparisonMode}
                onRetry={() => void projectEconomics.refetch()}
              />

              <div className={styles.cockpitGrid}>
                <CanonicalTrendPanel
                  data={displayedRisk}
                  granularity={canonicalGranularity}
                  loading={canonicalRisk.isLoading}
                  error={canonicalRisk.error}
                  onRetry={() => void canonicalRisk.refetch()}
                />
                <ReadinessMatrix dashboard={displayedDashboard} summary={summary} />
              </div>

              <SemanticTrendPanel
                dashboard={displayedDashboard}
                granularity={canonicalGranularity}
                usageTrend={projectEconomics.data?.semanticUsageTrend}
              />
              <OperationalCharts
                dashboard={displayedDashboard}
                costTrend={projectEconomics.data?.costTrend ?? []}
                latencyTrend={projectEconomics.data?.latencyTrend ?? []}
                granularity={projectEconomicsGranularity}
                loading={projectEconomics.isFetching && !projectEconomics.data}
                error={projectEconomics.error}
                onRetry={() => void projectEconomics.refetch()}
              />
              <OperationalSlice dashboard={displayedDashboard} detailBase={detailBase} />
            </>
          )}
        </div>
      </div>
    </PushQualitySectionShell>
  );
};
