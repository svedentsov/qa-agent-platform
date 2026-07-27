import React, { useEffect, useMemo, useState } from 'react';
import { tokens } from '@fluentui/react-components';
import {
  AlertTriangle,
  ArrowUpRight,
  BarChart3,
  BrainCircuit,
  CalendarDays,
  Check,
  CheckCircle2,
  Gauge,
  Link2,
  MessageSquare,
  RefreshCw,
  Search,
  Send,
  ShieldAlert,
  ShieldCheck,
  XCircle,
  UserCircle,
} from 'lucide-react';
import {
  CartesianGrid,
  Line,
  LineChart,
  ReferenceLine,
  ResponsiveContainer,
  Scatter,
  ScatterChart,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { FilterBar } from '../components/molecules/FilterBar';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { StatusPill } from '../components/atoms/StatusPill';
import { MetricRiskNoDataState } from '../components/organisms/MetricRiskNoDataState';
import {
  useCreateMetricNote,
  useMetricNotes,
  useMetricRiskDashboard,
  useMetricRiskDashboardRuns,
  useUpdateAgentOpsRecommendationStatus,
  useUpdateMetricNoteStatus,
} from '../hooks/useAgentOpsGovernanceQueries';
import { MetricRiskDashboardResponse } from '../types';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Checkbox, Input, Label, Select, Textarea } from '@fluentui/react-components';

type DistributionBucket = NonNullable<MetricRiskDashboardResponse['distribution']>['buckets'][number];
type BreakdownRow = MetricRiskDashboardResponse['agentBreakdown'][number];
type LatestRun = MetricRiskDashboardResponse['latestRuns'][number];
type SourceSignal = MetricRiskDashboardResponse['sourceSignals'][number];
type AnalysisEntity = NonNullable<MetricRiskDashboardResponse['analysisPanel']>['affectedAgents'][number];
type RecommendedAction = MetricRiskDashboardResponse['recommendedActions'][number];
type TrendChartPoint = {
  label: string;
  value: number | null;
  movingAverage: number | null;
  formattedValue?: string | null;
  formattedMovingAverageValue?: string | null;
  status?: string | null;
  sampleCount?: number | null;
  timestamp?: string | null;
  drillDownParams?: Record<string, string> | null;
};
type RechartsActiveClickState<TPayload> = {
  activePayload?: Array<{ payload?: TPayload }>;
} | null | undefined;

const metricCodeFromPath = (pathname: string): string | undefined => {
  const match = pathname.match(/\/agentops\/metrics\/([^/]+)\/risk-dashboard/);
  return match?.[1];
};

const readLabel = (value?: string | number | null, fallback = '-'): string => {
  if (value === null || value === undefined) {
    return fallback;
  }
  const text = String(value);
  return text.trim() ? text : fallback;
};

const normalizeKey = (value?: string | null): string => value?.trim().toLowerCase().replaceAll('-', '_') ?? '';

const labelFromMap = (value: string | number | null | undefined, labels: Record<string, string>): string => {
  if (value === null || value === undefined) {
    return '-';
  }
  const text = String(value);
  return labels[normalizeKey(text)] ?? readLabel(text);
};

const statusLabel = (value?: string | number | null): string => labelFromMap(value, {
  no_data: 'Нет данных',
  pass: 'Пройдено',
  passed: 'Пройдено',
  warning: 'Предупреждение',
  critical: 'Критично',
  failed: 'Провалено',
  blocked: 'Заблокировано',
  high: 'Высокий',
  medium: 'Средний',
  low: 'Низкий',
  unknown: 'Неизвестно',
  good: 'Хорошо',
  healthy: 'Норма',
  open: 'Открыто',
  in_progress: 'В работе',
  done: 'Готово',
  dismissed: 'Отклонено',
  resolved: 'Решено',
  archived: 'Архив',
  full_data: 'Полные данные',
  partial_data: 'Частичные данные',
  stale_data: 'Устаревшие данные',
});

const deltaDirectionLabel = (value?: string | number | null): string => labelFromMap(value, {
  degraded: 'Ухудшение',
  improved: 'Улучшение',
  flat: 'Без изменений',
});

const freshnessLabel = (value?: string | number | null): string => labelFromMap(value, {
  metric_results_signals: 'Метрики и сигналы',
  metric_results: 'Метрики',
  signals_only: 'Только сигналы',
  empty: 'Нет данных',
});

const roleLabel = (value?: string | number | null): string => labelFromMap(value, {
  primary: 'Основной',
  supporting: 'Поддерживающий',
});

const correlationTypeLabel = (value?: string | number | null): string => labelFromMap(value, {
  spearman: 'Спирмен',
  pearson: 'Пирсон',
  correlation: 'Корреляция',
});

const segmentLabel = (value?: string | number | null): string => labelFromMap(value, {
  bucket: 'Диапазон',
  period: 'Период',
  agent: 'Агент',
  model: 'Модель',
  scenario_package: 'Пакет сценариев',
  source_signal: 'Исходный сигнал',
  policy: 'Политика',
  dashboard: 'Панель',
  trace: 'Трейсы',
  metric: 'Метрика',
  token_correlation: 'Корреляция токенов',
  total_tokens: 'Всего токенов',
  critical_tail: 'Критический хвост',
  latency: 'Задержка',
  above_critical: 'выше критического порога',
  below_critical: 'ниже критического порога',
  current_period: 'текущий период',
  unsupported_claims: 'неподтвержденные утверждения',
});

const metricDetailValueLabel = (value?: string | number | null): string => labelFromMap(value, {
  evaluation: 'Оценка',
  decimal: 'Десятичное число',
  boolean: 'Логическое значение',
  max: 'Максимум',
  min: 'Минимум',
  sum: 'Сумма',
  average: 'Среднее',
  p95: 'p95',
  min_max: 'Мин-макс',
  min_max_inverse: 'Обратный мин-макс',
});

const toDateInput = (date: Date): string => date.toISOString().slice(0, 10);
const startOfDayIso = (value: string): string | undefined => (value ? `${value}T00:00:00.000Z` : undefined);
const endOfDayIso = (value: string): string | undefined => (value ? `${value}T23:59:59.999Z` : undefined);
const isDateRangeValid = (startDate: string, endDate: string): boolean => !startDate || !endDate || startDate <= endDate;

const previousRange = (startDate: string, endDate: string): { compareStart?: string; compareEnd?: string } => {
  if (!startDate || !endDate || !isDateRangeValid(startDate, endDate)) {
    return {};
  }
  const start = new Date(`${startDate}T00:00:00.000Z`);
  const end = new Date(`${endDate}T23:59:59.999Z`);
  const rangeMs = Math.max(24 * 60 * 60 * 1000, end.getTime() - start.getTime());
  const compareEnd = new Date(start.getTime() - 1);
  const compareStart = new Date(compareEnd.getTime() - rangeMs);
  return { compareStart: compareStart.toISOString(), compareEnd: compareEnd.toISOString() };
};

const toPercent = (value?: number | null): number | null => {
  if (value === null || value === undefined) {
    return null;
  }
  return Math.abs(value) <= 1 ? value * 100 : value;
};

const isPercentUnit = (unit?: string | null): boolean => {
  const normalized = normalizeKey(unit);
  return normalized === 'ratio' || normalized === 'percent' || normalized === 'percentage';
};

const toChartValue = (value?: number | null, unit?: string | null): number | null => {
  if (value === null || value === undefined) {
    return null;
  }
  return isPercentUnit(unit) ? toPercent(value) : value;
};

const chartUnitLabel = (unit?: string | null): string => {
  if (isPercentUnit(unit)) {
    return '%';
  }
  const normalized = normalizeKey(unit);
  if (normalized === 'sec' || normalized === 's' || normalized === 'seconds') {
    return 's';
  }
  return '';
};

const formatChartValue = (value?: number | null, unit?: string | null): string => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return '-';
  }
  const suffix = chartUnitLabel(unit);
  const digits = suffix === 's' ? 2 : 1;
  return `${Number(value).toFixed(digits)}${suffix}`;
};

const formatCompactNumber = (value?: number | null): string => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return '-';
  }
  return new Intl.NumberFormat('ru-RU', { notation: 'compact', maximumFractionDigits: 1 }).format(value);
};

const formatDateTime = (value?: string | null): string => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const formatDateLabel = (value?: string | null): string => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', { day: '2-digit', month: 'short' }).format(new Date(`${value}T00:00:00`));
};

const formatTrendLabel = (value?: string | null, granularity?: string | null): string => {
  if (!value) {
    return '-';
  }
  const normalizedGranularity = normalizeKey(granularity);
  const options: Intl.DateTimeFormatOptions = normalizedGranularity === '1d'
    ? { day: '2-digit', month: '2-digit' }
    : { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' };
  return new Intl.DateTimeFormat('ru-RU', options).format(new Date(value));
};

const localizedMetricName = (name?: string | null, code?: string | null): string => {
  const normalizedCode = normalizeKey(code);
  const normalizedName = normalizeKey(name);
  if (normalizedCode === 'p95_latency_sec' || normalizedName === 'p95_latency') {
    return 'p95-задержка ответа';
  }
  return readLabel(name, 'Панель риска');
};

const ownerInitials = (value?: string | null): string => {
  const label = readLabel(value, 'A');
  const parts = label.split(/[\s.@_-]+/).filter(Boolean);
  const initials = parts.slice(0, 2).map((part) => part[0]?.toUpperCase()).join('');
  return initials || 'A';
};

const buildSearch = (params: Record<string, string | undefined | null>): string => {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value) {
      search.set(key, value);
    }
  });
  const text = search.toString();
  return text ? `?${text}` : '';
};

const statusIcon = (status?: string | null) => {
  const normalized = normalizeKey(status);
  if (normalized.includes('pass') || normalized.includes('success')) {
    return <CheckCircle2 size={18} />;
  }
  if (normalized.includes('critical') || normalized.includes('fail') || normalized.includes('blocked')) {
    return <ShieldAlert size={18} />;
  }
  return <AlertTriangle size={18} />;
};

const runInspectorPath = (run: LatestRun, metricCode?: string, signalCode?: string | null): string | null => {
  if (!run.runId) {
    return null;
  }
  return run.inspectorPath ?? `/agentops/run-inspector${buildSearch({
    runId: run.runId,
    modelVersionId: run.modelVersionId,
    projectId: run.projectId,
    selectedMetricCode: metricCode,
    selectedSignalCode: signalCode,
  })}`;
};

const detailRows = (data: MetricRiskDashboardResponse) => [
  ['Формула', data.metricDetails?.formula],
  ['Источник', data.metricDetails?.signalSource],
  ['Тип источника', metricDetailValueLabel(data.metricDetails?.sourceType)],
  ['Нормализация', metricDetailValueLabel(data.metricDetails?.normalization)],
  ['Агрегация', metricDetailValueLabel(data.metricDetails?.defaultAggregation)],
  ['Тип значения', metricDetailValueLabel(data.metricDetails?.valueType)],
];

const BreakdownTable: React.FC<{
  rows: BreakdownRow[];
  title: string;
  onDrillDown: (row: BreakdownRow) => void;
}> = ({ rows, title, onDrillDown }) => (
  <SectionPanel title={title}>
    {rows.length ? (
      <div className={styles.tableWrap}>
        <table className={styles.dataTable}>
          <thead>
            <tr>
              <th>Сегмент</th>
              <th>Текущее</th>
              <th>Базовая линия</th>
              <th>Изменение</th>
              <th>Запуски</th>
              <th>Доля</th>
              <th>Статус</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={`${row.entityType}-${row.code ?? row.name}`}>
                <td>{readLabel(row.name)}</td>
                <td>{readLabel(row.formattedCurrentValue)}</td>
                <td>{readLabel(row.formattedBaselineValue ?? row.baselineValue)}</td>
                <td>{readLabel(row.formattedDeltaPercent ?? row.formattedDelta)}</td>
                <td>{row.runCount ?? 0}</td>
                <td>{readLabel(row.formattedRunSharePercent)}</td>
                <td>{row.status ? <StatusPill value={row.status} /> : '-'}</td>
                <td>
                  <Button className={styles.iconButton} type="button" onClick={() => onDrillDown(row)} title="Детализация">
                    <Search size={16} />
                  </Button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : (
      <div className={styles.emptyState}>Нет данных по сегментам</div>
    )}
  </SectionPanel>
);

export const MetricRiskDashboardPage: React.FC = () => {
  const { pathname, navigate } = useRouter();
  const metricCode = metricCodeFromPath(pathname);
  const [agentName, setAgentName] = useState('');
  const [agentLevel, setAgentLevel] = useState('all');
  const [scenarioPackageCode, setScenarioPackageCode] = useState('');
  const [environment, setEnvironment] = useState('');
  const [modelName, setModelName] = useState('');
  const [granularity, setGranularity] = useState('5m');
  const [showThresholds, setShowThresholds] = useState(true);
  const [selectedBucket, setSelectedBucket] = useState<DistributionBucket | null>(null);
  const [noteBody, setNoteBody] = useState('');
  const [startDate, setStartDate] = useState(() => {
    const date = new Date();
    date.setDate(date.getDate() - 7);
    return toDateInput(date);
  });
  const [endDate, setEndDate] = useState(() => toDateInput(new Date()));
  const dateRangeValid = isDateRangeValid(startDate, endDate);

  const query = useMemo(() => {
    const compare = dateRangeValid ? previousRange(startDate, endDate) : {};
    return {
      start: dateRangeValid ? startOfDayIso(startDate) : undefined,
      end: dateRangeValid ? endOfDayIso(endDate) : undefined,
      compareStart: compare.compareStart,
      compareEnd: compare.compareEnd,
      agentName,
      agentLevel: agentLevel === 'all' ? undefined : agentLevel,
      scenarioPackageCode,
      environment,
      modelName,
      granularity,
      limit: 20,
    };
  }, [agentLevel, agentName, dateRangeValid, endDate, environment, granularity, modelName, scenarioPackageCode, startDate]);

  const runsQueryParams = useMemo(() => {
    const params = selectedBucket?.drillDownParams ?? {};
    return {
      start: query.start,
      end: query.end,
      agentName: query.agentName,
      agentLevel: query.agentLevel,
      scenarioPackageCode: query.scenarioPackageCode,
      environment: query.environment,
      modelName: query.modelName,
      minValue: params.minValue,
      maxValue: params.maxValue,
      includeMin: params.includeMin,
      includeMax: params.includeMax,
      criticalOnly: params.criticalOnly,
      limit: 50,
    };
  }, [query.agentLevel, query.agentName, query.end, query.environment, query.modelName, query.scenarioPackageCode, query.start, selectedBucket]);

  const dashboardQuery = useMetricRiskDashboard(metricCode, query);
  const bucketRunsQuery = useMetricRiskDashboardRuns(metricCode, runsQueryParams, Boolean(selectedBucket));
  const data = dashboardQuery.data;
  const notesQuery = useMetricNotes({
    metricCode,
    projectId: data?.headerMeta?.projectId ?? undefined,
    status: 'open',
    limit: 10,
  }, Boolean(metricCode));
  const createNote = useCreateMetricNote();
  const updateNoteStatus = useUpdateMetricNoteStatus();
  const updateRecommendationStatus = useUpdateAgentOpsRecommendationStatus();
  const metricNotes = notesQuery.data ?? [];
  const bucketRuns = selectedBucket ? bucketRunsQuery.data ?? [] : [];
  const dateRangeError = 'Дата окончания не может быть раньше даты начала';

  useEffect(() => {
    if (!metricCode) {
      navigate('/agentops/metric-catalog');
    }
  }, [metricCode, navigate]);

  const chartUnit = chartUnitLabel(data?.thresholds?.unit);
  const metricName = localizedMetricName(data?.summary?.metricName, metricCode);
  const dashboardStatus = data?.status ?? data?.summary?.status;
  const hasMeasuredData = (data?.dataQuality?.currentSamples
    ?? data?.pageMeta?.totalMetricResults
    ?? (data?.summary?.currentValue === null || data?.summary?.currentValue === undefined ? 0 : 1)) > 0;
  const compareRange = dateRangeValid ? previousRange(startDate, endDate) : {};
  const periodLabel = `${formatDateLabel(startDate)} - ${formatDateLabel(endDate)}`;
  const compareLabel = compareRange.compareStart && compareRange.compareEnd
    ? `${formatDateTime(compareRange.compareStart)} - ${formatDateTime(compareRange.compareEnd)}`
    : '-';
  const ownerLabel = readLabel(data?.owner?.name ?? data?.owner?.email ?? data?.owner?.raw, 'AgentOps');
  const currentValueTone = normalizeKey(dashboardStatus) === 'critical'
    ? styles.metricRiskValueCritical
    : normalizeKey(dashboardStatus) === 'warning'
    ? styles.metricRiskValueWarning
    : styles.metricRiskValueDefault;

  const trendData = useMemo<TrendChartPoint[]>(
    () => (data?.trend ?? []).map((point) => ({
      label: formatTrendLabel(point.timestamp, data?.headerMeta?.granularity ?? granularity),
      value: toChartValue(point.value, data?.thresholds?.unit),
      movingAverage: toChartValue(point.movingAverageValue, data?.thresholds?.unit),
      formattedValue: point.formattedValue,
      formattedMovingAverageValue: point.formattedMovingAverageValue,
      status: point.status,
      sampleCount: point.sampleCount,
      timestamp: point.timestamp,
      drillDownParams: point.drillDownParams,
    })),
    [data?.headerMeta?.granularity, data?.thresholds?.unit, data?.trend, granularity]
  );

  const handleTrendChartClick = (state: unknown) => {
    const chartState = state as RechartsActiveClickState<TrendChartPoint>;
    const payload = chartState?.activePayload?.[0]?.payload;
    applyDrillDownParams(payload?.drillDownParams ?? null);
  };

  const maxBucketCount = Math.max(1, ...(data?.distribution?.buckets ?? []).map((bucket) => bucket.count));
  const tokenCorrelationPoints = useMemo(
    () => (data?.tokenCorrelation?.points ?? [])
      .filter((point) => point.totalTokens !== null && point.totalTokens !== undefined && point.latencyValue !== null && point.latencyValue !== undefined)
      .map((point) => ({
        ...point,
        totalTokens: point.totalTokens ?? 0,
        latencyValue: toChartValue(point.latencyValue, data?.thresholds?.unit) ?? 0,
      })),
    [data?.thresholds?.unit, data?.tokenCorrelation?.points]
  );

  const applyBreakdownFilter = (row: BreakdownRow) => {
    if (row.entityType === 'agent') {
      setAgentName(row.name ?? '');
    }
    if (row.entityType === 'scenario_package') {
      setScenarioPackageCode(row.code ?? '');
    }
    if (row.entityType === 'model') {
      setModelName(row.name ?? '');
    }
  };

  const applyAnalysisEntityFilter = (entity: AnalysisEntity) => {
    if (entity.entityType === 'agent') {
      setAgentName(entity.name ?? '');
    }
    if (entity.entityType === 'model') {
      setModelName(entity.name ?? '');
    }
  };

  const applyDrillDownParams = (params?: Record<string, string> | null) => {
    if (!params) {
      return;
    }
    if (params.agentName) {
      setAgentName(params.agentName);
    }
    if (params.modelName) {
      setModelName(params.modelName);
    }
    if (params.scenarioPackageCode) {
      setScenarioPackageCode(params.scenarioPackageCode);
    }
    if (params.start) {
      setStartDate(toDateInput(new Date(params.start)));
    }
    if (params.end) {
      setEndDate(toDateInput(new Date(params.end)));
    }
    const matchingBucket = (data?.distribution?.buckets ?? []).find((bucket) =>
      bucket.code === params.bucketCode || (params.criticalOnly === 'true' && normalizeKey(bucket.status) === 'critical')
    );
    if (matchingBucket) {
      setSelectedBucket(matchingBucket);
    }
  };

  const openInspector = (run: LatestRun, signalCode?: string | null) => {
    const path = runInspectorPath(run, metricCode, signalCode);
    if (path) {
      navigate(path);
    }
  };

  const openSignalInLatestRun = (signal: SourceSignal) => {
    const run = data?.latestRuns.find((item) => item.runId);
    if (run) {
      openInspector(run, signal.code);
    }
  };

  const addMetricNote = () => {
    const body = noteBody.trim();
    if (!body || !metricCode) {
      return;
    }
    createNote.mutate({
      metricCode,
      projectId: data?.headerMeta?.projectId ?? null,
      noteType: 'operator_note',
      body,
      status: 'open',
    }, {
      onSuccess: () => setNoteBody(''),
    });
  };

  const changeRecommendationStatus = (action: RecommendedAction, status: 'in_progress' | 'done' | 'dismissed') => {
    if (!action.code) {
      return;
    }
    updateRecommendationStatus.mutate({
      recommendationId: action.code,
      status,
      comment: status === 'in_progress' ? 'Взято в работу из панели риска метрики' : 'Статус обновлен из панели риска метрики',
    });
  };

  if (!metricCode) {
    return null;
  }

  return (
    <AgentOpsGovernanceTemplate
      title={metricName}
      subtitle="Операционный разбор текущего риска, базовой линии, запусков, сигналов и действий."
      meta={<span className={styles.metricRiskMetricChip}>{readLabel(metricCode)}</span>}
      toolbar={(
        <div className={styles.metricRiskHeaderControls}>
          <Label className={styles.metricRiskEnvironment}>
            Среда
            <Select value={environment} onChange={(event) => setEnvironment(event.target.value)}>
              <option value="">Все</option>
              <option value="production">Продакшен</option>
              <option value="staging">Тестовый стенд</option>
              <option value="development">Разработка</option>
            </Select>
          </Label>
          <div className={styles.metricRiskOwner} title={ownerLabel}>
            <UserCircle size={18} />
            <span>{ownerInitials(ownerLabel)}</span>
          </div>
        </div>
      )}
    >
      <div className={styles.metricRiskTopbar} aria-label="Контекст метрики">
        <div className={styles.metricRiskTitleBlock}>
          <nav className={styles.metricRiskBreadcrumb} aria-label="Навигация">
            <span>Метрики</span>
            <span>/</span>
            <span>Детали метрики</span>
          </nav>
          <div className={styles.metricRiskHeaderMeta}>
            <span><CalendarDays size={14} />{periodLabel}</span>
            <span>Базовая линия: {compareLabel}</span>
            <span><RefreshCw size={14} />{freshnessLabel(data?.headerMeta?.dataFreshness)}</span>
          </div>
        </div>
      </div>

      <FilterBar isRefreshing={dashboardQuery.isFetching} onRefresh={() => void dashboardQuery.refetch()}>
        <Label className={styles.filterControl}>
          Начало
          <Input
            className={`${styles.input} ${dateRangeValid ? '' : styles.inputInvalid}`}
            type="date"
            value={startDate}
            onChange={(event) => setStartDate(event.target.value)}
            aria-invalid={!dateRangeValid}
          />
        </Label>
        <Label className={styles.filterControl}>
          Окончание
          <Input
            className={`${styles.input} ${dateRangeValid ? '' : styles.inputInvalid}`}
            type="date"
            value={endDate}
            onChange={(event) => setEndDate(event.target.value)}
            aria-invalid={!dateRangeValid}
          />
          {!dateRangeValid ? <span className={styles.fieldHintError}>{dateRangeError}</span> : null}
        </Label>
        <Label className={styles.filterControl}>
          Агент
          <Input className={styles.input} value={agentName} onChange={(event) => setAgentName(event.target.value)} placeholder="Клиентский бот" />
        </Label>
        <Label className={styles.filterControl}>
          Уровень
          <Select value={agentLevel} onChange={(event) => setAgentLevel(event.target.value)}>
            <option value="all">Все</option>
            <option value="L2">L2</option>
            <option value="L3">L3</option>
            <option value="L4">L4</option>
            <option value="L5">L5</option>
            <option value="L6">L6</option>
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Пакет сценариев
          <Input className={styles.input} value={scenarioPackageCode} onChange={(event) => setScenarioPackageCode(event.target.value)} placeholder="enterprise_faq" />
        </Label>
        <Label className={styles.filterControl}>
          Модель
          <Input className={styles.input} value={modelName} onChange={(event) => setModelName(event.target.value)} placeholder="gpt-4o" />
        </Label>
      </FilterBar>

      {dashboardQuery.isLoading && !data ? <div className={styles.loadingState}>Загружаем панель метрики...</div> : null}
      {dashboardQuery.error instanceof Error || !dateRangeValid ? (
        <div className={styles.errorState}>{!dateRangeValid ? dateRangeError : dashboardQuery.error instanceof Error ? dashboardQuery.error.message : null}</div>
      ) : null}

      {data ? (
        hasMeasuredData ? (
        <div className={styles.metricRiskDashboard}>
          <section className={styles.metricRiskHero}>
            <div className={styles.metricRiskHeroMain}>
              <div className={styles.metricRiskStatusLine}>
                <span className={styles.metricRiskStatusIcon}>{statusIcon(dashboardStatus)}</span>
                <StatusPill value={dashboardStatus} />
                <span>{readLabel(data.summary?.groupName)}</span>
                <span>{freshnessLabel(data.headerMeta?.dataFreshness)}</span>
              </div>
              <strong>{readLabel(data.summary?.formattedValue)}</strong>
              <div className={styles.metricRiskDelta}>
                <span>{readLabel(data.summary?.formattedDeltaPercent ?? data.summary?.formattedDelta, '0%')}</span>
                <span>{deltaDirectionLabel(data.summary?.deltaDirection)}</span>
                <span>Базовая линия {readLabel(data.summary?.baselineValue)}</span>
              </div>
              <ul className={styles.metricRiskReasons}>
                {(data.summary?.statusReasons ?? []).map((reason) => <li key={reason}>{reason}</li>)}
              </ul>
            </div>
            <div className={styles.metricRiskGate}>
              {data.hardGate?.passed ? <ShieldCheck size={24} /> : <ShieldAlert size={24} />}
              <strong>{data.hardGate?.enabled ? (data.hardGate.passed ? 'Контрольный порог пройден' : 'Контрольный порог заблокирован') : 'Контрольный порог отключен'}</strong>
              <span>{readLabel(data.hardGate?.reason)}</span>
            </div>
          </section>

          <div className={styles.metricRiskKpiStrip}>
            <article className={styles.kpiCard}>
              <h3>Текущее значение</h3>
              <strong className={currentValueTone}>{readLabel(data.summary?.formattedValue)}</strong>
              <span>{readLabel(data.summary?.formattedDeltaPercent ?? data.summary?.formattedDelta, '0%')} к базовой линии</span>
            </article>
            <article className={styles.kpiCard}>
              <h3>Базовый период</h3>
              <strong>{data.headerMeta?.baselineFound ? formatChartValue(data.summary?.baselineValue, data.thresholds?.unit) : '-'}</strong>
              <span>{data.headerMeta?.baselineFound ? compareLabel : 'нет базовой линии'}</span>
            </article>
            <article className={styles.kpiCard}>
              <h3>Цель</h3>
              <strong>{readLabel(data.thresholds?.formattedTarget)}</strong>
              <span>целевое значение</span>
            </article>
            <article className={styles.kpiCard}>
              <h3>Предупреждение</h3>
              <strong>{readLabel(data.thresholds?.formattedWarning)}</strong>
              <span>порог предупреждения</span>
            </article>
            <article className={styles.kpiCard}>
              <h3>Критично</h3>
              <strong>{readLabel(data.thresholds?.formattedCritical)}</strong>
              <span>критический порог</span>
            </article>
            <article className={styles.kpiCard}>
              <h3>Статус</h3>
              <strong><StatusPill value={dashboardStatus} /></strong>
              <span>состояние метрики</span>
            </article>
          </div>

          <div className={styles.metricRiskGrid}>
            <div className={styles.metricRiskMain}>
              <SectionPanel
                title="Тренд"
                subtitle={`${readLabel(data.headerMeta.periodStart)} - ${readLabel(data.headerMeta.periodEnd)}`}
                actions={(
                  <div className={styles.metricRiskTrendControls}>
                    <Label>
                      <span>Шаг</span>
                      <Select value={granularity} onChange={(event) => setGranularity(event.target.value)}>
                        <option value="5m">5 мин.</option>
                        <option value="15m">15 мин.</option>
                        <option value="1h">1 час</option>
                        <option value="1d">1 день</option>
                      </Select>
                    </Label>
                    <Label className={styles.metricRiskThresholdToggle}>
                      <Checkbox  checked={showThresholds} onChange={(event) => setShowThresholds(event.target.checked)} />
                      <span>Пороги</span>
                    </Label>
                  </div>
                )}
              >
                {trendData.length ? (
                  <>
                  <div
                    className={styles.metricRiskChart}
                    role="img"
                    aria-label={`Тренд метрики: ${trendData.length} точек. Последнее значение ${readLabel(trendData[trendData.length - 1]?.formattedValue ?? trendData[trendData.length - 1]?.value)}.`}
                  >
                    <ResponsiveContainer width="100%" height="100%">
                        <LineChart
                        data={trendData}
                        margin={{ top: 12, right: 16, bottom: 0, left: 8 }}
                        onClick={handleTrendChartClick}
                      >
                        <CartesianGrid strokeDasharray="3 3" vertical={false} />
                        <XAxis dataKey="label" tickLine={false} axisLine={false} />
                        <YAxis
                          tickLine={false}
                          axisLine={false}
                          width={64}
                          tickMargin={8}
                          tickFormatter={(value) => formatChartValue(Number(value), data.thresholds?.unit)}
                        />
                        <Tooltip formatter={(value) => [formatChartValue(Number(value), data.thresholds?.unit), '']} />
                        {showThresholds && toChartValue(data.thresholds?.target, data.thresholds?.unit) !== null ? <ReferenceLine y={toChartValue(data.thresholds?.target, data.thresholds?.unit) ?? 0} stroke={tokens.colorPaletteGreenForeground1} strokeDasharray="4 4" /> : null}
                        {showThresholds && toChartValue(data.thresholds?.warning, data.thresholds?.unit) !== null ? <ReferenceLine y={toChartValue(data.thresholds?.warning, data.thresholds?.unit) ?? 0} stroke={tokens.colorPaletteMarigoldForeground2} strokeDasharray="4 4" /> : null}
                        {showThresholds && toChartValue(data.thresholds?.critical, data.thresholds?.unit) !== null ? <ReferenceLine y={toChartValue(data.thresholds?.critical, data.thresholds?.unit) ?? 0} stroke={tokens.colorPaletteRedForeground1} strokeDasharray="4 4" /> : null}
                        <Line type="monotone" dataKey="value" stroke={tokens.colorBrandForeground1} strokeWidth={2} dot={{ r: 3 }} name="Значение" connectNulls isAnimationActive={false} />
                        <Line type="monotone" dataKey="movingAverage" stroke={tokens.colorPaletteTealForeground2} strokeWidth={2} dot={false} name="Скользящее среднее" connectNulls isAnimationActive={false} />
                      </LineChart>
                    </ResponsiveContainer>
                  </div>
                  <table className={styles.visuallyHidden}>
                    <caption>Данные тренда метрики</caption>
                    <thead><tr><th>Период</th><th>Значение</th><th>Скользящее среднее</th></tr></thead>
                    <tbody>
                      {trendData.map((point, index) => (
                        <tr key={`${point.timestamp ?? point.label}-${index}`}>
                          <th scope="row">{point.label}</th>
                          <td>{readLabel(point.formattedValue ?? point.value)}</td>
                          <td>{readLabel(point.formattedMovingAverageValue ?? point.movingAverage)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                  </>
                ) : (
                  <div className={styles.emptyState}>Нет точек тренда за период</div>
                )}
              </SectionPanel>

              <SectionPanel title="Распределение" subtitle="Гистограмма по диапазонам">
                {data.distribution?.buckets?.length ? (
                  <div className={styles.metricRiskHistogram}>
                    {data.distribution.buckets.map((bucket) => {
                      const height = Math.max(8, Math.round((bucket.count / maxBucketCount) * 100));
                      return (
                        <Button
                          className={`${styles.histogramBucket} ${selectedBucket?.code === bucket.code ? styles.histogramBucketActive : ''}`}
                          type="button"
                          key={bucket.code}
                          onClick={() => setSelectedBucket(bucket)}
                        >
                          <span className={styles.histogramTrack}>
                            <span className={styles.histogramFill} style={{ height: `${height}%` }} />
                          </span>
                          <strong>{bucket.count}</strong>
                          <span>{bucket.label}</span>
                      <small>{bucket.percent ?? 0}% · {statusLabel(bucket.status)}</small>
                        </Button>
                      );
                    })}
                  </div>
                ) : (
                  <div className={styles.emptyState}>Нет значений для распределения</div>
                )}
              </SectionPanel>

              {selectedBucket ? (
                <SectionPanel
                  title={`Запуски диапазона: ${selectedBucket.label}`}
                  actions={<Button className={styles.ghostButton} type="button" onClick={() => setSelectedBucket(null)}>Сбросить</Button>}
                >
                  {bucketRunsQuery.isFetching ? <div className={styles.loadingState}>Загружаем запуски диапазона...</div> : null}
                  {bucketRuns.length ? (
                    <div className={styles.tableWrap}>
                      <table className={styles.dataTable}>
                        <thead>
                          <tr>
                            <th>Запуск</th>
                            <th>Агент</th>
                            <th>Модель</th>
                            <th>Токены</th>
                            <th>Пакет сценариев</th>
                            <th>Риск</th>
                            <th>Статус</th>
                            <th />
                          </tr>
                        </thead>
                        <tbody>
                          {bucketRuns.map((run, index) => (
                            <tr key={`${run.runId ?? index}`}>
                              <td>{formatDateTime(run.startedAt ?? run.calculatedAt)}</td>
                              <td>{readLabel(run.agentName)}</td>
                              <td>{readLabel(run.modelName)}</td>
                              <td>{formatCompactNumber(run.totalTokens)}</td>
                              <td>{readLabel(run.scenarioPackageName ?? run.scenarioPackageCode)}</td>
                              <td>{readLabel(run.formattedMetricValue)}</td>
                              <td>{run.status ? <StatusPill value={run.status} /> : '-'}</td>
                              <td>
                                <Button className={styles.iconButton} type="button" onClick={() => openInspector(run)} title="Инспектор запуска">
                                  <ArrowUpRight size={16} />
                                </Button>
                              </td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  ) : !bucketRunsQuery.isFetching ? (
                    <div className={styles.emptyState}>Запуски для диапазона не найдены</div>
                  ) : null}
                </SectionPanel>
              ) : null}

              <SectionPanel
                title="Корреляция с токенами"
                subtitle={data.tokenCorrelation?.formattedCoefficient
                  ? `${correlationTypeLabel(data.tokenCorrelation.coefficientType ?? 'correlation')}: ${data.tokenCorrelation.formattedCoefficient}`
                  : data.tokenCorrelation?.explanation ?? undefined}
              >
                {tokenCorrelationPoints.length ? (
                  <div className={styles.metricRiskScatter}>
                    <ResponsiveContainer width="100%" height="100%">
                      <ScatterChart margin={{ top: 12, right: 18, bottom: 8, left: 0 }}>
                        <CartesianGrid strokeDasharray="3 3" />
                        <XAxis
                          dataKey="totalTokens"
                          name="Токены"
                          tickLine={false}
                          axisLine={false}
                          tickFormatter={(value) => formatCompactNumber(Number(value))}
                        />
                        <YAxis
                          dataKey="latencyValue"
                          name="Задержка"
                          tickLine={false}
                          axisLine={false}
                          width={48}
                          unit={chartUnit}
                        />
                        <Tooltip
                          formatter={(value, name) => [
                            name === 'Задержка' ? formatChartValue(Number(value), data.thresholds?.unit) : formatCompactNumber(Number(value)),
                            name,
                          ]}
                          labelFormatter={(_, payload) => {
                            const point = payload?.[0]?.payload;
                            return point ? `${readLabel(point.agentName)} · ${readLabel(point.modelName)}` : '';
                          }}
                        />
                        <Scatter
                          data={tokenCorrelationPoints}
                          fill="#2563eb"
                          onClick={(point) => {
                            if (point?.inspectorPath) {
                              navigate(point.inspectorPath);
                            }
                          }}
                        />
                      </ScatterChart>
                    </ResponsiveContainer>
                  </div>
                ) : (
                  <div className={styles.emptyState}>{data.tokenCorrelation?.explanation ?? 'Нет данных по токенам для корреляции'}</div>
                )}
                {data.tokenCorrelation?.explanation ? (
                  <p className={styles.metricRiskNote}>{data.tokenCorrelation.explanation}</p>
                ) : null}
              </SectionPanel>

              <div className={styles.metricRiskBreakdowns}>
                <BreakdownTable rows={data.agentBreakdown} title="Агенты с наибольшим риском" onDrillDown={applyBreakdownFilter} />
                <BreakdownTable rows={data.modelBreakdown ?? []} title="Модели с наибольшей задержкой" onDrillDown={applyBreakdownFilter} />
                <BreakdownTable rows={data.scenarioPackageBreakdown} title="Пакеты сценариев с наибольшим риском" onDrillDown={applyBreakdownFilter} />
              </div>

              <SectionPanel title="Сравнение с базовой линией">
                <div className={styles.tableWrap}>
                  <table className={styles.dataTable}>
                    <thead>
                      <tr>
                        <th>Метрика</th>
                        <th>Текущее</th>
                        <th>Базовая линия</th>
                        <th>Изменение</th>
                        <th>Статус</th>
                      </tr>
                    </thead>
                    <tbody>
                      {data.baselineComparison.map((row) => (
                        <tr key={row.metricCode ?? row.metricName}>
                          <td>{readLabel(row.metricName ?? row.metricCode)}</td>
                          <td>{readLabel(row.formattedCurrentValue)}</td>
                          <td>{readLabel(row.formattedBaselineValue)}</td>
                          <td>{readLabel(row.formattedDelta)}</td>
                          <td>{row.status ? <StatusPill value={row.status} /> : '-'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </SectionPanel>

              <SectionPanel title="Сравнение версий" subtitle="Текущая метрика по версиям модели и профиля">
                {(data.versionComparison ?? []).length ? (
                  <div className={styles.tableWrap}>
                    <table className={styles.dataTable}>
                      <thead>
                        <tr>
                          <th>Версия</th>
                          <th>Текущее</th>
                          <th>Базовая линия</th>
                          <th>Изменение</th>
                          <th>Запуски</th>
                          <th>Статус</th>
                          <th />
                        </tr>
                      </thead>
                      <tbody>
                        {(data.versionComparison ?? []).map((version) => (
                          <tr key={version.modelVersionId ?? version.versionLabel}>
                            <td>{readLabel(version.versionLabel ?? version.modelVersionId)}</td>
                            <td>{readLabel(version.formattedCurrentValue)}</td>
                            <td>{readLabel(version.formattedBaselineValue)}</td>
                            <td>{readLabel(version.formattedDeltaPercent ?? version.formattedDelta)}</td>
                            <td>{version.runCount ?? 0}</td>
                            <td>{version.status ? <StatusPill value={version.status} /> : '-'}</td>
                            <td>
                              <Button className={styles.iconButton} type="button" onClick={() => applyDrillDownParams(version.drillDownParams)} title="Фильтр по версии">
                                <Search size={16} />
                              </Button>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                ) : (
                  <div className={styles.emptyState}>Нет данных по версиям за выбранный период</div>
                )}
              </SectionPanel>

              <SectionPanel title="Последние запуски">
                <div className={styles.tableWrap}>
                  <table className={styles.dataTable}>
                    <thead>
                      <tr>
                        <th>Время</th>
                        <th>Агент</th>
                        <th>Модель</th>
                        <th>Токены</th>
                        <th>Сценарий</th>
                        <th>Пакет сценариев</th>
                        <th>Риск</th>
                        <th>Причина</th>
                        <th />
                      </tr>
                    </thead>
                    <tbody>
                      {data.latestRuns.map((run, index) => (
                        <tr key={`${run.runId ?? index}`}>
                          <td>{formatDateTime(run.startedAt ?? run.calculatedAt)}</td>
                          <td>{readLabel(run.agentName)}</td>
                          <td>{readLabel(run.modelName)}</td>
                          <td>{formatCompactNumber(run.totalTokens)}</td>
                          <td>{readLabel(run.scenarioName)}</td>
                          <td>{readLabel(run.scenarioPackageName ?? run.scenarioPackageCode)}</td>
                          <td>{readLabel(run.formattedMetricValue)}</td>
                          <td>{readLabel(run.comment)}</td>
                          <td>
                            <Button className={styles.iconButton} type="button" onClick={() => openInspector(run)} title="Инспектор запуска">
                              <ArrowUpRight size={16} />
                            </Button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </SectionPanel>
            </div>

            <aside className={styles.metricRiskRail}>
              <SectionPanel title="Анализ метрики">
                <div className={styles.metricRiskAnalysisHeader}>
                  <BrainCircuit size={18} />
                  <span>{data.analysisPanel?.detectedAnomalies?.length ?? data.anomalies.length} аномалий · {data.analysisPanel?.possibleCauses?.length ?? 0} гипотез</span>
                </div>
                <div className={styles.metricRiskList}>
                  {(data.analysisPanel?.possibleCauses ?? []).map((cause) => (
                    <article key={cause.code ?? cause.title}>
                      <div>
                        <strong>{readLabel(cause.title)}</strong>
                        {cause.severity ? <StatusPill value={cause.severity} /> : null}
                      </div>
                      <p>{readLabel(cause.description)}</p>
                    </article>
                  ))}
                  {!(data.analysisPanel?.possibleCauses ?? []).length ? <div className={styles.emptyState}>Причины не определены</div> : null}
                </div>
              </SectionPanel>

              <SectionPanel title="Качество данных">
                <div className={styles.metricRiskDetailList}>
                  <div>
                    <span>Статус</span>
                    <strong><StatusPill value={data.dataQuality?.status ?? 'no_data'} /></strong>
                  </div>
                  <div>
                    <span>Выборка</span>
                    <strong>{data.dataQuality?.currentSamples ?? 0} сейчас · {data.dataQuality?.baselineSamples ?? 0} база</strong>
                  </div>
                  <div>
                    <span>Сигналы</span>
                    <strong>{data.dataQuality?.sourceSignalCount ?? 0} всего · {data.dataQuality?.missingSignalCount ?? 0} с пропусками · {data.dataQuality?.staleSignalCount ?? 0} устарели</strong>
                  </div>
                </div>
                {(data.dataQuality?.warnings ?? []).length ? (
                  <div className={styles.metricRiskList}>
                    {(data.dataQuality?.warnings ?? []).map((warning) => (
                      <article key={warning}>
                        <p>{warning}</p>
                      </article>
                    ))}
                  </div>
                ) : null}
              </SectionPanel>

              <SectionPanel title="Профиль порогов">
                <div className={styles.metricRiskDetailList}>
                  <div>
                    <span>Профиль</span>
                    <strong>{readLabel(data.thresholdProfile?.profileLabel ?? data.thresholdProfile?.profileCode)}</strong>
                  </div>
                  <div>
                    <span>Источник</span>
                    <strong>{data.thresholdProfile?.source === 'threshold_profile' ? 'Профиль порогов' : 'Каталог метрики'}</strong>
                  </div>
                  <div>
                    <span>Hard gate</span>
                    <strong>{data.thresholdProfile?.hardGate ? 'Включен' : 'Выключен'}</strong>
                  </div>
                </div>
              </SectionPanel>

              <SectionPanel title="Затронутые агенты и модели">
                <div className={styles.metricRiskAffectedList}>
                  {[...(data.analysisPanel?.affectedAgents ?? []), ...(data.analysisPanel?.affectedModels ?? [])].map((entity) => (
                    <Button
                      type="button"
                      key={`${entity.entityType}-${entity.code ?? entity.name}`}
                      onClick={() => applyAnalysisEntityFilter(entity)}
                    >
                      <span>
                        <strong>{readLabel(entity.name)}</strong>
                        <small>{segmentLabel(entity.entityType)} · {entity.runCount ?? 0} запусков · {readLabel(entity.formattedSharePercent)}</small>
                      </span>
                      <span>
                        <strong>{readLabel(entity.formattedImpactValue)}</strong>
                        {entity.status ? <StatusPill value={entity.status} /> : null}
                      </span>
                    </Button>
                  ))}
                  {!(data.analysisPanel?.affectedAgents?.length || data.analysisPanel?.affectedModels?.length) ? (
                    <div className={styles.emptyState}>Нет проблемных агентов или моделей</div>
                  ) : null}
                </div>
              </SectionPanel>

              <SectionPanel title="Детали метрики">
                <div className={styles.metricRiskDetailList}>
                  {detailRows(data).map(([label, value]) => (
                    <div key={label}>
                      <span>{label}</span>
                      <strong>{readLabel(value as string | null | undefined)}</strong>
                    </div>
                  ))}
                </div>
              </SectionPanel>

              <SectionPanel title="Исходные сигналы">
                <div className={styles.metricRiskSignalList}>
                  {data.sourceSignals.map((signal) => (
                    <Button type="button" key={signal.code ?? signal.signalId} onClick={() => openSignalInLatestRun(signal)}>
                      <span>
                        <strong>{readLabel(signal.displayName ?? signal.code)}</strong>
                        <small>{roleLabel(signal.role)} · {readLabel(signal.sourceName ?? signal.sourceCode)}</small>
                      </span>
                      {signal.qualityStatus ? <StatusPill value={signal.qualityStatus} /> : null}
                    </Button>
                  ))}
                  {!data.sourceSignals.length ? <div className={styles.emptyState}>Нет связанных сигналов</div> : null}
                </div>
              </SectionPanel>

              <SectionPanel title="Вклад в оценку">
                <div className={styles.metricRiskContribution}>
                  <Gauge size={18} />
                  <strong>{readLabel(data.scoreContribution?.formattedContribution)}</strong>
                  <span>Вес {readLabel(data.scoreContribution?.formattedWeightPercent)}</span>
                </div>
                <div className={styles.metricRiskProfiles}>
                  {(data.affectedProfiles ?? []).map((profile) => <span key={profile}>{profile}</span>)}
                </div>
              </SectionPanel>

              <SectionPanel title="Связанные метрики">
                <div className={styles.metricRiskRelatedList}>
                  {data.relatedMetrics.map((metric) => (
                    <div key={metric.metricCode ?? metric.metricName}>
                      <span>
                        <BarChart3 size={16} />
                        {readLabel(metric.metricName ?? metric.metricCode)}
                      </span>
                      <strong>{readLabel(metric.formattedCurrentValue)}</strong>
                      <small>{readLabel(metric.formattedDelta)}</small>
                    </div>
                  ))}
                  {!data.relatedMetrics.length ? <div className={styles.emptyState}>Связанные метрики не найдены</div> : null}
                </div>
              </SectionPanel>

              <SectionPanel title="Связанные переходы">
                <div className={styles.metricRiskLinkList}>
                  {(data.analysisPanel?.relatedLinks ?? []).map((link) => (
                    <Button key={link.code ?? link.path} type="button" onClick={() => link.path && navigate(link.path)}>
                      <span>
                        <Link2 size={15} />
                        {readLabel(link.title)}
                      </span>
                      <small>{segmentLabel(link.type)}</small>
                    </Button>
                  ))}
                  {!(data.analysisPanel?.relatedLinks ?? []).length ? <div className={styles.emptyState}>Связанные переходы не найдены</div> : null}
                </div>
              </SectionPanel>

              <SectionPanel title="Аномалии">
                <div className={styles.metricRiskList}>
                  {data.anomalies.map((anomaly) => (
                    <article
                      key={anomaly.code ?? anomaly.title}
                      role="button"
                      tabIndex={0}
                      onClick={() => applyDrillDownParams(anomaly.drillDownParams)}
                      onKeyDown={(event) => {
                        if (event.key === 'Enter' || event.key === ' ') {
                          applyDrillDownParams(anomaly.drillDownParams);
                        }
                      }}
                    >
                      <div>
                        <strong>{readLabel(anomaly.title)}</strong>
                        {anomaly.severity ? <StatusPill value={anomaly.severity} /> : null}
                      </div>
                      <p>{readLabel(anomaly.explanation)}</p>
                      <small>{segmentLabel(anomaly.segmentType)} · {segmentLabel(anomaly.segmentName)} · {readLabel(anomaly.formattedActualValue)}</small>
                    </article>
                  ))}
                  {!data.anomalies.length ? <div className={styles.emptyState}>Аномалии не обнаружены</div> : null}
                </div>
              </SectionPanel>

              <SectionPanel title="Рекомендуемые действия">
                <div className={styles.metricRiskList}>
                  {data.recommendedActions.map((action) => (
                    <article key={action.code ?? action.title}>
                      <div>
                        <strong>{readLabel(action.title)}</strong>
                        <span className={styles.metricRiskActionBadges}>
                          {action.priority ? <StatusPill value={action.priority} /> : null}
                          {action.status ? <StatusPill value={action.status} /> : null}
                        </span>
                      </div>
                      <p>{readLabel(action.description)}</p>
                      {action.assignedTo || action.dueAt || action.lastComment ? (
                        <small>
                          {action.assignedTo ? `Ответственный: ${action.assignedTo}` : ''}
                          {action.assignedTo && action.dueAt ? ' · ' : ''}
                          {action.dueAt ? `SLA: ${formatDateTime(action.dueAt)}` : ''}
                          {action.lastComment ? ` · ${action.lastComment}` : ''}
                        </small>
                      ) : null}
                      <small>{segmentLabel(action.segmentType)} · {segmentLabel(action.segmentName)}</small>
                      <div className={styles.metricRiskActionButtons}>
                        <Button
                          className={styles.secondaryButton}
                          type="button"
                          onClick={() => changeRecommendationStatus(action, 'in_progress')}
                          disabled={!action.code || updateRecommendationStatus.isPending || normalizeKey(action.status) === 'in_progress'}
                        >
                          <MessageSquare size={14} />
                          В работу
                        </Button>
                        <Button
                          className={styles.secondaryButton}
                          type="button"
                          onClick={() => changeRecommendationStatus(action, 'done')}
                          disabled={!action.code || updateRecommendationStatus.isPending || normalizeKey(action.status) === 'done'}
                        >
                          <Check size={14} />
                          Готово
                        </Button>
                        <Button
                          className={styles.ghostButton}
                          type="button"
                          onClick={() => changeRecommendationStatus(action, 'dismissed')}
                          disabled={!action.code || updateRecommendationStatus.isPending || normalizeKey(action.status) === 'dismissed'}
                        >
                          <XCircle size={14} />
                          Отклонить
                        </Button>
                      </div>
                    </article>
                  ))}
                  {!data.recommendedActions.length ? <div className={styles.emptyState}>Нет открытых действий</div> : null}
                </div>
              </SectionPanel>

              <SectionPanel title="Заметки и решения">
                <div className={styles.metricRiskNoteForm}>
                  <Textarea
                    className={styles.textarea}
                    value={noteBody}
                    onChange={(event) => setNoteBody(event.target.value)}
                    placeholder="Добавить заметку..."
                    rows={3}
                  />
                  <Button className={styles.primaryButton} type="button" onClick={addMetricNote} disabled={createNote.isPending || !noteBody.trim()}>
                    <Send size={14} />
                    Добавить
                  </Button>
                </div>
                <div className={styles.metricRiskList}>
                  {metricNotes.map((note) => (
                    <article key={note.id}>
                      <div>
                        <strong>{readLabel(note.createdBy, 'AgentOps')}</strong>
                        <StatusPill value={note.status} />
                      </div>
                      <p>{note.body}</p>
                      <small>{formatDateTime(note.updatedAt ?? note.createdAt)}</small>
                      <div className={styles.metricRiskActionButtons}>
                        <Button
                          className={styles.secondaryButton}
                          type="button"
                          onClick={() => updateNoteStatus.mutate({ noteId: note.id, status: 'resolved' })}
                          disabled={updateNoteStatus.isPending}
                        >
                          <Check size={14} />
                          Решено
                        </Button>
                        <Button
                          className={styles.ghostButton}
                          type="button"
                          onClick={() => updateNoteStatus.mutate({ noteId: note.id, status: 'archived' })}
                          disabled={updateNoteStatus.isPending}
                        >
                          <XCircle size={14} />
                          Архив
                        </Button>
                      </div>
                    </article>
                  ))}
                  {!metricNotes.length ? <div className={styles.emptyState}>{notesQuery.isFetching ? 'Загружаем заметки...' : 'Нет открытых заметок'}</div> : null}
                </div>
              </SectionPanel>
            </aside>
          </div>
        </div>
        ) : (
          <MetricRiskNoDataState data={data} onOpenInspector={openInspector} />
        )
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};
