import React, { useState } from 'react';
import toast from 'react-hot-toast';
import { 
    Plus, Play, Trash2, 
    Clock, Calendar, AlertTriangle, Gauge, RefreshCw, Ban, TimerReset, Bell, FilePlus, MoreVertical
} from 'lucide-react';
import {
    Bar,
    BarChart,
    CartesianGrid,
    Cell,
    Line,
    LineChart,
    Pie,
    PieChart,
    ResponsiveContainer,
    Tooltip,
    XAxis,
    YAxis,
} from 'recharts';
import { useScheduleStore } from '../store/useScheduleStore';
import { useRouter } from '../../../hooks/useRouter';
import {
    useScheduleJobs,
    useJobExecutions,
    useScheduleReliabilityLoadDashboard,
    useScheduleFailureActions,
    useScheduleFailureDashboard,
    useScheduleFailureDetail
} from '../hooks/useScheduleJobs';
import { CreateJobModal } from '../components/CreateJobModal';
import { JobDetailPanel } from '../components/JobDetailPanel';
import { ScheduleMappingView } from '../components/ScheduleMappingView';
import { ScheduleTimelineView } from '../components/timeline/ScheduleTimelineView';
import {
    DashboardKpi,
    FailedScheduledJobRow,
    FailureKpi,
    JobTriggerType,
    JobStatus,
    ScheduleFailureDashboardResponse,
    ScheduleDashboardRow,
    ScheduleReliabilityLoadDashboardResponse,
    ScheduledJobFailureDetail
} from '../types/schedule.types';
import styles from './SchedulePage.module.css';

const statusLabels: Record<JobStatus, string> = {
    PENDING: 'Ожидание',
    RUNNING: 'Выполняется',
    COMPLETED: 'Завершено',
    WARNING: 'Предупреждение',
    FAILED: 'Ошибка',
    CANCELLED: 'Отменено',
};

const triggerLabels: Record<JobTriggerType, string> = {
    CRON: 'Расписание',
    INTERVAL: 'Интервал',
    ONE_TIME: 'Однократно',
    EVENT: 'Событие',
};

const windowOptions = [
    { value: '6h', label: '6 часов' },
    { value: '12h', label: '12 часов' },
    { value: '24h', label: '24 часа' },
    { value: '7d', label: '7 дней' },
    { value: '30d', label: '30 дней' },
];

const kpiLabels: Record<string, string> = {
    successRate: 'Успешность',
    failedRuns: 'Неудачные запуски',
    averageDuration: 'Средняя длит.',
    p95Duration: 'p95 длит.',
    retryRate: 'Повторные попытки',
    timeoutRate: 'Таймауты',
    queueDelay: 'Задержка в очереди',
    missedRuns: 'Пропущенные',
    runCost: 'Стоимость',
};

const failureKpiLabels: Record<string, string> = {
    failuresToday: 'Сбоев',
    retryQueueSize: 'В очереди повторов',
    timeouts: 'Таймаутов',
    cancelledJobs: 'Отменено',
    stuckRunning: 'Зависло',
    criticalHandlers: 'Критичных обработчиков',
};

const failureActionLabels: Record<string, string> = {
    retry_now: 'Повторить сейчас',
    cancel: 'Отменить',
    increase_timeout: 'Увеличить таймаут',
    escalate: 'Эскалировать',
    create_issue: 'Создать задачу',
};

const chartColors = {
    success: '#22c55e',
    failed: '#ef4444',
    missed: '#94a3b8',
    primary: '#2563eb',
    orange: '#f97316',
    warning: '#f59e0b',
};

type ScheduleView = 'timeline' | 'failures' | 'reliability' | 'mappings' | 'list';

const scheduleViewPaths: Record<ScheduleView, string> = {
    timeline: '/schedule',
    failures: '/schedule/failures',
    reliability: '/schedule/reliability',
    mappings: '/schedule/mappings',
    list: '/schedule/list',
};

const resolveScheduleView = (pathname: string): ScheduleView => {
    if (pathname.startsWith('/schedule/failures')) {
        return 'failures';
    }
    if (pathname.startsWith('/schedule/reliability')) {
        return 'reliability';
    }
    if (pathname.startsWith('/schedule/mappings')) {
        return 'mappings';
    }
    if (pathname.startsWith('/schedule/list')) {
        return 'list';
    }
    return 'timeline';
};

const getStatusBadge = (status: JobStatus) => {
    return <span className={`${styles.badge} ${styles[status.toLowerCase()]}`}>{statusLabels[status] || status}</span>;
};

const getTriggerBadge = (type: JobTriggerType) => {
    const className = type === 'ONE_TIME' ? 'oneTime' : type.toLowerCase();
    return <span className={`${styles.badge} ${styles[className]}`}>{triggerLabels[type] || type}</span>;
};

export const SchedulePage: React.FC = () => {
    const { pathname, navigate } = useRouter();
    const [isCreateModalOpen, setIsCreateModalOpen] = useState(false);
    const activeView = resolveScheduleView(pathname);
    const [dashboardWindow, setDashboardWindow] = useState('24h');
    const [failureQuery, setFailureQuery] = useState('');
    const [failureStatus, setFailureStatus] = useState('');
    const [failureType, setFailureType] = useState('');
    const [selectedFailureId, setSelectedFailureId] = useState<number | null>(null);
    const [timeoutDialog, setTimeoutDialog] = useState<TimeoutDialogState | null>(null);
    const [timeoutDraft, setTimeoutDraft] = useState('');
    const { selectedJobId, setSelectedJobId, searchTerm, setSearchTerm, statusFilter, setStatusFilter } = useScheduleStore();
    
    const {
        jobs,
        isLoading,
        stats,
        deleteMutation,
        executeMutation,
        cancelMutation: cancelJobMutation,
        toggleMutation,
    } = useScheduleJobs();
    const { data: executions = [] } = useJobExecutions(selectedJobId);
    const failureActions = useScheduleFailureActions();
    const {
        data: reliabilityDashboard,
        isLoading: isDashboardLoading,
        isError: isDashboardError,
    } = useScheduleReliabilityLoadDashboard(dashboardWindow);
    const {
        data: failureDashboard,
        isLoading: isFailureDashboardLoading,
        isError: isFailureDashboardError,
    } = useScheduleFailureDashboard({
        window: dashboardWindow,
        status: failureStatus || undefined,
        failureType: failureType || undefined,
        query: failureQuery || undefined,
        limit: 25,
    });
    const { data: selectedFailureDetail } = useScheduleFailureDetail(selectedFailureId, dashboardWindow);
    const selectedFailure = selectedFailureDetail ?? failureDashboard?.selectedFailure ?? null;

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

    const handleTimelineCancel = (id: number) => {
        cancelJobMutation.mutate(id, {
            onSuccess: () => {
                toast.success('Задача отменена');
            },
            onError: (error: Error) => {
                toast.error(`Ошибка: ${error.message}`);
            },
        });
    };

    const handleTimelineToggle = (id: number, enabled: boolean) => {
        toggleMutation.mutate({ id, enabled }, {
            onSuccess: () => {
                toast.success(enabled ? 'Задача выключена' : 'Задача включена');
            },
            onError: (error: Error) => {
                toast.error(`Ошибка: ${error.message}`);
            },
        });
    };

    const handleTimelineDetails = (id: number) => {
        setSelectedJobId(id);
        navigate(scheduleViewPaths.list);
    };

    const handleReliabilityOpenFailures = (jobName: string) => {
        setFailureQuery(jobName);
        setSelectedFailureId(null);
        navigate(scheduleViewPaths.failures);
    };

    const handleFailureAction = (
        actionId: string,
        executionId: number,
        scheduledJobId?: number | null,
        currentTimeoutMs?: number | null
    ) => {
        const mutationOptions = {
            onSuccess: () => toast.success('Действие выполнено'),
            onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
        };
        if (actionId === 'retry_now') {
            failureActions.retryNowMutation.mutate(executionId, mutationOptions);
            return;
        }
        if (actionId === 'cancel') {
            failureActions.cancelMutation.mutate(executionId, mutationOptions);
            return;
        }
        if (actionId === 'escalate') {
            failureActions.escalateMutation.mutate(executionId, mutationOptions);
            return;
        }
        if (actionId === 'create_issue') {
            failureActions.issueMutation.mutate(executionId, mutationOptions);
            return;
        }
        if (actionId === 'increase_timeout') {
            if (!scheduledJobId) {
                toast.error('Не удалось определить задачу для изменения таймаута');
                return;
            }
            const timeoutMs = currentTimeoutMs ?? selectedFailure?.timeoutMs ?? 300000;
            setTimeoutDialog({ executionId, scheduledJobId, timeoutMs });
            setTimeoutDraft(String(timeoutMs));
        }
    };

    const submitTimeoutDialog = () => {
        if (!timeoutDialog) return;
        const timeoutMs = Number(timeoutDraft);
        if (!Number.isFinite(timeoutMs) || timeoutMs <= 0) {
            toast.error('Таймаут должен быть положительным числом');
            return;
        }
        failureActions.timeoutMutation.mutate(
            { jobId: timeoutDialog.scheduledJobId, timeoutMs },
            {
                onSuccess: () => {
                    toast.success('Действие выполнено');
                    setTimeoutDialog(null);
                    setTimeoutDraft('');
                },
                onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
            }
        );
    };

    const handleTimeoutSubmit = (event: React.FormEvent<HTMLFormElement>) => {
        event.preventDefault();
        submitTimeoutDialog();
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
                    {activeView === 'list' && (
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
                                <option value="WARNING">Предупреждение</option>
                                <option value="FAILED">Ошибка</option>
                                <option value="CANCELLED">Отменено</option>
                            </select>
                        </div>
                    )}
                </div>
                <div className={styles.actions}>
                    <button className={styles.primaryButton} onClick={() => setIsCreateModalOpen(true)}>
                        <Plus size={18} />
                        {activeView === 'mappings' ? 'Создать сопоставление' : 'Создать задачу'}
                    </button>
                </div>
            </div>

            <div className={styles.layout}>
                <div className={styles.content}>
                    {activeView === 'timeline' ? (
                        <ScheduleTimelineView
                            onRunJob={handleExecute}
                            onCancelJob={handleTimelineCancel}
                            onToggleJob={handleTimelineToggle}
                            onOpenDetails={handleTimelineDetails}
                            actionPending={executeMutation.isPending || cancelJobMutation.isPending || toggleMutation.isPending}
                        />
                    ) : activeView === 'failures' ? (
                        <FailureDashboard
                            dashboard={failureDashboard}
                            selectedFailure={selectedFailure}
                            isLoading={isFailureDashboardLoading}
                            isError={isFailureDashboardError}
                            window={dashboardWindow}
                            query={failureQuery}
                            status={failureStatus}
                            failureType={failureType}
                            selectedFailureId={selectedFailureId}
                            actionPending={failureActions.retryNowMutation.isPending
                                || failureActions.cancelMutation.isPending
                                || failureActions.timeoutMutation.isPending
                                || failureActions.escalateMutation.isPending
                                || failureActions.issueMutation.isPending}
                            onWindowChange={setDashboardWindow}
                            onQueryChange={setFailureQuery}
                            onStatusChange={setFailureStatus}
                            onFailureTypeChange={setFailureType}
                            onSelectFailure={setSelectedFailureId}
                            onAction={handleFailureAction}
                        />
                    ) : activeView === 'reliability' ? (
                        <ReliabilityDashboard
                            dashboard={reliabilityDashboard}
                            isLoading={isDashboardLoading}
                            isError={isDashboardError}
                            window={dashboardWindow}
                            onWindowChange={setDashboardWindow}
                            actionPending={executeMutation.isPending || cancelJobMutation.isPending}
                            onOpenDetails={handleTimelineDetails}
                            onOpenFailures={handleReliabilityOpenFailures}
                            onOpenTimeline={() => navigate(scheduleViewPaths.timeline)}
                            onRunJob={handleExecute}
                            onCancelJob={handleTimelineCancel}
                        />
                    ) : activeView === 'mappings' ? (
                        <ScheduleMappingView />
                    ) : jobs.length === 0 ? (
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

                {activeView === 'list' && selectedJob && (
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
                title={activeView === 'mappings' ? 'Создание сопоставления расписания' : 'Создание задачи расписания'}
            />
            {timeoutDialog && (
                <div className={styles.modalBackdrop} role="presentation">
                    <form className={styles.timeoutDialog} onSubmit={handleTimeoutSubmit}>
                        <div className={styles.timeoutDialogHeader}>
                            <h3>Увеличить таймаут</h3>
                            <button
                                type="button"
                                className={styles.iconButton}
                                title="Закрыть"
                                onClick={() => setTimeoutDialog(null)}
                            >
                                <Ban size={16} />
                            </button>
                        </div>
                        <label className={styles.timeoutField}>
                            <span>Таймаут, мс</span>
                            <input
                                type="number"
                                min={1}
                                step={1000}
                                value={timeoutDraft}
                                onChange={(event) => setTimeoutDraft(event.target.value)}
                                autoFocus
                            />
                        </label>
                        <div className={styles.timeoutDialogActions}>
                            <button
                                type="button"
                                className={styles.secondaryButton}
                                onClick={() => setTimeoutDialog(null)}
                            >
                                Отмена
                            </button>
                            <button
                                type="button"
                                className={styles.primaryButton}
                                disabled={failureActions.timeoutMutation.isPending}
                                onClick={submitTimeoutDialog}
                            >
                                Сохранить
                            </button>
                        </div>
                    </form>
                </div>
            )}
        </div>
    );
};

interface TimeoutDialogState {
    executionId: number;
    scheduledJobId: number;
    timeoutMs: number | null;
}

interface ReliabilityDashboardProps {
    dashboard?: ScheduleReliabilityLoadDashboardResponse;
    isLoading: boolean;
    isError: boolean;
    window: string;
    actionPending: boolean;
    onWindowChange: (value: string) => void;
    onOpenDetails: (scheduledJobId: number) => void;
    onOpenFailures: (jobName: string) => void;
    onOpenTimeline: () => void;
    onRunJob: (scheduledJobId: number) => void;
    onCancelJob: (scheduledJobId: number) => void;
}

interface FailureDashboardProps {
    dashboard?: ScheduleFailureDashboardResponse;
    selectedFailure: ScheduledJobFailureDetail | null;
    isLoading: boolean;
    isError: boolean;
    window: string;
    query: string;
    status: string;
    failureType: string;
    selectedFailureId: number | null;
    actionPending: boolean;
    onWindowChange: (value: string) => void;
    onQueryChange: (value: string) => void;
    onStatusChange: (value: string) => void;
    onFailureTypeChange: (value: string) => void;
    onSelectFailure: (value: number | null) => void;
    onAction: (actionId: string, executionId: number, scheduledJobId?: number | null, timeoutMs?: number | null) => void;
}

const FailureDashboard: React.FC<FailureDashboardProps> = ({
    dashboard,
    selectedFailure,
    isLoading,
    isError,
    window,
    query,
    status,
    failureType,
    selectedFailureId,
    actionPending,
    onWindowChange,
    onQueryChange,
    onStatusChange,
    onFailureTypeChange,
    onSelectFailure,
    onAction,
}) => {
    if (isLoading) {
        return (
            <div className={styles.loadingState}>
                <Clock className={styles.spinner} size={32} />
                <span>Загрузка сбоев...</span>
            </div>
        );
    }

    if (isError || !dashboard) {
        return (
            <div className={styles.emptyState}>
                <AlertTriangle className={styles.emptyIcon} size={42} />
                <span className={styles.emptyTitle}>Сбои недоступны</span>
                <span className={styles.emptyText}>Проверьте серверный эндпоинт мониторинга сбоев расписаний.</span>
            </div>
        );
    }

    return (
        <div className={styles.failureWorkspace}>
            <div className={styles.failureMain}>
                <div className={styles.dashboardToolbar}>
                    <div>
                        <h2 className={styles.dashboardTitle}>Сбои запланированных задач</h2>
                        <span className={styles.dashboardMeta}>
                            {formatDateTime(dashboard.windowStart)} - {formatDateTime(dashboard.windowEnd)}
                        </span>
                    </div>
                    <div className={styles.failureToolbar}>
                        <input
                            className={styles.failureSearch}
                            value={query}
                            onChange={(event) => onQueryChange(event.target.value)}
                            placeholder="Поиск по задачам, ошибкам, владельцам..."
                        />
                        <select className={styles.filterSelect} value={status} onChange={(event) => onStatusChange(event.target.value)}>
                            <option value="">Все статусы</option>
                            <option value="FAILED">Сбой</option>
                            <option value="RUNNING">Зависло</option>
                            <option value="CANCELLED">Отменено</option>
                        </select>
                        <select className={styles.filterSelect} value={failureType} onChange={(event) => onFailureTypeChange(event.target.value)}>
                            <option value="">Все ошибки</option>
                            <option value="TIMEOUT">Таймаут</option>
                            <option value="HANDLER_ERROR">Ошибка обработчика</option>
                            <option value="SYSTEM_ERROR">Системная ошибка</option>
                            <option value="CANCELLED">Отмена</option>
                        </select>
                        <select className={styles.filterSelect} value={window} onChange={(event) => onWindowChange(event.target.value)}>
                            {windowOptions.map(option => (
                                <option key={option.value} value={option.value}>{option.label}</option>
                            ))}
                        </select>
                    </div>
                </div>

                <div className={styles.kpiGrid}>
                    {dashboard.kpis.map(kpi => (
                        <FailureKpiTile key={kpi.id} kpi={kpi} />
                    ))}
                </div>

                <section className={styles.tablePanel}>
                    <div className={styles.panelHeading}>
                        <h3>Сбойные задачи ({dashboard.page.totalRows})</h3>
                    </div>
                    {dashboard.rows.length === 0 ? (
                        <div className={styles.compactEmpty}>Нет сбоев за выбранный период</div>
                    ) : (
                        <table className={styles.table}>
                            <thead>
                                <tr>
                                    <th>Задача</th>
                                    <th>Обработчик</th>
                                    <th>Статус</th>
                                    <th>Ошибка</th>
                                    <th>Повторы</th>
                                    <th>Таймаут</th>
                                    <th>След. повтор</th>
                                    <th>Владелец</th>
                                    <th>Действия</th>
                                </tr>
                            </thead>
                            <tbody>
                                {dashboard.rows.map(row => (
                                    <FailureRow
                                        key={row.executionId}
                                        row={row}
                                        selected={selectedFailureId === row.executionId || (!selectedFailureId && selectedFailure?.executionId === row.executionId)}
                                        actionPending={actionPending}
                                        onSelect={() => onSelectFailure(row.executionId)}
                                        onAction={onAction}
                                    />
                                ))}
                            </tbody>
                        </table>
                    )}
                </section>
            </div>

            <FailureDetailPanel
                failure={selectedFailure}
                actionPending={actionPending}
                onClose={() => onSelectFailure(null)}
                onAction={onAction}
            />
        </div>
    );
};

const FailureKpiTile: React.FC<{ kpi: FailureKpi }> = ({ kpi }) => (
    <div className={`${styles.kpiTile} ${styles[`kpi_${kpi.severity}`] ?? ''}`}>
        <div className={styles.kpiHeader}>
            <span>{failureKpiLabels[kpi.id] ?? kpi.title}</span>
            {kpi.severity === 'critical' || kpi.severity === 'warning' ? <AlertTriangle size={15} /> : <Gauge size={15} />}
        </div>
        <div className={styles.kpiValue}>{formatFailureKpiValue(kpi)}</div>
        <div className={`${styles.kpiDelta} ${styles[kpi.direction] ?? ''}`}>
            {formatDelta(kpi.delta, kpi.unit)}
        </div>
    </div>
);

const FailureRow: React.FC<{
    row: FailedScheduledJobRow;
    selected: boolean;
    actionPending: boolean;
    onSelect: () => void;
    onAction: FailureDashboardProps['onAction'];
}> = ({ row, selected, actionPending, onSelect, onAction }) => (
    <tr className={selected ? styles.selected : ''} onClick={onSelect}>
        <td>
            <div className={styles.jobName}>{row.jobName}</div>
            <div className={styles.jobDescription}>{row.failureClusterId ?? 'кластер не определен'}</div>
        </td>
        <td>{shortClassName(row.handlerClass)}</td>
        <td>
            <span className={`${styles.badge} ${styles[row.status.toLowerCase()]}`}>{failureStatusLabel(row)}</span>
        </td>
        <td>
            <div className={styles.failureError}>{row.failureType ?? '-'}</div>
            <div className={styles.failureSubtle}>{row.lastError ?? '-'}</div>
        </td>
        <td>
            <span className={`${styles.reliabilityPill} ${row.retryExhausted ? styles.reliabilityCritical : styles.reliabilityWarning}`}>
                {row.retryAttempts ?? 0}/{row.maxRetries ?? 0}
            </span>
        </td>
        <td>{formatDuration(row.timeoutMs)}</td>
        <td>{row.nextRetryAt ? formatDateTime(row.nextRetryAt) : '-'}</td>
        <td>{row.ownerTeam ?? '-'}</td>
        <td>
            <FailureActionButtons
                actions={row.availableActions}
                executionId={row.executionId}
                scheduledJobId={row.scheduledJobId}
                timeoutMs={row.timeoutMs}
                disabled={actionPending}
                onAction={onAction}
            />
        </td>
    </tr>
);

const FailureDetailPanel: React.FC<{
    failure: ScheduledJobFailureDetail | null;
    actionPending: boolean;
    onClose: () => void;
    onAction: FailureDashboardProps['onAction'];
}> = ({ failure, actionPending, onClose, onAction }) => (
    <aside className={styles.failurePanel}>
        <div className={styles.panelHeader}>
            <h3 className={styles.panelTitle}>{failure ? failure.jobName : 'Сбой не выбран'}</h3>
            {failure && (
                <button className={styles.iconButton} onClick={onClose} title="Сбросить выбор">
                    <Ban size={16} />
                </button>
            )}
        </div>
        {!failure ? (
            <div className={styles.emptyState}>
                <AlertTriangle className={styles.emptyIcon} size={36} />
                <span className={styles.emptyText}>Выберите строку сбоя, чтобы увидеть детали.</span>
            </div>
        ) : (
            <div className={styles.panelContent}>
                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Кластер сбоя</h4>
                    <div className={styles.infoGrid}>
                        <InfoRow label="Кластер" value={failure.failureClusterId ?? '-'} />
                        <InfoRow label="Похожих" value={String(failure.similarFailuresCount)} />
                        <InfoRow label="Частота" value={String(failure.frequency)} />
                        <InfoRow label="Владелец" value={failure.ownerTeam ?? '-'} />
                        <InfoRow label="Первый сбой" value={failure.firstSeenAt ? formatDateTime(failure.firstSeenAt) : '-'} />
                        <InfoRow label="Последний сбой" value={failure.lastSeenAt ? formatDateTime(failure.lastSeenAt) : '-'} />
                    </div>
                </div>

                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Последняя ошибка</h4>
                    <div className={styles.failureErrorBox}>{failure.errorMessage ?? failure.lastError ?? '-'}</div>
                    <div className={styles.infoGrid}>
                        <InfoRow label="Тип" value={failure.failureType ?? '-'} />
                        <InfoRow label="Сервис" value={failure.externalService ?? '-'} />
                        <InfoRow label="Эндпоинт" value={failure.externalEndpoint ?? '-'} />
                    </div>
                </div>

                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>История повторов</h4>
                    <div className={styles.retryTimeline}>
                        {failure.retryHistory.map(item => (
                            <div key={`${item.attemptNumber}-${item.startedAt}`} className={styles.retryItem}>
                                <span className={`${styles.severityDot} ${item.status === 'FAILED' ? styles.severity_critical : styles.severity_success}`} />
                                <div>
                                    <div className={styles.diagnosticLabel}>
                                        Попытка {item.attemptNumber ?? '-'} · {statusLabels[item.status] ?? item.status}
                                    </div>
                                    <div className={styles.diagnosticValue}>
                                        {item.startedAt ? formatDateTime(item.startedAt) : '-'} · {formatDuration(item.durationMs)}
                                    </div>
                                </div>
                            </div>
                        ))}
                    </div>
                </div>

                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Действия</h4>
                    <FailureActionButtons
                        actions={failure.availableActions}
                        executionId={failure.executionId}
                        scheduledJobId={failure.scheduledJobId}
                        timeoutMs={failure.timeoutMs}
                        disabled={actionPending}
                        onAction={onAction}
                    />
                </div>

                <FailureCodeBlock title="Результат выполнения" value={failure.resultData} />
                <FailureCodeBlock title="Стек вызовов" value={failure.stackTrace} />
            </div>
        )}
    </aside>
);

const InfoRow: React.FC<{ label: string; value: string }> = ({ label, value }) => (
    <div className={styles.infoRow}>
        <span className={styles.infoLabel}>{label}</span>
        <span className={styles.infoValue}>{value}</span>
    </div>
);

const FailureCodeBlock: React.FC<{ title: string; value: string | null }> = ({ title, value }) => {
    if (!value) return null;
    return (
        <div className={styles.panelSection}>
            <h4 className={styles.panelSectionTitle}>{title}</h4>
            <pre className={styles.failureCode}>{value}</pre>
        </div>
    );
};

const FailureActionButtons: React.FC<{
    actions: FailedScheduledJobRow['availableActions'];
    executionId: number;
    scheduledJobId?: number | null;
    timeoutMs?: number | null;
    disabled: boolean;
    onAction: FailureDashboardProps['onAction'];
}> = ({ actions, executionId, scheduledJobId, timeoutMs, disabled, onAction }) => (
    <div className={styles.actionButtons}>
        {actions.map(action => (
            <button
                key={action.id}
                className={styles.iconButton}
                disabled={disabled || !action.enabled}
                title={action.reason ?? failureActionLabels[action.id] ?? action.label}
                onClick={(event) => {
                    event.stopPropagation();
                    onAction(action.id, executionId, scheduledJobId, timeoutMs);
                }}
            >
                {failureActionIcon(action.id)}
            </button>
        ))}
    </div>
);

const ReliabilityDashboard: React.FC<ReliabilityDashboardProps> = ({
    dashboard,
    isLoading,
    isError,
    window,
    actionPending,
    onWindowChange,
    onOpenDetails,
    onOpenFailures,
    onOpenTimeline,
    onRunJob,
    onCancelJob,
}) => {
    if (isLoading) {
        return <ReliabilityDashboardSkeleton />;
    }

    if (isError || !dashboard) {
        return (
            <div className={styles.emptyState}>
                <AlertTriangle className={styles.emptyIcon} size={42} />
                <span className={styles.emptyTitle}>Метрики недоступны</span>
                <span className={styles.emptyText}>Проверьте серверный раздел метрик надежности расписаний.</span>
            </div>
        );
    }

    const runsData = dashboard.runsOverTime.map(point => ({
        time: formatBucket(point.bucketStart),
        successful: point.successfulRuns,
        failed: point.failedRuns,
        missed: point.missedRuns,
    }));

    const durationData = dashboard.durationTrend.map(point => ({
        time: formatBucket(point.bucketStart),
        average: millisToMinutes(point.averageDurationMs),
        p95: millisToMinutes(point.p95DurationMs),
    }));

    const forecastData = dashboard.loadForecast.map(point => ({
        time: formatBucket(point.bucketStart),
        actual: point.actualRuns,
        forecast: point.forecastRuns,
    }));

    const retryData = dashboard.retryDistribution.map(bucket => ({
        name: bucket.label,
        value: bucket.runs,
        percent: bucket.percent,
    }));

    return (
        <div className={styles.dashboard}>
            <div className={styles.dashboardToolbar}>
                <div>
                    <h2 className={styles.dashboardTitle}>Расписания: надежность и нагрузка</h2>
                    <span className={styles.dashboardMeta}>
                        {formatDateTime(dashboard.windowStart)} - {formatDateTime(dashboard.windowEnd)} · обновлено {formatDateTime(dashboard.generatedAt)}
                    </span>
                </div>
                <div className={styles.dashboardControls}>
                    <select
                        className={styles.filterSelect}
                        value={window}
                        onChange={(event) => onWindowChange(event.target.value)}
                    >
                        {windowOptions.map(option => (
                            <option key={option.value} value={option.value}>{option.label}</option>
                        ))}
                    </select>
                    <span className={styles.dashboardMeta}>Автообновление: 30 с</span>
                </div>
            </div>

            <div className={styles.kpiGrid}>
                {dashboard.kpis.map(kpi => (
                    <KpiTile key={kpi.id} kpi={kpi} />
                ))}
            </div>

            <div className={styles.reliabilityWorkspace}>
                <div className={styles.reliabilityMain}>
                    <div className={styles.dashboardGrid}>
                        <section className={styles.chartPanel}>
                            <div className={styles.panelHeading}>
                                <h3>Запуски во времени</h3>
                                <span className={styles.panelMeta}>успешные / неудачные / пропущенные</span>
                            </div>
                            {runsData.length === 0 ? (
                                <ChartEmpty />
                            ) : (
                                <ResponsiveContainer width="100%" height={260}>
                                    <BarChart data={runsData}>
                                        <CartesianGrid strokeDasharray="3 3" vertical={false} />
                                        <XAxis dataKey="time" tick={{ fontSize: 11 }} />
                                        <YAxis tick={{ fontSize: 11 }} width={42} />
                                        <Tooltip />
                                        <Bar dataKey="successful" stackId="runs" fill={chartColors.success} name="Успешные" />
                                        <Bar dataKey="failed" stackId="runs" fill={chartColors.failed} name="Неудачные" />
                                        <Bar dataKey="missed" stackId="runs" fill={chartColors.missed} name="Пропущенные" />
                                    </BarChart>
                                </ResponsiveContainer>
                            )}
                        </section>

                        <section className={styles.chartPanel}>
                            <div className={styles.panelHeading}>
                                <h3>Тренд длительности</h3>
                                <span className={styles.panelMeta}>средняя и p95</span>
                            </div>
                            {durationData.length === 0 ? (
                                <ChartEmpty />
                            ) : (
                                <ResponsiveContainer width="100%" height={260}>
                                    <LineChart data={durationData}>
                                        <CartesianGrid strokeDasharray="3 3" vertical={false} />
                                        <XAxis dataKey="time" tick={{ fontSize: 11 }} />
                                        <YAxis tick={{ fontSize: 11 }} width={42} />
                                        <Tooltip formatter={(value) => [`${formatNumber(Number(value))} мин`, '']} />
                                        <Line type="monotone" dataKey="average" stroke={chartColors.primary} name="Средняя" dot={false} strokeWidth={2} connectNulls />
                                        <Line type="monotone" dataKey="p95" stroke={chartColors.orange} name="p95" dot={false} strokeWidth={2} connectNulls />
                                    </LineChart>
                                </ResponsiveContainer>
                            )}
                        </section>
                    </div>

                    <div className={styles.dashboardLowerGrid}>
                        <section className={styles.chartPanel}>
                            <div className={styles.panelHeading}>
                                <h3>Повторные попытки</h3>
                            </div>
                            {retryData.every(item => item.value === 0) ? (
                                <ChartEmpty />
                            ) : (
                                <ResponsiveContainer width="100%" height={230}>
                                    <PieChart>
                                        <Pie
                                            data={retryData}
                                            dataKey="value"
                                            nameKey="name"
                                            innerRadius={54}
                                            outerRadius={82}
                                            paddingAngle={2}
                                        >
                                            {retryData.map((_, index) => (
                                                <Cell
                                                    key={`retry-${index}`}
                                                    fill={[chartColors.primary, '#60a5fa', chartColors.orange, chartColors.failed][index]}
                                                />
                                            ))}
                                        </Pie>
                                        <Tooltip formatter={(value, name) => [`${value} запусков`, name]} />
                                    </PieChart>
                                </ResponsiveContainer>
                            )}
                            <RetryLegend items={retryData} />
                        </section>

                        <section className={styles.chartPanel}>
                            <div className={styles.panelHeading}>
                                <h3>Прогноз нагрузки</h3>
                                <span className={styles.panelMeta}>факт и ближайший прогноз</span>
                            </div>
                            {forecastData.length === 0 ? (
                                <ChartEmpty />
                            ) : (
                                <ResponsiveContainer width="100%" height={230}>
                                    <LineChart data={forecastData}>
                                        <CartesianGrid strokeDasharray="3 3" vertical={false} />
                                        <XAxis dataKey="time" tick={{ fontSize: 11 }} />
                                        <YAxis tick={{ fontSize: 11 }} width={42} />
                                        <Tooltip />
                                        <Line type="monotone" dataKey="actual" stroke={chartColors.primary} name="Факт" dot={false} strokeWidth={2} connectNulls />
                                        <Line type="monotone" dataKey="forecast" stroke={chartColors.warning} name="Прогноз" dot={false} strokeWidth={2} strokeDasharray="5 5" connectNulls />
                                    </LineChart>
                                </ResponsiveContainer>
                            )}
                        </section>
                    </div>

                    <section className={styles.tablePanel}>
                        <div className={styles.panelHeading}>
                            <h3>Расписания</h3>
                            <span className={styles.panelMeta}>{dashboard.scheduleRows.length} строк</span>
                        </div>
                        <ScheduleReliabilityTable
                            rows={dashboard.scheduleRows}
                            actionPending={actionPending}
                            onOpenDetails={onOpenDetails}
                            onOpenFailures={onOpenFailures}
                            onOpenTimeline={onOpenTimeline}
                            onRunJob={onRunJob}
                            onCancelJob={onCancelJob}
                        />
                    </section>
                </div>

                <aside className={styles.reliabilityRail}>
                    <DiagnosticList
                        title="Топ нестабильных расписаний"
                        items={dashboard.unstableSchedules.map(item => ({
                            id: String(item.scheduledJobId),
                            label: item.name,
                            value: `${formatPercent(item.reliability)} · ${item.failedRuns} сбоев · p95 ${formatDuration(item.p95DurationMs)}`,
                            severity: item.reliability !== null && item.reliability < 80 ? 'critical' : 'warning',
                        }))}
                    />
                    <DiagnosticList
                        title="Узкие места обработчиков"
                        items={dashboard.handlerBottlenecks.map(item => ({
                            id: item.handlerClass,
                            label: shortClassName(item.handlerClass),
                            value: `${formatPercent(item.utilization)} · p95 ${formatDuration(item.p95DurationMs)} · активно ${item.activeRuns}`,
                            severity: item.utilization !== null && item.utilization > 90 ? 'critical' : 'warning',
                        }))}
                    />
                    <DiagnosticList
                        title="Конфликты расписаний"
                        items={dashboard.scheduleConflicts.map(item => ({
                            id: `${item.conflictType ?? 'conflict'}-${item.conflictAt}`,
                            label: item.resourceCodes?.length ? item.resourceCodes.join(', ') : shortClassName(item.handlerClass),
                            value: `${item.scheduleNames.join(' и ')} · ${formatDateTime(item.conflictAt)} · ${item.recommendation ?? item.reason}`,
                            severity: item.conflictType === 'RESOURCE_CAPACITY' || item.conflictType === 'RESOURCE_EXCLUSIVE' ? 'critical' : 'warning',
                        }))}
                    />
                    <DiagnosticList
                        title="Рекомендации"
                        items={dashboard.recommendations.map(item => ({
                            id: item.id,
                            label: item.title,
                            value: `${item.suggestedAction}${item.impact ? ` · ${item.impact}` : ''}`,
                            severity: item.severity,
                        }))}
                    />
                </aside>
            </div>
        </div>
    );
};

const ReliabilityDashboardSkeleton: React.FC = () => (
    <div className={styles.dashboard}>
        <div className={styles.dashboardToolbar}>
            <div className={styles.skeletonTitle} />
            <div className={styles.skeletonButton} />
        </div>
        <div className={styles.kpiGrid}>
            {Array.from({ length: 9 }).map((_, index) => (
                <div key={index} className={`${styles.kpiTile} ${styles.skeletonBlock}`} />
            ))}
        </div>
        <div className={styles.reliabilityWorkspace}>
            <div className={styles.reliabilityMain}>
                <div className={styles.dashboardGrid}>
                    <div className={`${styles.chartPanel} ${styles.skeletonChart}`} />
                    <div className={`${styles.chartPanel} ${styles.skeletonChart}`} />
                </div>
                <div className={styles.dashboardLowerGrid}>
                    <div className={`${styles.chartPanel} ${styles.skeletonSmallChart}`} />
                    <div className={`${styles.chartPanel} ${styles.skeletonSmallChart}`} />
                </div>
            </div>
            <aside className={styles.reliabilityRail}>
                {Array.from({ length: 4 }).map((_, index) => (
                    <div key={index} className={`${styles.diagnosticPanel} ${styles.skeletonPanel}`} />
                ))}
            </aside>
        </div>
    </div>
);

const ChartEmpty: React.FC = () => (
    <div className={styles.chartEmpty}>Нет данных за выбранный период</div>
);

const RetryLegend: React.FC<{ items: Array<{ name: string; value: number; percent: number | null }> }> = ({ items }) => (
    <div className={styles.retryLegend}>
        {items.map((item, index) => (
            <div key={item.name} className={styles.retryLegendItem}>
                <span
                    className={styles.retryLegendSwatch}
                    style={{ backgroundColor: [chartColors.primary, '#60a5fa', chartColors.orange, chartColors.failed][index] }}
                />
                <span>{item.name}</span>
                <strong>{formatPercent(item.percent)} ({item.value})</strong>
            </div>
        ))}
    </div>
);

interface ScheduleReliabilityTableProps {
    rows: ScheduleDashboardRow[];
    actionPending: boolean;
    onOpenDetails: (scheduledJobId: number) => void;
    onOpenFailures: (jobName: string) => void;
    onOpenTimeline: () => void;
    onRunJob: (scheduledJobId: number) => void;
    onCancelJob: (scheduledJobId: number) => void;
}

const ScheduleReliabilityTable: React.FC<ScheduleReliabilityTableProps> = ({
    rows,
    actionPending,
    onOpenDetails,
    onOpenFailures,
    onOpenTimeline,
    onRunJob,
    onCancelJob,
}) => {
    if (rows.length === 0) {
        return <div className={styles.compactEmpty}>Нет расписаний для выбранного периода</div>;
    }

    return (
        <div className={styles.tableScroller}>
            <table className={`${styles.table} ${styles.reliabilityTable}`}>
                <thead>
                    <tr>
                        <th aria-label="Статус" />
                        <th>Расписание</th>
                        <th>Обработчик</th>
                        <th>Надежность</th>
                        <th>Неудачные</th>
                        <th>Средняя</th>
                        <th>p95</th>
                        <th>Следующий запуск</th>
                        <th>Стоимость</th>
                        <th>Тренд</th>
                        <th aria-label="Действия" />
                    </tr>
                </thead>
                <tbody>
                    {rows.map(row => (
                        <tr key={row.scheduledJobId}>
                            <td className={styles.statusCell}>
                                <span
                                    className={`${styles.statusDot} ${statusDotClass(row)}`}
                                    title={row.status ? statusLabels[row.status as JobStatus] ?? row.status : 'Статус не указан'}
                                />
                            </td>
                            <td>
                                <div className={styles.jobName}>{row.name}</div>
                                <div className={styles.jobDescription}>{row.ownerTeam ?? row.lastFailureType ?? 'без владельца'}</div>
                            </td>
                            <td title={row.handlerClass}>{shortClassName(row.handlerClass)}</td>
                            <td>
                                <span className={`${styles.reliabilityPill} ${reliabilityClass(row.reliability)}`}>
                                    {formatPercent(row.reliability)}
                                </span>
                            </td>
                            <td>
                                <div className={styles.metricCell}>{row.failedRuns}</div>
                                {row.lastError && <div className={styles.tableSubtle} title={row.lastError}>{row.lastError}</div>}
                            </td>
                            <td>{formatDuration(row.averageDurationMs)}</td>
                            <td>{formatDuration(row.p95DurationMs)}</td>
                            <td>
                                {row.nextExecutionAt ? (
                                    <div className={styles.nextRunCell}>
                                        <span>{formatRelativeTime(row.nextExecutionAt)}</span>
                                        <small>{formatDateTime(row.nextExecutionAt)}</small>
                                    </div>
                                ) : '-'}
                            </td>
                            <td>
                                <div className={styles.metricCell}>{formatMoney(row.cost)}</div>
                                {row.costPerSuccessfulRun !== null && (
                                    <div className={styles.tableSubtle}>{formatMoney(row.costPerSuccessfulRun)} / успех</div>
                                )}
                            </td>
                            <td>
                                <TrendSparkline values={row.trend} />
                            </td>
                            <td>
                                <ScheduleReliabilityRowActions
                                    row={row}
                                    disabled={actionPending}
                                    onOpenDetails={onOpenDetails}
                                    onOpenFailures={onOpenFailures}
                                    onOpenTimeline={onOpenTimeline}
                                    onRunJob={onRunJob}
                                    onCancelJob={onCancelJob}
                                />
                            </td>
                        </tr>
                    ))}
                </tbody>
            </table>
        </div>
    );
};

const TrendSparkline: React.FC<{ values: number[] }> = ({ values }) => {
    if (!values.length) {
        return <span className={styles.sparklineEmpty}>-</span>;
    }

    const width = 72;
    const height = 26;
    const normalized = values.map(value => Math.max(0, Math.min(100, value)));
    const points = normalized.map((value, index) => {
        const x = normalized.length === 1 ? width / 2 : (index / (normalized.length - 1)) * width;
        const y = height - (value / 100) * height;
        return `${x.toFixed(1)},${y.toFixed(1)}`;
    }).join(' ');
    const last = normalized[normalized.length - 1];

    return (
        <svg className={styles.sparkline} viewBox={`0 0 ${width} ${height}`} role="img" aria-label={`Тренд надежности ${formatPercent(last)}`}>
            <polyline points={points} fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
    );
};

const ScheduleReliabilityRowActions: React.FC<{
    row: ScheduleDashboardRow;
    disabled: boolean;
    onOpenDetails: (scheduledJobId: number) => void;
    onOpenFailures: (jobName: string) => void;
    onOpenTimeline: () => void;
    onRunJob: (scheduledJobId: number) => void;
    onCancelJob: (scheduledJobId: number) => void;
}> = ({ row, disabled, onOpenDetails, onOpenFailures, onOpenTimeline, onRunJob, onCancelJob }) => {
    const isRunning = row.status === 'RUNNING';
    const canRun = row.enabled && !isRunning;
    const canCancel = isRunning;

    return (
        <div className={styles.rowActions}>
            <button className={styles.actionMenuButton} type="button" title="Действия">
                <MoreVertical size={16} />
            </button>
            <div className={styles.actionMenuPanel}>
                <button type="button" onClick={() => onOpenDetails(row.scheduledJobId)}>Открыть детали</button>
                <button type="button" onClick={() => onOpenFailures(row.name)}>Открыть сбои</button>
                <button type="button" onClick={onOpenTimeline}>Открыть таймлайн</button>
                <button type="button" disabled={disabled || !canRun} onClick={() => onRunJob(row.scheduledJobId)}>Запустить сейчас</button>
                <button type="button" disabled={disabled || !canCancel} onClick={() => onCancelJob(row.scheduledJobId)}>Отменить</button>
            </div>
        </div>
    );
};

const KpiTile: React.FC<{ kpi: DashboardKpi }> = ({ kpi }) => {
    const title = kpiLabels[kpi.id] ?? kpi.title;
    return (
        <div className={`${styles.kpiTile} ${styles[`kpi_${kpi.severity}`] ?? ''}`} title={kpi.hint ?? title}>
            <div className={styles.kpiHeader}>
                <span>{title}</span>
                {kpi.severity === 'critical' || kpi.severity === 'warning' ? (
                    <AlertTriangle size={15} />
                ) : (
                    <Gauge size={15} />
                )}
            </div>
            <div className={styles.kpiValue}>{formatKpiValue(kpi)}</div>
            <div className={`${styles.kpiDelta} ${styles[kpi.direction] ?? ''}`}>
                {formatDelta(kpi.delta, kpi.unit)}
            </div>
        </div>
    );
};

interface DiagnosticItem {
    id: string;
    label: string;
    value: string;
    severity: string;
}

const DiagnosticList: React.FC<{ title: string; items: DiagnosticItem[] }> = ({ title, items }) => (
    <section className={styles.diagnosticPanel}>
        <div className={styles.panelHeading}>
            <h3>{title}</h3>
        </div>
        {items.length === 0 ? (
            <div className={styles.compactEmpty}>Нет данных</div>
        ) : (
            <div className={styles.diagnosticList}>
                {items.slice(0, 5).map(item => (
                    <div key={item.id} className={styles.diagnosticItem}>
                        <span className={`${styles.severityDot} ${styles[`severity_${item.severity}`] ?? ''}`} />
                        <div>
                            <div className={styles.diagnosticLabel}>{item.label}</div>
                            <div className={styles.diagnosticValue}>{item.value}</div>
                        </div>
                    </div>
                ))}
            </div>
        )}
    </section>
);

const formatFailureKpiValue = (kpi: FailureKpi) => {
    if (kpi.value === null || kpi.dataQuality === 'no_data') {
        return '0';
    }
    return formatNumber(kpi.value);
};

const failureStatusLabel = (row: FailedScheduledJobRow) => {
    if (row.retryState === 'QUEUED') return 'Повтор';
    if (row.retryState === 'EXHAUSTED') return 'Сбой';
    if (row.status === 'RUNNING') return 'Зависло';
    return statusLabels[row.status] || row.status;
};

const failureActionIcon = (actionId: string) => {
    if (actionId === 'retry_now') return <RefreshCw size={16} />;
    if (actionId === 'cancel') return <Ban size={16} />;
    if (actionId === 'increase_timeout') return <TimerReset size={16} />;
    if (actionId === 'escalate') return <Bell size={16} />;
    if (actionId === 'create_issue') return <FilePlus size={16} />;
    return <Play size={16} />;
};

const formatKpiValue = (kpi: DashboardKpi) => {
    if (kpi.value === null || kpi.dataQuality === 'no_data') {
        return 'нет данных';
    }
    if (kpi.unit === '%') {
        return `${formatNumber(kpi.value)}%`;
    }
    if (kpi.unit === 'ms') {
        return formatDuration(kpi.value);
    }
    if (kpi.unit === 'currency') {
        return formatMoney(kpi.value);
    }
    return formatNumber(kpi.value);
};

const formatDelta = (delta: number | null, unit: string) => {
    if (delta === null || Math.abs(delta) < 0.001) {
        return 'без изменений';
    }
    const sign = delta > 0 ? '+' : '';
    if (unit === '%') {
        return `${sign}${formatNumber(delta)}%`;
    }
    if (unit === 'ms') {
        return `${sign}${formatDuration(delta)}`;
    }
    if (unit === 'currency') {
        return `${sign}${formatMoney(delta)}`;
    }
    return `${sign}${formatNumber(delta)}`;
};

const formatNumber = (value: number) => new Intl.NumberFormat('ru-RU', {
    maximumFractionDigits: Math.abs(value) >= 100 ? 0 : 2,
}).format(value);

const formatPercent = (value: number | null) => value === null ? '-' : `${formatNumber(value)}%`;

const formatMoney = (value: number | null) => value === null
    ? '-'
    : `$${new Intl.NumberFormat('ru-RU', {
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
    }).format(value)}`;

const formatDuration = (valueMs: number | null) => {
    if (valueMs === null) {
        return '-';
    }
    if (Math.abs(valueMs) < 60_000) {
        return `${formatNumber(valueMs / 1000)} сек`;
    }
    return `${formatNumber(valueMs / 60_000)} мин`;
};

const millisToMinutes = (valueMs: number | null) => valueMs === null ? null : valueMs / 60_000;

const formatDateTime = (value: string) => new Date(value).toLocaleString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
});

const formatRelativeTime = (value: string) => {
    const diffMs = new Date(value).getTime() - Date.now();
    const absMs = Math.abs(diffMs);
    const suffix = diffMs >= 0 ? '' : ' назад';
    const prefix = diffMs >= 0 ? 'через ' : '';

    if (absMs < 60_000) {
        return diffMs >= 0 ? 'меньше минуты' : 'только что';
    }
    if (absMs < 3_600_000) {
        return `${prefix}${Math.round(absMs / 60_000)} мин${suffix}`;
    }
    if (absMs < 86_400_000) {
        return `${prefix}${Math.round(absMs / 3_600_000)} ч${suffix}`;
    }
    return `${prefix}${Math.round(absMs / 86_400_000)} дн${suffix}`;
};

const formatBucket = (value: string) => new Date(value).toLocaleTimeString('ru-RU', {
    hour: '2-digit',
    minute: '2-digit',
});

const shortClassName = (className?: string | null) => {
    if (!className) {
        return '-';
    }
    const parts = className.split('.');
    return parts[parts.length - 1] || className;
};

const reliabilityClass = (value: number | null) => {
    if (value === null) {
        return styles.reliabilityUnknown;
    }
    if (value < 80) {
        return styles.reliabilityCritical;
    }
    if (value < 95) {
        return styles.reliabilityWarning;
    }
    return styles.reliabilityGood;
};

const statusDotClass = (row: ScheduleDashboardRow) => {
    if (row.status === 'RUNNING') {
        return styles.statusRunning;
    }
    if (row.status === 'FAILED' || row.status === 'CANCELLED' || (row.reliability !== null && row.reliability < 80)) {
        return styles.statusCritical;
    }
    if (row.status === 'WARNING' || (row.reliability !== null && row.reliability < 95)) {
        return styles.statusWarning;
    }
    if (!row.enabled) {
        return styles.statusMuted;
    }
    return styles.statusSuccess;
};
