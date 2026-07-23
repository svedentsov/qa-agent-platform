import { useMemo } from 'react';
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
    Add20Regular,
    Delete20Regular,
    MoreHorizontal20Regular,
    Play20Regular,
    Search20Regular,
} from '@fluentui/react-icons';
import {
    AppDataGrid,
    AppFilterBar,
    AppStatusBadge,
    type AppDataGridColumn,
} from '../../../components/fluent';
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
    return <AppStatusBadge tone={tone}>{scheduleStatusLabels[status]}</AppStatusBadge>;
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
    const columns = useMemo<AppDataGridColumn<ScheduledJobResponse>[]>(() => [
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
                <AppStatusBadge tone={job.triggerType === 'EVENT' ? 'informative' : 'neutral'}>
                    {scheduleTriggerLabels[job.triggerType]}
                </AppStatusBadge>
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
                <Menu>
                    <MenuTrigger disableButtonEnhancement>
                        <Button
                            appearance="subtle"
                            icon={<MoreHorizontal20Regular />}
                            aria-label={`Действия для задачи ${job.name}`}
                        />
                    </MenuTrigger>
                    <MenuPopover>
                        <MenuList>
                            <MenuItem icon={<Play20Regular />} onClick={() => onExecute(job.id)}>
                                Запустить задачу
                            </MenuItem>
                            <MenuItem icon={<Delete20Regular />} onClick={() => onDelete(job.id, job.name)}>
                                Удалить задачу
                            </MenuItem>
                        </MenuList>
                    </MenuPopover>
                </Menu>
            ),
        },
    ], [onDelete, onExecute, onSelectJob]);

    const hasFilters = Boolean(searchTerm || statusFilter || triggerTypeFilter);

    return (
        <div data-schedule-view="list">
            <div data-schedule-filter="list">
                <AppFilterBar
                    label="Фильтры списка задач"
                    actions={hasFilters ? (
                        <Button appearance="subtle" onClick={onResetFilters}>Сбросить фильтры</Button>
                    ) : undefined}
                >
                    <Field label="Поиск">
                        <SearchBox
                            value={searchTerm}
                            contentBefore={<Search20Regular />}
                            placeholder="Название задачи"
                            onChange={(_, data) => onSearchChange(data.value)}
                        />
                    </Field>
                    <Field label="Статус">
                        <Select
                            value={statusFilter || ''}
                            onChange={(event) => onStatusChange((event.target.value || null) as JobStatus | null)}
                        >
                            <option value="">Все статусы</option>
                            {(Object.keys(scheduleStatusLabels) as JobStatus[]).map((status) => (
                                <option key={status} value={status}>{scheduleStatusLabels[status]}</option>
                            ))}
                        </Select>
                    </Field>
                    <Field label="Тип запуска">
                        <Select
                            value={triggerTypeFilter || ''}
                            onChange={(event) => onTriggerTypeChange((event.target.value || null) as JobTriggerType | null)}
                        >
                            <option value="">Все типы</option>
                            {(Object.keys(scheduleTriggerLabels) as JobTriggerType[]).map((trigger) => (
                                <option key={trigger} value={trigger}>{scheduleTriggerLabels[trigger]}</option>
                            ))}
                        </Select>
                    </Field>
                </AppFilterBar>
            </div>

            <div className={styles.layout}>
                <div className={styles.content}>
                    <div data-schedule-table="list">
                        <AppDataGrid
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
                                : <Button appearance="primary" icon={<Add20Regular />} onClick={onCreate}>Создать задачу</Button>}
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
