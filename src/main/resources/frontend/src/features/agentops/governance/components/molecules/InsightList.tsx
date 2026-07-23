import React from 'react';
import { AlertTriangle, CheckCircle2, Lightbulb } from 'lucide-react';
import { RecommendationResponse } from '../../types';
import { StatusPill } from '../atoms/StatusPill';
import styles from '../../styles/AgentOpsGovernance.module.css';
import { Button } from '@fluentui/react-components';

interface InsightListProps {
  recommendations: RecommendationResponse[];
  emptyLabel?: string;
  onStatusChange?: (recommendation: RecommendationResponse, status: 'in_progress' | 'done' | 'dismissed') => void;
}

export const InsightList: React.FC<InsightListProps> = ({
  recommendations,
  emptyLabel = 'Активных рекомендаций нет',
  onStatusChange,
}) => {
  if (recommendations.length === 0) {
    return <div className={styles.emptyState}>{emptyLabel}</div>;
  }

  return (
    <ul className={styles.insightList}>
      {recommendations.map((recommendation) => {
        const normalizedPriority = recommendation.priority.toLowerCase();
        const Icon = normalizedPriority.includes('high') ? AlertTriangle : normalizedPriority.includes('low') ? CheckCircle2 : Lightbulb;
        return (
          <li className={styles.insightItem} key={recommendation.id}>
            <span className={styles.insightIcon}>
              <Icon size={16} />
            </span>
            <div>
              <div className={styles.cardHeaderRow}>
                <span className={styles.insightTitle}>{recommendation.title}</span>
                <StatusPill value={recommendation.priority} />
              </div>
              {recommendation.description ? (
                <div className={styles.insightDescription}>{recommendation.description}</div>
              ) : null}
              {onStatusChange ? (
                <div className={styles.cardMeta}>
                  <Button type="button" className={styles.ghostButton} onClick={() => onStatusChange(recommendation, 'in_progress')}>
                    В работу
                  </Button>
                  <Button type="button" className={styles.ghostButton} onClick={() => onStatusChange(recommendation, 'done')}>
                    Готово
                  </Button>
                  <Button type="button" className={styles.ghostButton} onClick={() => onStatusChange(recommendation, 'dismissed')}>
                    Скрыть
                  </Button>
                </div>
              ) : null}
            </div>
          </li>
        );
      })}
    </ul>
  );
};
