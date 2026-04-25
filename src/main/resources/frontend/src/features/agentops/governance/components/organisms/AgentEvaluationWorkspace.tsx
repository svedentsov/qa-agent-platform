import React from 'react';
import { Bot, ShieldCheck, TriangleAlert, XCircle } from 'lucide-react';
import { AgentEvaluationOverviewResponse, RecommendationResponse } from '../../types';
import { formatDateTime, formatPercent, formatScore } from '../../utils';
import { ScoreBadge } from '../atoms/ScoreBadge';
import { KpiTile } from '../molecules/KpiTile';
import { InsightList } from '../molecules/InsightList';
import { SectionPanel } from '../molecules/SectionPanel';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface AgentEvaluationWorkspaceProps {
  overview?: AgentEvaluationOverviewResponse;
  recommendations: RecommendationResponse[];
  isLoading?: boolean;
  errorMessage?: string | null;
  onRecommendationStatusChange?: (recommendation: RecommendationResponse, status: 'in_progress' | 'done' | 'dismissed') => void;
  onPageChange?: (offset: number) => void;
}

export const AgentEvaluationWorkspace: React.FC<AgentEvaluationWorkspaceProps> = ({
  overview,
  recommendations,
  isLoading = false,
  errorMessage,
  onRecommendationStatusChange,
  onPageChange,
}) => {
  if (isLoading && !overview) {
    return <div className={styles.loadingState}>Загружаем оценку агентов...</div>;
  }

  if (errorMessage) {
    return <div className={styles.errorState}>Не удалось загрузить обзор агентов: {errorMessage}</div>;
  }

  if (!overview) {
    return <div className={styles.emptyState}>Нет рассчитанных оценок для агентов.</div>;
  }

  const passRate = overview.summary.totalAgents
    ? (overview.summary.passCount / overview.summary.totalAgents) * 100
    : 0;
  const pageFrom = overview.pageMeta?.returned ? overview.pageMeta.offset + 1 : 0;
  const pageTo = overview.pageMeta ? overview.pageMeta.offset + overview.pageMeta.returned : 0;

  return (
    <div className={styles.layout}>
      <div className={styles.mainColumn}>
        <div className={styles.kpiGrid}>
          <KpiTile title="Агентов" value={String(overview.summary.totalAgents)} meta="в текущем срезе" seed={11} />
          <KpiTile title="Доля успешных" value={formatPercent(passRate, 1)} meta="по последним оценкам" tone="green" seed={31} />
          <KpiTile title="Предупреждения" value={String(overview.summary.warnCount)} meta="требуют внимания" tone="orange" seed={17} />
          <KpiTile title="Провалы / блокировки" value={String(overview.summary.failCount + overview.summary.blockedCount)} meta="критичные" tone="red" seed={23} />
        </div>

        <SectionPanel title="Рейтинг агентов" subtitle="Последний итоговый балл, вердикт и уровень автономности.">
          <div className={styles.tableWrap}>
            <table className={styles.dataTable}>
              <thead>
                <tr>
                  <th>Агент</th>
                  <th>Уровень</th>
                  <th>Балл</th>
                  <th>Вердикт</th>
                  <th>Последний расчет</th>
                </tr>
              </thead>
              <tbody>
                {overview.agents.length ? (
                  overview.agents.map((agent) => (
                    <tr key={agent.scorecardId}>
                      <td>
                        <div className={styles.metricNameCell}>
                          <span className={styles.metricName}>{agent.agentName}</span>
                          <span className={styles.metricCode}>{agent.projectId ?? 'общий проект'}</span>
                        </div>
                      </td>
                      <td>{agent.agentLevel ?? '-'}</td>
                      <td>
                        <strong>{formatScore(agent.score, 1)}</strong>
                      </td>
                      <td>
                        <ScoreBadge value={agent.verdict} />
                      </td>
                      <td>{formatDateTime(agent.lastCalculatedAt)}</td>
                    </tr>
                  ))
                ) : (
                  <tr>
                    <td colSpan={5}>
                      <div className={styles.emptyInline}>Нет рассчитанных оценок для выбранных фильтров.</div>
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
          {overview.pageMeta ? (
            <div className={styles.cardMeta}>
              <button
                type="button"
                className={styles.secondaryButton}
                disabled={overview.pageMeta.offset <= 0}
                onClick={() => onPageChange?.(Math.max(0, overview.pageMeta!.offset - overview.pageMeta!.limit))}
              >
                Назад
              </button>
              <span className={styles.groupPill}>
                {pageFrom}-{pageTo}
              </span>
              <button
                type="button"
                className={styles.secondaryButton}
                disabled={!overview.pageMeta.hasMore}
                onClick={() => onPageChange?.(overview.pageMeta!.offset + overview.pageMeta!.limit)}
              >
                Вперед
              </button>
            </div>
          ) : null}
        </SectionPanel>
      </div>

      <aside className={styles.sideColumn}>
        <SectionPanel title="Сводка вердиктов">
          <ul className={styles.insightList}>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}>
                <ShieldCheck size={16} />
              </span>
              <div>
                <div className={styles.insightTitle}>Пройдено: {overview.summary.passCount}</div>
                <div className={styles.insightDescription}>Агенты проходят целевую модель оценки.</div>
              </div>
            </li>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}>
                <TriangleAlert size={16} />
              </span>
              <div>
                <div className={styles.insightTitle}>Предупреждения: {overview.summary.warnCount}</div>
                <div className={styles.insightDescription}>Есть метрики ниже предупреждающих порогов.</div>
              </div>
            </li>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}>
                <XCircle size={16} />
              </span>
              <div>
                <div className={styles.insightTitle}>Провалы / блокировки: {overview.summary.failCount + overview.summary.blockedCount}</div>
                <div className={styles.insightDescription}>Нужна диагностика модели или источников сигналов.</div>
              </div>
            </li>
          </ul>
        </SectionPanel>

        <SectionPanel title="Рекомендации">
          <InsightList
            recommendations={recommendations}
            emptyLabel="Для выбранных агентов нет открытых рекомендаций."
            onStatusChange={onRecommendationStatusChange}
          />
        </SectionPanel>

        <SectionPanel title="Ожидаемый процесс">
          <ul className={styles.insightList}>
            <li className={styles.insightItem}>
              <span className={styles.insightIcon}>
                <Bot size={16} />
              </span>
              <div>
                <div className={styles.insightTitle}>Оценка → рекомендации → контроль</div>
                <div className={styles.insightDescription}>
                  Агент с предупреждением или провалом должен иметь связанную рекомендацию и повторный расчет после исправления.
                </div>
              </div>
            </li>
          </ul>
        </SectionPanel>
      </aside>
    </div>
  );
};
