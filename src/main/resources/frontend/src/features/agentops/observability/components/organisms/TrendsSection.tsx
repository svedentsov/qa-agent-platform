import React from 'react';
import { Select } from '@fluentui/react-components';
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
      onChange={(_, data) => onGranularityChange(data.value as ObservabilityGranularity)}
      aria-label="Группировка трендов"
    >
      <option value="hour">По часам</option>
      <option value="day">По дням</option>
      <option value="week">По неделям</option>
    </Select>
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
