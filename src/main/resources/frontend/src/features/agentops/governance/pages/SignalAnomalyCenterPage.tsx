import React, { useMemo, useState } from 'react';
import {
  Activity,
  AlertTriangle,
  Bell,
  CheckCircle2,
  DatabaseZap,
  Gauge,
  Search,
  ShieldAlert,
  TrendingDown,
} from 'lucide-react';
import {
  CartesianGrid,
  Line,
  LineChart,
  ReferenceArea,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { StatusPill } from '../components/atoms/StatusPill';
import { useSignalAnomalyDashboard } from '../hooks/useAgentOpsGovernanceQueries';
import { SignalAnomalyDashboardQuery, SignalAnomalyDashboardResponse } from '../types';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Input, Label, SearchBox, Select } from '../components/GovernanceControls';

type SignalCard = SignalAnomalyDashboardResponse['signals'][number];

const normalizeKey = (value?: string | null): string => value?.trim().toLowerCase().replaceAll('-', '_') ?? '';

const readLabel = (value?: string | number | null, fallback = '-'): string => {
  if (value === null || value === undefined) {
    return fallback;
  }
  const text = String(value);
  return text.trim() ? text : fallback;
};

const statusLabel = (value?: string | null): string => {
  const labels: Record<string, string> = {
    active: 'Активно',
    resolved: 'Закрыто',
    watching: 'Наблюдение',
    normal: 'Норма',
    critical: 'Критично',
    high: 'Высокая',
    medium: 'Средняя',
    low: 'Низкая',
    none: 'Нет',
    insufficient_data: 'Мало данных',
    partial_data: 'Частично',
    ok: 'ОК',
    no_data: 'Нет данных',
  };
  return labels[normalizeKey(value)] ?? readLabel(value);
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

const severityIcon = (value?: string | null) => {
  const normalized = normalizeKey(value);
  if (normalized === 'critical' || normalized === 'high') {
    return <ShieldAlert size={18} />;
  }
  if (normalized === 'normal' || normalized === 'none') {
    return <CheckCircle2 size={18} />;
  }
  return <AlertTriangle size={18} />;
};

const kpiIcon = (code?: string) => {
  switch (normalizeKey(code)) {
    case 'active_anomalies':
      return <Bell size={18} />;
    case 'critical_spikes':
      return <ShieldAlert size={18} />;
    case 'signal_drift':
      return <Activity size={18} />;
    case 'broken_sources':
      return <DatabaseZap size={18} />;
    case 'confidence_loss':
      return <TrendingDown size={18} />;
    default:
      return <Gauge size={18} />;
  }
};

const chartData = (signal?: SignalCard | null) =>
  signal?.series?.map((point) => ({
    timestamp: point.timestamp,
    label: formatDateTime(point.timestamp),
    observed: point.observedValue,
    expectedMin: point.expectedMin,
    expectedMax: point.expectedMax,
    anomalous: point.anomalous,
    severity: point.severity,
  })) ?? [];

const chartSeriesLabel = (name: string): string => {
  const labels: Record<string, string> = {
    observed: 'Наблюдаемое',
    expectedMin: 'Нижняя граница ожидания',
    expectedMax: 'Верхняя граница ожидания',
    anomalous: 'Аномалия',
    severity: 'Критичность',
  };
  return labels[name] ?? name;
};

export const SignalAnomalyCenterPage: React.FC = () => {
  const { navigate } = useRouter();
  const [agentName, setAgentName] = useState('');
  const [agentLevel, setAgentLevel] = useState('all');
  const [environment, setEnvironment] = useState('');
  const [severity, setSeverity] = useState('all');
  const [status, setStatus] = useState('all');
  const [selectedSignalCode, setSelectedSignalCode] = useState('');
  const [startDate, setStartDate] = useState(() => {
    const date = new Date();
    date.setDate(date.getDate() - 1);
    return toDateInput(date);
  });
  const [endDate, setEndDate] = useState(() => toDateInput(new Date()));
  const dateRangeValid = isDateRangeValid(startDate, endDate);
  const comparison = useMemo(() => previousRange(startDate, endDate), [startDate, endDate]);
  const query: SignalAnomalyDashboardQuery = useMemo(() => ({
    start: dateRangeValid ? startOfDayIso(startDate) : undefined,
    end: dateRangeValid ? endOfDayIso(endDate) : undefined,
    compareStart: dateRangeValid ? comparison.compareStart : undefined,
    compareEnd: dateRangeValid ? comparison.compareEnd : undefined,
    agentName: agentName || undefined,
    agentLevel: agentLevel === 'all' ? undefined : agentLevel,
    environment: environment || undefined,
    severity: severity === 'all' ? undefined : severity,
    status: status === 'all' ? undefined : status,
    signalCode: selectedSignalCode || undefined,
    limit: 50,
    relatedRunLimit: 8,
  }), [agentLevel, agentName, comparison.compareEnd, comparison.compareStart, dateRangeValid, endDate, environment, selectedSignalCode, severity, startDate, status]);
  const { data, isLoading, isFetching, error } = useSignalAnomalyDashboard(query);
  const selectedSignal = data?.signals?.find((signal) => signal.signalCode === (data.headerMeta?.selectedSignalCode ?? selectedSignalCode))
    ?? data?.signals?.[0]
    ?? null;
  const selectedDetails = data?.selectedSignal;
  const signalChartData = useMemo(() => chartData(selectedSignal), [selectedSignal]);
  const anomalyWindows = selectedSignal?.anomalyWindows ?? [];

  const selectSignal = (signalCode: string) => {
    setSelectedSignalCode(signalCode);
  };

  const openRunInspector = (path?: string | null, runId?: string | null) => {
    if (path) {
      navigate(path);
      return;
    }
    if (runId) {
      navigate(`/agentops/run-inspector${buildSearch({ runId, selectedSignalCode: selectedSignal?.signalCode })}`);
    }
  };

  const openMetric = (metricCode?: string | null) => {
    if (metricCode) {
      navigate(`/agentops/metrics/${metricCode}/risk-dashboard`);
    }
  };

  return (
    <AgentOpsGovernanceTemplate
      title="Аномалии сигналов"
      subtitle="Операционный центр обнаружения всплесков, дрейфа и проблем источников AgentOps"
      toolbar={isFetching ? <span className={styles.pageSubtitle}>Обновление...</span> : null}
    >
      <SectionPanel title="Фильтры">
        <div className={styles.filterBar}>
          <Label className={styles.filterControl}>
            Начало
            <Input
              className={`${styles.input} ${!dateRangeValid ? styles.inputInvalid : ''}`}
              type="date"
              value={startDate}
              aria-invalid={!dateRangeValid}
              onChange={(event) => setStartDate(event.target.value)}
            />
          </Label>
          <Label className={styles.filterControl}>
            Конец
            <Input
              className={`${styles.input} ${!dateRangeValid ? styles.inputInvalid : ''}`}
              type="date"
              value={endDate}
              aria-invalid={!dateRangeValid}
              onChange={(event) => setEndDate(event.target.value)}
            />
          </Label>
          <Label className={styles.filterControl}>
            Сигнал
            <Select value={selectedSignalCode} onChange={(event) => setSelectedSignalCode(event.target.value)}>
              <option value="">Все сигналы</option>
              {(data?.filters?.signalCodes ?? []).map((signalCode) => (
                <option key={signalCode} value={signalCode}>{signalCode}</option>
              ))}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Критичность
            <Select value={severity} onChange={(event) => setSeverity(event.target.value)}>
              <option value="all">Все</option>
              {(data?.filters?.severities ?? ['critical', 'high', 'medium', 'low']).map((item) => (
                <option key={item} value={item}>{statusLabel(item)}</option>
              ))}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Статус
            <Select value={status} onChange={(event) => setStatus(event.target.value)}>
              <option value="all">Все</option>
              {(data?.filters?.statuses ?? ['active', 'watching', 'resolved']).map((item) => (
                <option key={item} value={item}>{statusLabel(item)}</option>
              ))}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Агент
            <SearchBox
              className={styles.inputWithIcon}
              size="medium"
              value={agentName}
              onChange={(event) => setAgentName(event.target.value)}
              placeholder="Исследовательский агент"
              aria-label="Поиск агента"
            />
          </Label>
          <Label className={styles.filterControl}>
            Уровень
            <Select value={agentLevel} onChange={(event) => setAgentLevel(event.target.value)}>
              <option value="all">Все</option>
              {['L6', 'L5', 'L4', 'L3', 'L2'].map((level) => (
                <option key={level} value={level}>{level}</option>
              ))}
            </Select>
          </Label>
          <Label className={styles.filterControl}>
            Окружение
            <Input className={styles.input} value={environment} onChange={(event) => setEnvironment(event.target.value)} placeholder="окружение" />
          </Label>
        </div>
        {!dateRangeValid ? <div className={styles.fieldHintError}>Дата начала не может быть позже даты окончания.</div> : null}
      </SectionPanel>

      {error ? <div className={styles.emptyState}>Не удалось загрузить центр аномалий сигналов</div> : null}

      <div className={styles.signalAnomalyKpiGrid}>
        {(data?.kpis ?? []).map((kpi) => (
          <article key={kpi.code} className={styles.kpiTile}>
            <div className={styles.signalAnomalyKpiHeader}>
              <span>{kpiIcon(kpi.code)}</span>
              <StatusPill value={kpi.status ?? 'normal'} />
            </div>
            <span className={styles.kpiTitle}>{kpi.title}</span>
            <strong className={styles.kpiValue}>{readLabel(kpi.formattedValue ?? kpi.value)}</strong>
            <small className={styles.kpiMeta}>{readLabel(kpi.description)}</small>
          </article>
        ))}
        {!data?.kpis?.length && isLoading ? <div className={styles.emptyState}>Загрузка показателей...</div> : null}
      </div>

      <div className={styles.signalAnomalyLayout}>
        <div className={styles.signalAnomalyMain}>
          <SectionPanel
            title={selectedSignal?.displayName ?? 'Временной ряд сигнала'}
            subtitle={selectedSignal ? `${selectedSignal.signalCode} · ${statusLabel(selectedSignal.status)} · ${readLabel(selectedSignal.formattedExpectedRange, 'ожидаемый диапазон не рассчитан')}` : 'Выберите сигнал в таблице аномалий'}
          >
            {signalChartData.length ? (
              <>
              <div
                className={styles.signalAnomalyChart}
                role="img"
                aria-label={`Временной ряд сигнала ${selectedSignal?.displayName ?? selectedSignal?.signalCode ?? ''}: ${signalChartData.length} точек, последнее наблюдаемое значение ${readLabel(signalChartData[signalChartData.length - 1]?.observed)}.`}
              >
                <ResponsiveContainer width="100%" height={280}>
                  <LineChart data={signalChartData} margin={{ top: 12, right: 20, bottom: 8, left: 0 }}>
                    <CartesianGrid strokeDasharray="3 3" stroke="hsl(var(--info-muted))" />
                    <XAxis dataKey="label" tick={{ fontSize: 11 }} minTickGap={24} />
                    <YAxis tick={{ fontSize: 11 }} width={46} />
                    <Tooltip
                      formatter={(value: number, name: string) => [value, chartSeriesLabel(name)]}
                      labelFormatter={(label) => `Время: ${label}`}
                    />
                    {anomalyWindows.map((window) => (
                      <ReferenceArea
                        key={`${window.startedAt}-${window.endedAt}`}
                        x1={formatDateTime(window.startedAt)}
                        x2={formatDateTime(window.endedAt)}
                        fill={'hsl(var(--destructive-muted))'}
                        fillOpacity={0.5}
                      />
                    ))}
                    <Line type="monotone" dataKey="expectedMax" name="Верхняя граница" stroke={'hsl(var(--border-strong))'} strokeDasharray="4 4" dot={false} strokeWidth={1.5} isAnimationActive={false} />
                    <Line type="monotone" dataKey="expectedMin" name="Нижняя граница" stroke={'hsl(var(--border-strong))'} strokeDasharray="4 4" dot={false} strokeWidth={1.5} isAnimationActive={false} />
                    <Line type="monotone" dataKey="observed" name="Наблюдаемое значение" stroke={'hsl(var(--interactive-foreground))'} strokeWidth={2.2} dot={{ r: 2.5 }} activeDot={{ r: 5 }} isAnimationActive={false} />
                  </LineChart>
                </ResponsiveContainer>
              </div>
              <table className={styles.visuallyHidden}>
                <caption>Данные временного ряда сигнала</caption>
                <thead><tr><th>Время</th><th>Наблюдаемое</th><th>Минимум ожидания</th><th>Максимум ожидания</th></tr></thead>
                <tbody>
                  {signalChartData.map((point, index) => (
                    <tr key={`${point.label}-${index}`}>
                      <th scope="row">{point.label}</th>
                      <td>{readLabel(point.observed)}</td>
                      <td>{readLabel(point.expectedMin)}</td>
                      <td>{readLabel(point.expectedMax)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              </>
            ) : (
              <div className={styles.emptyState}>{isLoading ? 'Загрузка временного ряда...' : 'Нет точек сигнала за выбранный период'}</div>
            )}
          </SectionPanel>

          <SectionPanel title="Аномальные сигналы" subtitle={`${data?.pageMeta?.returnedAnomalies ?? 0} из ${data?.pageMeta?.totalAnomalies ?? 0}`}>
            {data?.anomalies?.length ? (
              <div className={styles.tableWrap}>
                <table className={styles.dataTable}>
                  <thead>
                    <tr>
                      <th>Сигнал</th>
                      <th>Наблюдаемое</th>
                      <th>Ожидание</th>
                      <th>Z-оценка</th>
                      <th>Метрики</th>
                      <th>Агенты</th>
                      <th>Критичность</th>
                      <th>Первое обнаружение</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.anomalies.map((row) => (
                      <tr key={row.anomalyId ?? `${row.signalCode}-${row.firstDetected}`} onClick={() => selectSignal(row.signalCode)}>
                        <td>
                          <div className={styles.metricNameCell}>
                            <span className={styles.metricName}>{readLabel(row.signalName, row.signalCode)}</span>
                            <small className={styles.metricCode}>{row.signalCode}</small>
                          </div>
                        </td>
                        <td>{readLabel(row.formattedObservedValue ?? row.observedValue)}</td>
                        <td>{readLabel(row.expectedRange)}</td>
                        <td>{row.zScore?.toFixed(2) ?? '-'}</td>
                        <td>
                          <div className={styles.signalAnomalyTags}>
                            {row.affectedMetrics.slice(0, 2).map((metric) => (
                              <Button
                                key={metric.metricCode ?? metric.metricName}
                                className={styles.linkButton}
                                type="button"
                                onClick={(event) => {
                                  event.stopPropagation();
                                  openMetric(metric.metricCode);
                                }}
                              >
                                {readLabel(metric.metricCode)}
                              </Button>
                            ))}
                          </div>
                        </td>
                        <td>{row.affectedAgents.slice(0, 2).join(', ') || '-'}</td>
                        <td><StatusPill value={row.severity ?? 'none'} /></td>
                        <td>{formatDateTime(row.firstDetected)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <div className={styles.emptyState}>{isLoading ? 'Загрузка аномалий...' : 'Активных аномалий по фильтрам нет'}</div>
            )}
          </SectionPanel>
        </div>

        <aside className={styles.signalAnomalyRail}>
          <SectionPanel title="Выбранный сигнал">
            {selectedDetails ? (
              <div className={styles.signalAnomalyRailStack}>
                <div className={styles.signalAnomalyHeroLine}>
                  <span>{severityIcon(selectedSignal?.severity)}</span>
                  <div>
                    <strong>{readLabel(selectedDetails.displayName, selectedDetails.signalCode)}</strong>
                    <small>{selectedDetails.signalCode}</small>
                  </div>
                </div>
                <p className={styles.panelSubtitle}>{readLabel(selectedDetails.overview)}</p>
                <div className={styles.signalAnomalyConfidence}>
                  <span>Уверенность</span>
                  <strong>{readLabel(selectedDetails.confidenceRecommendation?.currentConfidence)} → {readLabel(selectedDetails.confidenceRecommendation?.recommendedConfidence)}</strong>
                  <small>{readLabel(selectedDetails.confidenceRecommendation?.reason)}</small>
                </div>
              </div>
            ) : (
              <div className={styles.emptyState}>Выберите аномалию или сигнал</div>
            )}
          </SectionPanel>

          <SectionPanel title="Возможные причины">
            {selectedDetails?.possibleCauses?.length ? (
              <div className={styles.metricRiskList}>
                {selectedDetails.possibleCauses.map((cause) => (
                  <article key={cause.code ?? cause.title}>
                    <div>
                      <strong>{readLabel(cause.title)}</strong>
                      <small>{readLabel(cause.description)}</small>
                    </div>
                    <StatusPill value={cause.confidence && cause.confidence > 0.7 ? 'high' : 'medium'} />
                  </article>
                ))}
              </div>
            ) : (
              <div className={styles.emptyState}>Причины не определены</div>
            )}
          </SectionPanel>

          <SectionPanel title="Связанные запуски">
            {selectedDetails?.relatedRuns?.length ? (
              <div className={styles.metricRiskRelatedList}>
                {selectedDetails.relatedRuns.map((run) => (
                  <div key={run.runId ?? `${run.agentName}-${run.startedAt}`}>
                    <span>
                      <strong>{readLabel(run.agentName)}</strong>
                      <small>{formatDateTime(run.startedAt)} · {readLabel(run.formattedSignalValue)}</small>
                    </span>
                    <Button
                      className={styles.iconButton}
                      type="button"
                      title="Инспектор запуска"
                      onClick={() => openRunInspector(run.inspectorPath, run.runId)}
                    >
                      <Search size={15} />
                    </Button>
                  </div>
                ))}
              </div>
            ) : (
              <div className={styles.emptyState}>Связанных запусков нет</div>
            )}
          </SectionPanel>

          <SectionPanel title="Рекомендуемые действия">
            {selectedDetails?.recommendedActions?.length ? (
              <div className={styles.metricRiskList}>
                {selectedDetails.recommendedActions.map((action) => (
                  <article key={action.code ?? action.title}>
                    <div>
                      <strong>{readLabel(action.title)}</strong>
                      <small>{readLabel(action.rationale ?? action.description)}</small>
                    </div>
                    <StatusPill value={action.priority ?? 'medium'} />
                  </article>
                ))}
              </div>
            ) : (
              <div className={styles.emptyState}>Действия не требуются</div>
            )}
          </SectionPanel>

          <SectionPanel title="Качество данных">
              <div className={styles.metricRiskDetailList}>
                <div><span>Статус</span><strong>{statusLabel(data?.dataQuality?.status)}</strong></div>
                <div><span>Точек сейчас</span><strong>{data?.dataQuality?.currentSamples ?? 0}</strong></div>
                <div><span>Базовая линия</span><strong>{data?.dataQuality?.baselineSamples ?? 0}</strong></div>
                <div><span>Мало данных</span><strong>{data?.dataQuality?.insufficientDataSignalCount ?? 0}</strong></div>
              </div>
          </SectionPanel>
        </aside>
      </div>
    </AgentOpsGovernanceTemplate>
  );
};
