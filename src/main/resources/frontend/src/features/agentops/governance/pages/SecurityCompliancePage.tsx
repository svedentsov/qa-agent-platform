import React, { useMemo, useState } from 'react';
import { tokens } from '@fluentui/react-components';
import {
  AlertTriangle,
  ArrowUpRight,
  CheckCircle2,
  CircleDashed,
  HelpCircle,
  MinusCircle,
  ShieldAlert,
  ShieldCheck,
} from 'lucide-react';
import {
  CartesianGrid,
  Legend,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { FilterBar } from '../components/molecules/FilterBar';
import { SectionPanel } from '../components/molecules/SectionPanel';
import { StatusPill } from '../components/atoms/StatusPill';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { useSecurityComplianceDashboard } from '../hooks/useAgentOpsGovernanceQueries';
import {
  SecurityComplianceAuditEvidence,
  SecurityComplianceBlocker,
  SecurityComplianceDashboardResponse,
  SecurityComplianceFailedControl,
  SecurityComplianceKpi,
  SecurityComplianceRecommendation,
  SecurityComplianceTrendSeries,
} from '../types';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';
import { Button, Input, Label, Select } from '@fluentui/react-components';

const SERIES_COLORS = [
  tokens.colorBrandForeground1,
  tokens.colorPaletteGreenForeground1,
  tokens.colorPalettePurpleForeground2,
  tokens.colorPaletteRedForeground1,
];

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

const normalize = (value?: string | null): string => value?.trim().toLowerCase().replace(/-/g, '_') ?? '';

const readLabel = (value?: string | number | null, fallback = '-'): string => {
  if (value === null || value === undefined) {
    return fallback;
  }
  const text = String(value).trim();
  return text || fallback;
};

const formatDateTime = (value?: string | null): string => {
  if (!value) {
    return '-';
  }
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(value));
};

const formatChartValue = (value?: number | null): string => {
  if (value === null || value === undefined || Number.isNaN(value)) {
    return '-';
  }
  return `${Number(value).toFixed(1)}%`;
};

const statusLabel = (value?: string | null): string => {
  const labels: Record<string, string> = {
    available: 'Данные есть',
    missing: 'Нет данных',
    passed: 'Соответствует',
    partial: 'Частично',
    failed: 'Не соответствует',
    not_applicable: 'Не применимо',
    unknown: 'Нет данных',
  };
  return labels[normalize(value)] ?? readLabel(value);
};

const applicabilityLabel = (value?: string | null): string => {
  const labels: Record<string, string> = {
    mandatory: 'Обязательная',
    recommended: 'Рекомендуемая',
    optional: 'Опциональная',
    not_applicable: 'Не применимо',
  };
  return labels[normalize(value)] ?? readLabel(value);
};

const agentTypeLabel = (value: string): string => {
  const labels: Record<string, string> = {
    llm_agent: 'Агент языковой модели',
    rag_agent: 'RAG-агент',
    code_agent: 'Код-агент',
    assistant: 'Ассистент',
    integration_agent: 'Интеграционный',
  };
  return labels[normalize(value)] ?? value;
};

const internalPath = (path?: string | null): string | null => {
  if (!path || !path.startsWith('/agentops')) {
    return null;
  }
  return path;
};

const cellIcon = (status?: string | null) => {
  switch (normalize(status)) {
    case 'passed':
      return <CheckCircle2 size={16} />;
    case 'partial':
      return <AlertTriangle size={16} />;
    case 'failed':
      return <ShieldAlert size={16} />;
    case 'not_applicable':
      return <MinusCircle size={16} />;
    default:
      return <HelpCircle size={16} />;
  }
};

const kpiDeltaClass = (direction?: string | null): string => {
  const normalized = normalize(direction);
  if (normalized === 'improved') {
    return styles.deltaPositive;
  }
  if (normalized === 'degraded') {
    return styles.deltaNegative;
  }
  return styles.deltaNeutral;
};

const complianceCellClass = (status?: string | null): string => {
  const normalized = normalize(status);
  if (normalized === 'passed') {
    return styles.complianceCellPassed;
  }
  if (normalized === 'partial') {
    return styles.complianceCellPartial;
  }
  if (normalized === 'failed') {
    return styles.complianceCellFailed;
  }
  if (normalized === 'not_applicable') {
    return styles.complianceCellMuted;
  }
  return styles.complianceCellUnknown;
};

const buildTrendRows = (series: SecurityComplianceTrendSeries[]) => {
  const rows = new Map<string, Record<string, string | number | null>>();
  series.forEach((item) => {
    item.points.forEach((point) => {
      const timestamp = point.timestamp ?? '';
      const label = timestamp
        ? new Date(timestamp).toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit' })
        : '-';
      const row = rows.get(timestamp) ?? { timestamp, label };
      row[item.key] = point.value ?? null;
      rows.set(timestamp, row);
    });
  });
  return Array.from(rows.values()).sort((left, right) => String(left.timestamp).localeCompare(String(right.timestamp)));
};

const KpiCard: React.FC<{ kpi: SecurityComplianceKpi; onOpen: (path?: string | null) => void }> = ({ kpi, onOpen }) => {
  const path = internalPath(kpi.drillDownPath);
  const ButtonOrDiv = path ? 'button' : 'div';

  return (
    <ButtonOrDiv
      className={`${styles.kpiTile} ${path ? styles.kpiTileInteractive : ''}`}
      type={path ? 'button' : undefined}
      onClick={path ? () => onOpen(path) : undefined}
    >
      <p className={styles.kpiTitle}>{kpi.title}</p>
      <div className={styles.kpiValue}>{readLabel(kpi.formattedValue)}</div>
      <div className={styles.kpiMeta}>
        {kpi.status ? <StatusPill value={kpi.status} /> : null}
        {kpi.formattedDelta ? <span className={kpiDeltaClass(kpi.deltaDirection)}>{kpi.formattedDelta}</span> : null}
      </div>
      {kpi.details ? <p className={styles.complianceKpiDetails}>{kpi.details}</p> : null}
    </ButtonOrDiv>
  );
};

const TrendPanel: React.FC<{ series: SecurityComplianceTrendSeries[] }> = ({ series }) => {
  const chartRows = useMemo(() => buildTrendRows(series), [series]);

  return (
    <SectionPanel title="Тренд соответствия">
      {chartRows.length ? (
        <>
        <div
          className={styles.complianceTrendChart}
          role="img"
          aria-label={`Тренд соответствия: ${series.length} показателей, ${chartRows.length} периодов.`}
        >
          <ResponsiveContainer width="100%" height="100%">
            <LineChart data={chartRows} margin={{ top: 8, right: 18, bottom: 4, left: 0 }}>
              <CartesianGrid strokeDasharray="3 3" />
              <XAxis dataKey="label" tickLine={false} axisLine={false} />
              <YAxis tickLine={false} axisLine={false} width={48} tickFormatter={(value) => `${value}%`} domain={[0, 100]} />
              <Tooltip formatter={(value) => formatChartValue(Number(value))} />
              <Legend />
              {series.map((item, index) => (
                <Line
                  key={item.key}
                  type="monotone"
                  dataKey={item.key}
                  name={item.title}
                  stroke={SERIES_COLORS[index % SERIES_COLORS.length]}
                  strokeWidth={2}
                  dot={false}
                  connectNulls
                  isAnimationActive={false}
                />
              ))}
            </LineChart>
          </ResponsiveContainer>
        </div>
        <table className={styles.visuallyHidden}>
          <caption>Данные тренда соответствия</caption>
          <thead>
            <tr><th>Период</th>{series.map((item) => <th key={item.key}>{item.title}</th>)}</tr>
          </thead>
          <tbody>
            {chartRows.map((row, index) => (
              <tr key={`${String(row.timestamp)}-${index}`}>
                <th scope="row">{String(row.label)}</th>
                {series.map((item) => <td key={item.key}>{formatChartValue(row[item.key] as number | null)}</td>)}
              </tr>
            ))}
          </tbody>
        </table>
        </>
      ) : (
        <div className={styles.emptyState}>Нет точек тренда за выбранный период</div>
      )}
    </SectionPanel>
  );
};

const FrameworkScores: React.FC<{ data: SecurityComplianceDashboardResponse }> = ({ data }) => (
  <SectionPanel title="Рамки соответствия">
    {data.frameworkScores.length ? (
      <div className={styles.tableWrap}>
        <table className={`${styles.dataTable} ${styles.complianceCompactTable}`}>
          <thead>
            <tr>
              <th>Рамка</th>
              <th>Оценка</th>
              <th>Контроли</th>
              <th>Статус</th>
            </tr>
          </thead>
          <tbody>
            {data.frameworkScores.map((row) => (
              <tr key={row.code}>
                <td>{readLabel(row.name, row.code)}</td>
                <td>
                  <div className={styles.complianceScoreCell}>
                    <span>{readLabel(row.formattedScore)}</span>
                    <div className={styles.progressTrack}>
                      <div
                        className={`${styles.progressFill} ${
                          (row.score ?? 0) >= 85
                            ? styles.progressSuccess
                            : (row.score ?? 0) >= 70
                              ? styles.progressWarning
                              : styles.progressDanger
                        }`}
                        style={{ width: `${Math.max(0, Math.min(100, row.score ?? 0))}%` }}
                      />
                    </div>
                  </div>
                </td>
                <td>{row.passedControls} / {row.totalControls}</td>
                <td>{row.status ? <StatusPill value={row.status} /> : '-'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : (
      <div className={styles.emptyState}>Нет настроенных рамок соответствия</div>
    )}
  </SectionPanel>
);

const PolicyMatrix: React.FC<{ data: SecurityComplianceDashboardResponse; onOpen: (path?: string | null) => void }> = ({
  data,
  onOpen,
}) => (
  <SectionPanel title="Матрица политик по типам агентов">
    {data.policyMatrix.rows.length && data.policyMatrix.agentTypes.length ? (
      <div className={styles.tableWrap}>
        <table className={`${styles.dataTable} ${styles.complianceMatrixTable}`}>
          <thead>
            <tr>
              <th>Политика</th>
              <th>Код</th>
              <th>Применимость</th>
              {data.policyMatrix.agentTypes.map((agentType) => (
                <th key={agentType.code}>{agentTypeLabel(agentType.code)}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {data.policyMatrix.rows.map((row) => (
              <tr key={row.controlCode}>
                <td>{row.policyName}</td>
                <td>{row.frameworkCode ?? row.controlCode}</td>
                <td>{applicabilityLabel(row.applicability)}</td>
                {data.policyMatrix.agentTypes.map((agentType) => {
                  const cell = row.cells.find((item) => item.agentTypeCode === agentType.code);
                  const path = internalPath(cell?.drillDownPath);
                  return (
                    <td key={`${row.controlCode}-${agentType.code}`}>
                      <Button
                        type="button"
                        className={`${styles.complianceMatrixCell} ${complianceCellClass(cell?.status)}`}
                        onClick={path ? () => onOpen(path) : undefined}
                        disabled={!path}
                        title={statusLabel(cell?.status)}
                      >
                        {cellIcon(cell?.status)}
                        <span>{statusLabel(cell?.status)}</span>
                      </Button>
                    </td>
                  );
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    ) : (
      <div className={styles.emptyState}>Нет связей политик для типов агентов</div>
    )}
  </SectionPanel>
);

const DataQualityPanel: React.FC<{ data: SecurityComplianceDashboardResponse }> = ({ data }) => {
  const warnings = data.dataQuality.warnings ?? [];
  const missingMetrics = data.dataQuality.missingMetrics ?? [];
  if (!warnings.length && !missingMetrics.length) {
    return null;
  }

  return (
    <SectionPanel title="Качество данных">
      <div className={styles.warningList}>
        {warnings.map((warning) => <span key={warning}>{warning}</span>)}
        {missingMetrics.map((metric) => <span key={metric}>Нет рабочей метрики: {metric}</span>)}
      </div>
    </SectionPanel>
  );
};

const BlockersPanel: React.FC<{ blockers: SecurityComplianceBlocker[]; onOpen: (path?: string | null) => void }> = ({
  blockers,
  onOpen,
}) => (
  <SectionPanel title="Активные блокеры">
    {blockers.length ? (
      <div className={styles.metricRiskList}>
        {blockers.map((blocker) => {
          const path = internalPath(blocker.drillDownPath);
          return (
            <article key={blocker.id}>
              <div>
                <strong>{readLabel(blocker.title)}</strong>
                {blocker.severity ? <StatusPill value={blocker.severity} /> : null}
              </div>
              <p>{readLabel(blocker.description)}</p>
              <small>{readLabel(blocker.agentName ?? blocker.controlCode ?? blocker.metricCode)} · {readLabel(blocker.ageLabel)}</small>
              {path ? (
                <Button className={styles.ghostButton} type="button" onClick={() => onOpen(path)}>
                  <ArrowUpRight size={15} />
                  Открыть
                </Button>
              ) : null}
            </article>
          );
        })}
      </div>
    ) : (
      <div className={styles.emptyState}>Открытых блокеров нет</div>
    )}
  </SectionPanel>
);

const FailedControlsPanel: React.FC<{ controls: SecurityComplianceFailedControl[]; onOpen: (path?: string | null) => void }> = ({
  controls,
  onOpen,
}) => (
  <SectionPanel title="Проваленные контроли">
    {controls.length ? (
      <div className={styles.metricRiskAffectedList}>
        {controls.map((control) => {
          const path = internalPath(control.drillDownPath);
          return (
            <Button
              key={control.controlCode}
              type="button"
              onClick={path ? () => onOpen(path) : undefined}
              disabled={!path}
            >
              <span>
                <strong>{control.controlCode}</strong>
                <small>{control.name} · {control.affectedAgents} агентов</small>
              </span>
              <span>
                <strong>{readLabel(control.formattedScore)}</strong>
                {control.severity ? <StatusPill value={control.severity} /> : null}
              </span>
            </Button>
          );
        })}
      </div>
    ) : (
      <div className={styles.emptyState}>Контроли не провалены</div>
    )}
  </SectionPanel>
);

const CheckStatusPanel: React.FC<{ data: SecurityComplianceDashboardResponse }> = ({ data }) => {
  const total = data.checkStatus.total;
  const conic = total > 0
    ? `conic-gradient(${data.checkStatus.segments.map((segment, index, segments) => {
      const start = segments.slice(0, index).reduce((sum, item) => sum + item.percent, 0);
      const end = start + segment.percent;
      return `${segment.color ?? SERIES_COLORS[index % SERIES_COLORS.length]} ${start}% ${end}%`;
    }).join(', ')})`
    : undefined;

  return (
    <SectionPanel title="Статус проверок">
      <div className={styles.complianceCheckStatus}>
        <div className={styles.complianceDonut} style={{ background: conic }}>
          <span>{total}</span>
          <small>Всего</small>
        </div>
        <div className={styles.complianceCheckRows}>
          {data.checkStatus.segments.map((segment) => (
            <div key={segment.key}>
              <span className={styles.complianceStatusDot} style={{ background: segment.color ?? '#94a3b8' }} />
              <span>{segment.label}</span>
              <strong>{segment.count} ({Number(segment.percent).toFixed(0)}%)</strong>
            </div>
          ))}
          {!data.checkStatus.segments.length ? <div className={styles.emptyState}>Проверок за период нет</div> : null}
        </div>
      </div>
    </SectionPanel>
  );
};

const RecommendationsPanel: React.FC<{ recommendations: SecurityComplianceRecommendation[]; onOpen: (path?: string | null) => void }> = ({
  recommendations,
  onOpen,
}) => (
  <SectionPanel title="Рекомендации">
    {recommendations.length ? (
      <div className={styles.metricRiskList}>
        {recommendations.map((recommendation, index) => {
          const path = internalPath(recommendation.drillDownPath);
          return (
            <article key={recommendation.id ?? `${recommendation.title}-${index}`}>
              <div>
                <strong>{readLabel(recommendation.title)}</strong>
                {recommendation.priority ? <StatusPill value={recommendation.priority} /> : null}
              </div>
              <p>{readLabel(recommendation.description)}</p>
              <small>{readLabel(recommendation.agentName ?? recommendation.metricCode ?? recommendation.controlCode)}</small>
              {path ? (
                <Button className={styles.ghostButton} type="button" onClick={() => onOpen(path)}>
                  <ArrowUpRight size={15} />
                  Перейти
                </Button>
              ) : null}
            </article>
          );
        })}
      </div>
    ) : (
      <div className={styles.emptyState}>Открытых рекомендаций нет</div>
    )}
  </SectionPanel>
);

const AuditEvidenceTable: React.FC<{ evidence: SecurityComplianceAuditEvidence[]; onOpen: (path?: string | null) => void }> = ({
  evidence,
  onOpen,
}) => (
  <SectionPanel title="Доказательства аудита">
    {evidence.length ? (
      <div className={styles.tableWrap}>
        <table className={styles.dataTable}>
          <thead>
            <tr>
              <th>ID</th>
              <th>Контроль</th>
              <th>Рамка</th>
              <th>Источник</th>
              <th>Период</th>
              <th>Собрано</th>
              <th>Проверено</th>
              <th>Статус</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {evidence.map((row, index) => {
              const path = internalPath(row.drillDownPath);
              return (
                <tr key={row.id ?? row.evidenceId ?? index}>
                  <td>{readLabel(row.evidenceId ?? row.id)}</td>
                  <td>{readLabel(row.controlName ?? row.controlCode)}</td>
                  <td>{readLabel(row.frameworkCode)}</td>
                  <td>{readLabel(row.source)}</td>
                  <td>{readLabel(row.period)}</td>
                  <td>{formatDateTime(row.collectedAt)}</td>
                  <td>{row.verified ? 'Да' : 'Нет'}</td>
                  <td>{row.status ? <StatusPill value={row.status} /> : '-'}</td>
                  <td>
                    {path ? (
                      <Button className={styles.iconButton} type="button" onClick={() => onOpen(path)} title="Открыть доказательство">
                        <ArrowUpRight size={16} />
                      </Button>
                    ) : null}
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
    ) : (
      <div className={styles.emptyState}>Доказательства аудита за период не найдены</div>
    )}
  </SectionPanel>
);

export const SecurityCompliancePage: React.FC = () => {
  const { navigate } = useRouter();
  const [environment, setEnvironment] = useState('');
  const [agentLevel, setAgentLevel] = useState('all');
  const [agentName, setAgentName] = useState('');
  const [startDate, setStartDate] = useState(() => {
    const date = new Date();
    date.setDate(date.getDate() - 30);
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
      environment,
      agentLevel: agentLevel === 'all' ? undefined : agentLevel,
      agentName,
      limit: 5000,
    };
  }, [agentLevel, agentName, dateRangeValid, endDate, environment, startDate]);

  const dashboardQuery = useSecurityComplianceDashboard(query);
  const data = dashboardQuery.data;
  const openInternal = (path?: string | null) => {
    const route = internalPath(path);
    if (route) {
      navigate(route);
    }
  };
  const errorMessage = !dateRangeValid
    ? 'Дата окончания должна быть не раньше даты начала'
    : dashboardQuery.error instanceof Error
      ? dashboardQuery.error.message
      : null;

  return (
    <AgentOpsGovernanceTemplate
      title="Безопасность и соответствие"
      subtitle="Операционный контроль политик, рисков, доказательств и проверок ИИ-агентов."
    >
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
          {!dateRangeValid ? <span className={styles.fieldHintError}>{errorMessage}</span> : null}
        </Label>
        <Label className={styles.filterControl}>
          Окружение
          <Input
            className={styles.input}
            value={environment}
            onChange={(event) => setEnvironment(event.target.value)}
            placeholder="любое"
          />
        </Label>
        <Label className={styles.filterControl}>
          Уровень агента
          <Select value={agentLevel} onChange={(event) => setAgentLevel(event.target.value)}>
            <option value="all">Все уровни</option>
            <option value="L6">L6</option>
            <option value="L5">L5</option>
            <option value="L4">L4</option>
            <option value="L3">L3</option>
            <option value="L2">L2</option>
          </Select>
        </Label>
        <Label className={styles.filterControl}>
          Агент
          <Input
            className={styles.input}
            value={agentName}
            onChange={(event) => setAgentName(event.target.value)}
            placeholder="support-agent"
          />
        </Label>
      </FilterBar>

      {errorMessage ? <div className={styles.errorState}>{errorMessage}</div> : null}
      {dashboardQuery.isLoading ? <div className={styles.loadingState}>Загружаем дашборд соответствия...</div> : null}

      {data && !errorMessage ? (
        <>
          <div className={styles.kpiGrid}>
            {data.kpis.map((kpi) => <KpiCard key={kpi.key} kpi={kpi} onOpen={openInternal} />)}
          </div>

          <DataQualityPanel data={data} />

          <div className={styles.complianceDashboardLayout}>
            <div className={styles.complianceMainColumn}>
              <div className={styles.complianceTopGrid}>
                <TrendPanel series={data.trendSeries} />
                <FrameworkScores data={data} />
              </div>
              <PolicyMatrix data={data} onOpen={openInternal} />
              <AuditEvidenceTable evidence={data.auditEvidence} onOpen={openInternal} />
            </div>

            <aside className={styles.complianceSideColumn}>
              <SectionPanel title="Сводка периода">
                <div className={styles.metricRiskDetailList}>
                  <div>
                    <span>Период</span>
                    <strong>{formatDateTime(data.headerMeta.periodStart)} - {formatDateTime(data.headerMeta.periodEnd)}</strong>
                  </div>
                  <div>
                    <span>Свежесть данных</span>
                    <strong>{readLabel(data.headerMeta.dataFreshness)}</strong>
                  </div>
                  <div>
                    <span>Фильтры</span>
                    <strong>{readLabel(data.headerMeta.environment ?? data.headerMeta.agentLevel ?? data.headerMeta.agentName, 'Все агенты')}</strong>
                  </div>
                </div>
              </SectionPanel>
              <BlockersPanel blockers={data.activeBlockers} onOpen={openInternal} />
              <FailedControlsPanel controls={data.failedControls} onOpen={openInternal} />
              <CheckStatusPanel data={data} />
              <RecommendationsPanel recommendations={data.recommendations} onOpen={openInternal} />
              <SectionPanel title="Сигнал готовности">
                <div className={styles.metricRiskContribution}>
                  <ShieldCheck size={18} />
                  <strong>{readLabel(data.kpis.find((kpi) => kpi.key === 'audit_readiness')?.formattedValue)}</strong>
                  <span>По доказательствам, проверкам, контролям и блокерам</span>
                </div>
                {data.dataQuality.status === 'ok' ? (
                  <div className={styles.metricRiskAnalysisHeader}>
                    <CheckCircle2 size={18} />
                    <span>Критичных разрывов качества данных не найдено</span>
                  </div>
                ) : (
                  <div className={styles.metricRiskAnalysisHeader}>
                    <CircleDashed size={18} />
                    <span>Есть неполные источники данных</span>
                  </div>
                )}
              </SectionPanel>
            </aside>
          </div>
        </>
      ) : !dashboardQuery.isLoading && !errorMessage ? (
        <div className={styles.emptyState}>Нет данных дашборда за выбранный период</div>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};
