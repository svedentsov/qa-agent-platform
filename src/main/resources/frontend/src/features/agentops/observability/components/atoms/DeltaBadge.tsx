import React from 'react';
import { formatPercent } from '../../utils/formatters';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface DeltaBadgeProps {
  value?: number;
  direction?: string;
}

export const DeltaBadge: React.FC<DeltaBadgeProps> = ({ value, direction }) => {
  if (value === undefined || value === null) {
    return <span className={styles.deltaNeutral}>-</span>;
  }

  const normalizedDirection = direction?.toLowerCase() ?? 'flat';
  const className =
    normalizedDirection === 'up'
      ? styles.deltaUp
      : normalizedDirection === 'down'
        ? styles.deltaDown
        : styles.deltaNeutral;

  return <span className={className}>{formatPercent(value)}</span>;
};

