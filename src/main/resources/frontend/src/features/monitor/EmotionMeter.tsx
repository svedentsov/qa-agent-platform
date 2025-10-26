import React from 'react';
import styles from './EmotionMeter.module.css';

/**
 * @interface EmotionMeterProps
 * @description Пропсы для компонента EmotionMeter.
 */
interface EmotionMeterProps {
  /** @param {string} label - Название метрики. */
  label: string;
  /** @param {number} value - Значение метрики от 0.0 до 1.0. */
  value: number;
  /** @param {string} color - CSS-переменная цвета для прогресс-бара. */
  color: string;
}

/**
 * Атомарный компонент для визуализации одного "эмоционального" параметра.
 * Отображает название, процентное значение и прогресс-бар.
 * @param {EmotionMeterProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const EmotionMeter: React.FC<EmotionMeterProps> = ({ label, value, color }) => {
    const percentage = Math.round(value * 100);

    return (
        <div className={styles.meter}>
            <div className={styles.meterHeader}>
                <span className={styles.meterLabel}>{label}</span>
                <span className={styles.meterValue}>{percentage}%</span>
            </div>
            <div className={styles.progressBar}>
                <div
                    className={styles.progressFill}
                    style={{ width: `${percentage}%`, backgroundColor: color }}
                    role="progressbar"
                    aria-valuenow={percentage}
                    aria-valuemin={0}
                    aria-valuemax={100}
                    aria-label={`${label}: ${percentage}%`}
                />
            </div>
        </div>
    );
};
