import React from 'react';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface StatusPillProps {
  value: string;
}

const getToneClass = (value: string): string => {
  const normalized = value.toLowerCase();
  if (normalized.includes('success') || normalized.includes('accept') || normalized.includes('ok')) {
    return styles.statusSuccess;
  }
  if (normalized.includes('partial') || normalized.includes('warning')) {
    return styles.statusWarning;
  }
  if (normalized.includes('fail') || normalized.includes('error') || normalized.includes('reject')) {
    return styles.statusDanger;
  }
  return styles.statusNeutral;
};

export const StatusPill: React.FC<StatusPillProps> = ({ value }) => {
  return <span className={`${styles.statusPill} ${getToneClass(value)}`}>{value}</span>;
};

