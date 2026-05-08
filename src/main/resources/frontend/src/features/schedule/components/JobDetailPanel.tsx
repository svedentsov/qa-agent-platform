import React, { useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import type { QueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Copy, FileText, Play, Square, X } from 'lucide-react';
import {
    JobExecutionHistoryRow,
    JobExecutionResponse,
    JobStatus,
    JobTriggerType,
    ScheduledJobResponse,
} from '../types/schedule.types';
import {
    useExecutionLogs,
    useJobExecutionDetail,
    useJobExecutionHistory,
    useScheduleAudit,
    useScheduleJobSummary,
    useScheduleSummaryActions,
} from '../hooks/useScheduleJobs';
import * as api from '../api/scheduleApi';
import styles from './JobDetailPanel.module.css';

const statusLabels: Record<JobStatus, string> = {
    PENDING: 'Ожидание',
    RUNNING: 'Выполняется',
    COMPLETED: 'Успешно',
    WARNING: 'Предупреждение',
    FAILED: 'Ошибка',
    CANCELLED: 'Отменено',
};

const triggerLabels: Record<JobTriggerType, string> = {
    CRON: 'Расписание',
    INTERVAL: 'Интервал',
    ONE_TIME: 'Однократно',
};

type DetailTab = 'overview' | 'history' | 'parameters' | 'logs' | 'errors' | 'audit';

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
    onRefresh,
}) => {
    const queryClient = useQueryClient();
    const [activeTab, setActiveTab] = useState<DetailTab>('overview');
    const [statusFilter, setStatusFilter] = useState('');

    const { data: summary } = useScheduleJobSummary(job.id);
    const { data: history } = useJobExecutionHistory(job.id, {
        status: statusFilter || undefined,
        page: 0,
        size: 10,
        sort: 'startedAt,desc',
    });

    const fallbackExecutionId = executions[0]?.id ?? null;
    const selectedExecutionId = history?.items[0]?.executionId ?? summary?.lastExecution?.executionId ?? fallbackExecutionId;
    const { data: executionDetail } = useJobExecutionDetail(selectedExecutionId ?? null);
    const { data: executionLogs } = useExecutionLogs(selectedExecutionId ?? null);
    const { data: audit } = useScheduleAudit(job.id);
    const summaryActions = useScheduleSummaryActions();

    const executeMutation = useMutation({
        mutationFn: () => api.executeJob(job.id),
        onSuccess: async () => {
            await invalidateSchedule(queryClient, job.id);
            toast.success('Задача запущена');
            onRefresh();
        },
        onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
    });

    const cancelMutation = useMutation({
        mutationFn: () => api.cancelJob(job.id),
        onSuccess: async () => {
            await invalidateSchedule(queryClient, job.id);
            toast.success('Задача остановлена');
            onRefresh();
        },
        onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
    });

    const enableMutation = useMutation({
        mutationFn: () => job.enabled ? api.disableJob(job.id) : api.enableJob(job.id),
        onSuccess: async () => {
            await invalidateSchedule(queryClient, job.id);
            toast.success(job.enabled ? 'Задача отключена' : 'Задача включена');
            onRefresh();
        },
        onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
    });

    const copyParameters = async () => {
        try {
            const response = await summaryActions.copyParametersMutation.mutateAsync(job.id);
            if (response.parameters && navigator.clipboard) {
                await navigator.clipboard.writeText(response.parameters);
            }
            toast.success('Параметры скопированы');
        } catch (error) {
            toast.error(`Ошибка: ${(error as Error).message}`);
        }
    };

    const overview = summary?.job;
    const retryDescription = summary?.retryPolicy?.humanDescription ?? `${job.maxRetries ?? 0} повторов`;
    const historyRows = history?.items ?? fallbackHistoryRows(executions);
    const artifacts = executionDetail?.artifacts ?? [];
    const attempts = executionDetail?.attempts ?? [];
    const errorText = executionDetail?.errorMessage ?? executionDetail?.failureType ?? summary?.lastExecution?.errorMessage ?? null;

    const tabs = useMemo(() => [
        { id: 'overview' as const, label: 'Обзор' },
        { id: 'history' as const, label: 'История запусков' },
        { id: 'parameters' as const, label: 'Параметры' },
        { id: 'logs' as const, label: 'Логи' },
        { id: 'errors' as const, label: 'Ошибки' },
        { id: 'audit' as const, label: 'Аудит' },
    ], []);

    return (
        <div className={styles.panel}>
            <div className={styles.panelHeader}>
                <div>
                    <h3 className={styles.panelTitle}>{overview?.name ?? job.name}</h3>
                    <span className={`${styles.badge} ${styles[(overview?.status ?? job.status).toLowerCase()]}`}>
                        {statusLabels[overview?.status ?? job.status]}
                    </span>
                </div>
                <button className={styles.iconButton} onClick={onClose} title="Закрыть">
                    <X size={18} />
                </button>
            </div>

            <div className={styles.tabList}>
                {tabs.map(tab => (
                    <button
                        key={tab.id}
                        type="button"
                        className={`${styles.tabButton} ${activeTab === tab.id ? styles.tabButtonActive : ''}`}
                        onClick={() => setActiveTab(tab.id)}
                    >
                        {tab.label}
                    </button>
                ))}
            </div>

            <div className={styles.panelContent}>
                {activeTab === 'overview' && (
                    <>
                        <section className={styles.panelSection}>
                            <h4 className={styles.panelSectionTitle}>Информация</h4>
                            <div className={styles.infoGrid}>
                                <InfoRow label="Идентификатор" value={String(job.id)} />
                                <InfoRow label="Триггер" value={triggerLabels[job.triggerType] || job.triggerType} />
                                <InfoRow label="Cron-выражение" value={overview?.cronExpression ?? job.cronExpression ?? '-'} />
                                <InfoRow label="Описание cron-выражения" value={overview?.cronDescription ?? '-'} />
                                <InfoRow label="Часовой пояс" value={overview?.timeZone ?? job.timeZone ?? 'Europe/Moscow'} />
                                <InfoRow label="Следующий запуск" value={formatDate(overview?.nextExecutionAt ?? job.nextExecutionAt)} />
                                <InfoRow label="Последний запуск" value={formatDate(overview?.lastExecutionAt ?? job.lastExecutionAt)} />
                                <InfoRow label="Класс обработчика" value={overview?.handlerClass ?? job.handlerClass} />
                                <InfoRow label="Политика повторов" value={retryDescription} />
                                <InfoRow label="Таймаут" value={formatDuration(overview?.timeoutMs ?? job.timeoutMs)} />
                                <InfoRow label="Окружение" value={summary?.lastExecution?.environment ?? executionDetail?.environment ?? '-'} />
                                <InfoRow label="Версия кода" value={formatVersion(summary?.lastExecution?.codeVersion, summary?.lastExecution?.gitSha)} />
                            </div>
                        </section>

                        <section className={styles.panelSection}>
                            <h4 className={styles.panelSectionTitle}>Действия</h4>
                            <div className={styles.actionButtons}>
                                <button className={styles.iconButton} onClick={() => executeMutation.mutate()} disabled={executeMutation.isPending || job.status === 'RUNNING'} title="Запустить повторно">
                                    <Play size={16} />
                                </button>
                                <button className={styles.iconButton} onClick={() => cancelMutation.mutate()} disabled={cancelMutation.isPending || job.status !== 'RUNNING'} title="Остановить">
                                    <Square size={16} />
                                </button>
                                <button className={styles.iconButton} onClick={() => enableMutation.mutate()} disabled={enableMutation.isPending} title={job.enabled ? 'Отключить' : 'Включить'}>
                                    {job.enabled ? 'Вкл' : 'Выкл'}
                                </button>
                                <button className={styles.iconButton} onClick={copyParameters} disabled={summaryActions.copyParametersMutation.isPending || !job.parameters} title="Скопировать параметры">
                                    <Copy size={16} />
                                </button>
                            </div>
                        </section>

                        <section className={styles.panelSection}>
                            <h4 className={styles.panelSectionTitle}>Выходные артефакты</h4>
                            {artifacts.length === 0 ? (
                                <p className={styles.emptyText}>Нет артефактов</p>
                            ) : (
                                <div className={styles.executionList}>
                                    {artifacts.map(artifact => (
                                        <div key={artifact.id} className={styles.executionItem}>
                                            <span><FileText size={14} /> {artifact.fileName}</span>
                                            <span className={styles.executionDuration}>{formatBytes(artifact.sizeBytes)}</span>
                                        </div>
                                    ))}
                                </div>
                            )}
                        </section>
                    </>
                )}

                {activeTab === 'history' && (
                    <section className={styles.panelSection}>
                        <div className={styles.sectionToolbar}>
                            <h4 className={styles.panelSectionTitle}>История запусков</h4>
                            <select className={styles.compactSelect} value={statusFilter} onChange={(event) => setStatusFilter(event.target.value)}>
                                <option value="">Все</option>
                                <option value="COMPLETED">Успешно</option>
                                <option value="WARNING">Предупреждение</option>
                                <option value="FAILED">Ошибка</option>
                                <option value="CANCELLED">Отменено</option>
                            </select>
                        </div>
                        {historyRows.length === 0 ? (
                            <p className={styles.emptyText}>Нет запусков</p>
                        ) : (
                            <div className={styles.executionList}>
                                {historyRows.map(row => (
                                    <div key={row.executionId} className={styles.executionItem}>
                                        <div>
                                            <span className={`${styles.badge} ${styles[row.status.toLowerCase()]}`}>
                                                {statusLabels[row.status] || row.status}
                                            </span>
                                            <span className={styles.executionTime}>{formatDate(row.startedAt)}</span>
                                        </div>
                                        <span className={styles.executionDuration}>{formatDuration(row.durationMs)}</span>
                                    </div>
                                ))}
                            </div>
                        )}
                    </section>
                )}

                {activeTab === 'parameters' && (
                    <section className={styles.panelSection}>
                        <h4 className={styles.panelSectionTitle}>Параметры</h4>
                        <pre className={styles.codeBlock}>{overview?.parameters ?? job.parameters ?? '{}'}</pre>
                    </section>
                )}

                {activeTab === 'logs' && (
                    <section className={styles.panelSection}>
                        <h4 className={styles.panelSectionTitle}>Логи</h4>
                        {!executionLogs || executionLogs.items.length === 0 ? (
                            <p className={styles.emptyText}>Логи отсутствуют</p>
                        ) : (
                            <div className={styles.eventList}>
                                {executionLogs.items.map(entry => (
                                    <div key={entry.id} className={styles.eventItem}>
                                        <span className={styles.eventMeta}>{formatDate(entry.timestamp)} · {entry.level}</span>
                                        <span>{entry.message}</span>
                                    </div>
                                ))}
                            </div>
                        )}
                    </section>
                )}

                {activeTab === 'errors' && (
                    <section className={styles.panelSection}>
                        <h4 className={styles.panelSectionTitle}>Ошибки и попытки</h4>
                        {errorText ? <pre className={styles.codeBlock}>{errorText}</pre> : <p className={styles.emptyText}>Активных ошибок нет</p>}
                        <div className={styles.executionList}>
                            {attempts.map(attempt => (
                                <div key={`${attempt.attemptNumber}-${attempt.startedAt}`} className={styles.executionItem}>
                                    <span>Попытка {attempt.attemptNumber ?? '-'}</span>
                                    <span className={`${styles.badge} ${styles[attempt.status.toLowerCase()]}`}>{statusLabels[attempt.status]}</span>
                                </div>
                            ))}
                        </div>
                    </section>
                )}

                {activeTab === 'audit' && (
                    <section className={styles.panelSection}>
                        <h4 className={styles.panelSectionTitle}>Аудит</h4>
                        {!audit || audit.items.length === 0 ? (
                            <p className={styles.emptyText}>Событий аудита пока нет</p>
                        ) : (
                            <div className={styles.eventList}>
                                {audit.items.map(event => (
                                    <div key={event.id} className={styles.eventItem}>
                                        <span className={styles.eventMeta}>{formatDate(event.createdAt)} · {event.action}</span>
                                        <span>{event.message ?? '-'}</span>
                                    </div>
                                ))}
                            </div>
                        )}
                    </section>
                )}
            </div>
        </div>
    );
};

const InfoRow: React.FC<{ label: string; value: string }> = ({ label, value }) => (
    <div className={styles.infoRow}>
        <span className={styles.infoLabel}>{label}</span>
        <span className={styles.infoValue} title={value}>{value}</span>
    </div>
);

const invalidateSchedule = async (queryClient: QueryClient, jobId: number) => {
    await queryClient.invalidateQueries({ queryKey: ['scheduleJobs'] });
    await queryClient.invalidateQueries({ queryKey: ['scheduleStats'] });
    await queryClient.invalidateQueries({ queryKey: ['scheduleExecutions', jobId] });
    await queryClient.invalidateQueries({ queryKey: ['scheduleJobSummary', jobId] });
    await queryClient.invalidateQueries({ queryKey: ['scheduleExecutionHistory'] });
    await queryClient.invalidateQueries({ queryKey: ['scheduleAudit', jobId] });
};

const fallbackHistoryRows = (executions: JobExecutionResponse[]): JobExecutionHistoryRow[] => executions.slice(0, 10).map(execution => ({
    executionId: execution.id,
    scheduledJobId: execution.scheduledJobId,
    status: execution.status,
    startedAt: execution.startedAt,
    finishedAt: execution.finishedAt,
    durationMs: execution.durationMs,
    retryAttempts: execution.retryAttempts ?? null,
    retryState: execution.retryState ?? null,
    triggerSource: execution.triggerSource ?? null,
    resultData: execution.resultData,
    errorMessage: execution.errorMessage,
    failureType: execution.failureType ?? null,
    timedOut: execution.timedOut ?? null,
    artifactCount: null,
}));

const formatDate = (dateStr: string | null | undefined) => {
    if (!dateStr) return '-';
    return new Date(dateStr).toLocaleString('ru-RU');
};

const formatDuration = (ms: number | null | undefined) => {
    if (ms === null || ms === undefined) return '-';
    if (Math.abs(ms) < 1000) return `${ms} мс`;
    if (Math.abs(ms) < 60_000) return `${(ms / 1000).toFixed(1)} с`;
    return `${(ms / 60_000).toFixed(1)} мин`;
};

const formatBytes = (bytes: number | null | undefined) => {
    if (bytes === null || bytes === undefined) return '-';
    if (bytes < 1024) return `${bytes} Б`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} КБ`;
    return `${(bytes / (1024 * 1024)).toFixed(1)} МБ`;
};

const formatVersion = (version?: string | null, gitSha?: string | null) => {
    if (!version && !gitSha) return '-';
    if (!version) return gitSha ?? '-';
    if (!gitSha) return version;
    return `${version} (${gitSha})`;
};
