import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../../api';
import { AiConsciousnessLogDto } from '../../types';
import styles from './ConsciousnessLogWidget.module.css';

/**
 * Виджет, отображающий последние записи из "журнала сознания" AI,
 * включая "внутренние монологи" и обоснования принятых решений.
 */
export const ConsciousnessLogWidget: React.FC = () => {
    const { data: logs, isLoading, error } = useQuery<AiConsciousnessLogDto[]>({
        queryKey: ['consciousnessLog'],
        queryFn: api.getConsciousnessLog,
        refetchInterval: 10000,
        staleTime: 0,
    });

    /**
     * Форматирует запись лога для более наглядного отображения.
     * @param {string} entry - Текст записи.
     * @returns {React.ReactElement} Отформатированный JSX.
     */
    const formatLogEntry = (entry: string) => {
        if (entry.startsWith('Цель:')) {
            const decisionMatch = entry.match(/Решение: (\w+)/);
            const justificationMatch = entry.match(/Обоснование: (.*)/);

            const decision = decisionMatch ? decisionMatch[1] : 'N/A';
            const justification = justificationMatch ? justificationMatch[1] : '';
            const isRejected = decision === 'REJECTED';

            return (
                <>
                    <strong className={isRejected ? styles.rejected : styles.accepted}>
                        {decision === 'REJECTED' ? 'Цель отклонена' : 'Цель принята'}
                    </strong>
                    <p className={styles.logEntry}>{entry.match(/"(.*?)"/)?.[1] || 'N/A'}</p>
                    <small className={styles.justification}>{justification}</small>
                </>
            );
        }
        return <p className={styles.logEntry}>"{entry}"</p>;
    };

    return (
        <div className={`${styles.widgetContainer} customScrollbar`}>
            <h2 className={styles.widgetTitle}>Журнал решений и рефлексии</h2>
            {isLoading && <div>Загрузка журнала...</div>}
            {error && <div>Ошибка: {error.message}</div>}
            <ul className={styles.logList}>
                {logs?.map(log => (
                    <li key={log.id} className={styles.logItem}>
                        <div className={styles.logHeader}>
                            <time className={styles.logTime}>{new Date(log.createdAt).toLocaleString()}</time>
                            <span className={styles.logEventTrigger}>({log.triggeringEvent})</span>
                        </div>
                        {formatLogEntry(log.logEntry)}
                    </li>
                ))}
            </ul>
        </div>
    );
};
