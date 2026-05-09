import React, { useEffect, useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  BarChart3,
  CheckCircle2,
  Gauge,
  Search,
  ShieldAlert,
  TrendingDown,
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

type HeatmapCell = TrendsDriftDashboardResponse['driftHeatmap']['rows'][number]['cells'][number];
type TrendSeries = TrendsDriftDashboardResponse['metricTrends'][number];

const TREND_COLORS = ['#2563eb', '#16a34a', '#dc2626', '#7c3aed', '#f97316', '#0891b2', '#b91c1c'];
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
const CODE_WORD_LABELS: Record<string, string> = {
  success: 'успешность',
  rate: 'доля',
  reliability: 'надежность',
  hallucination: 'галлюцинации',
  risk: 'риск',
  policy: 'политики',
  compliance: 'соответствие',
  p95: 'p95',
  latency: 'задержка',
  sec: 'секунды',
  cost: 'стоимость',
  per: 'за',
  run: 'запуск',
  usd: 'доллары США',
  total: 'общее',
  token: 'токен',
  tokens: 'токены',
  usage: 'использование',
  tool: 'инструмент',
  error: 'ошибка',
  traceability: 'трассируемость',
  completeness: 'полнота',
  scenario: 'сценарий',
  coverage: 'покрытие',
  baseline: 'базовая линия',
  drift: 'дрейф',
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
  critical: 'Критично',
  high: 'Высокая',
  medium: 'Средняя',
  low: 'Низкая',
  none: 'Норма',
});

const statusLabel = (value?: string | null): string => labelFromMap(value, {
  open: 'Открыт',
  active: 'Активно',
  watching: 'Под наблюдением',
  suppressed: 'Подавлен',
  normal: 'Норма',
  resolved: 'Закрыто',
  closed: 'Закрыто',
  insufficient_data: 'Мало данных',
  full_data: 'Полные данные',
  partial_data: 'Частичные данные',
  no_data: 'Нет данных',
  fresh: 'Свежие',
  recent: 'Недавние',
  stale: 'Устарели',
});

const verdictLabel = (value?: string | null): string => labelFromMap(value, {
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
  teams: 'Microsoft Teams',
});

const fallbackMetricLabel = (metricCode: string): string => {
  const translated = metricCode
    .split(/[_\s-]+/)
    .filter(Boolean)
    .map((part) => CODE_WORD_LABELS[normalizeKey(part)] ?? part)
    .join(' ');
  return translated || metricCode;
};

const metricLabel = (metricCode: string, data?: TrendsDriftDashboardResponse): string => {
  const knownLabel = METRIC_LABELS[normalizeKey(metricCode)];
  if (knownLabel) {
    return knownLabel;
  }
  const fromTrend = data?.metricTrends?.find((trend) => trend.metricCode === metricCode)?.metricName;
  const index = data?.driftHeatmap?.metricCodes?.indexOf(metricCode) ?? -1;
  const fromHeatmap = index >= 0 ? data?.driftHeatmap?.metricNames?.[index] : undefined;
  return fromTrend || fromHeatmap || fallbackMetricLabel(metricCode);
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

const kpiIcon = (key?: string | null) => {
  switch (normalizeKey(key)) {
    case 'success_rate':
    case 'reliability':
    case 'policy_compliance':
    case 'scenario_coverage':
      return <CheckCircle2 size={18} />;
    case 'hallucination_risk':
    case 'tool_error_rate':
    case 'drift_score':
    case 'baseline_drift':
      return <ShieldAlert size={18} />;
    case 'p95_latency_sec':
    case 'cost_per_run_usd':
    case 'total_tokens':
      return <TrendingDown size={18} />;
    default:
      return <Gauge size={18} />;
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

export const TrendsDriftPage: React.FC = () => {
  const { navigate } = useRouter();
  const [agentName, setAgentName] = useState('');
  const [agentLevel, setAgentLevel] = useState('all');
  const [severity, setSeverity] = useState('all');
  const [status, setStatus] = useState('all');
  const [interval, setInterval] = useState<'day' | 'hour'>('day');
  const [selectedMetricCode, setSelectedMetricCode] = useState('');
  const [selectedAgentName, setSelectedAgentName] = useState('');
  const [metricCodes, setMetricCodes] = useState<string[]>([]);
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
  const { data, isLoading, isFetching, error } = useTrendsDriftDashboard(query);

  const availableMetrics = useMemo(() => data?.filters?.availableMetricCodes ?? [], [data?.filters?.availableMetricCodes]);
  const availableMetricKey = availableMetrics.join('|');
  const availableLevels = data?.filters?.availableAgentLevels ?? [];
  const trendRows = useMemo(() => chartData(data?.metricTrends ?? []), [data?.metricTrends]);
  const selectedDrift = data?.selectedDrift;

  useEffect(() => {
    if (!availableMetrics.length) {
      return;
    }
    setMetricCodes((current) => {
      const supported = current.filter((code) => availableMetrics.includes(code));
      return supported.length ? supported : availableMetrics.slice(0, 7);
    });
    setSelectedMetricCode((current) => (current && availableMetrics.includes(current) ? current : availableMetrics[0]));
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
    setSelectedMetricCode(cell.metricCode);
    setSelectedAgentName(cell.agentName);
  };

  const openMetricRisk = (metricCode?: string | null) => {
    if (metricCode) {
      const drillDown = selectedDrift?.drillDownParams ?? {};
      const path = drillDown.metricRiskPath ?? `/agentops/metrics/${metricCode}/risk-dashboard`;
      navigate(appendSearch(path, {
        agentName: drillDown.agentName ?? selectedDrift?.agentName ?? undefined,
        start: drillDown.start ?? query.start,
        end: drillDown.end ?? query.end,
      }));
    }
  };

  const openSignalAnomalies = (metricCode?: string | null) => {
    if (metricCode) {
      const drillDown = selectedDrift?.drillDownParams ?? {};
      const path = drillDown.signalAnomaliesPath ?? `/agentops/signal-anomalies${buildSearch({ signalCode: metricCode })}`;
      navigate(appendSearch(path, {
        agentName: drillDown.agentName ?? selectedDrift?.agentName ?? undefined,
        start: drillDown.start ?? query.start,
        end: drillDown.end ?? query.end,
      }));
    }
  };

  const openRunInspector = () => {
    const path = selectedDrift?.drillDownParams?.runInspectorPath;
    if (path) {
      navigate(path);
    }
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Тренды и дрейф"
      subtitle="Динамика метрик агентов, отклонения от базовой линии и активные регрессии"
      toolbar={isFetching ? <span className={styles.pageSubtitle}>Обновление...</span> : null}
    >
      <SectionPanel title="Фильтры">
        <div className={styles.filterBar}>
          <label className={styles.filterControl}>
            Начало
            <input
              className={`${styles.input} ${!dateRangeValid ? styles.inputInvalid : ''}`}
              type="date"
              value={startDate}
              onChange={(event) => setStartDate(event.target.value)}
            />
          </label>
          <label className={styles.filterControl}>
            Конец
            <input
              className={`${styles.input} ${!dateRangeValid ? styles.inputInvalid : ''}`}
              type="date"
              value={endDate}
              onChange={(event) => setEndDate(event.target.value)}
            />
          </label>
          <label className={styles.filterControl}>
            Агент
            <span className={styles.inputWithIcon}>
              <Search size={16} />
              <input
                className={styles.input}
                value={agentName}
                onChange={(event) => setAgentName(event.target.value)}
                placeholder="Имя агента"
              />
            </span>
          </label>
          <label className={styles.filterControl}>
            Уровень
            <select className={styles.select} value={agentLevel} onChange={(event) => setAgentLevel(event.target.value)}>
              <option value="all">Все уровни</option>
              {availableLevels.map((level) => (
                <option key={level} value={level}>{level}</option>
              ))}
            </select>
          </label>
          <label className={styles.filterControl}>
            Серьезность
            <select className={styles.select} value={severity} onChange={(event) => setSeverity(event.target.value)}>
              <option value="all">Все</option>
              <option value="critical">Критично</option>
              <option value="high">Высокая</option>
              <option value="medium">Средняя</option>
              <option value="low">Низкая</option>
            </select>
          </label>
          <label className={styles.filterControl}>
            Статус
            <select className={styles.select} value={status} onChange={(event) => setStatus(event.target.value)}>
              <option value="all">Все</option>
              <option value="active">Активно</option>
              <option value="watching">Под наблюдением</option>
              <option value="normal">Норма</option>
              <option value="insufficient_data">Мало данных</option>
            </select>
          </label>
          <label className={styles.filterControl}>
            Интервал
            <select className={styles.select} value={interval} onChange={(event) => setInterval(event.target.value as 'day' | 'hour')}>
              <option value="day">День</option>
              <option value="hour">Час</option>
            </select>
          </label>
        </div>
        {!dateRangeValid ? <div className={styles.fieldHintError}>Дата начала должна быть раньше даты конца.</div> : null}
        <div className={styles.metricToggleRow}>
          {availableMetrics.map((metricCode) => (
            <button
              key={metricCode}
              type="button"
              className={`${styles.tabButton} ${metricCodes.includes(metricCode) ? styles.tabButtonActive : ''}`}
              onClick={() => toggleMetric(metricCode)}
            >
              <span className={styles.tabButtonLabel}>{metricLabel(metricCode, data)}</span>
            </button>
          ))}
        </div>
      </SectionPanel>

      {error ? (
        <SectionPanel title="Ошибка загрузки">
          <div className={styles.emptyState}>
            <AlertTriangle size={20} />
            <span>{error instanceof Error ? error.message : 'Не удалось загрузить панель.'}</span>
          </div>
        </SectionPanel>
      ) : null}

      <div className={styles.kpiGrid}>
        {(data?.kpis ?? []).map((kpi) => (
          <button
            key={kpi.key}
            type="button"
            className={`${styles.kpiTile} ${styles.kpiTileInteractive} ${selectedMetricCode === kpi.key ? styles.kpiTileActive : ''}`}
            onClick={() => setSelectedMetricCode(kpi.key)}
          >
            <div className={styles.kpiTitle}>
              {kpiIcon(kpi.key)}
              <span>{metricLabel(kpi.sourceMetricCode ?? kpi.key, data)}</span>
            </div>
            <div className={styles.kpiValue}>{readLabel(kpi.formattedValue)}</div>
            <div className={`${styles.kpiMeta} ${deltaClass(kpi.deltaDirection)}`}>
              <span>{readLabel(kpi.formattedDelta)}</span>
              <span>{severityLabel(kpi.severity)}</span>
            </div>
          </button>
        ))}
        {isLoading && !data ? (
          <div className={styles.kpiTile}>
            <div className={styles.kpiTitle}>Загрузка</div>
            <div className={styles.kpiValue}>...</div>
          </div>
        ) : null}
      </div>

      <div className={styles.trendsDriftLayout}>
        <div className={styles.mainColumn}>
          <SectionPanel title="Тренды по метрикам">
            <div className={styles.trendChart}>
              {trendRows.length ? (
                <ResponsiveContainer width="100%" height={320} minWidth={0}>
                  <LineChart data={trendRows} margin={{ top: 10, right: 20, left: 0, bottom: 0 }}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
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
                        strokeWidth={2}
                        stroke={TREND_COLORS[index % TREND_COLORS.length]}
                        connectNulls={false}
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
          </SectionPanel>

          <SectionPanel title="Дрейф: агент × метрика">
            <div className={styles.heatmapWrap}>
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
                        {row.cells.map((cell) => (
                          <td key={`${row.agentName}-${cell.metricCode}`}>
                            <button
                              type="button"
                              className={`${styles.heatmapCell} ${severityClass(cell.severity)}`}
                              onClick={() => selectHeatmapCell(cell)}
                              title={`${metricLabel(cell.metricCode, data)}: ${cell.formattedCurrentValue ?? '-'} / ${cell.formattedBaselineValue ?? '-'}`}
                            >
                              <strong>{readLabel(cell.formattedDelta)}</strong>
                              <span>{severityLabel(cell.severity)}</span>
                            </button>
                          </td>
                        ))}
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
          </SectionPanel>

          <SectionPanel title="Регрессии и аномалии">
            {data?.regressions?.length ? (
              <div className={styles.tableWrap}>
                <table className={styles.dataTable}>
                  <thead>
                    <tr>
                      <th>Время</th>
                      <th>Агент</th>
                      <th>Метрика</th>
                      <th>Серьезность</th>
                      <th>Отклонение</th>
                      <th>z-оценка</th>
                      <th>Длительность</th>
                      <th>Запуски</th>
                      <th>Статус</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.regressions.map((row) => (
                      <tr
                        key={row.anomalyId}
                        className={selectedDrift?.metricCode === row.metricCode && selectedDrift?.agentName === row.agentName ? styles.selectedTableRow : undefined}
                        onClick={() => {
                          setSelectedMetricCode(row.metricCode);
                          setSelectedAgentName(row.agentName ?? '');
                        }}
                      >
                        <td>{formatDateTime(row.detectedAt)}</td>
                        <td>
                          <div className={styles.metricNameCell}>
                            <span className={styles.metricName}>{readLabel(row.agentName)}</span>
                            <span className={styles.metricCode}>{readLabel(row.agentLevel)}</span>
                          </div>
                        </td>
                        <td>
                          <div className={styles.metricNameCell}>
                            <span className={styles.metricName}>{readLabel(row.metricName)}</span>
                            <span className={styles.metricCode}>{row.metricCode}</span>
                          </div>
                        </td>
                        <td><StatusPill value={row.severity ?? 'none'} /></td>
                        <td>{readLabel(row.formattedDelta)}</td>
                        <td>{readLabel(row.zScore)}</td>
                        <td>{readLabel(row.duration)}</td>
                        <td>{readLabel(row.linkedRunCount)}</td>
                        <td><StatusPill value={row.status ?? 'normal'} /></td>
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
          </SectionPanel>
        </div>

        <aside className={styles.sideColumn}>
          <SectionPanel title={selectedDrift?.title ?? 'Выбранный дрейф'}>
            {selectedDrift ? (
              <div className={styles.selectedDriftPanel}>
                <div className={styles.selectedDriftHeader}>
                  <StatusPill value={selectedDrift.severity ?? 'none'} />
                  <StatusPill value={selectedDrift.status ?? 'normal'} />
                </div>
                <p className={styles.panelSubtitle}>{selectedDrift.explanation}</p>
                <div className={styles.driftStatGrid}>
                  <div>
                    <span>Отклонение</span>
                    <strong>{readLabel(selectedDrift.formattedDelta)}</strong>
                  </div>
                  <div>
                    <span>z-оценка</span>
                    <strong>{readLabel(selectedDrift.zScore)}</strong>
                  </div>
                  <div>
                    <span>Период</span>
                    <strong>{formatDateTime(selectedDrift.periodStart)} - {formatDateTime(selectedDrift.periodEnd)}</strong>
                  </div>
                  <div>
                    <span>Базовая линия</span>
                    <strong>{formatDateTime(selectedDrift.compareStart)} - {formatDateTime(selectedDrift.compareEnd)}</strong>
                  </div>
                </div>
                <div className={styles.sideActionRow}>
                  <button type="button" className={styles.secondaryButton} onClick={() => openMetricRisk(selectedDrift.metricCode)}>
                    <Gauge size={16} />
                    Метрика
                  </button>
                  <button type="button" className={styles.secondaryButton} onClick={() => openSignalAnomalies(selectedDrift.metricCode)}>
                    <ShieldAlert size={16} />
                    Сигналы
                  </button>
                  {selectedDrift.drillDownParams?.runInspectorPath ? (
                    <button type="button" className={styles.secondaryButton} onClick={openRunInspector}>
                      <Activity size={16} />
                      Запуск
                    </button>
                  ) : null}
                </div>
                <div className={styles.sideList}>
                  <h3>Затронутые агенты</h3>
                  {(selectedDrift.affectedAgents ?? []).length ? selectedDrift.affectedAgents?.map((agent) => (
                    <div key={`${agent.agentName}-${agent.severity}`} className={styles.sideListItem}>
                      <span>{readLabel(agent.agentName)}</span>
                      <strong>{readLabel(agent.formattedDelta)}</strong>
                    </div>
                  )) : <p className={styles.panelSubtitle}>Нет активных затронутых агентов.</p>}
                </div>
                <div className={styles.sideList}>
                  <h3>Измененные вердикты</h3>
                  {(selectedDrift.verdictChanges ?? []).length ? selectedDrift.verdictChanges?.map((change) => (
                    <div key={`${change.agentName}-${change.toVerdict}`} className={styles.sideListItem}>
                      <span>{readLabel(change.agentName)}</span>
                      <strong>{verdictLabel(change.fromVerdict)} → {verdictLabel(change.toVerdict)}</strong>
                    </div>
                  )) : <p className={styles.panelSubtitle}>Изменений вердиктов не найдено.</p>}
                </div>
                <div className={styles.sideList}>
                  <h3>Распределение вердиктов</h3>
                  {(selectedDrift.verdictDistribution ?? []).length ? selectedDrift.verdictDistribution?.map((item) => (
                    <div key={item.category ?? item.label} className={styles.sideListItem}>
                      <span>{readLabel(item.label)}</span>
                      <strong>{readLabel(item.formattedCurrentPercent)} · {readLabel(item.formattedDeltaPercent)}</strong>
                    </div>
                  )) : <p className={styles.panelSubtitle}>Данных по распределению вердиктов нет.</p>}
                </div>
                <div className={styles.sideList}>
                  <h3>Статус алерта</h3>
                  {selectedDrift.alertStatus ? (
                    <>
                      <div className={styles.sideListItem}>
                        <span>Уровень</span>
                        <strong>{severityLabel(selectedDrift.alertStatus.level)}</strong>
                      </div>
                      <div className={styles.sideListItem}>
                        <span>Состояние</span>
                        <strong>{statusLabel(selectedDrift.alertStatus.status)}</strong>
                      </div>
                      <div className={styles.sideListItem}>
                        <span>Открыт</span>
                        <strong>{formatDateTime(selectedDrift.alertStatus.openedAt ?? selectedDrift.alertStatus.createdAt)}</strong>
                      </div>
                      <div className={styles.sideListItem}>
                        <span>Последнее срабатывание</span>
                        <strong>{formatDateTime(selectedDrift.alertStatus.lastTriggeredAt)}</strong>
                      </div>
                      <div className={styles.sideListItem}>
                        <span>Частота</span>
                        <strong>{readLabel(selectedDrift.alertStatus.frequency)}</strong>
                      </div>
                      <div className={styles.sideListItem}>
                        <span>Канал</span>
                        <strong>{readLabel(
                          selectedDrift.alertStatus.channels?.length
                            ? selectedDrift.alertStatus.channels.map(channelLabel).join(', ')
                            : channelLabel(selectedDrift.alertStatus.channel),
                        )}</strong>
                      </div>
                      <div className={styles.sideListItem}>
                        <span>Источник</span>
                        <strong>{readLabel(selectedDrift.alertStatus.sourceAlertId)}</strong>
                      </div>
                    </>
                  ) : (
                    <div className={styles.emptyState}>Активный алерт для выбранного дрейфа не найден.</div>
                  )}
                </div>
                <div className={styles.sideList}>
                  <h3>Рекомендованные действия</h3>
                  {(selectedDrift.recommendedActions ?? []).length > 0 ? (
                    (selectedDrift.recommendedActions ?? []).map((action) => (
                      <div key={action.code ?? action.title ?? action.actionType} className={styles.recommendationItem}>
                        <strong>{readLabel(action.title)}</strong>
                        <span>{readLabel(action.description)}</span>
                      </div>
                    ))
                  ) : (
                    <div className={styles.emptyState}>
                      Сохраненные рекомендации для выбранного дрейфа не найдены.
                    </div>
                  )}
                </div>
              </div>
            ) : (
              <div className={styles.emptyState}>
                <AlertTriangle size={20} />
                <span>Выберите ячейку тепловой карты или дождитесь появления регрессий.</span>
              </div>
            )}
          </SectionPanel>

          <SectionPanel title="Качество данных">
            <div className={styles.sideList}>
              <div className={styles.sideListItem}>
                <span>Статус</span>
                <strong>{statusLabel(data?.dataQuality?.status)}</strong>
              </div>
              <div className={styles.sideListItem}>
                <span>Текущие замеры</span>
                <strong>{readLabel(data?.dataQuality?.currentSampleCount)}</strong>
              </div>
              <div className={styles.sideListItem}>
                <span>Замеры базовой линии</span>
                <strong>{readLabel(data?.dataQuality?.baselineSampleCount)}</strong>
              </div>
              <div className={styles.sideListItem}>
                <span>Свежесть</span>
                <strong>{statusLabel(data?.headerMeta?.dataFreshness)}</strong>
              </div>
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
