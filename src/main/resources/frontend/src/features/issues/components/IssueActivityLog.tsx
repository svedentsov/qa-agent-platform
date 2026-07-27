import React, { useEffect, useState } from 'react';
import { History } from 'lucide-react';
import { getIssueActivity } from '../api/issuesApi';
import { IssueActivityDto } from '../types';
import { formatRelativeTime } from '../utils/formatters';
import styles from './IssueActivityLog.module.css';

interface IssueActivityLogProps {
    issueId: string;
}

const FIELD_LABELS: Record<string, string> = {
    title: 'Название',
    description: 'Описание',
    type: 'Тип',
    priority: 'Приоритет',
    severity: 'Серьезность',
    status: 'Статус',
    resolution: 'Решение',
    assigneeId: 'Исполнитель',
    assigneeType: 'Тип исполнителя',
    dueDate: 'Срок выполнения',
    estimatedHours: 'Оценка',
    actualHours: 'Фактические часы',
};

const VALUE_LABELS: Record<string, string> = {
    OPEN: 'Открыто',
    IN_PROGRESS: 'В работе',
    IN_REVIEW: 'На проверке',
    RESOLVED: 'Решено',
    CLOSED: 'Закрыто',
    REJECTED: 'Отклонено',
    BLOCKED: 'Заблокировано',
    ISSUE: 'Задача',
    FEATURE: 'Фича',
    IMPROVEMENT: 'Улучшение',
    AGENT_ISSUE: 'Задача агента',
    EPIC: 'Эпик',
    SUB_TASK: 'Подзадача',
    BUG: 'Ошибка',
    CRITICAL: 'Критический',
    HIGH: 'Высокий',
    MEDIUM: 'Средний',
    LOW: 'Низкий',
};

const formatValue = (value: string | null): string => {
    if (value == null || value === '') return '—';
    return VALUE_LABELS[value] || value;
};

export const IssueActivityLog: React.FC<IssueActivityLogProps> = ({ issueId }) => {
    const [activity, setActivity] = useState<IssueActivityDto[]>([]);
    const [isLoading, setIsLoading] = useState(true);
    const [error, setError] = useState<string | null>(null);

    useEffect(() => {
        let cancelled = false;
        setIsLoading(true);
        setError(null);

        getIssueActivity(issueId)
            .then(items => {
                if (!cancelled) setActivity(items);
            })
            .catch(() => {
                if (!cancelled) {
                    setActivity([]);
                    setError('История изменений временно недоступна');
                }
            })
            .finally(() => {
                if (!cancelled) setIsLoading(false);
            });

        return () => {
            cancelled = true;
        };
    }, [issueId]);

    return (
        <div className={styles.container}>
            <div className={styles.header}>
                <History size={18} />
                <h3 className={styles.title}>История изменений ({activity.length})</h3>
            </div>

            {isLoading ? (
                <div className={styles.loading}>Загрузка истории...</div>
            ) : error ? (
                <div className={styles.emptyState}>
                    <History size={32} />
                    <p>{error}</p>
                </div>
            ) : activity.length === 0 ? (
                <div className={styles.emptyState}>
                    <History size={32} />
                    <p>Изменений пока нет</p>
                </div>
            ) : (
                <div className={styles.log}>
                    {activity.map(item => (
                        <div key={item.id} className={styles.logEntry}>
                            <div className={styles.entryIcon}>
                                <History size={14} />
                            </div>
                            <div className={styles.entryContent}>
                                <div className={styles.entryHeader}>
                                    <span className={styles.authorName}>{item.changedBy || 'Система'}</span>
                                    <span className={styles.activityText}>
                                        {FIELD_LABELS[item.fieldName] || item.fieldName}: {formatValue(item.oldValue)} → {formatValue(item.newValue)}
                                    </span>
                                </div>
                                <span className={styles.date}>{formatRelativeTime(item.changedAt)}</span>
                            </div>
                        </div>
                    ))}
                </div>
            )}
        </div>
    );
};
