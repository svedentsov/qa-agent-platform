import React from 'react';
import { AlertCircle, CheckCircle2, ShieldAlert } from 'lucide-react';
import { MetricsHubResponse } from '../../types';
import { formatDateTime, formatPercent, formatScore } from '../../utils';
import { ProgressLine } from '../atoms/ProgressLine';
import { ScoreBadge } from '../atoms/ScoreBadge';
import { StatusPill } from '../atoms/StatusPill';
import { InsightList } from '../molecules/InsightList';
import { KpiTile } from '../molecules/KpiTile';
import { MetricContributionRow } from '../molecules/MetricContributionRow';
import { SectionPanel } from '../molecules/SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface MetricsHubDashboardProps {
  dashboard?: MetricsHubResponse;
  isLoading?: boolean;
  errorMessage?: string | null;
}

export const MetricsHubDashboard: React.FC<MetricsHubDashboardProps> = ({ dashboard, isLoading = false, errorMessage }) => {
  if (isLoading && !dashboard) {
    return <div className={styles.loadingState}>Загружаем метрики и итоговые оценки...</div>;
  }

  if (errorMessage) {
    return <div className={styles.errorState}>Не удалось загрузить центр метрик: {errorMessage}</div>;
  }

  if (!dashboard) {
    return <div className={styles.emptyState}>Нет данных для выбранного периода.</div>;
  }

  const metrics = dashboard.metrics ?? [];
  const hardGateResults = dashboard.hardGateResults ?? [];
  const topContributors = dashboard.topContributors ?? [];
  const recommendations = dashboard.recommendations ?? [];
  const totalScore = dashboard.scoreSummary?.totalScore ?? 0;
  const verdict = dashboard.scoreSummary?.verdict ?? 'no_data';
  const persistedScorecard = Boolean(dashboard.scoreSummary?.persistedScorecard);
  const generatedAt = dashboard.headerMeta?.generatedAt;
  const dataFreshness = dashboard.headerMeta?.dataFreshness;
  const compareSummary = dashboard.compareSummary ?? null;
  const passedHardGates = hardGateResults.filter((gate) => gate.passed).length;
  const failedHardGates = hardGateResults.length - passedHardGates;
  const compareDelta = compareSummary?.scoreDelta;

  return (
    <div className={styles.layout}>
      <div className={styles.mainColumn}>
        <div className={styles.kpiGrid}>
          <KpiTile
            title="Итоговый балл"
            value={`${formatScore(totalScore, 1)} /100`}
            meta={persistedScorecard ? 'Оценка сохранена' : 'Расчет онлайн'}
            tone="blue"
            seed={Math.round(totalScore)}
          />
          <KpiTile
            title="Вердикт"
            value={verdict}
            meta={generatedAt ? `Обновлено ${formatDateTime(generatedAt)}` : 'Дата обновления недоступна'}
            tone={verdict === 'PASS' ? 'green' : 'orange'}
            seed={metrics.length}
          />
          <KpiTile
            title="Жесткие правила"
            value={`${passedHardGates}/${hardGateResults.length}`}
            meta={failedHardGates ? `${failedHardGates} требуют внимания` : 'Все пройдены'}
            tone={failedHardGates ? 'red' : 'green'}
            seed={failedHardGates + 7}
          />
          <KpiTile
            title="Метрик в модели"
            value={String(metrics.length)}
            meta={compareSummary?.baselineFound ? `Δ ${formatScore(compareDelta, 1)}` : dataFreshness ?? 'Данные актуальны'}
            tone={compareDelta && compareDelta < 0 ? 'red' : 'green'}
            seed={metrics.length * 3}
          />
        </div>

        {compareSummary ? (
          <SectionPanel title="Сравнение" subtitle={compareSummary.mode}>
            <div className={styles.cardMeta}>
              <span className={styles.groupPill}>Текущий: {formatScore(compareSummary.currentScore, 1)}</span>
              <span className={styles.groupPill}>
                Бейзлайн: {compareSummary.baselineFound ? formatScore(compareSummary.baselineScore, 1) : 'нет данных'}
              </span>
              <span className={compareDelta && compareDelta < 0 ? styles.priorityPill : styles.groupPill}>
                Δ {formatScore(compareDelta, 1)}
              </span>
            </div>
          </SectionPanel>
        ) : null}

        <SectionPanel
          title="Метрики оценки"
          subtitle="Вклад каждой метрики в итоговый балл, нормализация и статус жесткого правила."
        >
          <div className={styles.tableWrap}>
            <table className={styles.dataTable}>
              <thead>
                <tr>
                  <th>Метрика</th>
                  <th>Группа</th>
                  <th>Сырое значение</th>
                  <th>Норм.</th>
                  <th>Вес</th>
                  <th>Вклад</th>
                  <th>Δ</th>
                  <th>Статус</th>
                  <th>Правило</th>
                </tr>
              </thead>
              <tbody>
                {metrics.length === 0 ? (
                  <tr>
                    <td colSpan={9}>
                      <div className={styles.emptyState}>Нет метрик для выбранных фильтров.</div>
                    </td>
                  </tr>
                ) : null}
                {metrics.map((metric) => (
                  <tr key={metric.metricCode}>
                    <td>
                      <div className={styles.metricNameCell}>
                        <span className={styles.metricName}>{metric.metricName}</span>
                        <span className={styles.metricCode}>{metric.metricCode}</span>
                      </div>
                    </td>
                    <td>
                      <span className={styles.groupPill}>{metric.groupName}</span>
                    </td>
                    <td>{formatScore(metric.rawValue, 2)}</td>
                    <td>
                      <div className={styles.stack}>
                        <ProgressLine value={metric.normalizedScore} tone={metric.status === 'PASS' ? 'success' : 'warning'} />
                        <span className={styles.smallText}>{formatScore(metric.normalizedScore, 1)}</span>
                      </div>
                    </td>
                    <td>{formatPercent(metric.weightPercent, 0)}</td>
                    <td>{formatScore(metric.contribution, 2)}</td>
                    <td>{metric.scoreDelta == null ? '-' : formatScore(metric.scoreDelta, 1)}</td>
                    <td>
                      <StatusPill value={metric.status} />
                    </td>
                    <td>{metric.hardGate ? <ShieldAlert size={16} color="#f59e0b" /> : '-'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </SectionPanel>
      </div>

      <aside className={styles.sideColumn}>
        <SectionPanel title="Итоговый вердикт">
          <div className={styles.scoreHero}>
            <div>
              <span className={styles.scoreNumber}>{formatScore(totalScore, 1)}</span>
              <span className={styles.scoreDenominator}> /100</span>
            </div>
            <ScoreBadge value={verdict} />
          </div>
        </SectionPanel>

        <SectionPanel title="Жесткие правила">
          {hardGateResults.length ? (
            <ul className={styles.insightList}>
              {hardGateResults.map((gate) => (
                <li className={styles.insightItem} key={gate.metricCode}>
                  <span className={styles.insightIcon}>
                    {gate.passed ? <CheckCircle2 size={16} /> : <AlertCircle size={16} />}
                  </span>
                  <div>
                    <div className={styles.insightTitle}>{gate.metricName}</div>
                    <div className={styles.insightDescription}>{gate.reason ?? 'Порог проверен'}</div>
                  </div>
                </li>
              ))}
            </ul>
          ) : (
            <div className={styles.emptyState}>Нет сработавших жестких правил.</div>
          )}
        </SectionPanel>

        <SectionPanel title="Топ вкладов">
          {topContributors.length ? (
            topContributors.map((item) => (
              <MetricContributionRow key={item.metricCode} name={item.metricName} contribution={item.contribution} />
            ))
          ) : (
            <div className={styles.emptyState}>Нет данных о вкладах.</div>
          )}
        </SectionPanel>

        <SectionPanel title="Рекомендации">
          <InsightList recommendations={recommendations} />
        </SectionPanel>
      </aside>
    </div>
  );
};
