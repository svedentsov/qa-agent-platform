import React from 'react';
import { RefreshCw } from 'lucide-react';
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
        <div className={styles.freshnessChip}>
          <span className={styles.freshnessDot} />
          {freshnessLabel}
        </div>
      </div>
      <div className={styles.actions}>
        <button className={styles.primaryButton} onClick={onRefresh} type="button" disabled={isRefreshing}>
          <RefreshCw size={14} className={isRefreshing ? styles.spin : ''} />
          Обновить
        </button>
      </div>
    </div>
  );
};
