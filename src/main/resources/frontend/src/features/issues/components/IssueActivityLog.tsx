import React, { useState, useEffect } from 'react';
import { History, User, Edit, Trash, CheckCircle, XCircle, MessageSquare, Link2 } from 'lucide-react';
import { IssueActivity } from '../types';
import { formatRelativeTime } from '../utils/formatters';
import toast from 'react-hot-toast';
import styles from './IssueActivityLog.module.css';

interface IssueActivityLogProps {
    issueId: string;
}

/**
 * История изменений и лог активности задачи
 */
export const IssueActivityLog: React.FC<IssueActivityLogProps> = ({ issueId }) => {
    const [activities, setActivities] = useState<IssueActivity[]>([]);
    const [isLoading, setIsLoading] = useState(false);

    useEffect(() => {
        loadActivityLog();
    }, [issueId]);

    const loadActivityLog = async () => {
        setIsLoading(true);
        try {
            await new Promise(resolve => setTimeout(resolve, 400));
            setActivities([
                {
                    id: '1',
                    type: 'STATUS_CHANGED',
                    author: { id: '1', displayName: 'Иван Петров', avatarUrl: '' },
                    createdAt: new Date(Date.now() - 1800000).toISOString(),
                    changes: {
                        field: 'status',
                        oldValue: 'OPEN',
                        newValue: 'IN_PROGRESS'
                    }
                },
                {
                    id: '2',
                    type: 'ASSIGNEE_CHANGED',
                    author: { id: '2', displayName: 'Анна Сидорова', avatarUrl: '' },
                    createdAt: new Date(Date.now() - 3600000).toISOString(),
                    changes: {
                        field: 'assignee',
                        oldValue: null,
                        newValue: 'Иван Петров'
                    }
                },
                {
                    id: '3',
                    type: 'PRIORITY_CHANGED',
                    author: { id: '1', displayName: 'Иван Петров', avatarUrl: '' },
                    createdAt: new Date(Date.now() - 7200000).toISOString(),
                    changes: {
                        field: 'priority',
                        oldValue: 'MEDIUM',
                        newValue: 'HIGH'
                    }
                },
                {
                    id: '4',
                    type: 'CREATED',
                    author: { id: '3', displayName: 'Петр Васильев', avatarUrl: '' },
                    createdAt: new Date(Date.now() - 86400000).toISOString(),
                    changes: {}
                }
            ]);
        } catch (err) {
            toast.error('Ошибка при загрузке истории');
        } finally {
            setIsLoading(false);
        }
    };

    const getActivityIcon = (type: string) => {
        const icons: Record<string, React.ReactNode> = {
            CREATED: <History size={14} />,
            STATUS_CHANGED: <CheckCircle size={14} />,
            ASSIGNEE_CHANGED: <User size={14} />,
            PRIORITY_CHANGED: <XCircle size={14} />,
            COMMENT_ADDED: <MessageSquare size={14} />,
            RELATION_ADDED: <Link2 size={14} />,
            EDITED: <Edit size={14} />,
            DELETED: <Trash size={14} />
        };
        return icons[type] || <History size={14} />;
    };

    const getActivityDescription = (activity: IssueActivity): string => {
        const { type, changes } = activity;
        
        switch (type) {
            case 'CREATED':
                return 'создал задачу';
            case 'STATUS_CHANGED':
                return `изменил статус с ${changes.oldValue} на ${changes.newValue}`;
            case 'ASSIGNEE_CHANGED':
                return changes.oldValue 
                    ? `переназначил исполнителя с ${changes.oldValue} на ${changes.newValue}`
                    : `назначил исполнителя: ${changes.newValue}`;
            case 'PRIORITY_CHANGED':
                return `изменил приоритет с ${changes.oldValue} на ${changes.newValue}`;
            case 'COMMENT_ADDED':
                return 'добавил комментарий';
            case 'RELATION_ADDED':
                return 'добавил связь с задачей';
            case 'EDITED':
                return 'отредактировал задачу';
            default:
                return 'изменил задачу';
        }
    };

    return (
        <div className={styles.container}>
            <div className={styles.header}>
                <History size={18} />
                <h3 className={styles.title}>История изменений</h3>
            </div>

            <div className={styles.log}>
                {isLoading ? (
                    <div className={styles.loading}>Загрузка истории...</div>
                ) : activities.length === 0 ? (
                    <div className={styles.emptyState}>
                        <History size={32} />
                        <p>История изменений пуста</p>
                    </div>
                ) : (
                    activities.map(activity => (
                        <div key={activity.id} className={styles.logEntry}>
                            <div className={styles.entryIcon}>
                                {getActivityIcon(activity.type)}
                            </div>
                            <div className={styles.entryContent}>
                                <div className={styles.entryHeader}>
                                    <span className={styles.authorName}>{activity.author.displayName}</span>
                                    <span className={styles.activityText}>{getActivityDescription(activity)}</span>
                                </div>
                                <span className={styles.date}>{formatRelativeTime(activity.createdAt)}</span>
                            </div>
                        </div>
                    ))
                )}
            </div>
        </div>
    );
};