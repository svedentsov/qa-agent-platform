import React from 'react';
import { Button } from '@fluentui/react-components';
import { ArrowClockwise20Regular } from '@fluentui/react-icons';
import { DataFreshness } from '../../../metrics/components';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface DashboardToolbarProps {
  freshnessLabel: string;
  onRefresh: () => void;
  isRefreshing: boolean;
}

export const DashboardToolbar: React.FC<DashboardToolbarProps> = ({
  freshnessLabel,
  onRefresh,
  isRefreshing,
}) => {
  return (
    <div className={styles.toolbar}>
      <div className={styles.filters}>
        <DataFreshness label={freshnessLabel} prefix="Свежесть" />
      </div>
      <div className={styles.actions}>
        <Button
          appearance="primary"
          icon={<ArrowClockwise20Regular />}
          onClick={onRefresh}
          disabled={isRefreshing}
        >
          {isRefreshing ? 'Обновляем…' : 'Обновить'}
        </Button>
      </div>
    </div>
  );
};
