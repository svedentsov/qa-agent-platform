import React from 'react';
import { AlertTriangle, DatabaseZap } from 'lucide-react';
import { SourceHealthResponse } from '../../types';
import { formatCompactNumber, formatDateTime, formatPercent, formatScore, formatSeconds } from '../../utils';
import { ProgressLine } from '../atoms/ProgressLine';
import { StatusPill } from '../atoms/StatusPill';
import { KpiTile } from '../molecules/KpiTile';
import { SectionPanel } from '../molecules/SectionPanel';
import {
  formatDomainLabel,
  formatMetricGroupLabel,
  formatMetricLabel,
  formatMetricText,
  formatSourceLabel,
  formatSourceTypeLabel,
  translateKnownText,
} from '../../sourceHealthLabels';
import { canonicalDomainCode, canonicalDomainCodes } from '../../utils/metricDomains';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface SourceHealthWorkspaceProps {
  data?: SourceHealthResponse;
  isLoading?: boolean;
  errorMessage?: string | null;
  selectedSourceId?: string | null;
  onSelectSource?: (sourceId: string) => void;
  formatDomain?: (value: string) => string;
  isKnownDomain?: (value: string) => boolean;
}

const riskTone = (risk?: string | null): 'success' | 'warning' | 'danger' => {
  const normalized = (risk ?? '').toLowerCase();
  if (normalized.includes('critical') || normalized.includes('high')) {
    return 'danger';
  }
  if (normalized.includes('medium')) {
    return 'warning';
  }
  return 'success';
};

const safeNumber = (value?: number | null): number => (typeof value === 'number' && Number.isFinite(value) ? value : 0);

const formatKpiValue = (value?: number | null, unit?: string | null): string => {
  if (unit === 'count') {
    return formatCompactNumber(value);
  }
  if (unit === '%') {
    return formatPercent(value, 1);
  }
  return formatScore(value, 1);
};

const formatProblemType = (type?: string | null): string => {
  const labels: Record<string, string> = {
    broken_pipeline: 'Сломанные пайплайны',
    stale_signal: 'Устаревшие сигналы',
    unmapped_signal: 'Неразмеченные сигналы',
    schema_issue: 'Проблемы схемы',
    missing_rate: 'Пропуски данных',
  };
  return labels[(type ?? '').toLowerCase()] ?? type ?? 'Проблема качества';
};

const problemTypeByKpiCode: Record<string, string> = {
  broken_pipelines: 'broken_pipeline',
  unmapped_signals: 'unmapped_signal',
  stale_signals: 'stale_signal',
  schema_consistency: 'schema_issue',
  missing_rate: 'missing_rate',
};

const normalizeProblemType = (type?: string | null): string => {
  const normalized = (type ?? '').toLowerCase();
  if (normalized === 'schema_mismatch') {
    return 'schema_issue';
  }
  if (normalized === 'freshness_degradation') {
    return 'stale_signal';
  }
  if (normalized === 'missing_rate_spike') {
    return 'missing_rate';
  }
  if (normalized === 'source_sync_failed') {
    return 'broken_pipeline';
  }
  return normalized;
};

const topText = (items?: string[], limit = 3, formatter: (value: string) => string = translateKnownText): string => {
  if (!items?.length) {
    return '-';
  }
  const visible = items.slice(0, limit).map((item) => formatter(item) || item).join(', ');
  return items.length > limit ? `${visible} +${items.length - limit}` : visible;
};

const domainText = (
  items: string[] | undefined,
  limit = 3,
  formatter: (value: string) => string = formatDomainLabel,
  isKnownDomain?: (value: string) => boolean
): string => {
  const labelsByCode = new Map<string, string>();
  (items ?? []).forEach((item) => {
    const code = canonicalDomainCode(item);
    if (code && (!isKnownDomain || isKnownDomain(item)) && !labelsByCode.has(code)) {
      labelsByCode.set(code, formatter(item) || item);
    }
  });
  const labels = Array.from(new Set(labelsByCode.values()));
  if (!labels.length) {
    return '-';
  }
  const visible = labels.slice(0, limit).join(', ');
  return labels.length > limit ? `${visible} +${labels.length - limit}` : visible;
};

export const SourceHealthWorkspace: React.FC<SourceHealthWorkspaceProps> = ({
  data,
  isLoading = false,
  errorMessage,
  selectedSourceId,
  onSelectSource,
  formatDomain = formatDomainLabel,
  isKnownDomain,
}) => {
  const [activeProblemType, setActiveProblemType] = React.useState<string | null>(null);

  if (isLoading && !data) {
    return <div className={styles.loadingState}>Проверяем здоровье источников...</div>;
  }

  if (errorMessage) {
    return <div className={styles.errorState}>Не удалось загрузить источники: {errorMessage}</div>;
  }

  if (!data) {
    return <div className={styles.emptyState}>Источники сигналов пока не найдены.</div>;
  }

  const sources = Array.isArray(data.sources) ? data.sources : [];
  const events = Array.isArray(data.events) ? data.events : [];
  const impactAnalysis = Array.isArray(data.impactAnalysis) ? data.impactAnalysis : [];
  const confidenceImpact = data.confidenceImpact;
  const metricsUnderThreat = Array.isArray(data.metricsUnderThreat) ? data.metricsUnderThreat : [];
  const kpis = Array.isArray(data.kpis) ? data.kpis : [];
  const problemBreakdown = Array.isArray(data.problemBreakdown) ? data.problemBreakdown : [];
  const selectedImpact = data.selectedSourceImpact;
  const activeSourceId = selectedSourceId || data.summary?.selectedSourceId || selectedImpact?.sourceId || null;
  const filteredSources = activeProblemType
    ? sources.filter((source) => (source.problemTypes ?? []).some((type) => normalizeProblemType(type) === activeProblemType))
    : sources;
  const filteredEvents = activeProblemType
    ? events.filter((event) => normalizeProblemType(event.eventType) === activeProblemType)
    : events;
  const filteredProblemBreakdown = activeProblemType
    ? problemBreakdown.filter((item) => normalizeProblemType(item.type) === activeProblemType)
    : problemBreakdown;
  const toggleProblemFilter = (problemType: string) => {
    setActiveProblemType((current) => (current === problemType ? null : problemType));
  };

  return (
    <div className={styles.layout}>
      <div className={styles.mainColumn}>
        {kpis.length ? (
          <div className={styles.kpiGrid}>
            {kpis.map((kpi) => (
              <KpiTile
                key={kpi.code}
                title={translateKnownText(kpi.title) || kpi.title}
                value={formatKpiValue(kpi.value, kpi.unit)}
                meta={kpi.delta === null || kpi.delta === undefined ? translateKnownText(kpi.description ?? kpi.status) || undefined : `${formatScore(kpi.delta, 1)} п.п.`}
                history={(kpi.history ?? []).map((point) => safeNumber(point.value))}
                active={problemTypeByKpiCode[kpi.code] === activeProblemType}
                ariaLabel={problemTypeByKpiCode[kpi.code] ? `Фильтровать по проблеме: ${formatProblemType(problemTypeByKpiCode[kpi.code])}` : undefined}
                onClick={problemTypeByKpiCode[kpi.code] ? () => toggleProblemFilter(problemTypeByKpiCode[kpi.code]) : undefined}
              />
            ))}
          </div>
        ) : (
          <div className={styles.emptyState}>Показатели здоровья пока не рассчитаны.</div>
        )}

        <SectionPanel title="Источники сигналов" subtitle="Надежность данных, питающих метрики и итоговые оценки.">
          {activeProblemType ? (
            <div className={styles.signalList}>
              <span className={styles.signalPill}>Фильтр: {formatProblemType(activeProblemType)}</span>
              <button type="button" className={styles.ghostButton} onClick={() => setActiveProblemType(null)}>
                Сбросить
              </button>
            </div>
          ) : null}
          <div className={styles.tableWrap}>
            <table className={styles.dataTable}>
              <thead>
                <tr>
                  <th>Источник</th>
                  <th>Тип</th>
                  <th>Здоровье</th>
                  <th>Сигналы</th>
                  <th>Метрики</th>
                  <th>Домены</th>
                  <th>Полнота</th>
                  <th>Свежесть p95</th>
                  <th>Доля ошибок</th>
                  <th>Проблемы</th>
                  <th>Риск</th>
                  <th>Последняя синхр.</th>
                </tr>
              </thead>
              <tbody>
                {filteredSources.length === 0 ? (
                  <tr>
                    <td colSpan={12}>
                      <div className={styles.emptyState}>По текущим фильтрам источники не найдены.</div>
                    </td>
                  </tr>
                ) : (
                  filteredSources.map((source) => (
                    <tr
                      key={source.sourceId}
                      className={activeSourceId === source.sourceId ? styles.selectedTableRow : undefined}
                      onClick={() => onSelectSource?.(source.sourceId)}
                    >
                      <td>
                        <div className={styles.metricNameCell}>
                          <span className={styles.metricName}>{formatSourceLabel(source.code, source.name)}</span>
                          <span className={styles.metricCode}>{source.code || '-'} / {source.schemaVersion ?? '-'}</span>
                        </div>
                      </td>
                      <td>{formatSourceTypeLabel(source.sourceType)}</td>
                      <td>
                        <div className={styles.stack}>
                          <ProgressLine value={safeNumber(source.healthScore)} tone={riskTone(source.riskLevel)} />
                          <span className={styles.smallText}>{formatScore(source.healthScore, 1)}</span>
                        </div>
                      </td>
                      <td>{formatCompactNumber(source.signalsCount)}</td>
                      <td>{formatCompactNumber(source.affectedMetricsCount ?? source.metricsUsedCount)}</td>
                      <td>{domainText(source.domains, 3, formatDomain, isKnownDomain)}</td>
                      <td>{formatPercent(source.completenessPercent, 1)}</td>
                      <td>{formatSeconds(source.freshnessP95Seconds)}</td>
                      <td>{formatPercent(source.errorRatePercent, 2)}</td>
                      <td>
                        <div className={styles.stack}>
                          <span>{formatCompactNumber(source.problemCount)}</span>
                          <span className={styles.smallText}>{topText(source.problemTypes, 2, formatProblemType)}</span>
                        </div>
                      </td>
                      <td>
                        <StatusPill value={source.riskLevel || 'unknown'} />
                      </td>
                      <td>{formatDateTime(source.lastSyncAt)}</td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </SectionPanel>
      </div>

      <aside className={styles.sideColumn}>
        <SectionPanel title="Итоговая уверенность">
          {confidenceImpact ? (
            <div className={styles.eventList}>
              <article className={styles.eventCard}>
                <div className={styles.eventHeader}>
                  <span className={styles.insightTitle}>{formatPercent(confidenceImpact.currentConfidence, 1)}</span>
                  <StatusPill value={confidenceImpact.confidenceLevel || 'unknown'} />
                </div>
                <div className={styles.insightDescription}>
                  Здоровье источников: {formatScore(confidenceImpact.sourceHealthScore, 1)}
                </div>
                <div className={styles.kpiMeta}>{confidenceImpact.explanation}</div>
              </article>
              {(confidenceImpact.topNegativeSources ?? []).slice(0, 4).map((source) => (
                <article className={styles.eventCard} key={source.sourceId}>
                  <div className={styles.eventHeader}>
                    <span className={styles.insightTitle}>{formatSourceLabel(source.sourceCode ?? '', source.sourceName ?? source.sourceCode ?? '')}</span>
                    <StatusPill value={source.riskLevel || 'unknown'} />
                  </div>
                  <div className={styles.insightDescription}>
                    -{formatPercent(source.confidenceDropPercent, 1)} · {formatCompactNumber(source.affectedMetricsCount)} метрик
                  </div>
                </article>
              ))}
            </div>
          ) : (
            <div className={styles.emptyState}>Влияние на итоговую уверенность пока недоступно.</div>
          )}
        </SectionPanel>

        <SectionPanel title="Метрики под угрозой">
          <div className={styles.eventList}>
            {metricsUnderThreat.slice(0, 6).map((metric) => (
              <article className={styles.eventCard} key={metric.metricId ?? metric.metricCode}>
                <div className={styles.eventHeader}>
                  <span className={styles.insightTitle}>{formatMetricLabel(metric.metricCode, metric.metricName)}</span>
                  <StatusPill value={metric.riskLevel || 'unknown'} />
                </div>
                <div className={styles.insightDescription}>
                  {formatMetricGroupLabel(metric.groupCode, metric.groupName)} · {formatCompactNumber(metric.sourceCount)} источников
                </div>
                <div className={styles.kpiMeta}>
                  {topText((metric.affectedSources ?? []).flatMap((source) => {
                    const label = source.sourceCode ?? source.sourceName;
                    return label ? [label] : [];
                  }), 3, (value) => formatSourceLabel(value, value))}
                </div>
              </article>
            ))}
            {metricsUnderThreat.length ? null : <div className={styles.emptyState}>Угрожаемые метрики не найдены.</div>}
          </div>
        </SectionPanel>

        <SectionPanel title="Анализ влияния">
          {selectedImpact ? (
            <div className={styles.eventList}>
              <article className={styles.eventCard}>
                <div className={styles.eventHeader}>
                  <span className={styles.insightTitle}>{formatSourceLabel(selectedImpact.sourceCode, selectedImpact.sourceName)}</span>
                  <StatusPill value={selectedImpact.impactLevel || selectedImpact.riskLevel || 'unknown'} />
                </div>
                <div className={styles.insightDescription}>
                  Достоверность: {formatPercent(selectedImpact.currentConfidence, 1)} → {formatPercent(selectedImpact.degradedConfidence, 1)}
                </div>
                <div className={styles.kpiMeta}>Потеря: {formatPercent(selectedImpact.confidenceDelta, 1)}</div>
              </article>
              <div className={styles.signalList}>
                {canonicalDomainCodes(selectedImpact.affectedDomains)
                  .filter((domain) => !isKnownDomain || isKnownDomain(domain))
                  .map((domain) => (
                    <span className={styles.signalPill} key={domain}>
                      {formatDomain(domain)}
                    </span>
                  ))}
              </div>
            </div>
          ) : (
            <div className={styles.emptyState}>Выберите источник для анализа влияния.</div>
          )}
        </SectionPanel>

        <SectionPanel title="Метрики при деградации">
          <div className={styles.eventList}>
            {selectedImpact?.metricImpacts?.slice(0, 6).map((metric) => (
              <article className={styles.eventCard} key={metric.metricId ?? metric.metricCode}>
                <div className={styles.eventHeader}>
                  <span className={styles.insightTitle}>{formatMetricLabel(metric.metricCode, metric.metricName)}</span>
                  <StatusPill value={metric.impactLevel || 'unknown'} />
                </div>
                <div className={styles.insightDescription}>
                  {formatMetricGroupLabel(metric.groupCode, metric.groupName)}: {formatPercent(metric.currentReliability, 1)} → {formatPercent(metric.degradedReliability, 1)}
                </div>
              </article>
            ))}
            {selectedImpact?.metricImpacts?.length ? null : <div className={styles.emptyState}>Связанные метрики не найдены.</div>}
          </div>
        </SectionPanel>

        <SectionPanel title="Затронутые агенты">
          <div className={styles.eventList}>
            {selectedImpact?.affectedAgents?.map((agent) => (
              <article className={styles.eventCard} key={agent.agentName}>
                <div className={styles.eventHeader}>
                  <span className={styles.insightTitle}>{agent.agentName}</span>
                  <StatusPill value={agent.impactLevel || 'unknown'} />
                </div>
                <div className={styles.insightDescription}>{translateKnownText(agent.reason) || 'Зависимость рассчитана по связанным метрикам.'}</div>
              </article>
            ))}
            {selectedImpact?.affectedAgents?.length ? null : <div className={styles.emptyState}>Затронутые агенты не определены.</div>}
          </div>
        </SectionPanel>

        <SectionPanel title="Рекомендуемые действия">
          <div className={styles.eventList}>
            {selectedImpact?.recommendedActions?.map((action) => (
              <article className={styles.eventCard} key={action.code}>
                <div className={styles.eventHeader}>
                  <span className={styles.insightTitle}>{translateKnownText(action.label) || action.label}</span>
                  <StatusPill value={action.priority || action.type || 'medium'} />
                </div>
                <div className={styles.insightDescription}>{translateKnownText(action.description) || 'Внутреннее действие для восстановления качества источника.'}</div>
              </article>
            ))}
            {selectedImpact?.recommendedActions?.length ? null : <div className={styles.emptyState}>Рекомендуемые действия не сформированы.</div>}
          </div>
        </SectionPanel>

        <SectionPanel title="Проблемы качества">
          <div className={styles.eventList}>
            {filteredProblemBreakdown.slice(0, 6).map((item) => (
              <article
                className={styles.eventCard}
                key={`${item.type}-${item.severity}`}
                role="button"
                tabIndex={0}
                aria-pressed={normalizeProblemType(item.type) === activeProblemType}
                onClick={() => toggleProblemFilter(normalizeProblemType(item.type))}
                onKeyDown={(event) => {
                  if (event.key === 'Enter' || event.key === ' ') {
                    event.preventDefault();
                    toggleProblemFilter(normalizeProblemType(item.type));
                  }
                }}
              >
                <div className={styles.eventHeader}>
                  <span className={styles.insightTitle}>{formatProblemType(item.type)}</span>
                  <StatusPill value={item.severity || 'unknown'} />
                </div>
                <div className={styles.insightDescription}>{formatCompactNumber(item.count)} открытых проявлений</div>
              </article>
            ))}
            {filteredProblemBreakdown.length === 0 ? <div className={styles.emptyState}>Открытых проблем качества нет.</div> : null}
          </div>
        </SectionPanel>

        <SectionPanel title="События качества">
          <div className={styles.eventList}>
            {filteredEvents.length === 0 ? (
              <div className={styles.emptyState}>Открытых событий нет.</div>
            ) : (
              filteredEvents.map((event) => (
                <article className={styles.eventCard} key={event.id}>
                  <div className={styles.eventHeader}>
                    <span className={styles.insightTitle}>{translateKnownText(event.title) || formatProblemType(normalizeProblemType(event.eventType)) || 'Событие качества'}</span>
                    <StatusPill value={event.severity || 'unknown'} />
                  </div>
                  <div className={styles.insightDescription}>{translateKnownText(event.description) || 'Описание события отсутствует.'}</div>
                  <div className={styles.kpiMeta}>
                    <AlertTriangle size={14} />
                    {formatDateTime(event.detectedAt)}
                  </div>
                </article>
              ))
            )}
          </div>
        </SectionPanel>

        {!selectedImpact && impactAnalysis.length ? (
          <SectionPanel title="Общее влияние">
            <div className={styles.eventList}>
              {impactAnalysis.slice(0, 5).map((impact) => (
                <article className={styles.eventCard} key={impact.sourceId}>
                  <div className={styles.eventHeader}>
                    <span className={styles.insightTitle}>{formatSourceLabel(impact.sourceCode, impact.sourceCode)}</span>
                    <StatusPill value={impact.verdictImpact || impact.riskLevel || 'unknown'} />
                  </div>
                  <div className={styles.insightDescription}>
                    {topText(impact.affectedMetrics, 4, formatMetricText)} · доверие -{formatPercent(impact.confidenceDropPercent, 1)}
                  </div>
                </article>
              ))}
            </div>
          </SectionPanel>
        ) : null}

        <SectionPanel title="Диагностика">
          <ul className={styles.insightList}>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}>
                <DatabaseZap size={16} />
              </span>
              <div>
                <div className={styles.insightTitle}>Источник влияет на итоговую оценку</div>
                <div className={styles.insightDescription}>
                  Если свежесть или полнота падают, итоговые вердикты становятся менее надежными.
                </div>
              </div>
            </li>
          </ul>
        </SectionPanel>
      </aside>
    </div>
  );
};
