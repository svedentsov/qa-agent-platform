import React from 'react';
import { Activity, Bot, Gauge, ShieldAlert, ShieldCheck, TriangleAlert, XCircle } from 'lucide-react';
import { AgentMetricsDashboardResponse } from '../../types';
import { formatCompactNumber, formatDateTime, formatPercent, formatScore, formatSeconds } from '../../utils';
import { ScoreBadge } from '../atoms/ScoreBadge';
import { KpiTile } from '../molecules/KpiTile';
import { SectionPanel } from '../molecules/SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface AgentEvaluationWorkspaceProps {
  dashboard?: AgentMetricsDashboardResponse;
  isLoading?: boolean;
  errorMessage?: string | null;
  onPageChange?: (offset: number) => void;
}

const KPI_ORDER = [
  'overall_score',
  'success_rate',
  'reliability',
  'safety',
  'total_cost_usd',
  'p95_latency_sec',
  'total_tokens',
  'scenario_coverage',
  'drift_risk',
  'hard_gate_violations',
];

const statusLabel = (status?: string | null): string => {
  switch (status?.toLowerCase()) {
    case 'good':
      return 'Хорошо';
    case 'warning':
      return 'Наблюдение';
    case 'attention':
      return 'Требует внимания';
    case 'no_data':
      return 'Нет данных';
    default:
      return status ?? '-';
  }
};

const severityLabel = (severity?: string | null): string => {
  switch (severity?.toLowerCase()) {
    case 'high':
    case 'critical':
      return 'Высокий';
    case 'medium':
    case 'warning':
      return 'Средний';
    case 'low':
    case 'good':
      return 'Низкий';
    default:
      return severity ?? '-';
  }
};

const riskClassName = (severity?: string | null): string => {
  switch (severity?.toLowerCase()) {
    case 'high':
    case 'critical':
      return styles.riskBadgeHigh;
    case 'medium':
    case 'warning':
      return styles.riskBadgeMedium;
    default:
      return styles.riskBadgeLow;
  }
};

const levelStatusClassName = (status?: string | null): string => {
  switch (status?.toLowerCase()) {
    case 'good':
      return styles.statusSuccess;
    case 'warning':
      return styles.statusWarning;
    case 'attention':
      return styles.statusDanger;
    default:
      return styles.statusNeutral;
  }
};

const formatCurrency = (value?: number | null): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  return new Intl.NumberFormat('ru-RU', {
    style: 'currency',
    currency: 'USD',
    maximumFractionDigits: value >= 100 ? 0 : 2,
  }).format(value);
};

const formatMetricValue = (value?: number | null, unit?: string | null): string => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return '-';
  }
  if (unit === '$') {
    return formatCurrency(value);
  }
  if (unit === '%') {
    return formatPercent(value, 1);
  }
  if (unit === 's') {
    return formatSeconds(value);
  }
  return formatCompactNumber(value);
};

const formatDelta = (value?: number | null, unit?: string | null): string | null => {
  if (value === undefined || value === null || Number.isNaN(value)) {
    return null;
  }
  const sign = value > 0 ? '+' : '';
  return `${sign}${formatMetricValue(value, unit)}`;
};

const kpiMeta = (kpi: AgentMetricsDashboardResponse['kpis'][number]): string | undefined => {
  const delta = formatDelta(kpi.delta, kpi.deltaUnit ?? kpi.unit);
  if (!delta) {
    return kpi.sourceMetricCode ? `Источник: ${metricSourceLabel(kpi.sourceMetricCode)}` : undefined;
  }
  const trend =
    kpi.deltaDirection === 'improved' ? 'улучшение' : kpi.deltaDirection === 'degraded' ? 'ухудшение' : 'без изменения';
  return `${trend}: ${delta}`;
};

const kpiValue = (kpi: AgentMetricsDashboardResponse['kpis'][number]): string =>
  kpi.formattedValue ?? formatMetricValue(kpi.value, kpi.unit);

const metricSourceLabel = (sourceMetricCode: string): string => {
  const normalized = sourceMetricCode.toLowerCase();
  const labels: Record<string, string> = {
    overall_score: 'итоговый балл',
    success_rate: 'успешность',
    reliability: 'надежность',
    safety: 'безопасность',
    cost_per_run_usd: 'стоимость запуска',
    p95_latency_sec: 'p95 задержка',
    total_tokens: 'токены',
    scenario_coverage: 'покрытие сценариев',
    drift_score: 'риск дрифта',
    hard_gate_violations: 'нарушения жестких ограничений',
  };
  return labels[normalized] ?? sourceMetricCode;
};

const dataFreshnessLabel = (value?: string | null): string => {
  switch (value?.toLowerCase()) {
    case 'scorecard_runtime':
      return 'карточки оценки и сигналы выполнения';
    case 'scorecard':
      return 'карточки оценки';
    case 'runtime':
      return 'сигналы выполнения';
    case 'empty':
      return 'нет данных';
    default:
      return value ?? 'неизвестно';
  }
};

const agentLevelLabel = (level?: string | null): string => {
  if (!level) {
    return '-';
  }
  return level.toUpperCase() === 'UNKNOWN' ? 'Не указан' : level;
};

const sortedKpis = (kpis: AgentMetricsDashboardResponse['kpis']): AgentMetricsDashboardResponse['kpis'] =>
  [...kpis].sort((left, right) => {
    const leftIndex = KPI_ORDER.indexOf(left.key);
    const rightIndex = KPI_ORDER.indexOf(right.key);
    return (leftIndex === -1 ? 999 : leftIndex) - (rightIndex === -1 ? 999 : rightIndex);
  });

export const AgentEvaluationWorkspace: React.FC<AgentEvaluationWorkspaceProps> = ({
  dashboard,
  isLoading = false,
  errorMessage,
  onPageChange,
}) => {
  if (isLoading && !dashboard) {
    return <div className={styles.loadingState}>Загружаем метрики агентов...</div>;
  }

  if (errorMessage) {
    return <div className={styles.errorState}>Не удалось загрузить метрики агентов: {errorMessage}</div>;
  }

  if (!dashboard) {
    return <div className={styles.emptyState}>Нет данных по метрикам агентов.</div>;
  }

  const pageMeta = dashboard.pageMeta;
  const pageFrom = pageMeta?.returned ? pageMeta.offset + 1 : 0;
  const pageTo = pageMeta ? pageMeta.offset + pageMeta.returned : 0;
  const hardGateDelta = formatDelta(dashboard.hardGateSummary.delta, null);

  return (
    <div className={styles.layout}>
      <div className={styles.mainColumn}>
        <div className={styles.kpiGrid}>
          {sortedKpis(dashboard.kpis).map((kpi) => (
            <KpiTile key={kpi.key} title={kpi.title} value={kpiValue(kpi)} meta={kpiMeta(kpi)} />
          ))}
        </div>

        <SectionPanel title="Метрики по уровням агентов" subtitle="Сводка качества, надежности, безопасности и сигналов выполнения по L6-L2.">
          <div className={styles.agentLevelGrid}>
            {dashboard.levelSummaries.map((level) => (
              <article key={level.agentLevel} className={styles.levelCard}>
                <div className={styles.levelHeader}>
                  <span className={styles.groupPill}>{level.agentLevel}</span>
                  <span className={`${styles.statusPill} ${levelStatusClassName(level.status)}`}>{statusLabel(level.status)}</span>
                </div>
                <div className={styles.levelScore}>{formatScore(level.score, 1)}</div>
                <div className={styles.levelMetrics}>
                  <div>
                    <span>Успешность</span>
                    <strong>{formatPercent(level.successRate, 1)}</strong>
                  </div>
                  <div>
                    <span>Надежность</span>
                    <strong>{formatPercent(level.reliability, 1)}</strong>
                  </div>
                  <div>
                    <span>p95</span>
                    <strong>{formatSeconds(level.p95LatencySec)}</strong>
                  </div>
                  <div>
                    <span>Сбои</span>
                    <strong>{level.failures}</strong>
                  </div>
                </div>
              </article>
            ))}
          </div>
        </SectionPanel>

        <SectionPanel title="Агенты" subtitle="Карточка оценки, стоимость выполнения, p95 задержка, сбои и последний запуск.">
          <div className={styles.tableWrap}>
            <table className={styles.dataTable}>
              <thead>
                <tr>
                  <th>Агент</th>
                  <th>Уровень</th>
                  <th>Балл</th>
                  <th>Вердикт</th>
                  <th>Тренд</th>
                  <th>Стоимость</th>
                  <th>p95</th>
                  <th>Сбои</th>
                  <th>Последний запуск</th>
                </tr>
              </thead>
              <tbody>
                {dashboard.agents.length ? (
                  dashboard.agents.map((agent) => (
                    <tr key={agent.scorecardId ?? agent.lastRunId ?? `${agent.agentName}-${agent.agentLevel ?? 'unknown'}`}>
                      <td>
                        <div className={styles.metricNameCell}>
                          <span className={styles.metricName}>{agent.agentName}</span>
                          <span className={styles.metricCode}>{agent.projectId ?? 'общий проект'}</span>
                          {agent.hardGateViolation ? <span className={styles.priorityPill}>Жесткое ограничение</span> : null}
                        </div>
                      </td>
                      <td>{agentLevelLabel(agent.agentLevel)}</td>
                      <td>
                        <strong>{formatScore(agent.score, 1)}</strong>
                      </td>
                      <td>
                        <ScoreBadge value={agent.verdict ?? '-'} />
                      </td>
                      <td>
                        <span className={styles.inlineSparkline} aria-hidden="true">
                          {(agent.scoreTrend ?? []).slice(-7).map((point, index, points) => {
                            const values = points.map((item) => item.value ?? 0);
                            const max = Math.max(...values, 1);
                            const height = Math.max(20, Math.round(((point.value ?? 0) / max) * 100));
                            return <span key={`${point.timestamp ?? index}-${point.value ?? 0}`} style={{ height: `${height}%` }} />;
                          })}
                        </span>
                      </td>
                      <td>{formatCurrency(agent.costUsd)}</td>
                      <td>{formatSeconds(agent.p95LatencySec)}</td>
                      <td>{agent.failures}</td>
                      <td>{formatDateTime(agent.lastRunAt ?? agent.lastCalculatedAt)}</td>
                    </tr>
                  ))
                ) : (
                  <tr>
                    <td colSpan={9}>
                      <div className={styles.emptyInline}>Нет данных по агентам для выбранных фильтров.</div>
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
          {pageMeta ? (
            <div className={styles.cardMeta}>
              <button
                type="button"
                className={styles.secondaryButton}
                disabled={pageMeta.offset <= 0}
                onClick={() => onPageChange?.(Math.max(0, pageMeta.offset - pageMeta.limit))}
              >
                Назад
              </button>
              <span className={styles.groupPill}>
                {pageFrom}-{pageTo} из {pageMeta.total}
              </span>
              <button
                type="button"
                className={styles.secondaryButton}
                disabled={!pageMeta.hasMore}
                onClick={() => onPageChange?.(pageMeta.offset + pageMeta.limit)}
              >
                Вперед
              </button>
            </div>
          ) : null}
        </SectionPanel>
      </div>

      <aside className={styles.sideColumn}>
        <SectionPanel title="Ключевые риски">
          <ul className={styles.insightList}>
            {dashboard.topRisks.length ? (
              dashboard.topRisks.map((risk) => (
                <li key={`${risk.metricCode ?? risk.title}-${risk.agentLevel ?? risk.entityId ?? 'global'}`} className={styles.insightItem}>
                  <span className={styles.insightIcon}>
                    <TriangleAlert size={16} />
                  </span>
                  <div>
                    <div className={styles.insightTitle}>{risk.title}</div>
                    <div className={styles.insightDescription}>{risk.description}</div>
                    <span className={riskClassName(risk.severity)}>{severityLabel(risk.severity)}</span>
                  </div>
                </li>
              ))
            ) : (
              <li className={styles.emptyInline}>Нет фактических ухудшений относительно базовой линии.</li>
            )}
          </ul>
        </SectionPanel>

        <SectionPanel title="Деградирующие метрики">
          <ul className={styles.insightList}>
            {dashboard.degradingMetrics.length ? (
              dashboard.degradingMetrics.map((metric) => (
                <li key={`${metric.metricCode}-${metric.agentLevel ?? metric.scope ?? 'global'}`} className={styles.insightItem}>
                  <span className={styles.insightIcon}>
                    <Activity size={16} />
                  </span>
                  <div>
                    <div className={styles.insightTitle}>
                      {metric.metricName ?? metric.metricCode} {metric.agentLevel ? `(${metric.agentLevel})` : ''}
                    </div>
                    <div className={styles.insightDescription}>
                      {formatMetricValue(metric.currentValue, metric.unit)} против {formatMetricValue(metric.baselineValue, metric.unit)}
                    </div>
                    <span className={riskClassName(metric.severity)}>{formatDelta(metric.delta, metric.unit) ?? severityLabel(metric.severity)}</span>
                  </div>
                </li>
              ))
            ) : (
              <li className={styles.emptyInline}>Нет деградирующих метрик.</li>
            )}
          </ul>
        </SectionPanel>

        <SectionPanel title="Жесткие ограничения">
          <ul className={styles.insightList}>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}>
                {dashboard.hardGateSummary.totalViolations > 0 ? <ShieldAlert size={16} /> : <ShieldCheck size={16} />}
              </span>
              <div>
                <div className={styles.insightTitle}>Нарушений: {dashboard.hardGateSummary.totalViolations}</div>
                <div className={styles.insightDescription}>
                  {hardGateDelta ? `Изменение к базовой линии: ${hardGateDelta}` : 'Базовая линия отсутствует или изменений нет.'}
                </div>
              </div>
            </li>
            {dashboard.hardGateSummary.items.slice(0, 4).map((item) => (
              <li key={`${item.scorecardId ?? item.agentName}-${item.metricCode}`} className={styles.insightItem}>
                <span className={styles.insightIcon}>
                  <XCircle size={16} />
                </span>
                <div>
                  <div className={styles.insightTitle}>{item.agentName ?? 'Агент'}: {item.metricName ?? item.metricCode}</div>
                  <div className={styles.insightDescription}>{item.reason ?? 'Метрика ниже порога жесткого ограничения.'}</div>
                </div>
              </li>
            ))}
          </ul>
        </SectionPanel>

        <SectionPanel title="Рекомендуемые действия">
          <ul className={styles.insightList}>
            {dashboard.recommendedActions.length ? (
              dashboard.recommendedActions.map((action) => (
                <li key={`${action.code}-${action.agentLevel ?? action.agentName ?? action.metricCode ?? 'global'}`} className={styles.insightItem}>
                  <span className={styles.insightIcon}>
                    <Bot size={16} />
                  </span>
                  <div>
                    <div className={styles.insightTitle}>{action.title}</div>
                    <div className={styles.insightDescription}>{action.description}</div>
                    <span className={action.priority === 'high' ? styles.riskBadgeHigh : styles.riskBadgeMedium}>
                      {severityLabel(action.priority)}
                    </span>
                  </div>
                </li>
              ))
            ) : (
              <li className={styles.emptyInline}>Нет действий без фактических сигналов ухудшения.</li>
            )}
          </ul>
        </SectionPanel>

        <SectionPanel title="Свежесть данных">
          <ul className={styles.insightList}>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}>
                <Gauge size={16} />
              </span>
              <div>
                <div className={styles.insightTitle}>{dataFreshnessLabel(dashboard.headerMeta.dataFreshness)}</div>
                <div className={styles.insightDescription}>
                  Обновлено: {formatDateTime(dashboard.headerMeta.generatedAt)}. Базовая линия: {dashboard.headerMeta.baselineFound ? 'найдена' : 'не найдена'}.
                </div>
              </div>
            </li>
          </ul>
        </SectionPanel>
      </aside>
    </div>
  );
};
