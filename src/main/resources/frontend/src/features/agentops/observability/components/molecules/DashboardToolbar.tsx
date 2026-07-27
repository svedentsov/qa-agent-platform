import React from 'react';
import { DataFreshness } from '../../../metrics/components';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface DashboardToolbarProps {
  freshnessLabel: string;
}

export const DashboardToolbar: React.FC<DashboardToolbarProps> = ({
  freshnessLabel,
}) => {
  return (
    <div className={styles.toolbar}>
      <div className={styles.filters}>
        <DataFreshness label={freshnessLabel} prefix="Свежесть" />
      </div>
    </div>
  );
};
