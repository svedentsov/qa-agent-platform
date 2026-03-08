import React from 'react';
import styles from '../styles/Table.module.css';

export interface MiniProgressProps {
  value: number; // 0-100
  showValue?: boolean;
  className?: string;
}

export const MiniProgress: React.FC<MiniProgressProps> = ({
  value,
  showValue = true,
  className = '',
}) => {
  const clampedValue = Math.min(100, Math.max(0, value));

  return (
    <div className={`${styles.miniProgress} ${className}`}>
      <div className={styles.miniProgressBar}>
        <div
          className={styles.miniProgressFill}
          style={{ width: `${clampedValue}%` }}
        />
      </div>
      {showValue && (
        <span className={styles.passRateValue}>{clampedValue}%</span>
      )}
    </div>
  );
};

export default MiniProgress;