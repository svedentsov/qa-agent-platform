import React from 'react';
import { cspClassName } from '../../../../../security/cspDynamicStyles';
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
    <div
      className={styles.progressTrack}
      role="progressbar"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={clamped}
    >
      <div className={cspClassName({ width: `${clamped}%` }, `${styles.progressFill} ${toneClass}`)} />
    </div>
  );
};

