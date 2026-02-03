import React, { FC } from 'react';
import styles from './StatusIndicator.module.css';

interface StatusIndicatorProps {
    status: string;
}

export const StatusIndicator: FC<StatusIndicatorProps> = ({ status }) => {
    if (!status) {
        return null;
    }
    return (
        <div className={styles.statusContent} role="status" aria-live="polite">
            <div className={styles.statusText}>
                <span>{status}</span>
            </div>
        </div>
    );
};
