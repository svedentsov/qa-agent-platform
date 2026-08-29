import { useMemo } from 'react';
import { MoreHorizontal, Play, Plus, Trash2 } from 'lucide-react';
import { Field, SearchInput } from '../../../components';
import { Button, Select } from '../../../components/elements';
import { DropdownMenu } from '../../../components/menu';
import {
    ScheduleDataTable,
    ScheduleFilterBar,
    ScheduleStatusBadge,
    type ScheduleDataTableColumn,
} from './ScheduleUi';
import type {
    JobExecutionResponse,
    JobStatus,
    JobTriggerType,
    ScheduledJobResponse,
} from '../types/schedule.types';
import { JobDetailPanel } from './JobDetailPanel';
import { scheduleStatusLabels, scheduleTriggerLabels } from './scheduleViewModel';
import styles from '../pages/SchedulePage.module.css';

interface ScheduleListViewProps {
    jobs: ScheduledJobResponse[];
    selectedJob: ScheduledJobResponse | undefined;
    selectedJobId: number | null;
    executions: JobExecutionResponse[];
    searchTerm: string;
    statusFilter: JobStatus | null;
    triggerTypeFilter: JobTriggerType | null;
    onSearchChange: (value: string) => void;
    onStatusChange: (value: JobStatus | null) => void;
    onTriggerTypeChange: (value: JobTriggerType | null) => void;
    onResetFilters: () => void;
    onSelectJob: (id: number | null) => void;
    onExecute: (id: number) => void;
    onDelete: (id: number, name: string) => void;
    onCreate: () => void;
}

const statusBadge = (status: JobStatus) => {
    const tone = status === 'COMPLETED'
        ? 'success'
        : status === 'FAILED' || status === 'CANCELLED'
            ? 'danger'
            : status === 'WARNING'
                ? 'warning'
                : status === 'RUNNING' ? 'brand' : 'neutral';
    return <ScheduleStatusBadge tone={tone}>{scheduleStatusLabels[status]}</ScheduleStatusBadge>;
};

export const ScheduleListView = ({
    jobs,
    selectedJob,
    selectedJobId,
    executions,
    searchTerm,
    statusFilter,
    triggerTypeFilter,
    onSearchChange,
    onStatusChange,
    onTriggerTypeChange,
    onResetFilters,
    onSelectJob,
    onExecute,
    onDelete,
    onCreate,
}: ScheduleListViewProps) => {
    const columns = useMemo<ScheduleDataTableColumn<ScheduledJobResponse>[]>(() => [
        {
            columnId: 'name',
            label: 'Название',
            minWidth: 240,
            compare: (left, right) => left.name.localeCompare(right.name, 'ru'),
            renderCell: (job) => (
                <Button appearance="transparent" className={styles.jobLink} onClick={() => onSelectJob(job.id)}>
                    {job.name}
                </Button>
            ),
        },
        {
            columnId: 'description',
            label: 'Описание',
            minWidth: 220,
            renderCell: (job) => job.description || '—',
        },
        {
            columnId: 'trigger',
            label: 'Триггер',
            minWidth: 130,
            renderCell: (job) => (
                <ScheduleStatusBadge tone={job.triggerType === 'EVENT' ? 'informative' : 'neutral'}>
                    {scheduleTriggerLabels[job.triggerType]}
                </ScheduleStatusBadge>
            ),
        },
        {
            columnId: 'status',
            label: 'Статус',
            minWidth: 140,
            compare: (left, right) => scheduleStatusLabels[left.status].localeCompare(scheduleStatusLabels[right.status], 'ru'),
            renderCell: (job) => statusBadge(job.status),
        },
        {
            columnId: 'nextExecution',
            label: 'Следующий запуск',
            minWidth: 190,
            compare: (left, right) => (left.nextExecutionAt ?? '').localeCompare(right.nextExecutionAt ?? ''),
            renderCell: (job) => job.nextExecutionAt ? new Date(job.nextExecutionAt).toLocaleString('ru-RU') : '—',
        },
        {
            columnId: 'lastExecution',
            label: 'Последний запуск',
            minWidth: 190,
            compare: (left, right) => (left.lastExecutionAt ?? '').localeCompare(right.lastExecutionAt ?? ''),
            renderCell: (job) => job.lastExecutionAt ? new Date(job.lastExecutionAt).toLocaleString('ru-RU') : '—',
        },
        {
            columnId: 'actions',
            label: 'Действия',
            minWidth: 82,
            renderCell: (job) => (
                <DropdownMenu
                    triggerIcon={<MoreHorizontal size={18} aria-hidden="true" />}
                    triggerAriaLabel={`Действия для задачи ${job.name}`}
                    items={[
                        {
                            key: 'run',
                            label: 'Запустить задачу',
                            icon: <Play size={16} aria-hidden="true" />,
                            onClick: () => onExecute(job.id),
                        },
                        {
                            key: 'delete',
                            label: 'Удалить задачу',
                            icon: <Trash2 size={16} aria-hidden="true" />,
                            variant: 'danger',
                            onClick: () => onDelete(job.id, job.name),
                        },
                    ]}
                />
            ),
        },
    ], [onDelete, onExecute, onSelectJob]);

    const hasFilters = Boolean(searchTerm || statusFilter || triggerTypeFilter);

    return (
        <div data-schedule-view="list">
            <div data-schedule-filter="list">
                <ScheduleFilterBar
                    label="Фильтры списка задач"
                    actions={hasFilters ? (
                        <Button appearance="subtle" onClick={onResetFilters}>Сбросить фильтры</Button>
                    ) : undefined}
                >
                    <Field label="Поиск">
                        <SearchInput
                            value={searchTerm}
                            placeholder="Название задачи"
                            onChange={onSearchChange}
                        />
                    </Field>
                    <Field label="Статус">
                        <Select
                            value={statusFilter || ''}
                            options={[
                                { value: '', label: 'Все статусы' },
                                ...(Object.keys(scheduleStatusLabels) as JobStatus[]).map((status) => ({
                                    value: status,
                                    label: scheduleStatusLabels[status],
                                })),
                            ]}
                            onChange={(event) => onStatusChange((event.target.value || null) as JobStatus | null)}
                        />
                    </Field>
                    <Field label="Тип запуска">
                        <Select
                            value={triggerTypeFilter || ''}
                            options={[
                                { value: '', label: 'Все типы' },
                                ...(Object.keys(scheduleTriggerLabels) as JobTriggerType[]).map((trigger) => ({
                                    value: trigger,
                                    label: scheduleTriggerLabels[trigger],
                                })),
                            ]}
                            onChange={(event) => onTriggerTypeChange((event.target.value || null) as JobTriggerType | null)}
                        />
                    </Field>
                </ScheduleFilterBar>
            </div>

            <div className={styles.layout}>
                <div className={styles.content}>
                    <div data-schedule-table="list">
                        <ScheduleDataTable
                            items={jobs}
                            columns={columns}
                            getRowId={(job) => job.id}
                            ariaLabel="Запланированные задачи"
                            getRowLabel={(job) => job.name}
                            onRowClick={(job) => onSelectJob(job.id)}
                            getRowProps={(job) => ({ 'aria-selected': selectedJobId === job.id })}
                            pageSize={25}
                            pageResetKey={`${searchTerm}:${statusFilter ?? ''}:${triggerTypeFilter ?? ''}`}
                            responsiveCards
                            emptyTitle={hasFilters ? 'Задачи не найдены' : 'Нет запланированных задач'}
                            emptyDescription={hasFilters ? 'Измените поиск или фильтры.' : 'Создайте первую задачу расписания.'}
                            emptyAction={hasFilters
                                ? <Button onClick={onResetFilters}>Сбросить фильтры</Button>
                                : <Button appearance="primary" icon={<Plus size={16} aria-hidden="true" />} onClick={onCreate}>Создать задачу</Button>}
                        />
                    </div>
                </div>
                {selectedJob && (
                    <JobDetailPanel
                        job={selectedJob}
                        executions={executions}
                        onClose={() => onSelectJob(null)}
                        onRefresh={() => undefined}
                    />
                )}
            </div>
        </div>
    );
};
