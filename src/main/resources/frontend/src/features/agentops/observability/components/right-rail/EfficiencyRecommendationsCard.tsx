import React from 'react';
import { Lightbulb } from 'lucide-react';
import { EfficiencyRecommendationDto } from '../../types';
import { formatCurrency, formatPercent } from '../../utils/formatters';
import { Panel } from '../molecules/Panel';
import styles from '../../styles/ObservabilityDashboard.module.css';
import { Button } from '@fluentui/react-components';

interface EfficiencyRecommendationsCardProps {
  recommendations: EfficiencyRecommendationDto[];
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
  onDrillDown?: (recommendation: EfficiencyRecommendationDto) => void;
}

const TYPE_LABELS: Record<string, string> = {
  model_switch: 'Смена модели',
  prompt_optimization: 'Оптимизация промпта',
  caching: 'Кэширование',
  routing: 'Маршрутизация',
  retry_policy: 'Политика повторов',
  budget: 'Бюджет',
};

const formatTypeLabel = (value: string): string => TYPE_LABELS[value.toLowerCase()] ?? value;

export const EfficiencyRecommendationsCard: React.FC<EfficiencyRecommendationsCardProps> = ({
  recommendations,
  isLoading = false,
  errorMessage,
  onRetry,
  onDrillDown,
}) => {
  const [showAllRecommendations, setShowAllRecommendations] = React.useState(false);
  const visibleRecommendations = showAllRecommendations ? recommendations : recommendations.slice(0, 3);

  if (isLoading) {
    return (
      <Panel title="Рекомендации">
        <div className={styles.loadingState}>Загрузка рекомендаций...</div>
      </Panel>
    );
  }

  if (errorMessage) {
    return (
      <Panel title="Рекомендации">
        <div className={styles.errorState}>
          <div>Ошибка загрузки рекомендаций: {errorMessage}</div>
          {onRetry && (
            <Button type="button" className={styles.secondaryButton} onClick={onRetry}>
              Повторить
            </Button>
          )}
        </div>
      </Panel>
    );
  }

  return (
    <Panel
      title="Рекомендации по эффективности"
      action={
        <Button
          type="button"
          className={styles.linkButton}
          aria-label={showAllRecommendations ? 'Свернуть рекомендации' : 'Смотреть все рекомендации'}
          onClick={() => setShowAllRecommendations((prev) => !prev)}
        >
          {showAllRecommendations ? 'Свернуть' : `Смотреть все (${recommendations.length})`}
        </Button>
      }
    >
      <ul className={styles.insightList}>
        {recommendations.length === 0 && <li className={styles.emptyHint}>Рекомендаций пока нет.</li>}
        {visibleRecommendations.map((recommendation) => (
          <li key={recommendation.title} className={styles.insightItem}>
            <Button
              type="button"
              className={styles.insightButton}
              onClick={() => onDrillDown?.(recommendation)}
              aria-label={`Показать запуски по рекомендации: ${recommendation.title}`}
            >
              <Lightbulb size={16} className={styles.iconGood} />
              <div>
                <div className={styles.insightTitle}>{recommendation.title}</div>
                <div className={styles.insightMeta}>{recommendation.description}</div>
                <div className={styles.insightValueRow}>
                  <span className={styles.recommendationType}>{formatTypeLabel(recommendation.type)}</span>
                  <strong>
                    {recommendation.estimatedSavingsUsd
                      ? `${formatCurrency(recommendation.estimatedSavingsUsd)} (${formatPercent(recommendation.impactPercent ?? 0)})`
                      : '—'}
                  </strong>
                </div>
              </div>
            </Button>
          </li>
        ))}
      </ul>
    </Panel>
  );
};
