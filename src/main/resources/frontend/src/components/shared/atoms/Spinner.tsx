import React, { memo } from 'react';
import { cspClassName } from '../../../security/cspDynamicStyles';
import styles from './Spinner.module.css';

export interface SpinnerProps {
  /** Размер спиннера */
  size?: number;
  /** Дополнительный className */
  className?: string;
}

/**
 * Атом: Spinner
 * iOS-стиль спиннер загрузки
 */
export const Spinner: React.FC<SpinnerProps> = memo(({
  size = 20,
  className,
}) => {
  const bars = 8;
  const radius = size / 2 - 2;
  const spinnerClassName = cspClassName(
    {
      '--spinner-size': `${size}px`,
      '--spinner-radius': `${Math.max(radius, 0)}px`,
    },
    `${styles.spinner} ${className || ''}`,
  );
  
  return (
    <div 
      className={spinnerClassName}
      role="status"
      aria-label="Загрузка"
    >
      {Array.from({ length: bars }, (_, index) => (
        <span key={index} className={styles.bar} aria-hidden="true" />
      ))}
    </div>
  );
});

Spinner.displayName = 'Spinner';

export default Spinner;
