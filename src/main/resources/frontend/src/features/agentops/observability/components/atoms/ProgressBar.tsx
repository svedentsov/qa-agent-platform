import React from 'react';
import styles from '../../styles/ObservabilityDashboard.module.css';

interface ProgressBarProps {
  percent: number;
  tone?: 'default' | 'success' | 'warning' | 'danger';
}

export const ProgressBar: React.FC<ProgressBarProps> = ({ percent, tone = 'default' }) => {
  const clamped = Math.max(0, Math.min(100, percent));
  const toneClass =
    tone === 'success'
      ? styles.progressFillSuccess
      : tone === 'warning'
        ? styles.progressFillWarning
        : tone === 'danger'
          ? styles.progressFillDanger
          : styles.progressFillDefault;

  return (
    <div className={styles.progressTrack}>
      <div className={`${styles.progressFill} ${toneClass}`} style={{ width: `${clamped}%` }} />
    </div>
  );
};

