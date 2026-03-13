import React, { memo } from 'react';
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
  
  return (
    <div 
      className={`${styles.spinner} ${className || ''}`}
      style={{ width: size, height: size }}
      role="status"
      aria-label="Загрузка"
    >
      {Array.from({ length: bars }, (_, i) => {
        const angle = (i * 360) / bars;
        const delay = i * 0.125;
        return (
          <div
            key={i}
            className={styles.bar}
            style={{
              left: '50%',
              top: '50%',
              transform: `rotate(${angle}deg) translate(0, -${radius}px)`,
              animationDelay: `${delay}s`,
            }}
          />
        );
      })}
    </div>
  );
});

Spinner.displayName = 'Spinner';

export default Spinner;