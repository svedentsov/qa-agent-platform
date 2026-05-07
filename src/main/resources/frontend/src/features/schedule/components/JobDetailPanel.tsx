import React from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Play } from 'lucide-react';
import { 
    ScheduledJobResponse, 
    JobExecutionResponse,
    JobStatus,
    JobTriggerType
} from '../types/schedule.types';
import * as api from '../api/scheduleApi';
import styles from './JobDetailPanel.module.css';

const statusLabels: Record<JobStatus, string> = {
    PENDING: 'Ожидание',
    RUNNING: 'Выполняется',
    COMPLETED: 'Завершено',
    FAILED: 'Ошибка',
    CANCELLED: 'Отменено',
};

const triggerLabels: Record<JobTriggerType, string> = {
    CRON: 'Расписание',
    INTERVAL: 'Интервал',
    ONE_TIME: 'Однократно',
};

interface JobDetailPanelProps { 
    job: ScheduledJobResponse; 
    executions: JobExecutionResponse[];
    onClose: () => void;
    onRefresh: () => void;
}

export const JobDetailPanel: React.FC<JobDetailPanelProps> = ({ 
    job, 
    executions, 
    onClose, 
    onRefresh 
}) => {
    const queryClient = useQueryClient();

    const executeMutation = useMutation({
        mutationFn: () => api.executeJob(job.id),
        onSuccess: async () => {
            await queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
            await queryClient.invalidateQueries({ queryKey: ['scheduleStats'] });
            await queryClient.invalidateQueries({ queryKey: ['scheduleExecutions', job.id] });
            toast.success('Задача запущена');
            onRefresh();
        },
        onError: (error: Error) => {
            toast.error(`Ошибка: ${error.message}`);
        },
    });

    const enableMutation = useMutation({
        mutationFn: () => job.enabled ? api.disableJob(job.id) : api.enableJob(job.id),
        onSuccess: async () => {
            await queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
            await queryClient.invalidateQueries({ queryKey: ['scheduleStats'] });
            toast.success(job.enabled ? 'Задача отключена' : 'Задача включена');
            onRefresh();
        },
        onError: (error: Error) => {
            toast.error(`Ошибка: ${error.message}`);
        },
    });

    const formatDate = (dateStr: string | null) => {
        if (!dateStr) return '-';
        return new Date(dateStr).toLocaleString('ru-RU');
    };

    const formatDuration = (ms: number | null) => {
        if (ms === null) return '-';
        if (ms < 1000) return `${ms} мс`;
        return `${(ms / 1000).toFixed(1)} с`;
    };

    return (
        <div className={styles.panel}>
            <div className={styles.panelHeader}>
                <h3 className={styles.panelTitle}>{job.name}</h3>
                <button className={styles.iconButton} onClick={onClose}>
                    <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                        <path d="M18 6L6 18M6 6l12 12" />
                    </svg>
                </button>
            </div>
            <div className={styles.panelContent}>
                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Информация</h4>
                    <div className={styles.infoGrid}>
                        <div className={styles.infoRow}>
                            <span className={styles.infoLabel}>Идентификатор</span>
                            <span className={styles.infoValue}>{job.id}</span>
                        </div>
                        <div className={styles.infoRow}>
                            <span className={styles.infoLabel}>Статус</span>
                            <span className={`${styles.badge} ${styles[job.status.toLowerCase()]}`}>
                                {statusLabels[job.status] || job.status}
                            </span>
                        </div>
                        <div className={styles.infoRow}>
                            <span className={styles.infoLabel}>Триггер</span>
                            <span className={`${styles.badge} ${styles[job.triggerType.toLowerCase().replace('_', '')]}`}>
                                {triggerLabels[job.triggerType] || job.triggerType}
                            </span>
                        </div>
                        {job.cronExpression && (
                            <div className={styles.infoRow}>
                                <span className={styles.infoLabel}>Выражение расписания</span>
                                <span className={styles.infoValue}>{job.cronExpression}</span>
                            </div>
                        )}
                        {job.intervalMs && (
                            <div className={styles.infoRow}>
                                <span className={styles.infoLabel}>Интервал</span>
                                <span className={styles.infoValue}>{job.intervalMs} мс</span>
                            </div>
                        )}
                        {job.executeAt && (
                            <div className={styles.infoRow}>
                                <span className={styles.infoLabel}>Запуск</span>
                                <span className={styles.infoValue}>{formatDate(job.executeAt)}</span>
                            </div>
                        )}
                        <div className={styles.infoRow}>
                            <span className={styles.infoLabel}>Часовой пояс</span>
                            <span className={styles.infoValue}>{job.timeZone || 'Europe/Moscow'}</span>
                        </div>
                        <div className={styles.infoRow}>
                            <span className={styles.infoLabel}>Следующий запуск</span>
                            <span className={styles.infoValue}>{formatDate(job.nextExecutionAt)}</span>
                        </div>
                        <div className={styles.infoRow}>
                            <span className={styles.infoLabel}>Обработчик</span>
                            <span className={styles.infoValue}>{job.handlerClass}</span>
                        </div>
                        <div className={styles.infoRow}>
                            <span className={styles.infoLabel}>Создано</span>
                            <span className={styles.infoValue}>{formatDate(job.createdAt)}</span>
                        </div>
                        {job.lastExecutionAt && (
                            <div className={styles.infoRow}>
                                <span className={styles.infoLabel}>Последний запуск</span>
                                <span className={styles.infoValue}>{formatDate(job.lastExecutionAt)}</span>
                            </div>
                        )}
                    </div>
                </div>

                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Действия</h4>
                    <div className={styles.actionButtons}>
                        <button 
                            className={styles.iconButton}
                            onClick={() => executeMutation.mutate()}
                            disabled={executeMutation.isPending}
                            title="Запустить"
                        >
                            <Play size={16} />
                        </button>
                        <button 
                            className={styles.iconButton}
                            onClick={() => enableMutation.mutate()}
                            disabled={enableMutation.isPending}
                            title={job.enabled ? 'Отключить' : 'Включить'}
                        >
                            {job.enabled ? (
                                <svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor">
                                    <rect x="6" y="4" width="4" height="16" rx="1" />
                                    <rect x="14" y="4" width="4" height="16" rx="1" />
                                </svg>
                            ) : (
                                <Play size={16} />
                            )}
                        </button>
                    </div>
                </div>

                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>История выполнений</h4>
                    {executions.length === 0 ? (
                        <p className={styles.emptyText}>Нет выполнений</p>
                    ) : (
                        <div className={styles.executionList}>
                            {executions.slice(0, 10).map((exec) => (
                                <div key={exec.id} className={styles.executionItem}>
                                    <div>
                                        <span className={`${styles.badge} ${styles[exec.status.toLowerCase()]}`}>
                                            {statusLabels[exec.status] || exec.status}
                                        </span>
                                        <span className={styles.executionTime}>
                                            {formatDate(exec.startedAt)}
                                        </span>
                                    </div>
                                    <span className={styles.executionDuration}>
                                        {formatDuration(exec.durationMs)}
                                    </span>
                                </div>
                            ))}
                        </div>
                    )}
                </div>
            </div>
        </div>
    );
};
