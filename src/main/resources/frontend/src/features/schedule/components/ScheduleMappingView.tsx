import React, { useState } from 'react';
import toast from 'react-hot-toast';
import {
    Button,
    Field,
    Menu,
    MenuItem,
    MenuList,
    MenuPopover,
    MenuTrigger,
    SearchBox,
    Select,
} from '@fluentui/react-components';
import {
    CheckmarkCircle20Regular,
    MoreHorizontal20Regular,
    Play20Regular,
    Power20Regular,
    Search20Regular,
} from '@fluentui/react-icons';
import {
    AppDataGrid,
    AppDetailsDrawer,
    AppFilterBar,
    AppPageState,
    AppStatusBadge,
    type AppDataGridColumn,
} from '../../../components/fluent';
import {
    useScheduleMappingActions,
    useScheduleMappingDetail,
    useScheduleMappings,
} from '../hooks/useScheduleJobs';
import type {
    JobStatus,
    ScheduleMappingDetail,
    ScheduleMappingLevel,
    ScheduleMappingRow,
    ScheduleTargetType,
    ScheduleValidationStatus,
} from '../types/schedule.types';
import { scheduleStatusLabels, shortScheduleClassName } from './scheduleViewModel';
import styles from '../pages/SchedulePage.module.css';

const validationLabels: Record<ScheduleValidationStatus, string> = {
    UNKNOWN: 'Не проверено',
    SUCCESS: 'Успешно',
    WARNING: 'Предупреждение',
    ERROR: 'Ошибка',
};

const targetTypeLabels: Record<ScheduleTargetType, string> = {
    AGENT: 'Агент',
    PIPELINE: 'Пайплайн',
    TMS: 'TMS',
    KNOWLEDGE: 'База знаний',
    MAINTENANCE: 'Обслуживание',
    INTEGRATION: 'Интеграция',
};

const levelLabels: Record<ScheduleMappingLevel, string> = {
    INFO: 'Информация',
    WARN: 'Предупреждение',
    ERROR: 'Ошибка',
};

type MappingAction = 'validate' | 'toggle' | 'execute';

const targetTypeLabel = (targetType?: ScheduleTargetType | null) => targetType ? targetTypeLabels[targetType] : '—';
const levelLabel = (level?: ScheduleMappingLevel | null) => level ? levelLabels[level] : levelLabels.INFO;
const formatDate = (value?: string | null) => value ? new Date(value).toLocaleString('ru-RU') : '—';

const levelTone = (level?: ScheduleMappingLevel | null) => {
    if (level === 'ERROR') return 'danger' as const;
    if (level === 'WARN') return 'warning' as const;
    return 'informative' as const;
};

const validationTone = (status: ScheduleValidationStatus) => {
    if (status === 'SUCCESS') return 'success' as const;
    if (status === 'ERROR') return 'danger' as const;
    if (status === 'WARNING') return 'warning' as const;
    return 'neutral' as const;
};

const statusTone = (status: JobStatus, enabled: boolean) => {
    if (!enabled) return 'neutral' as const;
    if (status === 'COMPLETED') return 'success' as const;
    if (status === 'FAILED' || status === 'CANCELLED') return 'danger' as const;
    if (status === 'WARNING') return 'warning' as const;
    if (status === 'RUNNING') return 'brand' as const;
    return 'neutral' as const;
};

export const ScheduleMappingView: React.FC = () => {
    const [query, setQuery] = useState('');
    const [targetType, setTargetType] = useState<ScheduleTargetType | ''>('');
    const [level, setLevel] = useState<ScheduleMappingLevel | ''>('');
    const [status, setStatus] = useState<JobStatus | ''>('');
    const [validationStatus, setValidationStatus] = useState<ScheduleValidationStatus | ''>('');
    const [selectedJobId, setSelectedJobId] = useState<number | null>(null);

    const { data: mappings = [], isLoading, isError } = useScheduleMappings({
        query: query || undefined,
        targetType: targetType || undefined,
        level: level || undefined,
        status: status || undefined,
        validationStatus: validationStatus || undefined,
        page: 0,
        size: 100,
        sort: 'jobName,asc',
    });
    const { data: detail } = useScheduleMappingDetail(selectedJobId);
    const actions = useScheduleMappingActions();
    const selected = selectedJobId === null
        ? null
        : detail?.mapping ?? mappings.find((item) => item.jobId === selectedJobId) ?? null;
    const actionPending = actions.validateMutation.isPending
        || actions.toggleMutation.isPending
        || actions.executeMutation.isPending;

    const runAction = (kind: MappingAction, mapping: ScheduleMappingRow) => {
        const options = {
            onSuccess: () => toast.success(actionSuccess(kind)),
            onError: (error: Error) => toast.error(`Ошибка: ${error.message}`),
        };
        if (kind === 'validate') actions.validateMutation.mutate(mapping.jobId, options);
        else if (kind === 'toggle') actions.toggleMutation.mutate({ jobId: mapping.jobId, enabled: mapping.enabled }, options);
        else actions.executeMutation.mutate(mapping.jobId, options);
    };

    const columns: AppDataGridColumn<ScheduleMappingRow>[] = [
        {
            columnId: 'job',
            label: 'Задача',
            minWidth: 220,
            compare: (left, right) => left.jobName.localeCompare(right.jobName, 'ru'),
            renderCell: (mapping) => <span className={styles.jobName}>{mapping.jobName}</span>,
        },
        {
            columnId: 'description',
            label: 'Описание',
            minWidth: 220,
            renderCell: (mapping) => mapping.description ?? '—',
        },
        {
            columnId: 'handler',
            label: 'Обработчик',
            minWidth: 175,
            renderCell: (mapping) => <span title={mapping.handlerClass}>{shortScheduleClassName(mapping.handlerClass)}</span>,
        },
        {
            columnId: 'targetType',
            label: 'Тип цели',
            minWidth: 130,
            renderCell: (mapping) => targetTypeLabel(mapping.targetType),
        },
        {
            columnId: 'targetName',
            label: 'Цель',
            minWidth: 190,
            renderCell: (mapping) => mapping.targetDisplayName ?? mapping.targetName ?? '—',
        },
        {
            columnId: 'level',
            label: 'Уровень',
            minWidth: 130,
            renderCell: (mapping) => <AppStatusBadge tone={levelTone(mapping.level)}>{levelLabel(mapping.level)}</AppStatusBadge>,
        },
        {
            columnId: 'schema',
            label: 'Схема',
            minWidth: 180,
            renderCell: (mapping) => mapping.parameterSchemaId ?? '—',
        },
        {
            columnId: 'requiredInputs',
            label: 'Обязательные входы',
            minWidth: 160,
            renderCell: (mapping) => mapping.requiredInputsCount,
        },
        {
            columnId: 'validation',
            label: 'Проверка',
            minWidth: 145,
            renderCell: (mapping) => (
                <AppStatusBadge tone={validationTone(mapping.lastValidationStatus ?? 'UNKNOWN')}>
                    {validationLabels[mapping.lastValidationStatus ?? 'UNKNOWN']}
                </AppStatusBadge>
            ),
        },
        {
            columnId: 'owner',
            label: 'Владелец',
            minWidth: 140,
            renderCell: (mapping) => mapping.owner ?? '—',
        },
        {
            columnId: 'scheduleStatus',
            label: 'Статус',
            minWidth: 140,
            renderCell: (mapping) => (
                <AppStatusBadge tone={statusTone(mapping.status, mapping.enabled)}>
                    {mapping.enabled ? scheduleStatusLabels[mapping.status] : 'Неактивно'}
                </AppStatusBadge>
            ),
        },
        {
            columnId: 'actions',
            label: 'Действия',
            minWidth: 82,
            renderCell: (mapping) => (
                <Menu>
                    <MenuTrigger disableButtonEnhancement>
                        <Button
                            appearance="subtle"
                            icon={<MoreHorizontal20Regular />}
                            aria-label={`Действия для сопоставления ${mapping.jobName}`}
                        />
                    </MenuTrigger>
                    <MenuPopover>
                        <MenuList>
                            <MenuItem icon={<CheckmarkCircle20Regular />} onClick={() => runAction('validate', mapping)}>Валидировать</MenuItem>
                            <MenuItem icon={<Play20Regular />} onClick={() => runAction('execute', mapping)}>Запустить</MenuItem>
                            <MenuItem icon={<Power20Regular />} onClick={() => runAction('toggle', mapping)}>
                                {mapping.enabled ? 'Отключить' : 'Включить'}
                            </MenuItem>
                        </MenuList>
                    </MenuPopover>
                </Menu>
            ),
        },
    ];

    if (isLoading) return <AppPageState kind="loading" title="Загружаем сопоставления…" />;
    if (isError) return <AppPageState kind="error" title="Сопоставления недоступны" description="Проверьте серверный API расписаний." />;

    const hasFilters = Boolean(query || targetType || level || status || validationStatus);
    const resetFilters = () => {
        setQuery('');
        setTargetType('');
        setLevel('');
        setStatus('');
        setValidationStatus('');
    };

    return (
        <div className={styles.mappingWorkspace} data-schedule-view="mappings">
            <section className={styles.mappingMain} aria-label="Сопоставления расписаний">
                <div data-schedule-filter="mappings">
                    <AppFilterBar
                        label="Фильтры сопоставлений"
                        actions={hasFilters ? <Button appearance="subtle" onClick={resetFilters}>Сбросить фильтры</Button> : undefined}
                    >
                        <Field label="Поиск">
                            <SearchBox
                                value={query}
                                contentBefore={<Search20Regular />}
                                placeholder="Задача, обработчик или агент"
                                onChange={(_, data) => setQuery(data.value)}
                            />
                        </Field>
                        <Field label="Тип цели">
                            <Select value={targetType} onChange={(event) => setTargetType(event.target.value as ScheduleTargetType | '')}>
                                <option value="">Все цели</option>
                                {(Object.keys(targetTypeLabels) as ScheduleTargetType[]).map((value) => (
                                    <option key={value} value={value}>{targetTypeLabels[value]}</option>
                                ))}
                            </Select>
                        </Field>
                        <Field label="Уровень">
                            <Select value={level} onChange={(event) => setLevel(event.target.value as ScheduleMappingLevel | '')}>
                                <option value="">Все уровни</option>
                                {(Object.keys(levelLabels) as ScheduleMappingLevel[]).map((value) => (
                                    <option key={value} value={value}>{levelLabels[value]}</option>
                                ))}
                            </Select>
                        </Field>
                        <Field label="Статус сопоставления">
                            <Select value={status} onChange={(event) => setStatus(event.target.value as JobStatus | '')}>
                                <option value="">Все статусы</option>
                                {(Object.keys(scheduleStatusLabels) as JobStatus[]).map((value) => (
                                    <option key={value} value={value}>{scheduleStatusLabels[value]}</option>
                                ))}
                            </Select>
                        </Field>
                        <Field label="Статус валидации">
                            <Select value={validationStatus} onChange={(event) => setValidationStatus(event.target.value as ScheduleValidationStatus | '')}>
                                <option value="">Любая валидация</option>
                                {(Object.keys(validationLabels) as ScheduleValidationStatus[]).map((value) => (
                                    <option key={value} value={value}>{validationLabels[value]}</option>
                                ))}
                            </Select>
                        </Field>
                    </AppFilterBar>
                </div>

                <div data-schedule-table="mappings">
                    <AppDataGrid
                        items={mappings}
                        columns={columns}
                        getRowId={(mapping) => mapping.jobId}
                        ariaLabel="Сопоставления расписаний"
                        getRowLabel={(mapping) => `${mapping.jobName}, ${targetTypeLabel(mapping.targetType)}`}
                        onRowClick={(mapping) => setSelectedJobId(mapping.jobId)}
                        getRowProps={(mapping) => ({ 'aria-selected': mapping.jobId === selectedJobId })}
                        pageSize={25}
                        pageResetKey={`${query}:${targetType}:${level}:${status}:${validationStatus}`}
                        responsiveCards
                        emptyTitle={hasFilters ? 'Сопоставления не найдены' : 'Нет сопоставлений'}
                        emptyDescription={hasFilters ? 'Измените условия поиска или сбросьте фильтры.' : 'Создайте расписание с типом и именем цели.'}
                        emptyAction={hasFilters ? <Button onClick={resetFilters}>Сбросить фильтры</Button> : undefined}
                    />
                </div>
            </section>

            <MappingDrawer
                open={Boolean(selected)}
                detail={detail}
                selected={selected}
                actionPending={actionPending}
                onOpenChange={(open) => {
                    if (!open) setSelectedJobId(null);
                }}
                onAction={runAction}
            />
        </div>
    );
};

const MappingDrawer = ({
    open,
    detail,
    selected,
    actionPending,
    onOpenChange,
    onAction,
}: {
    open: boolean;
    detail: ScheduleMappingDetail | null | undefined;
    selected: ScheduleMappingRow | null;
    actionPending: boolean;
    onOpenChange: (open: boolean) => void;
    onAction: (kind: MappingAction, mapping: ScheduleMappingRow) => void;
}) => {
    if (!selected) return null;

    return (
        <AppDetailsDrawer
            open={open}
            onOpenChange={onOpenChange}
            title={selected.jobName}
            size="large"
            actions={(
                <>
                    <Button
                        icon={<CheckmarkCircle20Regular />}
                        disabled={actionPending}
                        onClick={() => onAction('validate', selected)}
                    >
                        Валидировать
                    </Button>
                    <Button
                        appearance="primary"
                        icon={<Play20Regular />}
                        disabled={actionPending}
                        onClick={() => onAction('execute', selected)}
                    >
                        Запустить сейчас
                    </Button>
                    <Button
                        icon={<Power20Regular />}
                        disabled={actionPending}
                        onClick={() => onAction('toggle', selected)}
                    >
                        {selected.enabled ? 'Отключить' : 'Включить'}
                    </Button>
                </>
            )}
        >
            <div className={styles.panelContent}>
                <AppStatusBadge tone={validationTone(selected.lastValidationStatus ?? 'UNKNOWN')}>
                    {validationLabels[selected.lastValidationStatus ?? 'UNKNOWN']}
                </AppStatusBadge>

                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Контракт обработчика</h4>
                    <div className={styles.infoGrid}>
                        <InfoRow label="Класс обработчика" value={selected.handlerClass} />
                        <InfoRow label="Тип цели" value={targetTypeLabel(selected.targetType)} />
                        <InfoRow label="Имя цели" value={selected.targetName ?? '—'} />
                        <InfoRow label="Уровень" value={levelLabel(selected.level)} />
                        <InfoRow label="Владелец" value={selected.owner ?? '—'} />
                        <InfoRow label="Схема параметров" value={selected.parameterSchemaId ?? detail?.handlerContract?.schemaId ?? '—'} />
                    </div>
                </section>

                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Обязательные входные данные</h4>
                    {detail?.requiredInputs.length ? (
                        <div className={styles.mappingPills}>
                            {detail.requiredInputs.map((input) => <span key={input} className={styles.mappingPill}>{input}</span>)}
                        </div>
                    ) : <p className={styles.emptyText}>Нет обязательных параметров</p>}
                    {!!detail?.missingInputs.length && (
                        <div className={styles.mappingWarning}>Не заполнено: {detail.missingInputs.join(', ')}</div>
                    )}
                </section>

                <CodeSection title="JSON-схема" value={detail?.jsonSchema} />
                <CodeSection title="Пример полезной нагрузки" value={detail?.samplePayload} />

                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Результат валидации</h4>
                    <div className={styles.infoGrid}>
                        <InfoRow label="Статус" value={validationLabels[selected.lastValidationStatus ?? 'UNKNOWN']} />
                        <InfoRow label="Время" value={formatDate(selected.lastValidationAt)} />
                        <InfoRow label="Сообщение" value={selected.lastValidationMessage ?? '—'} />
                    </div>
                </section>

                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Связанные расписания</h4>
                    {detail?.relatedSchedules.length ? detail.relatedSchedules.map((schedule) => (
                        <div key={schedule.jobId} className={styles.executionItem}>
                            <span>{schedule.jobName}</span>
                            <span>{schedule.enabled ? 'Активно' : 'Неактивно'}</span>
                        </div>
                    )) : <p className={styles.emptyText}>Нет связанных расписаний</p>}
                </section>

                <section className={styles.panelSection}>
                    <h4 className={styles.panelSectionTitle}>Последние выполнения</h4>
                    {detail?.recentExecutions.length ? detail.recentExecutions.map((execution) => (
                        <div key={execution.executionId} className={styles.executionItem}>
                            <span>{formatDate(execution.startedAt)}</span>
                            <span>{scheduleStatusLabels[execution.status] ?? execution.status}</span>
                        </div>
                    )) : <p className={styles.emptyText}>Запусков пока нет</p>}
                </section>
            </div>
        </AppDetailsDrawer>
    );
};

const InfoRow = ({ label, value }: { label: string; value: string }) => (
    <div className={styles.infoRow}>
        <span className={styles.infoLabel}>{label}</span>
        <span className={styles.infoValue} title={value}>{value}</span>
    </div>
);

const CodeSection = ({ title, value }: { title: string; value?: string | null }) => {
    if (!value) return null;
    return (
        <section className={styles.panelSection}>
            <h4 className={styles.panelSectionTitle}>{title}</h4>
            <pre className={styles.mappingCode}>{formatJson(value)}</pre>
        </section>
    );
};

const formatJson = (value: string) => {
    try {
        return JSON.stringify(JSON.parse(value), null, 2);
    } catch {
        return value;
    }
};

const actionSuccess = (kind: MappingAction) => {
    if (kind === 'validate') return 'Валидация выполнена';
    if (kind === 'toggle') return 'Статус обновлён';
    return 'Сопоставление запущено';
};
