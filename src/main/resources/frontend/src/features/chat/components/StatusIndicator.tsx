import React, { FC } from 'react';
import styles from './StatusIndicator.module.css';

/**
 * @interface StatusIndicatorProps
 * @description Пропсы для компонента StatusIndicator.
 */
interface StatusIndicatorProps {
    /** @param {string} status - Текст статуса для отображения. */
    status: string;
}

export const StatusIndicator: FC<StatusIndicatorProps> = ({ status }) => {
    if (!status) {
        return null;
    }

    return (
        <div className={styles.statusContent} role="status" aria-live="polite">
            {/* Спиннер удален для консистентности с ThinkingThoughts */}
            <div className={styles.statusText}>
                <span>{status}</span>
            </div>
        </div>
    );
};
