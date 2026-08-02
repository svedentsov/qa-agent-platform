import React, { useEffect, useState } from 'react';
import toast from 'react-hot-toast';
import { Button, Field, Input, Tab, TabList } from '@fluentui/react-components';
import { Add20Regular } from '@fluentui/react-icons';
import { AppDialog, AppPageHeader, AppPageState } from '../../../components/fluent';
import { useRouter } from '../../../hooks/useRouter';
import { CreateJobModal } from '../components/CreateJobModal';
import { ScheduleFailuresView } from '../components/ScheduleFailuresView';
import { ScheduleListView } from '../components/ScheduleListView';
import { ScheduleMappingView } from '../components/ScheduleMappingView';
import { ScheduleReliabilityView } from '../components/ScheduleReliabilityView';
import { ScheduleTimelineView } from '../components/timeline/ScheduleTimelineView';
import {
    useJobExecutions,
    useScheduleFailureActions,
    useScheduleFailureDashboard,
    useScheduleFailureDetail,
    useScheduleJobs,
    useScheduleReliabilityLoadDashboard,
} from '../hooks/useScheduleJobs';
import { useScheduleStore } from '../store/useScheduleStore';
import type { JobStatus, JobTriggerType } from '../types/schedule.types';
import styles from './SchedulePage.module.css';

type ScheduleView = 'timeline' | 'failures' | 'reliability' | 'mappings' | 'list';

const scheduleViewPaths: Record<ScheduleView, string> = {
    timeline: '/schedule',
    failures: '/schedule/failures',
    reliability: '/schedule/reliability',
    mappings: '/schedule/mappings',
    list: '/schedule/list',
};

const scheduleViews: Array<{ value: ScheduleView; label: string }> = [
    { value: 'timeline', label: 'Лента' },
    { value: 'failures', label: 'Сбои' },
    { value: 'reliability', label: 'Надёжность' },
    { value: 'mappings', label: 'Сопоставления' },
    { value: 'list', label: 'Список' },
];

const resolveScheduleView = (pathname: string): ScheduleView => {
    if (pathname.startsWith('/schedule/failures')) return 'failures';
    if (pathname.startsWith('/schedule/reliability')) return 'reliability';
    if (pathname.startsWith('/schedule/mappings')) return 'mappings';
    if (pathname.startsWith('/schedule/list')) return 'list';
    return 'timeline';
};

interface TimeoutDialogState {
    executionId: number;
    scheduledJobId: number;
    timeoutMs: number | null;
}

export const SchedulePage: React.FC = () => {
    const { pathname, search, navigate, replace } = useRouter();
    const activeView = resolveScheduleView(pathname);
    const [isCreateModalOpen, setIsCreateModalOpen] = useState(false);
    const [dashboardWindow, setDashboardWindow] = useState('24h');
    const [failureQuery, setFailureQuery] = useState('');
    const [failureStatus, setFailureStatus] = useState('');
    const [failureType, setFailureType] = useState('');
    const [selectedFailureId, setSelectedFailureId] = useState<number | null>(null);
    const [timeoutDialog, setTimeoutDialog] = useState<TimeoutDialogState | null>(null);
    const [timeoutDraft, setTimeoutDraft] = useState('');
    const [timeoutError, setTimeoutError] = useState('');
    const [deleteDialog, setDeleteDialog] = useState<{ id: number; name: string } | null>(null);
    const {
        selectedJobId,
        setSelectedJobId,
        searchTerm,
        setSearchTerm,
        statusFilter,
        setStatusFilter,
        triggerTypeFilter,
        setTriggerTypeFilter,
    } = useScheduleStore();

    useEffect(() => {
        if (activeView !== 'list') return;
        const params = new URLSearchParams(search);
        setSearchTerm(params.get('query') ?? '');
        setStatusFilter((params.get('status') as JobStatus | null) ?? null);
        setTriggerTypeFilter((params.get('trigger') as JobTriggerType | null) ?? null);
    }, [activeView, search, setSearchTerm, setStatusFilter, setTriggerTypeFilter]);

    const updateListQuery = (patch: { query?: string | null; status?: string | null; trigger?: string | null }) => {
        const params = new URLSearchParams(search);
        Object.entries(patch).forEach(([key, value]) => {
            if (value) params.set(key, value);
            else params.delete(key);
        });
        const query = params.toString();
        replace(`${scheduleViewPaths.list}${query ? `?${query}` : ''}`);
    };

    const {
        jobs,
        isLoading,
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
    const selectedJob = jobs.find((job) => job.id === selectedJobId);

    const confirmDelete = () => {
        if (!deleteDialog) return;
        deleteMutation.mutate(deleteDialog.id, {
            onSuccess: () => setDeleteDialog(null),
            onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
        });
    };

    const handleExecute = (id: number) => {
        executeMutation.mutate(id, {
            onSuccess: () => toast.success('Задача запущена'),
            onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
        });
    };

    const handleTimelineCancel = (id: number) => {
        cancelJobMutation.mutate(id, {
            onSuccess: () => toast.success('Задача отменена'),
            onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
        });
    };

    const handleTimelineToggle = (id: number, enabled: boolean) => {
        toggleMutation.mutate({ id, enabled }, {
            onSuccess: () => toast.success(enabled ? 'Задача выключена' : 'Задача включена'),
            onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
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
        currentTimeoutMs?: number | null,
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
            setTimeoutError('');
        }
    };

    const submitTimeoutDialog = () => {
        if (!timeoutDialog) return;
        const timeoutMs = Number(timeoutDraft);
        if (!Number.isFinite(timeoutMs) || timeoutMs <= 0) {
            setTimeoutError('Таймаут должен быть положительным числом.');
            return;
        }
        setTimeoutError('');
        failureActions.timeoutMutation.mutate(
            { jobId: timeoutDialog.scheduledJobId, timeoutMs },
            {
                onSuccess: () => {
                    toast.success('Действие выполнено');
                    setTimeoutDialog(null);
                    setTimeoutDraft('');
                    setTimeoutError('');
                },
                onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
            },
        );
    };

    const handleTimeoutSubmit = (event: React.FormEvent<HTMLFormElement>) => {
        event.preventDefault();
        submitTimeoutDialog();
    };

    const scheduleHeader = (
        <AppPageHeader
            title="Расписание задач"
            description="Планирование и выполнение"
            actions={(
                <Button appearance="primary" icon={<Add20Regular />} onClick={() => setIsCreateModalOpen(true)}>
                    {activeView === 'mappings' ? 'Создать сопоставление' : 'Создать задачу'}
                </Button>
            )}
        />
    );

    const scheduleNavigation = (
        <nav
            className={`${styles.elevenLabsTabsNav} elevenlabs-tabs`}
            aria-label="Представления расписания"
            data-elevenlabs-tabs="true"
        >
            <TabList
                className={styles.elevenLabsTabList}
                selectedValue={activeView}
                onTabSelect={(_, data) => navigate(scheduleViewPaths[data.value as ScheduleView])}
            >
                {scheduleViews.map(({ value, label }) => {
                    const isActive = activeView === value;
                    return (
                        <Tab
                            key={value}
                            className={styles.elevenLabsTab}
                            value={value}
                            data-state={isActive ? 'active' : 'inactive'}
                            data-radix-collection-item=""
                        >
                            {label}
                        </Tab>
                    );
                })}
            </TabList>
        </nav>
    );

    if (isLoading) {
        return (
            <div className={styles.pageWrapper} data-schedule-page="true">
                {scheduleHeader}
                <div className={styles.sectionContent} data-schedule-content="true">
                    {scheduleNavigation}
                    <AppPageState kind="loading" title="Загружаем расписание…" />
                </div>
            </div>
        );
    }

    return (
        <div className={styles.pageWrapper} data-schedule-page="true">
            {scheduleHeader}

            <div className={styles.sectionContent} data-schedule-content="true">
                {scheduleNavigation}
                {activeView === 'list' ? (
                    <ScheduleListView
                        jobs={jobs}
                        selectedJob={selectedJob}
                        selectedJobId={selectedJobId}
                        executions={executions}
                        searchTerm={searchTerm}
                        statusFilter={statusFilter}
                        triggerTypeFilter={triggerTypeFilter}
                        onSearchChange={(value) => {
                            setSearchTerm(value);
                            updateListQuery({ query: value || null });
                        }}
                        onStatusChange={(value) => {
                            setStatusFilter(value);
                            updateListQuery({ status: value });
                        }}
                        onTriggerTypeChange={(value) => {
                            setTriggerTypeFilter(value);
                            updateListQuery({ trigger: value });
                        }}
                        onResetFilters={() => {
                            setSearchTerm('');
                            setStatusFilter(null);
                            setTriggerTypeFilter(null);
                            updateListQuery({ query: null, status: null, trigger: null });
                        }}
                        onSelectJob={setSelectedJobId}
                        onExecute={handleExecute}
                        onDelete={(id, name) => setDeleteDialog({ id, name })}
                        onCreate={() => setIsCreateModalOpen(true)}
                    />
                ) : (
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
                                <ScheduleFailuresView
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
                                <ScheduleReliabilityView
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
                            ) : (
                                <ScheduleMappingView />
                            )}
                        </div>
                    </div>
                )}
            </div>

            <CreateJobModal
                isOpen={isCreateModalOpen}
                onClose={() => setIsCreateModalOpen(false)}
                onSuccess={() => undefined}
                title={activeView === 'mappings' ? 'Создание сопоставления расписания' : 'Создание задачи расписания'}
            />
            <AppDialog
                open={Boolean(timeoutDialog)}
                onOpenChange={(open) => {
                    if (!open && !failureActions.timeoutMutation.isPending) {
                        setTimeoutDialog(null);
                        setTimeoutError('');
                    }
                }}
                title="Увеличить таймаут"
                width={460}
                actions={(
                    <>
                        <Button appearance="secondary" disabled={failureActions.timeoutMutation.isPending} onClick={() => setTimeoutDialog(null)}>Отмена</Button>
                        <Button appearance="primary" disabled={failureActions.timeoutMutation.isPending} onClick={submitTimeoutDialog}>
                            {failureActions.timeoutMutation.isPending ? 'Сохраняем…' : 'Сохранить'}
                        </Button>
                    </>
                )}
            >
                <form onSubmit={handleTimeoutSubmit}>
                    <Field
                        label="Таймаут, мс"
                        required
                        validationState={timeoutError ? 'error' : 'none'}
                        validationMessage={timeoutError || undefined}
                    >
                        <Input
                            className={styles.fluentNumberInput}
                            type="number"
                            min={1}
                            step={1000}
                            value={timeoutDraft}
                            onChange={(_, data) => {
                                setTimeoutDraft(data.value);
                                setTimeoutError('');
                            }}
                            autoFocus
                        />
                    </Field>
                </form>
            </AppDialog>

            <AppDialog
                open={Boolean(deleteDialog)}
                onOpenChange={(open) => {
                    if (!open && !deleteMutation.isPending) setDeleteDialog(null);
                }}
                title="Удалить задачу?"
                width={480}
                modalType="alert"
                actions={(
                    <>
                        <Button appearance="secondary" disabled={deleteMutation.isPending} onClick={() => setDeleteDialog(null)}>Отмена</Button>
                        <Button appearance="primary" disabled={deleteMutation.isPending} onClick={confirmDelete}>
                            {deleteMutation.isPending ? 'Удаляем…' : 'Удалить задачу'}
                        </Button>
                    </>
                )}
            >
                Задача «{deleteDialog?.name}» и её будущие запуски будут удалены. История уже выполненных запусков сохранится в аудите.
            </AppDialog>
        </div>
    );
};
