import React from 'react';
import { RefreshCw } from 'lucide-react';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface FilterBarProps {
  children: React.ReactNode;
  isRefreshing?: boolean;
  onRefresh?: () => void;
}

export const FilterBar: React.FC<FilterBarProps> = ({ children, isRefreshing = false, onRefresh }) => (
  <div className={`${styles.panel} ${styles.filterBar}`}>
    {children}
    {onRefresh ? (
      <button type="button" className={styles.iconButton} onClick={onRefresh} title="Обновить">
        <RefreshCw size={16} className={isRefreshing ? styles.spin : undefined} />
      </button>
    ) : null}
  </div>
);

