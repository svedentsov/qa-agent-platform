import React from 'react';
import { TrendPointDto } from '../../types';
import { Panel } from '../molecules/Panel';
import { CostTrendChart } from '../charts/CostTrendChart';
import { LatencyTrendChart } from '../charts/LatencyTrendChart';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface TrendsSectionProps {
  costTrend: TrendPointDto[];
  latencyTrend: TrendPointDto[];
  granularity: 'hour' | 'day' | 'week';
  onGranularityChange: (value: 'hour' | 'day' | 'week') => void;
  isLoading?: boolean;
  errorMessage?: string | null;
  onRetry?: () => void;
}

export const TrendsSection: React.FC<TrendsSectionProps> = ({
  costTrend,
  latencyTrend,
  granularity,
  onGranularityChange,
  isLoading = false,
  errorMessage,
  onRetry,
}) => {
  const buildGranularityAction = () => (
    <select
      className={styles.inlineSelect}
      value={granularity}
      onChange={(event) => onGranularityChange(event.target.value as 'hour' | 'day' | 'week')}
      aria-label="Группировка трендов"
    >
      <option value="hour">По часам</option>
      <option value="day">По дням</option>
      <option value="week">По неделям</option>
    </select>
  );

  return (
    <section className={styles.trendsGrid}>
      <Panel title="Стоимость" action={buildGranularityAction()}>
        <div className={styles.chartContainer}>
          <CostTrendChart
            points={costTrend}
            granularity={granularity}
            isLoading={isLoading}
            errorMessage={errorMessage}
            onRetry={onRetry}
          />
        </div>
      </Panel>

      <Panel title="Задержка (сек)" action={buildGranularityAction()}>
        <div className={styles.chartContainer}>
          <LatencyTrendChart
            points={latencyTrend}
            granularity={granularity}
            isLoading={isLoading}
            errorMessage={errorMessage}
            onRetry={onRetry}
          />
        </div>
      </Panel>
    </section>
  );
};
