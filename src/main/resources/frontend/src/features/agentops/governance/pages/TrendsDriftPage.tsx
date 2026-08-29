import { cspClassName } from '../../../../security/cspDynamicStyles';
import React, { useEffect, useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  ArrowRight,
  BarChart3,
  Bot,
  CalendarDays,
  CheckCircle2,
  ChevronRight,
  Gauge,
  Mail,
  MessageSquare,
  RefreshCw,
  ShieldAlert,
  TrendingDown,
  Webhook,
  X,
} from 'lucide-react';
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { StatusPill } from '../components/atoms/StatusPill';
import { useTrendsDriftDashboard } from '../hooks/useAgentOpsGovernanceQueries';
import { TrendsDriftDashboardQuery, TrendsDriftDashboardResponse } from '../types';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Input, Label, SearchBox, Select } from '../components/GovernanceControls';

type HeatmapCell = TrendsDriftDashboardResponse['driftHeatmap']['rows'][number]['cells'][number];
type TrendSeries = TrendsDriftDashboardResponse['metricTrends'][number];
type RegressionRow = TrendsDriftDashboardResponse['regressions'][number];

const TREND_COLORS = [
  'hsl(var(--interactive-foreground))',
  'hsl(var(--success))',
  'hsl(var(--destructive))',
  'hsl(var(--chart-5))',
  'hsl(var(--warning))',
  'hsl(var(--chart-6))',
  'hsl(var(--link-foreground))',
];
const KPI_ORDER = [
  'success_rate',
  'reliability',
  'hallucination_risk',
  'policy_compliance',
  'p95_latency_sec',
  'cost_per_run_usd',
  'total_tokens',
  'tool_error_rate',
  'traceability_completeness',
  'scenario_coverage',
];
const DEFAULT_METRIC_CODES = KPI_ORDER.slice(0, 7);

const METRIC_LABELS: Record<string, string> = {
  success_rate: 'Доля успешных запусков',
  reliability: 'Надежность',
  hallucination_risk: 'Риск галлюцинаций',
  policy_compliance: 'Соблюдение политик',
  p95_latency_sec: 'p95 задержка',
  cost_per_run_usd: 'Стоимость запуска',
  total_tokens: 'Использование токенов',
  token_usage: 'Использование токенов',
  tool_error_rate: 'Ошибки инструментов',
  traceability_completeness: 'Полнота трассируемости',
  scenario_coverage: 'Покрытие сценариев',
  drift_score: 'Дрейф от базовой линии',
  baseline_drift: 'Дрейф от базовой линии',
};

const normalizeKey = (value?: string | null): string => value?.trim().toLowerCase().replaceAll('-', '_') ?? '';

const readLabel = (value?: string | number | null, fallback = '-'): string => {
  if (value === null || value === undefined) {
    return fallback;
  }
  const text = String(value);
  return text.trim() ? text : fallback;
};

const labelFromMap = (value: string | number | null | undefined, labels: Record<string, string>): string => {
  if (value === null || value === undefined) {
    return '-';
  }
  const text = String(value);
  return labels[normalizeKey(text)] ?? readLabel(text);
};

const severityLabel = (value?: string | null): string => labelFromMap(value, {
  critical: 'Критический',
  high: 'Высокий',
  medium: 'Средний',
  low: 'Низкий',
  none: 'Норма',
  good: 'Норма',
  no_data: 'Нет данных',
});

const statusLabel = (value?: string | null): string => labelFromMap(value, {
  open: 'Открыт',
  active: 'Активен',
  watching: 'Наблюдение',
  suppressed: 'Подавлен',
  normal: 'Норма',
  resolved: 'Закрыт',
  closed: 'Закрыт',
  insufficient_data: 'Мало данных',
  full_data: 'Полные данные',
  partial_data: 'Частичные данные',
  no_data: 'Нет данных',
  fresh: 'Свежие',
  recent: 'Недавние',
  stale: 'Устарели',
});

const verdictLabel = (value?: string | null): string => labelFromMap(value, {
  positive: 'Позитивный',
  borderline: 'Пограничный',
  negative: 'Негативный',
  pass: 'Пройдено',
  passed: 'Пройдено',
  warn: 'Предупреждение',
  warning: 'Предупреждение',
  fail: 'Провалено',
  failed: 'Провалено',
  reject: 'Отклонено',
  rejected: 'Отклонено',
  accept: 'Принято',
  accepted: 'Принято',
  blocked: 'Заблокировано',
});

const channelLabel = (value?: string | null): string => labelFromMap(value, {
  email: 'Электронная почта',
  mail: 'Электронная почта',
  slack: 'Slack',
  webhook: 'Вебхук',
  teams: 'Teams',
});

const recentChangeEntityLabel = (value?: string | null): string => labelFromMap(value, {
  evaluation_model: 'Модель оценки',
  evaluation_model_version: 'Версия модели',
  metric_definition: 'Метрика',
  metric_threshold: 'Порог метрики',
  signal_quality_rule: 'Правило сигналов',
  policy: 'Политика',
});

const recentChangeActionLabel = (value?: string | null): string => labelFromMap(value, {
  create: 'создано',
  create_version: 'создана версия',
  update: 'обновлено',
  update_rules: 'обновлены правила',
  update_group_rules: 'обновлены группы правил',
  update_parameters: 'изменены параметры',
  bulk_update_rules: 'массовое обновление правил',
  bulk_update_group_rules: 'массовое обновление групп',
  status_update: 'изменен статус',
  enabled_update: 'изменена активность',
  publish: 'опубликовано',
});

const metricLabel = (metricCode?: string | null, data?: TrendsDriftDashboardResponse): string => {
  if (!metricCode) {
    return '-';
  }
  const knownLabel = METRIC_LABELS[normalizeKey(metricCode)];
  if (knownLabel) {
    return knownLabel;
  }
  const fromTrend = data?.metricTrends?.find((trend) => trend.metricCode === metricCode)?.metricName;
  const index = data?.driftHeatmap?.metricCodes?.indexOf(metricCode) ?? -1;
  const fromHeatmap = index >= 0 ? data?.driftHeatmap?.metricNames?.[index] : undefined;
  return fromTrend || fromHeatmap || metricCode.replaceAll('_', ' ');
};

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

const formatDate = (value?: string | null): string => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: 'short',
  }).format(new Date(value));
};

const formatPeriod = (start?: string | null, end?: string | null): string => {
  if (!start || !end) {
    return '-';
  }
  return `${formatDate(start)} - ${formatDate(end)}`;
};

const pluralRu = (count: number, one: string, few: string, many: string): string => {
  const mod100 = Math.abs(count) % 100;
  const mod10 = mod100 % 10;
  if (mod100 > 10 && mod100 < 20) {
    return many;
  }
  if (mod10 === 1) {
    return one;
  }
  if (mod10 >= 2 && mod10 <= 4) {
    return few;
  }
  return many;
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

const appendSearch = (path: string, params: Record<string, string | undefined | null>): string => {
  const search = buildSearch(params);
  if (!search) {
    return path;
  }
  return `${path}${path.includes('?') ? '&' : '?'}${search.slice(1)}`;
};

const chartData = (series: TrendSeries[]) => {
  const rows = new Map<string, Record<string, string | number | null | undefined>>();
  series.forEach((trend) => {
    trend.points?.forEach((point) => {
      if (!point.timestamp) {
        return;
      }
      const row = rows.get(point.timestamp) ?? {
        timestamp: point.timestamp,
        label: formatDate(point.timestamp),
      };
      row[trend.metricCode] = point.value;
      rows.set(point.timestamp, row);
    });
  });
  return Array.from(rows.values()).sort((left, right) => String(left.timestamp).localeCompare(String(right.timestamp)));
};

const kpiIcon = (key?: string | null) => {
  switch (normalizeKey(key)) {
    case 'success_rate':
    case 'reliability':
    case 'policy_compliance':
    case 'scenario_coverage':
      return <CheckCircle2 size={17} />;
    case 'hallucination_risk':
    case 'tool_error_rate':
    case 'drift_score':
    case 'baseline_drift':
      return <ShieldAlert size={17} />;
    case 'p95_latency_sec':
    case 'cost_per_run_usd':
    case 'total_tokens':
      return <TrendingDown size={17} />;
    default:
      return <Gauge size={17} />;
  }
};

const severityClass = (severity?: string | null): string => {
  switch (normalizeKey(severity)) {
    case 'critical':
      return styles.heatmapCellCritical;
    case 'high':
      return styles.heatmapCellHigh;
    case 'medium':
      return styles.heatmapCellMedium;
    case 'low':
      return styles.heatmapCellLow;
    default:
      return styles.heatmapCellNone;
  }
};

const deltaClass = (direction?: string | null): string => {
  const normalized = normalizeKey(direction);
  if (normalized === 'degraded') {
    return styles.deltaNegative;
  }
  if (normalized === 'improved') {
    return styles.deltaPositive;
  }
  return styles.deltaNeutral;
};

const rowDeltaDirection = (row: RegressionRow): 'degraded' | 'improved' | 'neutral' => {
  const delta = Number(row.delta ?? 0);
  if (!Number.isFinite(delta) || delta === 0) {
    return 'neutral';
  }
  const lowerIsBetter = normalizeKey(row.direction) === 'lower_is_better';
  return lowerIsBetter ? (delta > 0 ? 'degraded' : 'improved') : (delta < 0 ? 'degraded' : 'improved');
};

const anomalyTypeLabel = (value?: string | null): string => {
  const normalized = normalizeKey(value);
  if (normalized.includes('anomaly')) {
    return 'Аномалия';
  }
  return 'Регрессия';
};

const channelIcon = (channel?: string | null) => {
  switch (normalizeKey(channel)) {
    case 'email':
    case 'mail':
      return <Mail size={14} />;
    case 'slack':
    case 'teams':
      return <MessageSquare size={14} />;
    case 'webhook':
      return <Webhook size={14} />;
    default:
      return <Activity size={14} />;
  }
};

const verdictColorClass = (category?: string | null): string => {
  switch (normalizeKey(category)) {
    case 'positive':
      return styles.verdictBarPositive;
    case 'borderline':
      return styles.verdictBarBorderline;
    case 'negative':
      return styles.verdictBarNegative;
    default:
      return styles.verdictBarNeutral;
  }
};

export const TrendsDriftPage: React.FC = () => {
  const { navigate } = useRouter();
  const [agentName, setAgentName] = useState('');
  const [agentLevel, setAgentLevel] = useState('all');
  const [severity, setSeverity] = useState('all');
  const [status, setStatus] = useState('all');
  const [interval, setInterval] = useState<'day' | 'hour'>('day');
  const [selectedMetricCode, setSelectedMetricCode] = useState(DEFAULT_METRIC_CODES[0]);
  const [selectedAgentName, setSelectedAgentName] = useState('');
  const [metricCodes, setMetricCodes] = useState<string[]>(DEFAULT_METRIC_CODES);
  const [metricSearch, setMetricSearch] = useState('');
  const [regressionTab, setRegressionTab] = useState<'all' | 'regressions' | 'anomalies'>('all');
  const [railCollapsed, setRailCollapsed] = useState(false);
  const [startDate, setStartDate] = useState(() => {
    const date = new Date();
    date.setDate(date.getDate() - 7);
    return toDateInput(date);
  });
  const [endDate, setEndDate] = useState(() => toDateInput(new Date()));

  const dateRangeValid = isDateRangeValid(startDate, endDate);
  const comparison = useMemo(() => previousRange(startDate, endDate), [startDate, endDate]);
  const query: TrendsDriftDashboardQuery = useMemo(() => ({
    start: dateRangeValid ? startOfDayIso(startDate) : undefined,
    end: dateRangeValid ? endOfDayIso(endDate) : undefined,
    compareStart: dateRangeValid ? comparison.compareStart : undefined,
    compareEnd: dateRangeValid ? comparison.compareEnd : undefined,
    agentName: agentName || undefined,
    agentLevel: agentLevel === 'all' ? undefined : agentLevel,
    metricCodes: metricCodes.length ? metricCodes : undefined,
    severity: severity === 'all' ? undefined : severity,
    status: status === 'all' ? undefined : status,
    groupBy: 'agent',
    interval,
    selectedMetricCode: selectedMetricCode || metricCodes[0] || undefined,
    selectedAgentName: selectedAgentName || undefined,
    sortBy: 'severity',
    sortDirection: 'desc',
    limit: 50,
  }), [agentLevel, agentName, comparison.compareEnd, comparison.compareStart, dateRangeValid, endDate, interval, metricCodes, selectedAgentName, selectedMetricCode, severity, startDate, status]);
  const { data, isLoading, isFetching, error, refetch } = useTrendsDriftDashboard(query);

  const availableMetrics = useMemo(() => data?.filters?.availableMetricCodes ?? [], [data?.filters?.availableMetricCodes]);
  const availableMetricKey = availableMetrics.join('|');
  const availableLevels = data?.filters?.availableAgentLevels ?? [];
  const trendRows = useMemo(() => chartData(data?.metricTrends ?? []), [data?.metricTrends]);
  const selectedDrift = data?.selectedDrift;
  const selectedMetricOptions = useMemo(
    () => metricCodes.filter((code) => !availableMetrics.length || availableMetrics.includes(code)),
    [availableMetricKey, availableMetrics, metricCodes]
  );
  const visibleMetricOptions = useMemo(() => {
    const normalizedSearch = metricSearch.trim().toLowerCase();
    const matchesSearch = (metricCode: string) => {
      if (!normalizedSearch) {
        return true;
      }
      return metricCode.toLowerCase().includes(normalizedSearch)
        || metricLabel(metricCode, data).toLowerCase().includes(normalizedSearch);
    };
    const preferredCodes = [
      ...metricCodes,
      ...DEFAULT_METRIC_CODES,
      ...(data?.metricTrends ?? []).map((trend) => trend.metricCode),
      ...(data?.kpis ?? []).map((kpi) => kpi.sourceMetricCode ?? kpi.key),
    ];
    const source = normalizedSearch ? availableMetrics : preferredCodes;
    const unique = new Set<string>();
    source.forEach((metricCode) => {
      if (metricCode && availableMetrics.includes(metricCode) && matchesSearch(metricCode)) {
        unique.add(metricCode);
      }
    });
    if (normalizedSearch && unique.size < 16) {
      availableMetrics.forEach((metricCode) => {
        if (matchesSearch(metricCode)) {
          unique.add(metricCode);
        }
      });
    }
    return Array.from(unique).slice(0, normalizedSearch ? 18 : 12);
  }, [availableMetrics, data, metricCodes, metricSearch]);
  const latestTrendPoints = useMemo(() => {
    const points = new Map<string, TrendsDriftDashboardResponse['metricTrends'][number]['points'][number]>();
    (data?.metricTrends ?? []).forEach((trend) => {
      const latest = [...(trend.points ?? [])].reverse().find((point) => point.value !== null && point.value !== undefined);
      if (latest) {
        points.set(trend.metricCode, latest);
      }
    });
    return points;
  }, [data?.metricTrends]);
  const heatmapSummary = useMemo(() => {
    const cells = data?.driftHeatmap?.rows?.flatMap((row) => row.cells ?? []) ?? [];
    const countBySeverity = (severityName: string) => cells.filter((cell) => normalizeKey(cell.severity) === severityName).length;
    return {
      agentCount: data?.driftHeatmap?.rows?.length ?? 0,
      metricCount: data?.driftHeatmap?.metricCodes?.length ?? 0,
      totalCells: cells.length,
      severities: [
        { key: 'critical', count: countBySeverity('critical') },
        { key: 'high', count: countBySeverity('high') },
        { key: 'medium', count: countBySeverity('medium') },
        { key: 'low', count: countBySeverity('low') },
        { key: 'none', count: countBySeverity('none') + countBySeverity('no_data') },
      ],
    };
  }, [data?.driftHeatmap]);
  const visibleRegressions = useMemo(() => {
    const rows = data?.regressions ?? [];
    if (regressionTab === 'regressions') {
      return rows.filter((row) => !normalizeKey(row.anomalyType).includes('anomaly'));
    }
    if (regressionTab === 'anomalies') {
      return rows.filter((row) => normalizeKey(row.anomalyType).includes('anomaly'));
    }
    return rows;
  }, [data?.regressions, regressionTab]);

  const orderedKpis = useMemo(() => {
    const kpis = data?.kpis ?? [];
    return [...kpis].sort((left, right) => {
      const leftIndex = KPI_ORDER.indexOf(left.key);
      const rightIndex = KPI_ORDER.indexOf(right.key);
      return (leftIndex === -1 ? 100 : leftIndex) - (rightIndex === -1 ? 100 : rightIndex);
    });
  }, [data?.kpis]);

  useEffect(() => {
    if (!availableMetrics.length) {
      return;
    }
    setMetricCodes((current) => {
      const supported = current.filter((code) => availableMetrics.includes(code));
      if (supported.length) {
        return supported;
      }
      const defaults = DEFAULT_METRIC_CODES.filter((code) => availableMetrics.includes(code));
      return defaults.length ? defaults : availableMetrics.slice(0, 7);
    });
    setSelectedMetricCode((current) => {
      if (current && availableMetrics.includes(current)) {
        return current;
      }
      return DEFAULT_METRIC_CODES.find((code) => availableMetrics.includes(code)) ?? availableMetrics[0];
    });
  }, [availableMetricKey, availableMetrics]);

  const toggleMetric = (metricCode: string) => {
    setMetricCodes((current) => {
      if (current.includes(metricCode)) {
        const next = current.filter((code) => code !== metricCode);
        return next.length ? next : current;
      }
      return [...current, metricCode].slice(0, 7);
    });
    setSelectedMetricCode(metricCode);
  };

  const selectHeatmapCell = (cell: HeatmapCell) => {
    setRailCollapsed(false);
    setSelectedMetricCode(cell.metricCode);
    setSelectedAgentName(cell.agentName);
  };

  const selectRegressionRow = (row: RegressionRow) => {
    setRailCollapsed(false);
    setSelectedMetricCode(row.metricCode);
    setSelectedAgentName(row.agentName ?? '');
  };

  const openPath = (path?: string | null, fallbackParams: Record<string, string | undefined | null> = {}) => {
    if (!path) {
      return;
    }
    navigate(appendSearch(path, fallbackParams));
  };

  const openPrimaryAnalysis = () => {
    const primaryLink = selectedDrift?.relatedLinks?.find((link) => link.code === 'metric_risk') ?? selectedDrift?.relatedLinks?.[0];
    if (primaryLink?.path) {
      openPath(primaryLink.path);
      return;
    }
    openPath(selectedDrift?.drillDownParams?.metricRiskPath, {
      agentName: selectedDrift?.drillDownParams?.agentName ?? selectedDrift?.agentName ?? undefined,
      start: selectedDrift?.drillDownParams?.start ?? query.start,
      end: selectedDrift?.drillDownParams?.end ?? query.end,
      compareStart: selectedDrift?.drillDownParams?.compareStart ?? query.compareStart,
      compareEnd: selectedDrift?.drillDownParams?.compareEnd ?? query.compareEnd,
    });
  };

  const toolbar = (
    <div className={styles.trendsHeaderControls}>
      <SearchBox
        className={styles.trendsCompactControl}
        size="medium"
        value={agentName}
        onChange={(event) => setAgentName(event.target.value)}
        placeholder="Все агенты"
        aria-label="Поиск агента"
      />
      <Select className={styles.platformCompactSelect} value={interval} onChange={(event) => setInterval(event.target.value as 'day' | 'hour')}>
        <option value="day">7 дн.</option>
        <option value="hour">Час</option>
      </Select>
      <Label className={styles.trendsDateControl}>
        <CalendarDays size={14} />
        <Input className={!dateRangeValid ? styles.inputInvalid : ''} type="date" value={startDate} onChange={(event) => setStartDate(event.target.value)} />
        <span>-</span>
        <Input className={!dateRangeValid ? styles.inputInvalid : ''} type="date" value={endDate} onChange={(event) => setEndDate(event.target.value)} />
      </Label>
      <div className={styles.trendsComparePill}>
        Сравнить с: {formatPeriod(comparison.compareStart, comparison.compareEnd)}
      </div>
      <Select className={styles.platformCompactSelect} value={agentLevel} onChange={(event) => setAgentLevel(event.target.value)}>
        <option value="all">Все уровни</option>
        {availableLevels.map((level) => (
          <option key={level} value={level}>{level}</option>
        ))}
      </Select>
      <span className={styles.trendsFreshness}>{isFetching ? 'Обновление...' : `Обновлено: ${statusLabel(data?.headerMeta?.dataFreshness)}`}</span>
      <Button type="button" className={styles.iconButton} onClick={() => void refetch()} aria-label="Обновить">
        <RefreshCw size={16} />
      </Button>
    </div>
  );

  return (
    <AgentOpsGovernanceTemplate
      title="Тренды и дрейф"
      subtitle="Динамика качества, безопасности, производительности и дрейфа от базовой линии ИИ-агентов"
      toolbar={toolbar}
    >
      {!dateRangeValid ? <div className={styles.fieldHintError}>Дата начала должна быть раньше даты конца.</div> : null}

      {error ? (
        <SectionPanel title="Не удалось загрузить тренды и дрейф">
          <div className={styles.emptyState}>
            <AlertTriangle size={20} />
            <span>{error instanceof Error ? error.message : 'Панель временно недоступна.'}</span>
            <Button type="button" className={styles.secondaryButton} onClick={() => void refetch()}>Повторить</Button>
          </div>
        </SectionPanel>
      ) : null}

      <div className={styles.trendsDriftLayout}>
        <div className={styles.mainColumn}>
          <div className={`${styles.kpiGrid} ${styles.trendsKpiGrid}`}>
            {orderedKpis.map((kpi) => (
              <Button
                key={kpi.key}
                type="button"
                className={`${styles.kpiTile} ${styles.kpiTileInteractive} ${selectedMetricCode === kpi.key ? styles.kpiTileActive : ''}`}
                onClick={() => setSelectedMetricCode(kpi.key)}
                title={readLabel(kpi.severityReason)}
                aria-pressed={selectedMetricCode === kpi.key}
              >
                <div className={styles.kpiTitle}>
                  {kpiIcon(kpi.key)}
                  <span>{metricLabel(kpi.sourceMetricCode ?? kpi.key, data)}</span>
                </div>
                <div className={styles.kpiValueRow}>
                  <strong className={styles.kpiValue}>{readLabel(kpi.formattedValue)}</strong>
                  <span className={`${styles.kpiDelta} ${deltaClass(kpi.deltaDirection)}`}>{readLabel(kpi.formattedDelta)}</span>
                </div>
                <div className={styles.kpiSparkline} aria-hidden="true">
                  {(data?.metricTrends?.find((trend) => trend.metricCode === kpi.key)?.points ?? []).slice(-8).map((point, index) => (
                    <span key={`${point.timestamp ?? index}`} className={cspClassName({ height: `${Math.max(5, Math.min(28, Number(point.value ?? 0) * 28))}px` })} />
                  ))}
                </div>
                <div className={styles.kpiMeta}>
                  <span>{severityLabel(kpi.severity)}</span>
                  <span>n={readLabel(kpi.currentSampleCount)}/{readLabel(kpi.baselineSampleCount)}</span>
                </div>
              </Button>
            ))}
            {isLoading && !data ? Array.from({ length: 10 }).map((_, index) => (
              <div key={index} className={`${styles.kpiTile} ${styles.skeletonBlock}`}>
                <div className={styles.kpiTitle}>Загрузка</div>
                <div className={styles.kpiValue}>...</div>
              </div>
            )) : null}
          </div>

          <SectionPanel title="Тренды метрик">
            <div className={styles.trendControlDeck}>
              <div className={styles.selectedMetricStrip}>
                {selectedMetricOptions.map((metricCode, index) => {
                  const latestPoint = latestTrendPoints.get(metricCode);
                  const active = selectedMetricCode === metricCode;
                  return (
                    <Button
                      key={metricCode}
                      type="button"
                      data-button-height="auto"
                      className={`${styles.metricLegendChip} ${active ? styles.metricLegendChipActive : ''}`}
                      onClick={() => setSelectedMetricCode(metricCode)}
                      aria-pressed={active}
                      title={metricLabel(metricCode, data)}
                    >
                      <i className={cspClassName({ background: TREND_COLORS[index % TREND_COLORS.length] })} />
                      <span>{metricLabel(metricCode, data)}</span>
                      <strong>{readLabel(latestPoint?.formattedValue)}</strong>
                    </Button>
                  );
                })}
              </div>
              <SearchBox
                className={styles.metricSearchControl}
                size="medium"
                value={metricSearch}
                onChange={(event) => setMetricSearch(event.target.value)}
                placeholder="Найти метрику"
                aria-label="Поиск метрики"
              />
            </div>
            <div className={styles.metricOptionRail}>
              {visibleMetricOptions.map((metricCode) => (
                <Button
                  key={metricCode}
                  type="button"
                  className={`${styles.metricOptionButton} ${metricCodes.includes(metricCode) ? styles.metricOptionButtonActive : ''}`}
                  onClick={() => toggleMetric(metricCode)}
                  title={metricCode}
                >
                  <span className={styles.tabButtonLabel}>{metricLabel(metricCode, data)}</span>
                </Button>
              ))}
            </div>
            <div
              className={styles.trendChart}
              role={trendRows.length ? 'img' : undefined}
              aria-label={trendRows.length ? `Тренды метрик: ${data?.metricTrends?.length ?? 0} рядов, ${trendRows.length} периодов.` : undefined}
            >
              {trendRows.length ? (
                <ResponsiveContainer width="100%" height={260} minWidth={1} initialDimension={{ width: 760, height: 260 }}>
                  <LineChart data={trendRows} margin={{ top: 10, right: 20, left: 0, bottom: 0 }}>
                    <CartesianGrid strokeDasharray="3 3" stroke="hsl(var(--info-muted))" />
                    <XAxis dataKey="label" tickLine={false} axisLine={false} minTickGap={20} />
                    <YAxis tickLine={false} axisLine={false} width={42} />
                    <Tooltip
                      labelFormatter={(label) => String(label)}
                      formatter={(value, name) => [readLabel(value as number), metricLabel(String(name), data)]}
                    />
                    {(data?.metricTrends ?? []).map((trend, index) => (
                      <Line
                        key={trend.metricCode}
                        type="monotone"
                        dataKey={trend.metricCode}
                        dot={false}
                        activeDot={{ r: 4 }}
                        strokeWidth={2}
                        stroke={TREND_COLORS[index % TREND_COLORS.length]}
                        connectNulls={false}
                        isAnimationActive={false}
                      />
                    ))}
                  </LineChart>
                </ResponsiveContainer>
              ) : (
                <div className={styles.emptyState}>
                  <BarChart3 size={20} />
                  <span>Нет точек тренда для выбранных фильтров.</span>
                </div>
              )}
            </div>
            {trendRows.length ? (
              <table className={styles.visuallyHidden}>
                <caption>Данные трендов метрик</caption>
                <thead>
                  <tr>
                    <th>Период</th>
                    {(data?.metricTrends ?? []).map((trend) => <th key={trend.metricCode}>{metricLabel(trend.metricCode, data)}</th>)}
                  </tr>
                </thead>
                <tbody>
                  {trendRows.map((row, index) => (
                    <tr key={`${String(row.timestamp)}-${index}`}>
                      <th scope="row">{readLabel(row.label)}</th>
                      {(data?.metricTrends ?? []).map((trend) => <td key={trend.metricCode}>{readLabel(row[trend.metricCode] as number | null)}</td>)}
                    </tr>
                  ))}
                </tbody>
              </table>
            ) : null}
          </SectionPanel>

          <SectionPanel title="Дрейф по агентам и группам метрик">
            <div className={styles.heatmapSummaryBar}>
              <div className={styles.heatmapScopeStats}>
                <span><strong>{heatmapSummary.agentCount}</strong> {pluralRu(heatmapSummary.agentCount, 'агент', 'агента', 'агентов')}</span>
                <span><strong>{heatmapSummary.metricCount}</strong> {pluralRu(heatmapSummary.metricCount, 'метрика', 'метрики', 'метрик')}</span>
                <span><strong>{heatmapSummary.totalCells}</strong> {pluralRu(heatmapSummary.totalCells, 'ячейка', 'ячейки', 'ячеек')}</span>
              </div>
              <div className={styles.heatmapSeverityStack}>
                {heatmapSummary.severities.filter((item) => item.count > 0).map((item) => (
                  <span key={item.key} className={`${styles.heatmapSeverityBadge} ${severityClass(item.key)}`}>
                    {severityLabel(item.key)} <strong>{item.count}</strong>
                  </span>
                ))}
              </div>
            </div>
            <div className={styles.heatmapWrap} aria-label="Тепловая карта дрейфа">
              {data?.driftHeatmap?.rows?.length ? (
                <table className={styles.heatmapTable}>
                  <thead>
                    {(data.driftHeatmap.metricGroups ?? []).length ? (
                      <tr>
                        <th />
                        {data.driftHeatmap.metricGroups?.map((group, index) => (
                          <th key={`${group.groupCode ?? group.groupName ?? 'group'}-${index}`} colSpan={Math.max(group.span ?? group.metricCodes?.length ?? 1, 1)}>
                            {readLabel(group.groupName)}
                          </th>
                        ))}
                      </tr>
                    ) : null}
                    <tr>
                      <th>Агент</th>
                      {data.driftHeatmap.metricCodes.map((metricCode) => (
                        <th key={metricCode}>{metricLabel(metricCode, data)}</th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {data.driftHeatmap.rows.map((row) => (
                      <tr key={row.agentName}>
                        <th>
                          <span>{row.agentName}</span>
                          <small>{readLabel(row.agentLevel)}</small>
                        </th>
                        {row.cells.map((cell) => {
                          const selected = selectedDrift?.metricCode === cell.metricCode && selectedDrift?.agentName === cell.agentName;
                          return (
                            <td key={`${row.agentName}-${cell.metricCode}`}>
                              <Button
                                type="button"
                                className={`${styles.heatmapCell} ${severityClass(cell.severity)} ${selected ? styles.heatmapCellSelected : ''}`}
                                onClick={() => selectHeatmapCell(cell)}
                                title={cell.tooltip ?? `${metricLabel(cell.metricCode, data)}: ${cell.formattedCurrentValue ?? '-'} / ${cell.formattedBaselineValue ?? '-'}`}
                                aria-label={`${row.agentName}, ${metricLabel(cell.metricCode, data)}, текущее ${readLabel(cell.formattedCurrentValue)}, базовое ${readLabel(cell.formattedBaselineValue)}, изменение ${readLabel(cell.formattedDelta)}, уровень ${severityLabel(cell.severity)}`}
                              >
                                <strong>{readLabel(cell.formattedDelta)}</strong>
                                <span>{severityLabel(cell.severity)}</span>
                              </Button>
                            </td>
                          );
                        })}
                      </tr>
                    ))}
                  </tbody>
                </table>
              ) : (
                <div className={styles.emptyState}>
                  <Activity size={20} />
                  <span>Недостаточно данных для построения тепловой карты.</span>
                </div>
              )}
            </div>
            <div className={styles.heatmapLegend}>
              <span>Улучшение</span>
              <div className={styles.heatmapLegendScale} />
              <span>Регрессия</span>
              <small>
                Данные за {formatPeriod(data?.headerMeta?.currentBucketStart, data?.headerMeta?.currentBucketEnd)}; базовая линия {formatPeriod(data?.headerMeta?.baselineWindowStart, data?.headerMeta?.baselineWindowEnd)}
              </small>
            </div>
          </SectionPanel>

          <SectionPanel title="Регрессии и аномалии">
            <div className={styles.regressionToolbar}>
              {(['all', 'regressions', 'anomalies'] as const).map((tab) => (
                <Button
                  key={tab}
                  type="button"
                  className={`${styles.tabButton} ${regressionTab === tab ? styles.tabButtonActive : ''}`}
                  onClick={() => setRegressionTab(tab)}
                >
                  <span className={styles.tabButtonLabel}>
                    {tab === 'all' ? 'Все' : tab === 'regressions' ? 'Регрессии' : 'Аномалии'}
                  </span>
                </Button>
              ))}
              <Select className={styles.platformCompactSelect} value={severity} onChange={(event) => setSeverity(event.target.value)}>
                <option value="all">Все уровни</option>
                <option value="critical">Критический</option>
                <option value="high">Высокий</option>
                <option value="medium">Средний</option>
                <option value="low">Низкий</option>
              </Select>
              <Select className={styles.platformCompactSelect} value={status} onChange={(event) => setStatus(event.target.value)}>
                <option value="all">Все статусы</option>
                <option value="active">Активен</option>
                <option value="watching">Наблюдение</option>
                <option value="resolved">Закрыт</option>
              </Select>
            </div>
            {visibleRegressions.length ? (
              <div className={styles.tableWrap}>
                <table className={styles.dataTable}>
                  <thead>
                    <tr>
                      <th>Время UTC</th>
                      <th>Агент</th>
                      <th>Тип</th>
                      <th>Метрика</th>
                      <th>Изменение</th>
                      <th>Текущее</th>
                      <th>Базовое</th>
                      <th>Окно сравнения</th>
                      <th>Уровень</th>
                      <th>Статус</th>
                      <th />
                    </tr>
                  </thead>
                  <tbody>
                    {visibleRegressions.map((row) => (
                      <tr
                        key={row.anomalyId}
                        className={selectedDrift?.metricCode === row.metricCode && selectedDrift?.agentName === row.agentName ? styles.selectedTableRow : undefined}
                        onClick={() => selectRegressionRow(row)}
                      >
                        <td>{formatDateTime(row.detectedAt)}</td>
                        <td>
                          <div className={styles.metricNameCell}>
                            <span className={styles.metricName}>{readLabel(row.agentName)}</span>
                            <span className={styles.metricCode}>{readLabel(row.agentLevel)}</span>
                          </div>
                        </td>
                        <td><span className={styles.groupPill}>{anomalyTypeLabel(row.anomalyType)}</span></td>
                        <td>
                          <div className={styles.metricNameCell}>
                            <span className={styles.metricName}>{metricLabel(row.metricCode, data)}</span>
                            <span className={styles.metricCode}>{row.metricCode}</span>
                          </div>
                        </td>
                        <td className={deltaClass(rowDeltaDirection(row))}>{readLabel(row.formattedDelta)}</td>
                        <td>{readLabel(row.formattedCurrentValue)}</td>
                        <td>{readLabel(row.formattedBaselineValue)}</td>
                        <td>{readLabel(row.baselineWindowLabel, formatPeriod(data?.headerMeta?.compareStart, data?.headerMeta?.compareEnd))}</td>
                        <td><StatusPill value={row.severity ?? 'none'} /></td>
                        <td><StatusPill value={row.status ?? 'normal'} /></td>
                        <td><ChevronRight size={16} /></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <div className={styles.emptyState}>
                <CheckCircle2 size={20} />
                <span>Активных регрессий для выбранных фильтров нет.</span>
              </div>
            )}
            {data?.pageMeta ? (
              <div className={styles.tablePagination}>
                <span>{data.pageMeta.returned ? `${data.pageMeta.offset + 1}-${data.pageMeta.offset + data.pageMeta.returned}` : '0'} из {data.pageMeta.total}</span>
                <span>Лимит {data.pageMeta.limit}</span>
              </div>
            ) : null}
          </SectionPanel>
        </div>

        <aside className={`${styles.sideColumn} ${styles.selectedDriftRail}`}>
          {railCollapsed ? (
            <Button type="button" className={styles.collapsedRailButton} onClick={() => setRailCollapsed(false)}>
              <ShieldAlert size={16} />
              {selectedDrift ? `${metricLabel(selectedDrift.metricCode, data)}: ${readLabel(selectedDrift.formattedDelta)}` : 'Дрейф не выбран'}
            </Button>
          ) : (
            <SectionPanel title="Обнаружен дрейф">
              {selectedDrift ? (
                <div className={styles.selectedDriftPanel}>
                  <div className={styles.selectedDriftHeader}>
                    <div>
                      <div className={styles.selectedDriftTitleRow}>
                        <ShieldAlert size={18} />
                        <strong>{metricLabel(selectedDrift.metricCode, data)}</strong>
                      </div>
                      <span>{readLabel(selectedDrift.agentName)}</span>
                    </div>
                    <StatusPill value={selectedDrift.severity ?? 'none'} />
                    <Button type="button" className={styles.ghostIconButton} onClick={() => setRailCollapsed(true)} aria-label="Свернуть панель">
                      <X size={16} />
                    </Button>
                  </div>

                  <div className={styles.driftDeltaGrid}>
                    <div>
                      <span>Изменение</span>
                      <strong className={styles.deltaNegative}>{readLabel(selectedDrift.formattedDelta)}</strong>
                    </div>
                    <div>
                      <span>Текущее</span>
                      <strong>{readLabel(selectedDrift.formattedCurrentValue)}</strong>
                    </div>
                    <div>
                      <span>Базовое</span>
                      <strong>{readLabel(selectedDrift.formattedBaselineValue)}</strong>
                    </div>
                  </div>

                  <div className={styles.driftMetaGrid}>
                    <div>
                      <span>Период сравнения</span>
                      <strong>{readLabel(selectedDrift.baselineWindowLabel, formatPeriod(selectedDrift.compareStart, selectedDrift.compareEnd))}</strong>
                    </div>
                    <div>
                      <span>Обнаружено</span>
                      <strong>{formatDateTime(selectedDrift.alertStatus?.lastTriggeredAt ?? data?.headerMeta?.generatedAt)}</strong>
                    </div>
                  </div>

                  <div className={styles.sideList}>
                    <h3>Объяснение дрейфа</h3>
                    <p className={styles.panelSubtitle}>{selectedDrift.severityReason ?? selectedDrift.explanation}</p>
                    <Button type="button" className={styles.linkButton} onClick={openPrimaryAnalysis}>
                      Подробнее в анализе дрейфа <ArrowRight size={14} />
                    </Button>
                  </div>

                  {(selectedDrift.recentChanges ?? []).length ? (
                    <div className={styles.sideList}>
                      <h3>Последние изменения</h3>
                      {(selectedDrift.recentChanges ?? []).slice(0, 5).map((change, index) => (
                        <div key={`${change.entityType}-${change.entityName}-${change.changedAt ?? index}`} className={styles.recommendationItem}>
                          <strong>{readLabel(change.entityName, recentChangeEntityLabel(change.entityType))}</strong>
                          <span>
                            <Activity size={13} /> {recentChangeEntityLabel(change.entityType)} · {recentChangeActionLabel(change.action)}
                            {' · '}
                            {formatDateTime(change.changedAt)}
                            {change.actor ? ` · ${change.actor}` : ''}
                          </span>
                        </div>
                      ))}
                    </div>
                  ) : null}

                  <div className={styles.sideList}>
                    <h3>Затронутые агенты ({selectedDrift.affectedAgents?.length ?? 0})</h3>
                    {(selectedDrift.affectedAgents ?? []).length ? selectedDrift.affectedAgents?.map((agent) => (
                      <div key={`${agent.agentName}-${agent.severity}`} className={styles.sideListItem}>
                        <span><Bot size={14} /> {readLabel(agent.agentName)}</span>
                        <strong>{readLabel(agent.formattedCurrentValue)} <small className={styles.deltaNegative}>{readLabel(agent.formattedDelta)}</small></strong>
                      </div>
                    )) : <p className={styles.panelSubtitle}>Нет активных затронутых агентов.</p>}
                  </div>

                  <div className={styles.sideList}>
                    <h3>Изменение вердиктов</h3>
                    {(selectedDrift.verdictDistribution ?? []).length ? selectedDrift.verdictDistribution?.map((item) => (
                      <div key={item.category ?? item.label} className={styles.verdictDistributionRow}>
                        <span>{verdictLabel(item.category ?? item.label)}</span>
                        <div className={styles.verdictBarTrack}>
                          <i  className={cspClassName({ width: `${Math.max(0, Math.min(100, Number(item.currentPercent ?? 0)))}%` }, verdictColorClass(item.category))} />
                        </div>
                        <strong>{readLabel(item.formattedCurrentPercent)}</strong>
                        <small className={Number(item.deltaPercent ?? 0) > 0 ? styles.deltaNegative : styles.deltaPositive}>{readLabel(item.formattedDeltaPercent)}</small>
                      </div>
                    )) : <p className={styles.panelSubtitle}>Данных по распределению вердиктов нет.</p>}
                  </div>

                  <div className={styles.sideList}>
                    <h3>Статус алерта</h3>
                    {selectedDrift.alertStatus ? (
                      <>
                        <div className={styles.sideListItem}><span>Состояние</span><strong>{statusLabel(selectedDrift.alertStatus.status)}</strong></div>
                        <div className={styles.sideListItem}><span>Уровень</span><strong>{severityLabel(selectedDrift.alertStatus.level)}</strong></div>
                        <div className={styles.sideListItem}><span>Создан</span><strong>{formatDateTime(selectedDrift.alertStatus.createdAt)}</strong></div>
                        <div className={styles.channelList}>
                          {(selectedDrift.alertStatus.channels?.length ? selectedDrift.alertStatus.channels : [selectedDrift.alertStatus.channel]).filter(Boolean).map((channel) => (
                            <span key={channel}>{channelIcon(channel)} {channelLabel(channel)}</span>
                          ))}
                        </div>
                      </>
                    ) : (
                      <p className={styles.panelSubtitle}>Алерт не найден, дрейф рассчитан из метрик.</p>
                    )}
                  </div>

                  <div className={styles.sideList}>
                    <h3>Рекомендуемые действия</h3>
                    {(selectedDrift.recommendedActions ?? []).length > 0 ? (
                      (selectedDrift.recommendedActions ?? []).slice(0, 5).map((action) => (
                        <div key={action.code ?? action.title ?? action.actionType} className={styles.recommendationItem}>
                          <strong>{readLabel(action.title)}</strong>
                          <span>{readLabel(action.description)}</span>
                        </div>
                      ))
                    ) : (
                      <p className={styles.panelSubtitle}>Сохраненные рекомендации для выбранного дрейфа не найдены.</p>
                    )}
                  </div>

                  <Button type="button" className={styles.primaryButton} onClick={openPrimaryAnalysis}>
                    Открыть анализ дрейфа <ArrowRight size={16} />
                  </Button>
                </div>
              ) : (
                <div className={styles.emptyState}>
                  <AlertTriangle size={20} />
                  <span>Критический дрейф не обнаружен или ячейка еще не выбрана.</span>
                </div>
              )}
            </SectionPanel>
          )}

          <SectionPanel title="Качество данных">
            <div className={styles.sideList}>
              <div className={styles.sideListItem}><span>Статус</span><strong>{statusLabel(data?.dataQuality?.status)}</strong></div>
              <div className={styles.sideListItem}><span>Текущие замеры</span><strong>{readLabel(data?.dataQuality?.currentSampleCount)}</strong></div>
              <div className={styles.sideListItem}><span>Базовые замеры</span><strong>{readLabel(data?.dataQuality?.baselineSampleCount)}</strong></div>
              <div className={styles.sideListItem}><span>Свежесть</span><strong>{statusLabel(data?.headerMeta?.dataFreshness)}</strong></div>
            </div>
            {(data?.dataQuality?.warnings ?? []).length ? (
              <div className={styles.warningList}>
                {data?.dataQuality?.warnings?.map((warning) => (
                  <span key={warning}>{warning}</span>
                ))}
              </div>
            ) : null}
          </SectionPanel>
        </aside>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
