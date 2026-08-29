import { cspClassName } from '../../../../../security/cspDynamicStyles';
import React from 'react';
import styles from '../../styles/AgentOpsGovernance.module.css';

interface ProgressLineProps {
  value: number;
  tone?: 'default' | 'success' | 'warning' | 'danger';
}

export const ProgressLine: React.FC<ProgressLineProps> = ({ value, tone = 'default' }) => {
  const width = Math.max(0, Math.min(100, value));
  const toneClass =
    tone === 'success'
      ? styles.progressSuccess
      : tone === 'warning'
        ? styles.progressWarning
        : tone === 'danger'
          ? styles.progressDanger
          : '';

  return (
    <div className={styles.progressTrack}>
      <div  className={cspClassName({ width: `${width}%` }, `${styles.progressFill} ${toneClass}`)} />
    </div>
  );
};

