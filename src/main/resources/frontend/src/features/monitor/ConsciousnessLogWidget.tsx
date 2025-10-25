import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../../api';
import styles from './ConsciousnessLogWidget.module.css';

/**
 * Виджет, отображающий последние "внутренние монологи" AI.
 */
export const ConsciousnessLogWidget: React.FC = () => {
    const { data: logs, isLoading, error } = useQuery({
        queryKey: ['consciousnessLog'],
        queryFn: api.getConsciousnessLog,
        refetchInterval: 10000, // Обновляем каждые 10 секунд
    });

    return (
        <div className={`${styles.widgetContainer} customScrollbar`}>
            <h2 className={styles.widgetTitle}>Consciousness Log (Inner Monologue)</h2>
            {isLoading && <div>Loading log...</div>}
            {error && <div>Error: {error.message}</div>}
            <ul className={styles.logList}>
                {logs?.map(log => (
                    <li key={log.id} className={styles.logItem}>
                        <time className={styles.logTime}>{new Date(log.createdAt).toLocaleString()}</time>
                        <p className={styles.logEntry}>"{log.logEntry}"</p>
                    </li>
                ))}
            </ul>
        </div>
    );
};
