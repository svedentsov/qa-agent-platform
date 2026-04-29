import React, { useState } from 'react';
import toast from 'react-hot-toast';
import { 
    Plus, Play, Trash2, 
    Clock, Calendar
} from 'lucide-react';
import { useScheduleStore } from '../store/useScheduleStore';
import { useScheduleJobs, useJobExecutions } from '../hooks/useScheduleJobs';
import { CreateJobModal } from '../components/CreateJobModal';
import { JobDetailPanel } from '../components/JobDetailPanel';
import { JobTriggerType, JobStatus } from '../types/schedule.types';
import styles from './SchedulePage.module.css';

const statusLabels: Record<JobStatus, string> = {
    PENDING: 'Ожидание',
    RUNNING: 'Выполняется',
    COMPLETED: 'Завершено',
    FAILED: 'Ошибка',
    CANCELLED: 'Отменено',
};

const triggerLabels: Record<JobTriggerType, string> = {
    CRON: 'Cron',
    INTERVAL: 'Интервал',
    ONE_TIME: 'Однократно',
};

const getStatusBadge = (status: JobStatus) => {
    return <span className={`${styles.badge} ${styles[status.toLowerCase()]}`}>{statusLabels[status] || status}</span>;
};

const getTriggerBadge = (type: JobTriggerType) => {
    const className = type === 'ONE_TIME' ? 'oneTime' : type.toLowerCase();
    return <span className={`${styles.badge} ${styles[className]}`}>{triggerLabels[type] || type}</span>;
};

export const SchedulePage: React.FC = () => {
    const [isCreateModalOpen, setIsCreateModalOpen] = useState(false);
    const { selectedJobId, setSelectedJobId, searchTerm, setSearchTerm, statusFilter, setStatusFilter } = useScheduleStore();
    
    const { jobs, isLoading, stats, deleteMutation, executeMutation } = useScheduleJobs();
    const { data: executions = [] } = useJobExecutions(selectedJobId);

    const handleDelete = (id: number, name: string) => {
        if (confirm(`Удалить задачу "${name}"?`)) {
            deleteMutation.mutate(id, {
                onError: (error: Error) => {
                    toast.error(`Ошибка: ${error.message}`);
                },
            });
        }
    };

    const handleExecute = (id: number) => {
        executeMutation.mutate(id, {
            onSuccess: () => {
                toast.success('Задача запущена');
            },
            onError: (error: Error) => {
                toast.error(`Ошибка: ${error.message}`);
            },
        });
    };

    const selectedJob = jobs.find(j => j.id === selectedJobId);

    if (isLoading) {
        return (
            <div className={styles.loadingState}>
                <Clock className={styles.spinner} size={32} />
                <span>Загрузка...</span>
            </div>
        );
    }

    return (
        <div className={styles.pageWrapper}>
            <div className={styles.header}>
                <div className={styles.headerContent}>
                    <h1 className={styles.title}>Расписание задач</h1>
                    <div className={styles.statsInHeader}>
                        <span className={styles.statItem}>
                            <span className={styles.statValueSmall}>{stats?.totalJobs ?? jobs.length}</span>
                            <span className={styles.statLabelSmall}>всего</span>
                        </span>
                        <span className={styles.statDivider}>•</span>
                        <span className={styles.statItem}>
                            <span className={styles.statValueSmall}>{stats?.enabledJobs ?? jobs.filter(j => j.enabled).length}</span>
                            <span className={styles.statLabelSmall}>активных</span>
                        </span>
                        <span className={styles.statDivider}>•</span>
                        <span className={styles.statItem}>
                            <span className={styles.statValueSmall}>{stats?.runningJobs ?? jobs.filter(j => j.status === 'RUNNING').length}</span>
                            <span className={styles.statLabelSmall}>запущено</span>
                        </span>
                        <span className={styles.statDivider}>•</span>
                        <span className={styles.statItem}>
                            <span className={styles.statValueSmall}>{stats?.completedToday ?? 0}</span>
                            <span className={styles.statLabelSmall}>выполнено</span>
                        </span>
                    </div>
                    <div className={styles.headerFilters}>
                        <div className={styles.searchInput}>
                            <input
                                type="text"
                                placeholder="Поиск..."
                                value={searchTerm}
                                onChange={(e) => setSearchTerm(e.target.value)}
                            />
                        </div>
                        <select 
                            className={styles.filterSelect}
                            value={statusFilter || ''}
                            onChange={(e) => setStatusFilter(e.target.value as JobStatus || null)}
                        >
                            <option value="">Все статусы</option>
                            <option value="PENDING">Ожидание</option>
                            <option value="RUNNING">Выполняется</option>
                            <option value="COMPLETED">Завершено</option>
                            <option value="FAILED">Ошибка</option>
                            <option value="CANCELLED">Отменено</option>
                        </select>
                    </div>
                </div>
                <div className={styles.actions}>
                    <button className={styles.primaryButton} onClick={() => setIsCreateModalOpen(true)}>
                        <Plus size={18} />
                        Создать задачу
                    </button>
                </div>
            </div>

            <div className={styles.layout}>
                <div className={styles.content}>
                    {jobs.length === 0 ? (
                        <div className={styles.emptyState}>
                            <Calendar className={styles.emptyIcon} size={48} />
                            <span className={styles.emptyTitle}>Нет запланированных задач</span>
                            <span className={styles.emptyText}>Создайте первую задачу, используя кнопку выше</span>
                        </div>
                    ) : (
                        <table className={styles.table}>
                            <thead>
                                <tr>
                                    <th>Название</th>
                                    <th>Триггер</th>
                                    <th>Статус</th>
                                    <th>Следующий запуск</th>
                                    <th>Последний запуск</th>
                                    <th>Действия</th>
                                </tr>
                            </thead>
                            <tbody>
                                {jobs.map(job => (
                                    <tr 
                                        key={job.id} 
                                        className={selectedJobId === job.id ? styles.selected : ''}
                                        onClick={() => setSelectedJobId(job.id)}
                                    >
                                        <td>
                                            <div className={styles.jobName}>{job.name}</div>
                                            {job.description && (
                                                <div className={styles.jobDescription}>{job.description}</div>
                                            )}
                                        </td>
                                        <td>{getTriggerBadge(job.triggerType)}</td>
                                        <td>{getStatusBadge(job.status)}</td>
                                        <td>
                                            {job.nextExecutionAt
                                                ? new Date(job.nextExecutionAt).toLocaleString('ru-RU')
                                                : '-'}
                                        </td>
                                        <td>
                                            {job.lastExecutionAt 
                                                ? new Date(job.lastExecutionAt).toLocaleString('ru-RU')
                                                : '-'}
                                        </td>
                                        <td>
                                            <div className={styles.actionButtons}>
                                                <button 
                                                    className={styles.iconButton}
                                                    onClick={(e) => {
                                                        e.stopPropagation();
                                                        handleExecute(job.id);
                                                    }}
                                                    title="Запустить"
                                                >
                                                    <Play size={16} />
                                                </button>
                                                <button 
                                                    className={`${styles.iconButton} ${styles.danger}`}
                                                    onClick={(e) => {
                                                        e.stopPropagation();
                                                        handleDelete(job.id, job.name);
                                                    }}
                                                    title="Удалить"
                                                >
                                                    <Trash2 size={16} />
                                                </button>
                                            </div>
                                        </td>
                                    </tr>
                                ))}
                            </tbody>
                        </table>
                    )}
                </div>

                {selectedJob && (
                    <JobDetailPanel 
                        job={selectedJob} 
                        executions={executions}
                        onClose={() => setSelectedJobId(null)}
                        onRefresh={() => {
                            // Handled by React Query invalidation
                        }}
                    />
                )}
            </div>

            <CreateJobModal 
                isOpen={isCreateModalOpen}
                onClose={() => setIsCreateModalOpen(false)}
                onSuccess={() => {
                    // Handled by React Query invalidation
                }}
            />
        </div>
    );
};
