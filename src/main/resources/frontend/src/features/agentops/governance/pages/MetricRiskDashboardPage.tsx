import React, { useMemo } from 'react';
import { AgentOpsGovernanceTemplate } from '../templates/AgentOpsGovernanceTemplate';
import { FilterBar } from '../components/molecules/FilterBar';
import { useMetricRiskDashboard } from '../hooks/useAgentOpsGovernanceQueries';
import { useRouter } from '../../../../hooks/useRouter';
import styles from '../styles/AgentOpsGovernance.module.css';

const metricCodeFromPath = (pathname: string): string | undefined => {
  const match = pathname.match(/\/agentops\/metrics\/([^/]+)\/risk-dashboard/);
  return match?.[1];
};

const readLabel = (value?: string | null, fallback = '-'): string => {
  if (!value || !value.trim()) {
    return fallback;
  }
  return value;
};

export const MetricRiskDashboardPage: React.FC = () => {
  const { pathname } = useRouter();
  const metricCode = metricCodeFromPath(pathname);
  const query = useMemo(
    () => ({
      limit: 20,
    }),
    []
  );
  const dashboardQuery = useMetricRiskDashboard(metricCode, query);
  const data = dashboardQuery.data;

  return (
    <AgentOpsGovernanceTemplate
      title={`Risk Dashboard: ${metricCode ?? '-'}`}
      subtitle="Операционная аналитика риска метрики на реальных данных запусков и scorecard."
    >
      <FilterBar isRefreshing={dashboardQuery.isFetching} onRefresh={() => void dashboardQuery.refetch()}>
        <div className={styles.filterControl}>
          Код метрики
          <div className={styles.metricCode}>{metricCode ?? '-'}</div>
        </div>
        <div className={styles.filterControl}>
          Обновлено
          <div>{readLabel(data?.headerMeta?.generatedAt)}</div>
        </div>
        <div className={styles.filterControl}>
          Свежесть
          <div>{readLabel(data?.headerMeta?.dataFreshness)}</div>
        </div>
      </FilterBar>

      {dashboardQuery.isLoading && !data ? <div className={styles.loadingState}>Загружаем dashboard...</div> : null}
      {dashboardQuery.error instanceof Error ? <div className={styles.errorState}>{dashboardQuery.error.message}</div> : null}

      {data ? (
        <>
          <div className={styles.kpiGrid}>
            <article className={styles.kpiCard}>
              <h3>Текущее значение</h3>
              <strong>{readLabel(data.summary?.formattedValue)}</strong>
            </article>
            <article className={styles.kpiCard}>
              <h3>Цель</h3>
              <strong>{readLabel(data.thresholds?.formattedTarget)}</strong>
            </article>
            <article className={styles.kpiCard}>
              <h3>Warning</h3>
              <strong>{readLabel(data.thresholds?.formattedWarning)}</strong>
            </article>
            <article className={styles.kpiCard}>
              <h3>Critical</h3>
              <strong>{readLabel(data.thresholds?.formattedCritical)}</strong>
            </article>
          </div>

          <section className={styles.tableWrap}>
            <table className={styles.dataTable}>
              <thead>
                <tr>
                  <th>Точка тренда</th>
                  <th>Значение</th>
                  <th>Скользящее</th>
                  <th>Статус</th>
                </tr>
              </thead>
              <tbody>
                {data.trend.map((point, index) => (
                  <tr key={`${point.timestamp ?? index}`}>
                    <td>{readLabel(point.timestamp)}</td>
                    <td>{readLabel(point.formattedValue)}</td>
                    <td>{readLabel(point.formattedMovingAverageValue)}</td>
                    <td>{readLabel(point.status)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>

          <section className={styles.tableWrap}>
            <table className={styles.dataTable}>
              <thead>
                <tr>
                  <th>Последние запуски</th>
                  <th>Агент</th>
                  <th>Сценарий</th>
                  <th>Значение</th>
                  <th>Статус</th>
                </tr>
              </thead>
              <tbody>
                {data.latestRuns.map((run, index) => (
                  <tr key={`${run.runId ?? index}`}>
                    <td>{readLabel(run.startedAt)}</td>
                    <td>{readLabel(run.agentName)}</td>
                    <td>{readLabel(run.scenarioName)}</td>
                    <td>{readLabel(run.formattedMetricValue)}</td>
                    <td>{readLabel(run.status)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        </>
      ) : null}
    </AgentOpsGovernanceTemplate>
  );
};
