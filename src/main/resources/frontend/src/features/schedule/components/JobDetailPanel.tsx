import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import type { QueryClient } from '@tanstack/react-query';
import {
    CalendarClock,
    CircleStop,
    Copy,
    FileText,
    Play,
    Plus,
    Power,
    Save,
    Trash2,
} from 'lucide-react';
import { Field, Tabs, platformToast } from '../../../components';
import { Button, Checkbox, Input, Select } from '../../../components/elements';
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
import { ScheduleDrawer, ScheduleStatusBadge } from './ScheduleUi';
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
            platformToast.success('Задача запущена');
            onRefresh();
        },
        onError: (error: Error) => platformToast.error(`Ошибка: ${error.message}`),
    });

    const cancelMutation = useMutation({
        mutationFn: () => api.cancelJob(job.id),
        onSuccess: async () => {
            await invalidateSchedule(queryClient, job.id);
            platformToast.success('Задача остановлена');
            onRefresh();
        },
        onError: (error: Error) => platformToast.error(`Ошибка: ${error.message}`),
    });

    const enableMutation = useMutation({
        mutationFn: () => job.enabled ? api.disableJob(job.id) : api.enableJob(job.id),
        onSuccess: async () => {
            await invalidateSchedule(queryClient, job.id);
            platformToast.success(job.enabled ? 'Задача отключена' : 'Задача включена');
            onRefresh();
        },
        onError: (error: Error) => platformToast.error(`Ошибка: ${error.message}`),
    });

    const copyParameters = async () => {
        try {
            const response = await summaryActions.copyParametersMutation.mutateAsync(job.id);
            if (response.parameters && navigator.clipboard) {
                await navigator.clipboard.writeText(response.parameters);
            }
            platformToast.success('Параметры скопированы');
        } catch (error) {
            platformToast.error(`Ошибка: ${(error as Error).message}`);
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
            platformToast.error(resourceValidationError);
            return;
        }
        try {
            await resourceActions.replaceRequirementsMutation.mutateAsync({ jobId: job.id, requirements: resourceDraft });
            platformToast.success('Требования к ресурсам сохранены');
        } catch (error) {
            platformToast.error(`Ошибка: ${(error as Error).message}`);
        }
    };

    const saveReschedule = async () => {
        const validationError = validateRescheduleForm(rescheduleForm);
        if (validationError) {
            platformToast.error(validationError);
            return;
        }
        const request = rescheduleRequest(rescheduleForm);
        try {
            await resourceActions.rescheduleMutation.mutateAsync({ jobId: job.id, request });
            platformToast.success('Расписание обновлено');
            onRefresh();
        } catch (error) {
            platformToast.error(`Ошибка: ${(error as Error).message}`);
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
        <ScheduleDrawer
            open
            onOpenChange={(open) => { if (!open) onClose(); }}
            title={(
                <span className={styles.drawerTitle}>
                    <span>{overview?.name ?? job.name}</span>
                    <ScheduleStatusBadge tone={(overview?.status ?? job.status) === 'COMPLETED' ? 'success' : (overview?.status ?? job.status) === 'FAILED' ? 'danger' : (overview?.status ?? job.status) === 'WARNING' ? 'warning' : 'neutral'}>
                        {statusLabels[overview?.status ?? job.status]}
                    </ScheduleStatusBadge>
                </span>
            )}
            ariaLabel={`Детали задачи ${overview?.name ?? job.name}`}
            closeLabel="Закрыть детали задачи"
            size="large"
        >
            <nav className={styles.tabList} aria-label="Разделы задачи">
                <Tabs
                    tabs={tabs}
                    activeTab={activeTab}
                    onChange={(value) => setActiveTab(value as DetailTab)}
                    ariaLabel="Разделы задачи"
                />
            </nav>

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
                                <Button appearance="subtle" icon={<Play size={18} aria-hidden="true" />} onClick={() => executeMutation.mutate()} disabled={executeMutation.isPending || job.status === 'RUNNING'} aria-label="Запустить задачу повторно" />
                                <Button appearance="subtle" icon={<CircleStop size={18} aria-hidden="true" />} onClick={() => cancelMutation.mutate()} disabled={cancelMutation.isPending || job.status !== 'RUNNING'} aria-label="Остановить выполняющуюся задачу" />
                                <Button appearance="subtle" icon={<Power size={18} aria-hidden="true" />} onClick={() => enableMutation.mutate()} disabled={enableMutation.isPending} aria-label={job.enabled ? 'Отключить задачу' : 'Включить задачу'} />
                                <Button appearance="subtle" icon={<Copy size={18} aria-hidden="true" />} onClick={copyParameters} disabled={summaryActions.copyParametersMutation.isPending || !job.parameters} aria-label="Скопировать параметры задачи" />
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
                                            <span><FileText size={18} aria-hidden="true" /> {artifact.fileName}</span>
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
                            <Button
                                appearance="subtle"
                                icon={<CalendarClock size={18} aria-hidden="true" />}
                                onClick={saveReschedule}
                                disabled={resourceActions.rescheduleMutation.isPending}
                                aria-label="Сохранить расписание"
                            />
                        </div>
                        <div className={styles.formStack}>
                            <Field label="Тип триггера" className={styles.formField}>
                                <Select
                                    className={styles.compactSelect}
                                    value={rescheduleForm.triggerType}
                                    options={(Object.keys(triggerLabels) as JobTriggerType[]).map((triggerType) => ({
                                        value: triggerType,
                                        label: triggerLabels[triggerType],
                                    }))}
                                    onChange={(event) => {
                                        const triggerType = event.currentTarget.value as JobTriggerType;
                                        setRescheduleForm((current) => ({ ...current, triggerType }));
                                    }}
                                />
                            </Field>
                            {rescheduleForm.triggerType === 'CRON' && (
                                <Field label="Cron-выражение" className={styles.formField}>
                                    <Input
                                        className={styles.compactInput}
                                        value={rescheduleForm.cronExpression}
                                        onChange={(event) => {
                                            const cronExpression = event.currentTarget.value;
                                            setRescheduleForm((current) => ({ ...current, cronExpression }));
                                        }}
                                        placeholder="0 3 * * *"
                                    />
                                </Field>
                            )}
                            {rescheduleForm.triggerType === 'INTERVAL' && (
                                <Field label="Интервал, мс" className={styles.formField}>
                                    <Input
                                        className={styles.compactInput}
                                        type="number"
                                        min={1000}
                                        value={String(rescheduleForm.intervalMs)}
                                        onChange={(event) => {
                                            const intervalMs = Number(event.currentTarget.value);
                                            setRescheduleForm((current) => ({ ...current, intervalMs }));
                                        }}
                                    />
                                </Field>
                            )}
                            {rescheduleForm.triggerType === 'ONE_TIME' && (
                                <Field label="Дата запуска" className={styles.formField}>
                                    <Input
                                        className={styles.compactInput}
                                        type="datetime-local"
                                        value={rescheduleForm.executeAt}
                                        onChange={(event) => {
                                            const executeAt = event.currentTarget.value;
                                            setRescheduleForm((current) => ({ ...current, executeAt }));
                                        }}
                                    />
                                </Field>
                            )}
                            <Field label="Часовой пояс" className={styles.formField}>
                                <Input
                                    className={styles.compactInput}
                                    value={rescheduleForm.timeZone}
                                    onChange={(event) => {
                                        const timeZone = event.currentTarget.value;
                                        setRescheduleForm((current) => ({ ...current, timeZone }));
                                    }}
                                />
                            </Field>
                            <Checkbox
                                className={styles.checkboxRow}
                                checked={rescheduleForm.enabled}
                                onChange={(event) => {
                                    const enabled = event.currentTarget.checked;
                                    setRescheduleForm((current) => ({ ...current, enabled }));
                                }}
                            >
                                Задача активна
                            </Checkbox>
                            <Button
                                appearance="primary"
                                icon={<Save size={18} aria-hidden="true" />}
                                onClick={saveReschedule}
                                disabled={resourceActions.rescheduleMutation.isPending}
                            >
                                Сохранить перенос
                            </Button>
                        </div>
                    </section>
                )}

                {activeTab === 'resources' && (
                    <section className={styles.panelSection}>
                        <div className={styles.sectionToolbar}>
                            <h4 className={styles.panelSectionTitle}>Требования к ресурсам</h4>
                            <Button
                                appearance="subtle"
                                icon={<Plus size={18} aria-hidden="true" />}
                                onClick={addResourceRequirement}
                                disabled={resourcePools.length > 0 && resourceDraft.length >= resourcePools.length}
                                aria-label="Добавить требование к ресурсу"
                            />
                        </div>
                        <div className={styles.resourceEditorList}>
                            {resourceDraft.length === 0 ? (
                                <p className={styles.emptyText}>Используется резервное требование: `WORKER_POOL = 1`.</p>
                            ) : resourceDraft.map((requirement, index) => (
                                <div key={`${requirement.resourceCode}-${index}`} className={styles.resourceEditorItem}>
                                    <Select
                                        className={styles.compactSelect}
                                        value={requirement.resourceCode}
                                        options={resourcePools.length > 0
                                            ? resourcePools.map((pool) => ({ value: pool.code, label: pool.name }))
                                            : [{ value: requirement.resourceCode, label: requirement.resourceCode }]}
                                        onChange={(event) => updateResourceRequirement(index, { resourceCode: event.currentTarget.value })}
                                        aria-label={`Ресурс ${index + 1}`}
                                    />
                                    <Input
                                        className={styles.compactInput}
                                        type="number"
                                        min={1}
                                        value={String(requirement.requiredUnits ?? 1)}
                                        onChange={(event) => updateResourceRequirement(index, { requiredUnits: Number(event.currentTarget.value) })}
                                        aria-label={`Единицы ресурса ${index + 1}`}
                                    />
                                    <Select
                                        className={styles.compactSelect}
                                        value={requirement.usageMode ?? 'SHARED'}
                                        options={[
                                            { value: 'SHARED', label: 'Общий' },
                                            { value: 'EXCLUSIVE', label: 'Эксклюзивный' },
                                        ]}
                                        onChange={(event) => updateResourceRequirement(index, { usageMode: event.currentTarget.value })}
                                        aria-label={`Режим использования ресурса ${index + 1}`}
                                    />
                                    <Input
                                        className={styles.compactInput}
                                        value={requirement.notes ?? ''}
                                        onChange={(event) => updateResourceRequirement(index, { notes: event.currentTarget.value })}
                                        placeholder="Комментарий"
                                        aria-label={`Комментарий к ресурсу ${index + 1}`}
                                    />
                                    <Button
                                        appearance="subtle"
                                        icon={<Trash2 size={18} aria-hidden="true" />}
                                        onClick={() => removeResourceRequirement(index)}
                                        aria-label={`Удалить ресурс ${index + 1}`}
                                    />
                                </div>
                            ))}
                        </div>
                        {resourceValidationError && <p className={styles.errorText}>{resourceValidationError}</p>}
                        <Button
                            appearance="primary"
                            icon={<Save size={18} aria-hidden="true" />}
                            onClick={saveResourceRequirements}
                            disabled={resourceActions.replaceRequirementsMutation.isPending || !!resourceValidationError}
                        >
                            Сохранить ресурсы
                        </Button>
                    </section>
                )}

                {activeTab === 'history' && (
                    <section className={styles.panelSection}>
                        <div className={styles.sectionToolbar}>
                            <h4 className={styles.panelSectionTitle}>История запусков</h4>
                            <Select
                                className={styles.compactSelect}
                                value={statusFilter}
                                options={[
                                    { value: '', label: 'Все' },
                                    { value: 'COMPLETED', label: 'Успешно' },
                                    { value: 'WARNING', label: 'Предупреждение' },
                                    { value: 'FAILED', label: 'Ошибка' },
                                    { value: 'CANCELLED', label: 'Отменено' },
                                ]}
                                onChange={(event) => setStatusFilter(event.currentTarget.value)}
                                aria-label="Фильтр истории по статусу"
                            />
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
        </ScheduleDrawer>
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
