import { useMemo } from 'react';
import { MoreHorizontal } from 'lucide-react';
import { Field, SearchInput } from '../../../components';
import { DetailsDrawer } from '../../../components/details-drawer/DetailsDrawer';
import { Button, Select } from '../../../components/elements';
import { DropdownMenu } from '../../../components/menu';
import {
    ScheduleDataTable,
    ScheduleFilterBar,
    SchedulePageState,
    ScheduleStatusBadge,
    type ScheduleDataTableColumn,
} from './ScheduleUi';
import type {
    FailedScheduledJobRow,
    FailureAction,
    FailureKpi,
    ScheduleFailureDashboardResponse,
    ScheduledJobFailureDetail,
} from '../types/schedule.types';
import {
    formatScheduleDateTime,
    formatScheduleDuration,
    formatScheduleNumber,
    scheduleStatusLabels,
    scheduleWindowOptions,
    shortScheduleClassName,
} from './scheduleViewModel';
import styles from '../pages/SchedulePage.module.css';

export interface ScheduleFailuresViewProps {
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

const failureStatusLabel = (row: FailedScheduledJobRow) => {
    if (row.retryState === 'QUEUED') return 'Повтор';
    if (row.retryState === 'EXHAUSTED') return 'Сбой';
    if (row.status === 'RUNNING') return 'Зависло';
    return scheduleStatusLabels[row.status] || row.status;
};

const failureTone = (row: FailedScheduledJobRow) => {
    if (row.status === 'RUNNING') return 'warning' as const;
    if (row.status === 'CANCELLED') return 'neutral' as const;
    return 'danger' as const;
};

const formatDelta = (delta: number | null, unit: string) => {
    if (delta === null || Math.abs(delta) < 0.001) return 'без изменений';
    const sign = delta > 0 ? '+' : '';
    if (unit === '%') return `${sign}${formatScheduleNumber(delta)}%`;
    if (unit === 'ms') return `${sign}${formatScheduleDuration(delta)}`;
    return `${sign}${formatScheduleNumber(delta)}`;
};

const FailureKpiTile = ({ kpi }: { kpi: FailureKpi }) => (
    <div className={`${styles.kpiTile} ${styles[`kpi_${kpi.severity}`] ?? ''}`} title={kpi.hint ?? kpi.title}>
        <div className={styles.kpiHeader}>{failureKpiLabels[kpi.id] ?? kpi.title}</div>
        <div className={styles.kpiValue}>{kpi.value === null || kpi.dataQuality === 'no_data' ? '0' : formatScheduleNumber(kpi.value)}</div>
        <div className={`${styles.kpiDelta} ${styles[kpi.direction] ?? ''}`}>{formatDelta(kpi.delta, kpi.unit)}</div>
    </div>
);

interface FailureActionMenuProps {
    actions: FailureAction[];
    executionId: number;
    scheduledJobId?: number | null;
    timeoutMs?: number | null;
    disabled: boolean;
    onAction: ScheduleFailuresViewProps['onAction'];
    label: string;
}

const FailureActionMenu = ({
    actions,
    executionId,
    scheduledJobId,
    timeoutMs,
    disabled,
    onAction,
    label,
}: FailureActionMenuProps) => (
    <DropdownMenu
        triggerIcon={<MoreHorizontal size={18} aria-hidden="true" />}
        triggerAriaLabel={`Действия для ${label}`}
        disabled={disabled || actions.length === 0}
        items={actions.map((action) => ({
            key: action.id,
            label: action.reason
                ? `${failureActionLabels[action.id] ?? action.label} — ${action.reason}`
                : failureActionLabels[action.id] ?? action.label,
            disabled: disabled || !action.enabled,
            onClick: () => onAction(action.id, executionId, scheduledJobId, timeoutMs),
        }))}
    />
);

const InfoRow = ({ label, value }: { label: string; value: string }) => (
    <div className={styles.infoRow}>
        <span className={styles.infoLabel}>{label}</span>
        <span className={styles.infoValue}>{value}</span>
    </div>
);

const FailureCodeBlock = ({ title, value }: { title: string; value: string | null }) => {
    if (!value) return null;
    return (
        <div className={styles.panelSection}>
            <h4 className={styles.panelSectionTitle}>{title}</h4>
            <pre className={styles.failureCode}>{value}</pre>
        </div>
    );
};

const FailureDetailPanel = ({
    failure,
    actionPending,
    onClose,
    onAction,
}: {
    failure: ScheduledJobFailureDetail | null;
    actionPending: boolean;
    onClose: () => void;
    onAction: ScheduleFailuresViewProps['onAction'];
}) => (
    <div className={styles.failurePanel}>
      <DetailsDrawer
        open
        inline
        modalType="non-modal"
        semanticRole="complementary"
        title={failure ? failure.jobName : 'Сбой не выбран'}
        ariaLabel="Детали сбоя"
        closeLabel="Сбросить выбор сбоя"
        showCloseButton={Boolean(failure)}
        manageFocus={false}
        dismissOnEscape={false}
        onOpenChange={(open) => { if (!open) onClose(); }}
      >
        {!failure ? (
            <SchedulePageState kind="empty" title="Сбой не выбран" description="Выберите строку сбоя, чтобы увидеть детали." />
        ) : (
            <div className={styles.panelContent}>
                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Кластер сбоя</h4>
                    <div className={styles.infoGrid}>
                        <InfoRow label="Кластер" value={failure.failureClusterId ?? '—'} />
                        <InfoRow label="Похожих" value={String(failure.similarFailuresCount)} />
                        <InfoRow label="Частота" value={String(failure.frequency)} />
                        <InfoRow label="Владелец" value={failure.ownerTeam ?? '—'} />
                        <InfoRow label="Первый сбой" value={failure.firstSeenAt ? formatScheduleDateTime(failure.firstSeenAt) : '—'} />
                        <InfoRow label="Последний сбой" value={failure.lastSeenAt ? formatScheduleDateTime(failure.lastSeenAt) : '—'} />
                    </div>
                </div>

                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Последняя ошибка</h4>
                    <div className={styles.failureErrorBox}>{failure.errorMessage ?? failure.lastError ?? '—'}</div>
                    <div className={styles.infoGrid}>
                        <InfoRow label="Тип" value={failure.failureType ?? '—'} />
                        <InfoRow label="Сервис" value={failure.externalService ?? '—'} />
                        <InfoRow label="Эндпоинт" value={failure.externalEndpoint ?? '—'} />
                    </div>
                </div>

                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>История повторов</h4>
                    <div className={styles.retryTimeline}>
                        {failure.retryHistory.map((item) => (
                            <div key={`${item.attemptNumber}-${item.startedAt}`} className={styles.retryItem}>
                                <span className={`${styles.severityDot} ${item.status === 'FAILED' ? styles.severity_critical : styles.severity_success}`} />
                                <div>
                                    <div className={styles.diagnosticLabel}>
                                        Попытка {item.attemptNumber ?? '—'} · {scheduleStatusLabels[item.status] ?? item.status}
                                    </div>
                                    <div className={styles.diagnosticValue}>
                                        {item.startedAt ? formatScheduleDateTime(item.startedAt) : '—'} · {formatScheduleDuration(item.durationMs)}
                                    </div>
                                </div>
                            </div>
                        ))}
                    </div>
                </div>

                <div className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Действия</h4>
                    <div className={styles.actionButtons}>
                        {failure.availableActions.map((action) => (
                            <Button
                                key={action.id}
                                size="small"
                                appearance={action.id === 'retry_now' ? 'primary' : 'secondary'}
                                disabled={actionPending || !action.enabled}
                                title={action.reason ?? undefined}
                                onClick={() => onAction(action.id, failure.executionId, failure.scheduledJobId, failure.timeoutMs)}
                            >
                                {failureActionLabels[action.id] ?? action.label}
                            </Button>
                        ))}
                    </div>
                </div>

                <FailureCodeBlock title="Результат выполнения" value={failure.resultData} />
                <FailureCodeBlock title="Стек вызовов" value={failure.stackTrace} />
            </div>
        )}
      </DetailsDrawer>
    </div>
);

export const ScheduleFailuresView = ({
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
}: ScheduleFailuresViewProps) => {
    const columns = useMemo<ScheduleDataTableColumn<FailedScheduledJobRow>[]>(() => [
        {
            columnId: 'job',
            label: 'Задача',
            minWidth: 220,
            compare: (left, right) => left.jobName.localeCompare(right.jobName, 'ru'),
            renderCell: (row) => <span className={styles.jobName}>{row.jobName}</span>,
        },
        {
            columnId: 'cluster',
            label: 'Кластер',
            minWidth: 170,
            renderCell: (row) => row.failureClusterId ?? '—',
        },
        {
            columnId: 'handler',
            label: 'Обработчик',
            minWidth: 150,
            renderCell: (row) => shortScheduleClassName(row.handlerClass),
        },
        {
            columnId: 'status',
            label: 'Статус',
            minWidth: 120,
            renderCell: (row) => <ScheduleStatusBadge tone={failureTone(row)}>{failureStatusLabel(row)}</ScheduleStatusBadge>,
        },
        {
            columnId: 'failureType',
            label: 'Тип ошибки',
            minWidth: 150,
            renderCell: (row) => <span className={styles.failureError}>{row.failureType ?? '—'}</span>,
        },
        {
            columnId: 'lastError',
            label: 'Последняя ошибка',
            minWidth: 220,
            renderCell: (row) => <span title={row.lastError ?? undefined}>{row.lastError ?? '—'}</span>,
        },
        {
            columnId: 'retryAttempts',
            label: 'Попытки',
            minWidth: 95,
            renderCell: (row) => row.retryAttempts ?? 0,
        },
        {
            columnId: 'maxRetries',
            label: 'Макс. попыток',
            minWidth: 120,
            renderCell: (row) => row.maxRetries ?? 0,
        },
        {
            columnId: 'timeout',
            label: 'Таймаут',
            minWidth: 115,
            renderCell: (row) => formatScheduleDuration(row.timeoutMs),
        },
        {
            columnId: 'nextRetry',
            label: 'Следующий повтор',
            minWidth: 175,
            renderCell: (row) => row.nextRetryAt ? formatScheduleDateTime(row.nextRetryAt) : '—',
        },
        {
            columnId: 'owner',
            label: 'Владелец',
            minWidth: 130,
            renderCell: (row) => row.ownerTeam ?? '—',
        },
        {
            columnId: 'actions',
            label: 'Действия',
            minWidth: 82,
            renderCell: (row) => (
                <FailureActionMenu
                    actions={row.availableActions}
                    executionId={row.executionId}
                    scheduledJobId={row.scheduledJobId}
                    timeoutMs={row.timeoutMs}
                    disabled={actionPending}
                    onAction={onAction}
                    label={row.jobName}
                />
            ),
        },
    ], [actionPending, onAction]);

    if (isLoading) return <SchedulePageState kind="loading" title="Загружаем сбои…" />;
    if (isError || !dashboard) {
        return <SchedulePageState kind="error" title="Сбои недоступны" description="Проверьте серверный эндпоинт мониторинга сбоев расписаний." />;
    }

    const hasFilters = Boolean(query || status || failureType);

    return (
        <div className={styles.failureWorkspace} data-schedule-view="failures">
            <div className={styles.failureMain}>
                <div className={styles.dashboardToolbar}>
                    <div>
                        <h2 className={styles.dashboardTitle}>Сбои запланированных задач</h2>
                        <span className={styles.dashboardMeta}>
                            {formatScheduleDateTime(dashboard.windowStart)} — {formatScheduleDateTime(dashboard.windowEnd)}
                        </span>
                    </div>
                </div>

                <div data-schedule-filter="failures">
                    <ScheduleFilterBar
                        label="Фильтры сбоев"
                        actions={hasFilters ? (
                            <Button
                                appearance="subtle"
                                onClick={() => {
                                    onQueryChange('');
                                    onStatusChange('');
                                    onFailureTypeChange('');
                                }}
                            >
                                Сбросить фильтры
                            </Button>
                        ) : undefined}
                    >
                        <Field label="Поиск">
                            <SearchInput
                                value={query}
                                placeholder="Задача, ошибка или владелец"
                                onChange={onQueryChange}
                            />
                        </Field>
                        <Field label="Статус">
                            <Select
                                value={status}
                                options={[
                                    { value: '', label: 'Все статусы' },
                                    { value: 'FAILED', label: 'Сбой' },
                                    { value: 'RUNNING', label: 'Зависло' },
                                    { value: 'CANCELLED', label: 'Отменено' },
                                ]}
                                onChange={(event) => onStatusChange(event.currentTarget.value)}
                            />
                        </Field>
                        <Field label="Тип ошибки">
                            <Select
                                value={failureType}
                                options={[
                                    { value: '', label: 'Все ошибки' },
                                    { value: 'TIMEOUT', label: 'Таймаут' },
                                    { value: 'HANDLER_ERROR', label: 'Ошибка обработчика' },
                                    { value: 'SYSTEM_ERROR', label: 'Системная ошибка' },
                                    { value: 'CANCELLED', label: 'Отмена' },
                                ]}
                                onChange={(event) => onFailureTypeChange(event.currentTarget.value)}
                            />
                        </Field>
                        <Field label="Период">
                            <Select
                                value={window}
                                options={scheduleWindowOptions}
                                onChange={(event) => onWindowChange(event.currentTarget.value)}
                            />
                        </Field>
                    </ScheduleFilterBar>
                </div>

                <div className={styles.kpiGrid}>
                    {dashboard.kpis.map((kpi) => <FailureKpiTile key={kpi.id} kpi={kpi} />)}
                </div>

                <section className={styles.tablePanel} aria-labelledby="schedule-failures-heading" data-schedule-table="failures">
                    <div className={styles.panelHeading}>
                        <h3 id="schedule-failures-heading">Сбойные задачи</h3>
                    </div>
                    <ScheduleDataTable
                        items={dashboard.rows}
                        columns={columns}
                        getRowId={(row) => row.executionId}
                        ariaLabel="Сбойные задачи"
                        getRowLabel={(row) => `${row.jobName}, ${failureStatusLabel(row)}`}
                        onRowClick={(row) => onSelectFailure(row.executionId)}
                        getRowProps={(row) => ({ 'aria-selected': selectedFailureId === row.executionId })}
                        responsiveCards
                        emptyTitle="Нет сбоев за выбранный период"
                        emptyDescription="Измените период или фильтры, чтобы проверить другие запуски."
                    />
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
