import React, { FC, useRef } from 'react';
import { useOperationTimer } from '../../../hooks/useOperationTimer';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './StatusIndicator.module.css';

/**
 * @interface StatusIndicatorProps
 * @description Пропсы для компонента StatusIndicator.
 */
interface StatusIndicatorProps {
    /** @param {string} status - Текст статуса для отображения. */
    status: string;
    /** @param {number | null} startTime - Временная метка начала операции в мс. */
    startTime: number | null;
}

/**
 * Форматирует время в секундах с одним знаком после запятой.
 * @param {number} seconds - Время в секундах.
 * @returns {string} Отформатированная строка, например "5.2s".
 */
const formatTime = (seconds: number): string => `${seconds.toFixed(1)}s`;

/**
 * Отображает информативный статус выполнения асинхронной задачи с таймером,
 * который обновляется с точностью до десятых долей секунды.
 * @param {StatusIndicatorProps} props - Пропсы компонента.
 * @returns {React.ReactElement | null} Отрендеренный компонент или null.
 */
export const StatusIndicator: FC<StatusIndicatorProps> = ({ status, startTime }) => {
    const elapsedTime = useOperationTimer(!!status, startTime);
    const timerRef = useRef<HTMLSpanElement>(null);
    useSuperellipse(timerRef);


    if (!status) {
        return null;
    }

    return (
        <div className={styles.statusContent} role="status" aria-live="polite">
            <div className={styles.spinner} aria-hidden="true"></div>
            <div className={styles.statusText}>
                <span>{status}</span>
                {startTime && (
                    <span ref={timerRef} className={`${styles.timer} ${containerStyles.container}`} aria-label={`Прошло ${elapsedTime.toFixed(1)} секунд`}>
                        {formatTime(elapsedTime)}
                    </span>
                )}
            </div>
        </div>
    );
};
