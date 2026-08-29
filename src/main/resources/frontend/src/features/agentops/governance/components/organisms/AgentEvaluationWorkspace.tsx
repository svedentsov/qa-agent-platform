import { cspClassName } from '../../../../../security/cspDynamicStyles';
import React from 'react';
import { Activity, Bot, Gauge, ShieldAlert, ShieldCheck, TriangleAlert, XCircle } from 'lucide-react';
import { AgentMetricsDashboardResponse } from '../../types';
import { formatCompactNumber, formatDateTime, formatPercent, formatScore, formatSeconds } from '../../utils';
import { ScoreBadge } from '../atoms/ScoreBadge';
import { KpiTile } from '../molecules/KpiTile';
import { SectionPanel } from '../molecules/SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';
import { Button } from '../GovernanceControls';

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

const KPI_LABELS: Record<string, string> = {
  overall_score: 'Итоговый балл',
  success_rate: 'Успешность',
  reliability: 'Надежность',
  safety: 'Безопасность',
  total_cost_usd: 'Стоимость',
  p95_latency_sec: '95-й перцентиль задержки',
  total_tokens: 'Токены',
  scenario_coverage: 'Покрытие сценариев',
  drift_risk: 'Риск дрифта',
  hard_gate_violations: 'Нарушения жестких ограничений',
};

const statusLabel = (status?: string | null): string => {
  switch (status?.toLowerCase()) {
    case 'good':
      return 'Хорошо';
    case 'warning':
      return 'Удовлетворительно';
    case 'attention':
      return 'Требует внимания';
    case 'no_data':
      return 'Нет данных';
    case 'partial_data':
      return 'Нет оценки';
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
    case 'partial_data':
      return styles.statusWarning;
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
    return undefined;
  }
  if (kpi.deltaDirection === 'improved') {
    return `улучшение: ${delta}`;
  }
  if (kpi.deltaDirection === 'degraded') {
    return `ухудшение: ${delta}`;
  }
  return `без изменений: ${delta}`;
};

const kpiValue = (kpi: AgentMetricsDashboardResponse['kpis'][number]): string => {
  if (kpi.formattedValue) {
    return kpi.formattedValue;
  }
  if (kpi.value === undefined || kpi.value === null) {
    if (kpi.key === 'overall_score' || kpi.key === 'hard_gate_violations') {
      return 'Не оценено';
    }
    if (kpi.key === 'total_tokens' || kpi.key === 'total_cost_usd') {
      return 'Нет телеметрии';
    }
  }
  return formatMetricValue(kpi.value, kpi.unit);
};

const dataFreshnessLabel = (value?: string | null): string => {
  switch (value?.toLowerCase()) {
    case 'scorecard_runtime':
      return 'оценочные карточки и сигналы выполнения';
    case 'scorecard':
      return 'оценочные карточки';
    case 'runtime':
      return 'сигналы выполнения';
    case 'empty':
      return 'нет данных';
    default:
    return value ?? 'неизвестно';
  }
};

const dataQualityLabel = (value?: string | null): string => {
  switch (value?.toLowerCase()) {
    case 'full_data':
      return 'данные полные';
    case 'partial_data':
      return 'данные частичные';
    case 'stale_data':
      return 'данные устарели';
    case 'no_data':
      return 'нет данных';
    default:
      return value ?? 'статус данных неизвестен';
  }
};

const dataQualityWarningLabel = (value: string): string => {
  switch (value) {
    case 'missing_scorecards':
      return 'нет оценочных карточек';
    case 'missing_runtime_signals':
      return 'нет сигналов выполнения';
    case 'missing_token_measurements':
      return 'токены записаны не для всех запусков';
    case 'missing_cost_measurements':
      return 'стоимость записана не для всех запусков';
    case 'unknown_execution_outcomes':
      return 'часть запусков не имеет конечного статуса';
    case 'missing_project_linkage':
      return 'часть запусков не привязана к проекту';
    case 'missing_model_metadata':
      return 'часть запусков не содержит модель';
    case 'missing_baseline':
      return 'нет базовой линии';
    case 'stale_data':
      return 'данные старше 24 часов';
    case 'no_data':
      return 'нет данных за период';
    default:
      return value;
  }
};

const executionStatusLabel = (status?: string | null): string => {
  switch (status?.trim().toLowerCase()) {
    case 'success':
    case 'succeeded':
    case 'completed':
      return 'Успешно';
    case 'failed':
    case 'failure':
    case 'error':
      return 'Ошибка';
    case 'running':
      return 'Выполняется';
    case 'cancelled':
    case 'canceled':
      return 'Отменён';
    default:
      return status?.trim() || 'Статус неизвестен';
  }
};

const technicalOutcome = (
  agent: AgentMetricsDashboardResponse['agents'][number]
): { value: string; details: string } => {
  const runCount = agent.runCount ?? 0;
  const knownCount = agent.knownOutcomeRunCount ?? 0;
  const successfulCount = agent.successfulRunCount ?? 0;
  if (!runCount) {
    return { value: 'Нет запусков', details: 'Первичные данные отсутствуют' };
  }
  if (!knownCount || agent.technicalSuccessRate === undefined || agent.technicalSuccessRate === null) {
    return { value: 'Исход неизвестен', details: `${runCount} запусков` };
  }
  return {
    value: formatPercent(agent.technicalSuccessRate, 1),
    details: `${successfulCount} успешных из ${knownCount}; всего ${runCount}`,
  };
};

const sortedKpis = (kpis: AgentMetricsDashboardResponse['kpis']): AgentMetricsDashboardResponse['kpis'] =>
  [...kpis].sort((left, right) => {
    const leftIndex = KPI_ORDER.indexOf(left.key);
    const rightIndex = KPI_ORDER.indexOf(right.key);
    return (leftIndex === -1 ? 999 : leftIndex) - (rightIndex === -1 ? 999 : rightIndex);
  });

const sparkline = (points: NonNullable<AgentMetricsDashboardResponse['agents'][number]['scoreTrend']>) => {
  const values = points.slice(-7).map((point) => point.value ?? 0);
  const max = Math.max(...values, 1);
  return points.slice(-7).map((point, index) => {
    const height = Math.max(18, Math.round(((point.value ?? 0) / max) * 100));
    return <span key={`${point.timestamp ?? index}-${point.value ?? 0}`} className={cspClassName({ height: `${height}%` })} />;
  });
};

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
  const hardGatesEvaluated =
    dashboard.hardGateSummary.evaluationStatus === 'evaluated'
    || (dashboard.hardGateSummary.evaluatedScorecardCount ?? 0) > 0;

  return (
    <div className={styles.layout}>
      <div className={styles.mainColumn}>
        <div className={styles.kpiGrid}>
          {sortedKpis(dashboard.kpis).map((kpi) => (
            <KpiTile key={kpi.key} title={KPI_LABELS[kpi.key] ?? kpi.title} value={kpiValue(kpi)} meta={kpiMeta(kpi)} />
          ))}
        </div>

        <SectionPanel title="Метрики по уровням агентов">
          <div className={styles.agentLevelGrid}>
            {dashboard.levelSummaries.map((level) => (
              <article key={level.agentLevel} className={styles.levelCard}>
                <div className={styles.levelHeader}>
                  <span className={styles.groupPill}>{level.agentLevel}</span>
                  <span className={`${styles.statusPill} ${levelStatusClassName(level.status)}`}>{statusLabel(level.status)}</span>
                </div>
                <div className={styles.levelScore}>{(level.scoredAgentCount ?? 0) > 0 ? formatScore(level.score, 1) : 'Не оценено'}</div>
                <div className={styles.levelMetrics}>
                  <div><span>Агенты</span><strong>{level.agentCount}</strong></div>
                  <div><span>Оценено качество</span><strong>{level.scoredAgentCount ?? 0}</strong></div>
                  <div><span>Фактические запуски</span><strong>{level.runCount ?? 0}</strong></div>
                  <div><span>Техническая успешность</span><strong>{formatPercent(level.successRate, 1)}</strong></div>
                  <div><span>Надежность</span><strong>{formatPercent(level.reliability, 1)}</strong></div>
                  <div><span>Безопасность</span><strong>{formatPercent(level.safety, 1)}</strong></div>
                  <div><span>95-й перцентиль</span><strong>{formatSeconds(level.p95LatencySec)}</strong></div>
                  <div><span>Сбои</span><strong>{level.failures}</strong></div>
                  <div><span>Жесткие ограничения</span><strong>{(level.scoredAgentCount ?? 0) > 0 ? level.hardGateViolations : '-'}</strong></div>
                </div>
              </article>
            ))}
          </div>
        </SectionPanel>

        <SectionPanel title="Агенты">
          <div className={styles.tableWrap}>
            <table className={styles.dataTable}>
              <thead>
                <tr>
                  <th>Агент</th>
                  <th>Уровень</th>
                  <th>Оценка качества</th>
                  <th>Техническая работа</th>
                  <th>95-й перцентиль</th>
                  <th>Телеметрия</th>
                  <th>Последний статус</th>
                  <th>Последний запуск</th>
                  <th>Действия</th>
                </tr>
              </thead>
              <tbody>
                {dashboard.agents.length ? (
                  dashboard.agents.map((agent) => {
                    const outcome = technicalOutcome(agent);
                    const hasScorecard = agent.scoreSource === 'scorecard' || Boolean(agent.scorecardId);
                    return (
                      <tr key={agent.scorecardId ?? agent.lastRunId ?? `${agent.agentName}-${agent.agentLevel ?? ''}`}>
                        <td>
                          <span className={styles.metricName}>{agent.agentName}</span>
                          <div className={styles.smallText}>{agent.modelName ?? 'Модель не записана'}</div>
                        </td>
                        <td>{agent.agentLevel ?? '-'}</td>
                        <td>
                          {hasScorecard ? (
                            <>
                              <strong>{formatScore(agent.score, 1)}</strong>
                              {' '}
                              <ScoreBadge value={agent.verdict ?? 'no_data'} />
                              {agent.hardGateViolation ? <div className={styles.smallText}>Нарушено жесткое ограничение</div> : null}
                              {(agent.scoreTrend ?? []).length ? <span className={styles.inlineSparkline} aria-label="Тренд оценки">{sparkline(agent.scoreTrend ?? [])}</span> : null}
                            </>
                          ) : (
                            <>
                              <strong>Не оценено</strong>
                              <div className={styles.smallText}>Scorecard для запусков не создавался</div>
                            </>
                          )}
                        </td>
                        <td>
                          <strong>{outcome.value}</strong>
                          <div className={styles.smallText}>{outcome.details}</div>
                        </td>
                        <td>{formatSeconds(agent.p95LatencySec)}</td>
                        <td>
                          <div>Токены: {agent.totalTokens === undefined || agent.totalTokens === null ? 'не записаны' : formatCompactNumber(agent.totalTokens)}</div>
                          <div>Стоимость: {agent.costUsd === undefined || agent.costUsd === null ? 'не записана' : formatCurrency(agent.costUsd)}</div>
                        </td>
                        <td>
                          <strong>{executionStatusLabel(agent.executionStatus)}</strong>
                          <div className={styles.smallText}>Сбоев за период: {agent.failures}</div>
                        </td>
                        <td>{formatDateTime(agent.lastRunAt ?? agent.lastCalculatedAt)}</td>
                        <td>
                          {agent.lastRunId ? (
                            <a className={styles.secondaryButton} href={`/agentops/run-inspector?runId=${agent.lastRunId}`}>
                              Инспектор
                            </a>
                          ) : (
                            <span className={styles.smallText}>Нет запуска</span>
                          )}
                        </td>
                      </tr>
                    );
                  })
                ) : (
                  <tr>
                    <td colSpan={9}><div className={styles.emptyInline}>Нет агентов для выбранных фильтров.</div></td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
          {pageMeta ? (
            <div className={styles.cardMeta}>
              <Button type="button" className={styles.secondaryButton} disabled={pageMeta.offset <= 0} onClick={() => onPageChange?.(Math.max(0, pageMeta.offset - pageMeta.limit))}>
                Назад
              </Button>
              <span className={styles.groupPill}>{pageFrom}-{pageTo} из {pageMeta.total}</span>
              <Button type="button" className={styles.secondaryButton} disabled={!pageMeta.hasMore} onClick={() => onPageChange?.(pageMeta.offset + pageMeta.limit)}>
                Вперед
              </Button>
            </div>
          ) : null}
      </SectionPanel>

    </div>

    <aside className={styles.sideColumn}>
      <SectionPanel title="Топ рисков">
          <ul className={styles.insightList}>
            {dashboard.topRisks.length ? dashboard.topRisks.map((risk) => (
              <li key={`${risk.metricCode ?? risk.title}-${risk.agentLevel ?? risk.entityId ?? 'global'}`} className={styles.insightItem}>
                <span className={styles.insightIcon}><TriangleAlert size={16} /></span>
                <div>
                  <div className={styles.insightTitle}>{risk.title}</div>
                  <div className={styles.insightDescription}>{risk.description}</div>
                  <span className={riskClassName(risk.severity)}>{severityLabel(risk.severity)}</span>
                </div>
              </li>
            )) : <li className={styles.emptyInline}>Нет критичных рисков.</li>}
          </ul>
          <div className={styles.cardMeta}>
            <a className={styles.secondaryButton} href="/agentops/metrics-hub">Смотреть все</a>
          </div>
        </SectionPanel>

        <SectionPanel title="Деградирующие метрики">
          <ul className={styles.insightList}>
            {dashboard.degradingMetrics.length ? dashboard.degradingMetrics.map((metric) => (
              <li key={`${metric.metricCode}-${metric.agentLevel ?? metric.scope ?? 'global'}`} className={styles.insightItem}>
                <span className={styles.insightIcon}><Activity size={16} /></span>
                <div>
                  <div className={styles.insightTitle}>{metric.metricName ?? metric.metricCode} {metric.agentLevel ? `(${metric.agentLevel})` : ''}</div>
                  <div className={styles.insightDescription}>{formatMetricValue(metric.currentValue, metric.unit)} против {formatMetricValue(metric.baselineValue, metric.unit)}</div>
                  <span className={riskClassName(metric.severity)}>{formatDelta(metric.delta, metric.unit) ?? severityLabel(metric.severity)}</span>
                </div>
              </li>
            )) : <li className={styles.emptyInline}>Нет деградирующих метрик.</li>}
          </ul>
          <div className={styles.cardMeta}>
            <a className={styles.secondaryButton} href="/agentops/metrics-hub">Смотреть все</a>
          </div>
        </SectionPanel>

        <SectionPanel title="Жесткие ограничения">
          <ul className={styles.insightList}>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}>{dashboard.hardGateSummary.totalViolations > 0 ? <ShieldAlert size={16} /> : hardGatesEvaluated ? <ShieldCheck size={16} /> : <Gauge size={16} />}</span>
              <div>
                <div className={styles.insightTitle}>{hardGatesEvaluated ? `Нарушений: ${dashboard.hardGateSummary.totalViolations}` : 'Не оценивались'}</div>
                <div className={styles.insightDescription}>
                  {hardGatesEvaluated
                    ? hardGateDelta
                      ? `Изменение к базовой линии: ${hardGateDelta}`
                      : 'Изменений относительно базовой линии нет.'
                    : 'Нет scorecard: отсутствие нарушений не подменяется нулём.'}
                </div>
              </div>
            </li>
            {dashboard.hardGateSummary.items.slice(0, 4).map((item) => (
              <li key={`${item.scorecardId ?? item.agentName}-${item.metricCode}`} className={styles.insightItem}>
                <span className={styles.insightIcon}><XCircle size={16} /></span>
                <div>
                  <div className={styles.insightTitle}>{item.agentName ?? 'Агент'}: {item.metricName ?? item.metricCode}</div>
                  <div className={styles.insightDescription}>{item.reason ?? 'Метрика нарушила жесткое ограничение.'}</div>
                </div>
              </li>
            ))}
          </ul>
        </SectionPanel>

        <SectionPanel title="Рекомендуемые действия">
          <ul className={styles.insightList}>
            {dashboard.recommendedActions.length ? dashboard.recommendedActions.map((action) => (
              <li key={`${action.code}-${action.agentLevel ?? action.agentName ?? action.metricCode ?? 'global'}`} className={styles.insightItem}>
                <span className={styles.insightIcon}><Bot size={16} /></span>
                <div>
                  <div className={styles.insightTitle}>{action.title}</div>
                  <div className={styles.insightDescription}>{action.description}</div>
                  <span className={action.priority === 'high' ? styles.riskBadgeHigh : styles.riskBadgeMedium}>{severityLabel(action.priority)}</span>
                </div>
              </li>
            )) : <li className={styles.emptyInline}>Нет активных рекомендаций.</li>}
          </ul>
          <div className={styles.cardMeta}>
            <a className={styles.secondaryButton} href="/agentops/metrics-hub">Смотреть все</a>
          </div>
        </SectionPanel>

        {dashboard.headerMeta.actionPlanUrl ? (
          <a className={styles.secondaryButton} href={dashboard.headerMeta.actionPlanUrl}>Открыть план действий</a>
        ) : null}

        <SectionPanel title="Свежесть данных">
          <ul className={styles.insightList}>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}><Gauge size={16} /></span>
              <div>
                <div className={styles.insightTitle}>{dataFreshnessLabel(dashboard.headerMeta.dataFreshness)}</div>
                <div className={styles.insightDescription}>
                Обновлено: {formatDateTime(dashboard.headerMeta.generatedAt)}. Базовая линия: {dashboard.headerMeta.baselineFound ? 'найдена' : 'не найдена'}.
                {' '}Качество данных: {dataQualityLabel(dashboard.headerMeta.dataQualityStatus)}.
                {' '}Первичные данные: {dashboard.headerMeta.runtimeRunCount ?? 0} запусков; scorecard: {dashboard.headerMeta.scorecardCount ?? 0};
                {' '}токены записаны для {dashboard.headerMeta.tokenMeasuredRunCount ?? 0}; стоимость — для {dashboard.headerMeta.costMeasuredRunCount ?? 0}.
                {dashboard.headerMeta.dataQualityWarnings?.length ? ` ${dashboard.headerMeta.dataQualityWarnings.map(dataQualityWarningLabel).join(', ')}.` : ''}
              </div>
              </div>
            </li>
          </ul>
        </SectionPanel>
      </aside>
    </div>
  );
};
