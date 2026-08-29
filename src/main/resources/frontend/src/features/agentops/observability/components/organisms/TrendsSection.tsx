import React from 'react';
import { Select } from '../../../../../components';
import { ObservabilityGranularity, TrendPointDto } from '../../types';
import { Panel } from '../molecules/Panel';
import { CostTrendChart } from '../charts/CostTrendChart';
import { LatencyTrendChart } from '../charts/LatencyTrendChart';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface TrendsSectionProps {
  costTrend: TrendPointDto[];
  latencyTrend: TrendPointDto[];
  granularity: ObservabilityGranularity;
  onGranularityChange: (value: ObservabilityGranularity) => void;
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
    <Select
      value={granularity}
      options={[
        { value: 'hour', label: 'По часам' },
        { value: 'day', label: 'По дням' },
        { value: 'week', label: 'По неделям' },
      ]}
      onChange={(event) => onGranularityChange(event.currentTarget.value as ObservabilityGranularity)}
      aria-label="Группировка трендов"
    />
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
