import React from 'react';
import { AlertTriangle, DatabaseZap } from 'lucide-react';
import { SourceHealthResponse } from '../../types';
import { formatCompactNumber, formatDateTime, formatPercent, formatScore, formatSeconds } from '../../utils';
import { ProgressLine } from '../atoms/ProgressLine';
import { StatusPill } from '../atoms/StatusPill';
import { KpiTile } from '../molecules/KpiTile';
import { SectionPanel } from '../molecules/SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface SourceHealthWorkspaceProps {
  data?: SourceHealthResponse;
  isLoading?: boolean;
  errorMessage?: string | null;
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

export const SourceHealthWorkspace: React.FC<SourceHealthWorkspaceProps> = ({ data, isLoading = false, errorMessage }) => {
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
  const averageHealth = sources.length
    ? sources.reduce((sum, source) => sum + safeNumber(source.healthScore), 0) / sources.length
    : 0;
  const highRiskCount = sources.filter((source) => riskTone(source.riskLevel) === 'danger').length;
  const signalsCount = sources.reduce((sum, source) => sum + safeNumber(source.signalsCount), 0);
  const openEvents = events.filter((event) => !event.resolvedAt).length;

  return (
    <div className={styles.layout}>
      <div className={styles.mainColumn}>
        <div className={styles.kpiGrid}>
          <KpiTile title="Здоровье источников" value={`${formatScore(averageHealth, 0)} /100`} meta="средняя оценка" tone="green" seed={Math.round(averageHealth)} />
          <KpiTile title="Сигналов" value={formatCompactNumber(signalsCount)} meta="в доступных источниках" seed={signalsCount % 100} />
          <KpiTile title="Высокий риск" value={String(highRiskCount)} meta="источников" tone={highRiskCount ? 'red' : 'green'} seed={highRiskCount + 4} />
          <KpiTile title="Событий" value={String(openEvents)} meta="открыто" tone={openEvents ? 'orange' : 'green'} seed={openEvents + 9} />
        </div>

        <SectionPanel title="Источники сигналов" subtitle="Надежность данных, питающих метрики и итоговые оценки.">
          <div className={styles.tableWrap}>
            <table className={styles.dataTable}>
              <thead>
                <tr>
                  <th>Источник</th>
                  <th>Тип</th>
                  <th>Здоровье</th>
                  <th>Сигналы</th>
                  <th>Полнота</th>
                  <th>Свежесть p95</th>
                  <th>Доля ошибок</th>
                  <th>Риск</th>
                  <th>Последняя синхр.</th>
                </tr>
              </thead>
              <tbody>
                {sources.length === 0 ? (
                  <tr>
                    <td colSpan={9}>
                      <div className={styles.emptyState}>По текущим фильтрам источники не найдены.</div>
                    </td>
                  </tr>
                ) : (
                  sources.map((source) => (
                    <tr key={source.sourceId}>
                      <td>
                        <div className={styles.metricNameCell}>
                          <span className={styles.metricName}>{source.name || source.code || 'Источник без названия'}</span>
                          <span className={styles.metricCode}>{source.code || '-'} / {source.schemaVersion ?? '-'}</span>
                        </div>
                      </td>
                      <td>{source.sourceType || '-'}</td>
                      <td>
                        <div className={styles.stack}>
                          <ProgressLine value={safeNumber(source.healthScore)} tone={riskTone(source.riskLevel)} />
                          <span className={styles.smallText}>{formatScore(source.healthScore, 1)}</span>
                        </div>
                      </td>
                      <td>{formatCompactNumber(source.signalsCount)}</td>
                      <td>{formatPercent(source.completenessPercent, 1)}</td>
                      <td>{formatSeconds(source.freshnessP95Seconds)}</td>
                      <td>{formatPercent(source.errorRatePercent, 2)}</td>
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
        <SectionPanel title="Диагностика">
          <ul className={styles.insightList}>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}>
                <DatabaseZap size={16} />
              </span>
              <div>
                <div className={styles.insightTitle}>Источник влияет на итоговую оценку</div>
                <div className={styles.insightDescription}>
                  Если freshness или completeness падают, итоговые вердикты становятся менее надежными.
                </div>
              </div>
            </li>
          </ul>
        </SectionPanel>

        <SectionPanel title="Влияние на метрики">
          <div className={styles.eventList}>
            {impactAnalysis.slice(0, 5).map((impact) => {
              const affectedMetrics = Array.isArray(impact.affectedMetrics) && impact.affectedMetrics.length
                ? impact.affectedMetrics.join(', ')
                : 'Метрики не указаны';
              return (
                <article className={styles.eventCard} key={impact.sourceId}>
                  <div className={styles.eventHeader}>
                    <span className={styles.insightTitle}>{impact.sourceCode || 'unknown_source'}</span>
                    <StatusPill value={impact.verdictImpact || impact.riskLevel || 'unknown'} />
                  </div>
                  <div className={styles.insightDescription}>
                    {affectedMetrics} · доверие -{formatPercent(impact.confidenceDropPercent, 1)}
                  </div>
                </article>
              );
            })}
            {impactAnalysis.length === 0 ? <div className={styles.emptyState}>Анализ влияния пока без сигналов.</div> : null}
          </div>
        </SectionPanel>

        <SectionPanel title="События качества">
          <div className={styles.eventList}>
            {events.length === 0 ? (
              <div className={styles.emptyState}>Открытых событий нет.</div>
            ) : (
              events.map((event) => (
                <article className={styles.eventCard} key={event.id}>
                  <div className={styles.eventHeader}>
                    <span className={styles.insightTitle}>{event.title || event.eventType || 'Событие качества'}</span>
                    <StatusPill value={event.severity || 'unknown'} />
                  </div>
                  <div className={styles.insightDescription}>{event.description || 'Описание события отсутствует.'}</div>
                  <div className={styles.kpiMeta}>
                    <AlertTriangle size={14} />
                    {formatDateTime(event.detectedAt)}
                  </div>
                </article>
              ))
            )}
          </div>
        </SectionPanel>
      </aside>
    </div>
  );
};
