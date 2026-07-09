import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import type { QueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Copy, FileText, Play, Plus, Save, Square, TimerReset, Trash2, X } from 'lucide-react';
import {
    JobExecutionHistoryRow,
    JobExecutionResponse,
    JobStatus,
    JobTriggerType,
    RescheduleJobRequest,
    ScheduleResourceRequirementRequest,
    ScheduledExecutionMode,
    ScheduledJobResponse,
} from '../types/schedule.types';
import {
    useExecutionLogs,
    useJobResources,
    useJobExecutionDetail,
    useJobExecutionHistory,
    useScheduleAudit,
    useScheduleJobSummary,
    useScheduleResourceActions,
    useScheduleResources,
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
    EVENT: 'Событие',
};

const executionModeLabels: Record<ScheduledExecutionMode, string> = {
    AGENT: 'AGENT',
    NO_AGENT: 'NO_AGENT',
    GATED_AGENT: 'GATED_AGENT',
};

type DetailTab = 'overview' | 'schedule' | 'resources' | 'history' | 'parameters' | 'logs' | 'errors' | 'audit';

interface RescheduleForm {
    triggerType: JobTriggerType;
    cronExpression: string;
    intervalMs: number;
    executeAt: string;
    timeZone: string;
    enabled: boolean;
}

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
    const [resourceDraft, setResourceDraft] = useState<ScheduleResourceRequirementRequest[]>([]);
    const [rescheduleForm, setRescheduleForm] = useState<RescheduleForm>(() => rescheduleFormFromJob(job));

    const { data: summary } = useScheduleJobSummary(job.id);
    const { data: resourcePools = [] } = useScheduleResources();
    const { data: jobResources = [] } = useJobResources(job.id);
    const resourceActions = useScheduleResourceActions();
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

    useEffect(() => {
        setResourceDraft(jobResources.map(resource => ({
            resourceCode: resource.resourceCode,
            requiredUnits: resource.requiredUnits,
            usageMode: resource.usageMode,
            notes: resource.notes,
        })));
    }, [jobResources]);

    useEffect(() => {
        setRescheduleForm(rescheduleFormFromJob(job));
    }, [job]);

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

    const resourceValidationError = validateResourceDraft(resourceDraft);

    const addResourceRequirement = () => {
        const availablePool = resourcePools.find(pool => !resourceDraft.some(requirement => requirement.resourceCode === pool.code));
        setResourceDraft(current => [
            ...current,
            {
                resourceCode: availablePool?.code ?? 'WORKER_POOL',
                requiredUnits: 1,
                usageMode: 'SHARED',
                notes: null,
            },
        ]);
    };

    const updateResourceRequirement = (index: number, patch: Partial<ScheduleResourceRequirementRequest>) => {
        setResourceDraft(current => current.map((requirement, currentIndex) =>
            currentIndex === index ? { ...requirement, ...patch } : requirement
        ));
    };

    const removeResourceRequirement = (index: number) => {
        setResourceDraft(current => current.filter((_, currentIndex) => currentIndex !== index));
    };

    const saveResourceRequirements = async () => {
        if (resourceValidationError) {
            toast.error(resourceValidationError);
            return;
        }
        try {
            await resourceActions.replaceRequirementsMutation.mutateAsync({ jobId: job.id, requirements: resourceDraft });
            toast.success('Требования к ресурсам сохранены');
        } catch (error) {
            toast.error(`Ошибка: ${(error as Error).message}`);
        }
    };

    const saveReschedule = async () => {
        const validationError = validateRescheduleForm(rescheduleForm);
        if (validationError) {
            toast.error(validationError);
            return;
        }
        const request = rescheduleRequest(rescheduleForm);
        try {
            await resourceActions.rescheduleMutation.mutateAsync({ jobId: job.id, request });
            toast.success('Расписание обновлено');
            onRefresh();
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
    const runtimeSnapshot = scheduledRuntimeSnapshot(
        executionDetail?.resultData
        ?? summary?.lastExecution?.resultData
        ?? historyRows[0]?.resultData
    );

    const tabs = useMemo(() => [
        { id: 'overview' as const, label: 'Обзор' },
        { id: 'schedule' as const, label: 'Расписание' },
        { id: 'resources' as const, label: 'Ресурсы' },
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
                                <InfoRow label="Режим выполнения" value={formatExecutionMode(overview?.executionMode ?? job.executionMode ?? runtimeSnapshot.executionMode)} />
                                {(overview?.deterministicHandlerClass ?? job.deterministicHandlerClass) && (
                                    <InfoRow label="NO_AGENT обработчик" value={overview?.deterministicHandlerClass ?? job.deterministicHandlerClass ?? '-'} />
                                )}
                                {(overview?.gateHandlerClass ?? job.gateHandlerClass ?? runtimeSnapshot.gateHandlerClass) && (
                                    <InfoRow label="Gate обработчик" value={overview?.gateHandlerClass ?? job.gateHandlerClass ?? runtimeSnapshot.gateHandlerClass ?? '-'} />
                                )}
                                {runtimeSnapshot.agentSkipped !== undefined && (
                                    <InfoRow label="Agent skipped" value={runtimeSnapshot.agentSkipped ? 'true' : 'false'} />
                                )}
                                {runtimeSnapshot.wakeAgent !== undefined && (
                                    <InfoRow label="Wake agent" value={runtimeSnapshot.wakeAgent ? 'true' : 'false'} />
                                )}
                                {runtimeSnapshot.llmCalls !== undefined && (
                                    <InfoRow label="LLM calls" value={runtimeSnapshot.llmCalls === null ? '-' : String(runtimeSnapshot.llmCalls)} />
                                )}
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

                {activeTab === 'schedule' && (
                    <section className={styles.panelSection}>
                        <div className={styles.sectionToolbar}>
                            <h4 className={styles.panelSectionTitle}>Быстрый перенос</h4>
                            <button
                                className={styles.iconButton}
                                onClick={saveReschedule}
                                disabled={resourceActions.rescheduleMutation.isPending}
                                title="Сохранить расписание"
                                type="button"
                            >
                                <TimerReset size={16} />
                            </button>
                        </div>
                        <div className={styles.formStack}>
                            <label className={styles.formField}>
                                <span>Тип триггера</span>
                                <select
                                    className={styles.compactSelect}
                                    value={rescheduleForm.triggerType}
                                    onChange={(event) => setRescheduleForm(current => ({
                                        ...current,
                                        triggerType: event.target.value as JobTriggerType,
                                    }))}
                                >
                                    <option value="CRON">Расписание</option>
                                    <option value="INTERVAL">Интервал</option>
                                    <option value="ONE_TIME">Один раз</option>
                                    <option value="EVENT">Событие</option>
                                </select>
                            </label>
                            {rescheduleForm.triggerType === 'CRON' && (
                                <label className={styles.formField}>
                                    <span>Cron-выражение</span>
                                    <input
                                        className={styles.compactInput}
                                        value={rescheduleForm.cronExpression}
                                        onChange={(event) => setRescheduleForm(current => ({ ...current, cronExpression: event.target.value }))}
                                        placeholder="0 3 * * *"
                                    />
                                </label>
                            )}
                            {rescheduleForm.triggerType === 'INTERVAL' && (
                                <label className={styles.formField}>
                                    <span>Интервал, мс</span>
                                    <input
                                        className={styles.compactInput}
                                        type="number"
                                        min={1000}
                                        value={rescheduleForm.intervalMs}
                                        onChange={(event) => setRescheduleForm(current => ({ ...current, intervalMs: Number(event.target.value) }))}
                                    />
                                </label>
                            )}
                            {rescheduleForm.triggerType === 'ONE_TIME' && (
                                <label className={styles.formField}>
                                    <span>Дата запуска</span>
                                    <input
                                        className={styles.compactInput}
                                        type="datetime-local"
                                        value={rescheduleForm.executeAt}
                                        onChange={(event) => setRescheduleForm(current => ({ ...current, executeAt: event.target.value }))}
                                    />
                                </label>
                            )}
                            <label className={styles.formField}>
                                <span>Часовой пояс</span>
                                <input
                                    className={styles.compactInput}
                                    value={rescheduleForm.timeZone}
                                    onChange={(event) => setRescheduleForm(current => ({ ...current, timeZone: event.target.value }))}
                                />
                            </label>
                            <label className={styles.checkboxRow}>
                                <input
                                    type="checkbox"
                                    checked={rescheduleForm.enabled}
                                    onChange={(event) => setRescheduleForm(current => ({ ...current, enabled: event.target.checked }))}
                                />
                                <span>Задача активна</span>
                            </label>
                            <button
                                type="button"
                                className={styles.primaryAction}
                                onClick={saveReschedule}
                                disabled={resourceActions.rescheduleMutation.isPending}
                            >
                                <Save size={15} />
                                Сохранить перенос
                            </button>
                        </div>
                    </section>
                )}

                {activeTab === 'resources' && (
                    <section className={styles.panelSection}>
                        <div className={styles.sectionToolbar}>
                            <h4 className={styles.panelSectionTitle}>Требования к ресурсам</h4>
                            <button
                                className={styles.iconButton}
                                onClick={addResourceRequirement}
                                disabled={resourcePools.length > 0 && resourceDraft.length >= resourcePools.length}
                                title="Добавить ресурс"
                                type="button"
                            >
                                <Plus size={16} />
                            </button>
                        </div>
                        <div className={styles.resourceEditorList}>
                            {resourceDraft.length === 0 ? (
                                <p className={styles.emptyText}>Используется резервное требование: `WORKER_POOL = 1`.</p>
                            ) : resourceDraft.map((requirement, index) => (
                                <div key={`${requirement.resourceCode}-${index}`} className={styles.resourceEditorItem}>
                                    <select
                                        className={styles.compactSelect}
                                        value={requirement.resourceCode}
                                        onChange={(event) => updateResourceRequirement(index, { resourceCode: event.target.value })}
                                    >
                                        {resourcePools.map(pool => (
                                            <option key={pool.code} value={pool.code}>
                                                {pool.name}
                                            </option>
                                        ))}
                                        {resourcePools.length === 0 && <option value={requirement.resourceCode}>{requirement.resourceCode}</option>}
                                    </select>
                                    <input
                                        className={styles.compactInput}
                                        type="number"
                                        min={1}
                                        value={requirement.requiredUnits ?? 1}
                                        onChange={(event) => updateResourceRequirement(index, { requiredUnits: Number(event.target.value) })}
                                        aria-label="Единицы ресурса"
                                    />
                                    <select
                                        className={styles.compactSelect}
                                        value={requirement.usageMode ?? 'SHARED'}
                                        onChange={(event) => updateResourceRequirement(index, { usageMode: event.target.value })}
                                    >
                                        <option value="SHARED">Общий</option>
                                        <option value="EXCLUSIVE">Эксклюзивный</option>
                                    </select>
                                    <input
                                        className={styles.compactInput}
                                        value={requirement.notes ?? ''}
                                        onChange={(event) => updateResourceRequirement(index, { notes: event.target.value })}
                                        placeholder="Комментарий"
                                    />
                                    <button
                                        type="button"
                                        className={styles.iconButton}
                                        onClick={() => removeResourceRequirement(index)}
                                        title="Удалить ресурс"
                                    >
                                        <Trash2 size={15} />
                                    </button>
                                </div>
                            ))}
                        </div>
                        {resourceValidationError && <p className={styles.errorText}>{resourceValidationError}</p>}
                        <button
                            type="button"
                            className={styles.primaryAction}
                            onClick={saveResourceRequirements}
                            disabled={resourceActions.replaceRequirementsMutation.isPending || !!resourceValidationError}
                        >
                            <Save size={15} />
                            Сохранить ресурсы
                        </button>
                    </section>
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
                    <>
                        <section className={styles.panelSection}>
                            <h4 className={styles.panelSectionTitle}>Параметры</h4>
                            <pre className={styles.codeBlock}>{overview?.parameters ?? job.parameters ?? '{}'}</pre>
                        </section>
                        {(overview?.deterministicParameters ?? job.deterministicParameters) && (
                            <section className={styles.panelSection}>
                                <h4 className={styles.panelSectionTitle}>NO_AGENT параметры</h4>
                                <pre className={styles.codeBlock}>{overview?.deterministicParameters ?? job.deterministicParameters}</pre>
                            </section>
                        )}
                        {(overview?.gateParameters ?? job.gateParameters) && (
                            <section className={styles.panelSection}>
                                <h4 className={styles.panelSectionTitle}>Gate параметры</h4>
                                <pre className={styles.codeBlock}>{overview?.gateParameters ?? job.gateParameters}</pre>
                            </section>
                        )}
                    </>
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

const rescheduleFormFromJob = (job: ScheduledJobResponse): RescheduleForm => ({
    triggerType: job.triggerType,
    cronExpression: job.cronExpression ?? '0 3 * * *',
    intervalMs: job.intervalMs ?? 900_000,
    executeAt: toDateTimeLocal(job.executeAt),
    timeZone: job.timeZone ?? 'Europe/Moscow',
    enabled: job.enabled,
});

const validateResourceDraft = (requirements: ScheduleResourceRequirementRequest[]) => {
    const seen = new Set<string>();
    for (const requirement of requirements) {
        const code = requirement.resourceCode?.trim();
        if (!code) return 'Выберите ресурс для каждой строки';
        if (seen.has(code)) return `Ресурс ${code} выбран дважды`;
        seen.add(code);
        if (!requirement.requiredUnits || requirement.requiredUnits <= 0) {
            return 'Количество единиц ресурса должно быть больше 0';
        }
        if (requirement.usageMode && !['SHARED', 'EXCLUSIVE'].includes(requirement.usageMode)) {
            return 'Режим ресурса должен быть SHARED или EXCLUSIVE';
        }
    }
    return null;
};

const validateRescheduleForm = (form: RescheduleForm) => {
    if (!form.timeZone.trim()) return 'Укажите часовой пояс';
    if (form.triggerType === 'CRON' && !form.cronExpression.trim()) return 'Укажите cron-выражение';
    if (form.triggerType === 'INTERVAL' && (!form.intervalMs || form.intervalMs < 1000)) return 'Интервал должен быть не меньше 1000 мс';
    if (form.triggerType === 'ONE_TIME' && !form.executeAt) return 'Укажите дату одноразового запуска';
    return null;
};

const rescheduleRequest = (form: RescheduleForm): RescheduleJobRequest => ({
    triggerType: form.triggerType,
    cronExpression: form.triggerType === 'CRON' ? form.cronExpression.trim() : null,
    intervalMs: form.triggerType === 'INTERVAL' ? form.intervalMs : null,
    executeAt: form.triggerType === 'ONE_TIME' ? toIsoString(form.executeAt) : null,
    timeZone: form.timeZone.trim(),
    enabled: form.enabled,
});

const InfoRow: React.FC<{ label: string; value: string }> = ({ label, value }) => (
    <div className={styles.infoRow}>
        <span className={styles.infoLabel}>{label}</span>
        <span className={styles.infoValue} title={value}>{value}</span>
    </div>
);

interface ScheduledRuntimeSnapshot {
    executionMode?: ScheduledExecutionMode;
    agentSkipped?: boolean;
    wakeAgent?: boolean;
    llmCalls?: number | null;
    gateHandlerClass?: string;
}

const formatExecutionMode = (mode: ScheduledExecutionMode | string | null | undefined) => {
    if (!mode) return 'AGENT';
    return executionModeLabels[mode as ScheduledExecutionMode] ?? mode;
};

const scheduledRuntimeSnapshot = (resultData: string | null | undefined): ScheduledRuntimeSnapshot => {
    if (!resultData) {
        return {};
    }
    const objectData = parseResultDataObject(resultData);
    return {
        executionMode: enumValue(valueFromResult(objectData, resultData, 'executionMode')),
        agentSkipped: booleanValue(valueFromResult(objectData, resultData, 'agentSkipped')),
        wakeAgent: booleanValue(
            valueFromResult(objectData, resultData, 'wakeAgent')
            ?? valueFromResult(objectData, resultData, 'scheduledGateWakeAgent')
        ),
        llmCalls: numberValue(valueFromResult(objectData, resultData, 'llmCalls')),
        gateHandlerClass: stringValue(valueFromResult(objectData, resultData, 'gateHandlerClass')),
    };
};

const parseResultDataObject = (resultData: string): Record<string, unknown> | null => {
    try {
        const parsed = JSON.parse(resultData);
        return parsed && typeof parsed === 'object' && !Array.isArray(parsed)
            ? parsed as Record<string, unknown>
            : null;
    } catch {
        return null;
    }
};

const valueFromResult = (objectData: Record<string, unknown> | null, source: string, key: string) => {
    if (objectData && Object.prototype.hasOwnProperty.call(objectData, key)) {
        return objectData[key];
    }
    const match = new RegExp(`${key}=([^,}]+)`).exec(source);
    return match?.[1]?.trim();
};

const enumValue = (value: unknown): ScheduledExecutionMode | undefined => {
    const text = stringValue(value);
    return text === 'AGENT' || text === 'NO_AGENT' || text === 'GATED_AGENT' ? text : undefined;
};

const booleanValue = (value: unknown): boolean | undefined => {
    if (typeof value === 'boolean') return value;
    if (typeof value === 'string' && value.toLowerCase() === 'true') return true;
    if (typeof value === 'string' && value.toLowerCase() === 'false') return false;
    return undefined;
};

const numberValue = (value: unknown): number | null | undefined => {
    if (value === null) return null;
    if (typeof value === 'number' && Number.isFinite(value)) return value;
    if (typeof value === 'string') {
        if (value.toLowerCase() === 'null') return null;
        const parsed = Number(value);
        return Number.isFinite(parsed) ? parsed : undefined;
    }
    return undefined;
};

const stringValue = (value: unknown): string | undefined => {
    return typeof value === 'string' && value.trim() ? value.trim() : undefined;
};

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

const toDateTimeLocal = (dateStr: string | null | undefined) => {
    if (!dateStr) return '';
    const date = new Date(dateStr);
    if (Number.isNaN(date.getTime())) return '';
    return date.toISOString().slice(0, 16);
};

const toIsoString = (dateTimeLocal: string) => {
    if (!dateTimeLocal) return null;
    return new Date(dateTimeLocal).toISOString();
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
