import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '../../api';
import { AutonomousGoalDto, ExecutionStatus } from '../../types';
import { CheckCircle, XCircle, Loader, Target } from 'lucide-react';
import styles from './AutonomousGoalsWidget.module.css';

/**
 * Возвращает иконку и CSS-класс в зависимости от статуса задачи.
 * @param {ExecutionStatus} status - Статус выполнения.
 * @returns {{ icon: React.ReactNode; className: string }} Объект с иконкой и классом.
 */
const getStatusVisuals = (status: ExecutionStatus) => {
    switch (status) {
        case 'COMPLETED':
            return { icon: <CheckCircle size={16} />, className: styles.completed, label: "Выполнено" };
        case 'FAILED':
            return { icon: <XCircle size={16} />, className: styles.failed, label: "Провалено" };
        case 'RUNNING':
        case 'PENDING_APPROVAL':
            return { icon: <Loader size={16} className={styles.runningIcon} />, className: styles.running, label: "В процессе" };
        default:
            return { icon: <Target size={16} />, className: '', label: "Неизвестно" };
    }
};

/**
 * Виджет, отображающий таймлайн автономно поставленных целей системы.
 */
export const AutonomousGoalsWidget: React.FC = () => {
    const { data: goals, isLoading, error } = useQuery<AutonomousGoalDto[]>({
        queryKey: ['autonomousGoals'],
        queryFn: api.getAutonomousGoals,
        refetchInterval: 10000,
        staleTime: 0,
    });

    return (
        <div className={`${styles.widgetContainer} customScrollbar`}>
            <h2 className={styles.widgetTitle}>Таймлайн автономных целей</h2>
            {isLoading && <div>Загрузка целей...</div>}
            {error && <div>Ошибка: {error.message}</div>}
            {goals && goals.length > 0 ? (
                 <ul className={styles.timeline}>
                    {goals.map(goal => {
                        const { icon, className, label } = getStatusVisuals(goal.status);
                        return (
                            <li key={goal.executionId} className={styles.timelineItem}>
                                <div className={`${styles.statusIcon} ${className}`} title={`Статус: ${label}`}>{icon}</div>
                                <div className={styles.goalContent}>
                                    <p className={styles.goalText}>{goal.goal}</p>
                                    <time className={styles.goalTime}>{new Date(goal.createdAt).toLocaleString()}</time>
                                </div>
                            </li>
                        );
                    })}
                </ul>
            ) : (
                <p>Автономные цели еще не были зарегистрированы.</p>
            )}
        </div>
    );
};
