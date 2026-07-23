import React, { useEffect, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import {
    Accordion,
    AccordionHeader,
    AccordionItem,
    AccordionPanel,
    Button,
    Field,
    Menu,
    MenuItem,
    MenuList,
    MenuPopover,
    MenuTrigger,
    SearchBox,
    Select,
    Tab,
    TabList,
    Tag,
} from '@fluentui/react-components';
import {
    ArrowReset20Regular,
    ChevronLeft20Regular,
    ChevronRight20Regular,
    Save20Regular,
    Search20Regular,
} from '@fluentui/react-icons';
import { AppDateField, AppFilterBar, AppPageState } from '../../../../components/fluent';
import {
    AlertTriangle,
    Ban,
    CalendarDays,
    Clock,
    Play,
    Power,
} from 'lucide-react';
import { useScheduleTimeline } from '../../hooks/useScheduleJobs';
import {
    JobStatus,
    JobTriggerType,
    ScheduleTargetType,
    ScheduleTimelineConflict,
    ScheduleTimelineInterval,
    ScheduleTimelineItem,
    ScheduleTimelineResponse,
    ScheduleTimelineResourceUtilization,
} from '../../types/schedule.types';
import styles from './ScheduleTimelineView.module.css';

type TimelineMode = 'day' | 'week' | 'month';

interface TimelineViewState {
    mode: TimelineMode;
    date: string;
    timeZone: string;
    bucketMinutes: number;
    status: JobStatus | '';
    handler: string;
    triggerType: JobTriggerType | '';
    enabled: 'all' | 'true' | 'false';
    targetType: ScheduleTargetType | '';
    query: string;
}

interface ScheduleTimelineViewProps {
    onRunJob: (jobId: number) => void;
    onCancelJob: (jobId: number) => void;
    onToggleJob: (jobId: number, enabled: boolean) => void;
    onOpenDetails: (jobId: number) => void;
    actionPending?: boolean;
}

const STORAGE_KEY = 'schedule.timeline.view.v1';
const TIMELINE_LANE_HEIGHT = 96;
const TIMELINE_ROW_VERTICAL_PADDING = 48;
const DAY_BUCKET_MINUTES = 1_440;
const WEEKDAY_LABELS = ['Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб', 'Вс'];
const MONTH_NAMES = [
    'Январь',
    'Февраль',
    'Март',
    'Апрель',
    'Май',
    'Июнь',
    'Июль',
    'Август',
    'Сентябрь',
    'Октябрь',
    'Ноябрь',
    'Декабрь',
];

const defaultState = (): TimelineViewState => ({
    mode: 'day',
    date: toDateInputValue(new Date()),
    timeZone: 'Europe/Moscow',
    bucketMinutes: 60,
    status: '',
    handler: '',
    triggerType: '',
    enabled: 'all',
    targetType: '',
    query: '',
});

export const ScheduleTimelineView: React.FC<ScheduleTimelineViewProps> = ({
    onRunJob,
    onCancelJob,
    onToggleJob,
    onOpenDetails,
    actionPending = false,
}) => {
    const [view, setView] = useState<TimelineViewState>(() => loadView());
    const [selectedIntervalStart, setSelectedIntervalStart] = useState<string | null>(null);
    const [selectedItemId, setSelectedItemId] = useState<string | null>(null);
    const range = useMemo(() => dateRange(view.date, view.mode), [view.date, view.mode]);
    const effectiveBucketMinutes = timelineBucketMinutes(view.mode, view.bucketMinutes);
    const params = useMemo(() => ({
        from: range.from,
        to: range.to,
        timeZone: view.timeZone,
        bucketMinutes: effectiveBucketMinutes,
        status: view.status ? [view.status] : undefined,
        handler: view.handler || undefined,
        triggerType: view.triggerType ? [view.triggerType] : undefined,
        enabled: view.enabled === 'all' ? undefined : view.enabled === 'true',
        targetType: view.targetType ? [view.targetType] : undefined,
        query: view.query || undefined,
    }), [effectiveBucketMinutes, range.from, range.to, view]);
    const { data, isLoading, isError, refetch } = useScheduleTimeline(params);
    const intervals = data?.intervals ?? [];
    const allItems = useMemo(() => data?.groups.flatMap(group => group.items) ?? [], [data]);

    useEffect(() => {
        if (!data || selectedIntervalStart) return;
        const current = data.intervals.find(interval => within(data.now, interval.intervalStart, interval.intervalEnd));
        setSelectedIntervalStart((current ?? data.intervals[0])?.intervalStart ?? null);
    }, [data, selectedIntervalStart]);

    const selectedInterval = intervals.find(interval => interval.intervalStart === selectedIntervalStart) ?? intervals[0] ?? null;
    const selectedItems = selectedInterval
        ? allItems.filter(item => selectedInterval.itemIds.includes(item.itemId))
        : [];
    const selectedItem = allItems.find(item => item.itemId === selectedItemId) ?? selectedItems[0] ?? null;
    const selectedConflicts = selectedInterval && data
        ? data.conflicts.filter(conflict => within(conflict.conflictAt, selectedInterval.intervalStart, selectedInterval.intervalEnd))
        : [];
    const selectedResources = selectedInterval && data
        ? data.resourceUtilization.filter(resource => resource.bucketStart === selectedInterval.intervalStart)
        : [];
    const currentLineLeft = data ? currentLinePosition(data.now, data.windowStart, data.windowEnd) : null;

    const updateView = (patch: Partial<TimelineViewState>) => {
        setView(current => ({ ...current, ...patch }));
        setSelectedIntervalStart(null);
        setSelectedItemId(null);
    };

    const resetFilters = () => {
        updateView({
            status: '',
            handler: '',
            triggerType: '',
            enabled: 'all',
            targetType: '',
            query: '',
        });
    };

    const saveView = () => {
        window.localStorage.setItem(STORAGE_KEY, JSON.stringify(view));
        toast.success('Вид расписания сохранен');
    };

    const runAction = (item: ScheduleTimelineItem, actionId: string) => {
        if (actionId === 'run_now') {
            onRunJob(item.scheduledJobId);
            return;
        }
        if (actionId === 'cancel') {
            onCancelJob(item.scheduledJobId);
            return;
        }
        if (actionId === 'toggle') {
            onToggleJob(item.scheduledJobId, item.enabled);
            return;
        }
        if (actionId === 'details') {
            onOpenDetails(item.scheduledJobId);
        }
    };

    const selectItem = (item: ScheduleTimelineItem) => {
        setSelectedItemId(item.itemId);
        const interval = intervalForItem(item, intervals);
        setSelectedIntervalStart(interval?.intervalStart ?? selectedIntervalStart);
    };

    return (
        <div className={styles.workspace} data-schedule-view="timeline">
            <TimelineToolbar
                view={view}
                handlers={data?.filters.handlers ?? []}
                onChange={updateView}
                onShiftDate={(delta) => updateView({ date: shiftDate(view.date, view.mode, delta) })}
                onToday={() => updateView({ date: toDateInputValue(new Date()) })}
                onResetFilters={resetFilters}
                onSaveView={saveView}
            />

            {!isLoading && !isError && data && data.summary.totalItems > 0 && (
                <MobileTimelineAgenda
                    mode={view.mode}
                    items={allItems}
                    selectedItemId={selectedItemId}
                    interval={selectedInterval}
                    selectedItems={selectedItems}
                    selectedItem={selectedItem}
                    conflicts={selectedConflicts}
                    resources={selectedResources}
                    actionPending={actionPending}
                    onSelectItem={selectItem}
                    onSelectInspectorItem={setSelectedItemId}
                    onAction={runAction}
                />
            )}

            {isLoading ? (
                <AppPageState kind="loading" title="Загружаем ленту расписания…" />
            ) : isError || !data ? (
                <AppPageState
                    kind="error"
                    title="Лента расписания недоступна"
                    description="Повторите загрузку или проверьте соединение с сервером."
                    actionLabel="Повторить"
                    onAction={() => refetch()}
                />
            ) : view.mode === 'day' && data.summary.totalItems === 0 ? (
                <AppPageState
                    kind="empty"
                    title="В выбранном окне нет запусков"
                    description="Измените период или сбросьте фильтры."
                    actionLabel="Сбросить фильтры"
                    onAction={resetFilters}
                />
            ) : view.mode === 'month' ? (
                <div className={`${styles.timelineLayout} ${styles.calendarTimelineLayout}`}>
                    <MonthCalendarView
                        data={data}
                        view={view}
                        intervals={intervals}
                        items={allItems}
                        selectedInterval={selectedInterval}
                        selectedItemId={selectedItemId}
                        onSelectInterval={setSelectedIntervalStart}
                        onSelectItem={selectItem}
                    />

                    <TimelineInspector
                        mode={view.mode}
                        interval={selectedInterval}
                        items={selectedItems}
                        selectedItem={selectedItem}
                        conflicts={selectedConflicts}
                        resources={selectedResources}
                        actionPending={actionPending}
                        onSelectItem={setSelectedItemId}
                        onAction={runAction}
                    />
                </div>
            ) : (
                <div className={`${styles.timelineLayout} ${view.mode === 'week' ? styles.calendarTimelineLayout : ''}`}>
                    <div className={styles.timelineBoard}>
                        <div className={styles.axis}>
                            <div className={styles.axisCorner}>
                                <span>{data.summary.totalItems} запусков</span>
                                <small>{data.summary.conflictCount} конфликтов</small>
                            </div>
                            <div
                                className={styles.axisTicks}
                                style={gridStyle(intervals.length)}
                            >
                                {intervals.map(interval => (
                                    <button
                                        key={interval.intervalStart}
                                        type="button"
                                        className={`${styles.axisTick} ${selectedInterval?.intervalStart === interval.intervalStart ? styles.selectedTick : ''}`}
                                        onClick={() => setSelectedIntervalStart(interval.intervalStart)}
                                    >
                                        <span>{intervalLabel(interval.localStart, view.mode)}</span>
                                        {interval.conflictCount > 0 && <b>{interval.conflictCount}</b>}
                                    </button>
                                ))}
                            </div>
                        </div>
                        <div className={styles.rows}>
                            {data.groups.map(group => (
                                <div
                                    key={group.id}
                                    className={styles.groupRow}
                                    style={{ minHeight: `${TIMELINE_ROW_VERTICAL_PADDING + groupLaneCount(group.items) * TIMELINE_LANE_HEIGHT}px` }}
                                >
                                    <div className={styles.groupLabel}>
                                        <strong>{group.label}</strong>
                                        <span>{group.totalItems} заданий</span>
                                    </div>
                                    <div
                                        className={styles.groupGrid}
                                        style={groupGridStyle(intervals.length, group.items)}
                                    >
                                        {intervals.map(interval => (
                                            <button
                                                key={`${group.id}-${interval.intervalStart}`}
                                                className={`${styles.gridCell} ${styles[`cell_${interval.severity}`] ?? ''}`}
                                                onClick={() => setSelectedIntervalStart(interval.intervalStart)}
                                                aria-label={`Интервал ${interval.localStart}`}
                                                type="button"
                                            />
                                        ))}
                                        {group.items.map(item => (
                                            <TimelineCard
                                                key={item.itemId}
                                                item={item}
                                                intervals={intervals}
                                                selected={selectedItemId === item.itemId}
                                                onSelect={() => selectItem(item)}
                                            />
                                        ))}
                                    </div>
                                </div>
                            ))}
                        </div>
                        {currentLineLeft !== null && (
                            <span
                                className={styles.nowLine}
                                style={{ left: `calc(168px + (100% - 168px) * ${currentLineLeft})` }}
                            >
                                {new Date(data.now).toLocaleTimeString('ru-RU', { hour: '2-digit', minute: '2-digit' })}
                            </span>
                        )}
                    </div>

                    <TimelineInspector
                        mode={view.mode}
                        interval={selectedInterval}
                        items={selectedItems}
                        selectedItem={selectedItem}
                        conflicts={selectedConflicts}
                        resources={selectedResources}
                        actionPending={actionPending}
                        onSelectItem={setSelectedItemId}
                        onAction={runAction}
                    />
                </div>
            )}
        </div>
    );
};

interface TimelineToolbarProps {
    view: TimelineViewState;
    handlers: string[];
    onChange: (patch: Partial<TimelineViewState>) => void;
    onShiftDate: (delta: number) => void;
    onToday: () => void;
    onResetFilters: () => void;
    onSaveView: () => void;
}

const TimelineToolbar: React.FC<TimelineToolbarProps> = ({
    view,
    handlers,
    onChange,
    onShiftDate,
    onToday,
    onResetFilters,
    onSaveView,
}) => {
    const appliedFilters = [
        view.query ? `Поиск: ${view.query}` : null,
        view.status ? `Статус: ${view.status}` : null,
        view.triggerType ? `Триггер: ${view.triggerType}` : null,
        view.enabled !== 'all' ? (view.enabled === 'true' ? 'Только включённые' : 'Только выключенные') : null,
        view.targetType ? `Цель: ${view.targetType}` : null,
        view.handler ? `Обработчик: ${shortName(view.handler)}` : null,
    ].filter((value): value is string => Boolean(value));

    return (
        <div className={styles.toolbarStack} data-schedule-filter="timeline">
            <section
                className={styles.toolbar}
                data-schedule-period-toolbar="true"
                aria-label="Период ленты расписания"
            >
                <TabList
                    selectedValue={view.mode}
                    onTabSelect={(_, data) => onChange({ mode: data.value as TimelineMode })}
                    aria-label="Масштаб ленты"
                >
                    <Tab value="day">День</Tab>
                    <Tab value="week">Неделя</Tab>
                    <Tab value="month">Месяц</Tab>
                </TabList>
                <div className={styles.dateNav}>
                    <Button appearance="secondary" icon={<ChevronLeft20Regular />} aria-label="Предыдущий период" onClick={() => onShiftDate(-1)} />
                    <Button appearance="secondary" onClick={onToday}>Сегодня</Button>
                    <Button appearance="secondary" icon={<ChevronRight20Regular />} aria-label="Следующий период" onClick={() => onShiftDate(1)} />
                    <AppDateField
                        label="Дата периода"
                        value={dateFromInput(view.date)}
                        timezone={view.timeZone}
                        onChange={(date) => date && onChange({ date: toDateInputValue(date) })}
                    />
                </div>
                <Field label="Часовой пояс">
                    <Select value={view.timeZone} onChange={(event) => onChange({ timeZone: event.target.value })}>
                        <option value="Europe/Moscow">Europe/Moscow</option>
                        <option value="UTC">UTC</option>
                        <option value="Europe/Berlin">Europe/Berlin</option>
                    </Select>
                </Field>
                {view.mode === 'day' && (
                    <Field label="Шаг сетки">
                        <Select value={view.bucketMinutes} onChange={(event) => onChange({ bucketMinutes: Number(event.target.value) })}>
                            <option value={15}>15 мин</option>
                            <option value={30}>30 мин</option>
                            <option value={60}>1 час</option>
                            <option value={120}>2 часа</option>
                            <option value={360}>6 часов</option>
                        </Select>
                    </Field>
                )}
                <span className={styles.visuallyHidden} aria-live="polite">
                    Выбран период {view.date}, масштаб {modeLabel(view.mode)}, часовой пояс {view.timeZone}
                </span>
            </section>

            <AppFilterBar
                className={styles.timelineFilters}
                label="Фильтры ленты расписания"
                appliedFilters={appliedFilters.length ? (
                    <div className={styles.appliedFilters} aria-label="Применённые фильтры">
                        {appliedFilters.map((filter) => <Tag key={filter} size="small">{filter}</Tag>)}
                    </div>
                ) : undefined}
                actions={(
                    <>
                        <Button appearance="subtle" icon={<ArrowReset20Regular />} onClick={onResetFilters}>Сбросить</Button>
                        <Menu>
                            <MenuTrigger disableButtonEnhancement>
                                <Button appearance="secondary" icon={<Save20Regular />}>Представления</Button>
                            </MenuTrigger>
                            <MenuPopover>
                                <MenuList>
                                    <MenuItem icon={<Save20Regular />} onClick={onSaveView}>Сохранить текущий вид</MenuItem>
                                    <MenuItem icon={<ArrowReset20Regular />} onClick={onResetFilters}>Вернуть исходный вид</MenuItem>
                                </MenuList>
                            </MenuPopover>
                        </Menu>
                    </>
                )}
            >
                <Field label="Поиск">
                    <SearchBox
                        value={view.query}
                        contentBefore={<Search20Regular />}
                        placeholder="Задача или обработчик"
                        onChange={(_, data) => onChange({ query: data.value })}
                    />
                </Field>
                <Field label="Статус">
                    <Select value={view.status} onChange={(event) => onChange({ status: event.target.value as JobStatus | '' })}>
                        <option value="">Все статусы</option>
                        <option value="PENDING">Ожидание</option>
                        <option value="RUNNING">Выполняется</option>
                        <option value="COMPLETED">Завершено</option>
                        <option value="WARNING">Предупреждение</option>
                        <option value="FAILED">Ошибка</option>
                        <option value="CANCELLED">Отменено</option>
                    </Select>
                </Field>
                <Field label="Тип запуска">
                    <Select value={view.triggerType} onChange={(event) => onChange({ triggerType: event.target.value as JobTriggerType | '' })}>
                        <option value="">Все триггеры</option>
                        <option value="CRON">Расписание</option>
                        <option value="INTERVAL">Интервал</option>
                        <option value="ONE_TIME">Однократно</option>
                        <option value="EVENT">Событие</option>
                    </Select>
                </Field>
                <Accordion collapsible className={styles.advancedFilters}>
                    <AccordionItem value="advanced">
                        <AccordionHeader>Дополнительные фильтры</AccordionHeader>
                        <AccordionPanel>
                            <div className={styles.filterStrip}>
                                <Field label="Активность">
                                    <Select value={view.enabled} onChange={(event) => onChange({ enabled: event.target.value as TimelineViewState['enabled'] })}>
                                        <option value="all">Все задачи</option>
                                        <option value="true">Только включённые</option>
                                        <option value="false">Только выключенные</option>
                                    </Select>
                                </Field>
                                <Field label="Тип цели">
                                    <Select value={view.targetType} onChange={(event) => onChange({ targetType: event.target.value as ScheduleTargetType | '' })}>
                                        <option value="">Все цели</option>
                                        <option value="AGENT">Агенты</option>
                                        <option value="PIPELINE">Пайплайны</option>
                                        <option value="TMS">TMS</option>
                                        <option value="KNOWLEDGE">Знания</option>
                                        <option value="MAINTENANCE">Обслуживание</option>
                                        <option value="INTEGRATION">Интеграции</option>
                                    </Select>
                                </Field>
                                <Field label="Обработчик">
                                    <Select value={view.handler} onChange={(event) => onChange({ handler: event.target.value })}>
                                        <option value="">Все обработчики</option>
                                        {handlers.map((handler) => (
                                            <option key={handler} value={handler}>{shortName(handler)}</option>
                                        ))}
                                    </Select>
                                </Field>
                            </div>
                        </AccordionPanel>
                    </AccordionItem>
                </Accordion>
            </AppFilterBar>
        </div>
    );
};

const MobileTimelineAgenda = ({
    mode,
    items,
    selectedItemId,
    interval,
    selectedItems,
    selectedItem,
    conflicts,
    resources,
    actionPending,
    onSelectItem,
    onSelectInspectorItem,
    onAction,
}: {
    mode: TimelineMode;
    items: ScheduleTimelineItem[];
    selectedItemId: string | null;
    interval: ScheduleTimelineInterval | null;
    selectedItems: ScheduleTimelineItem[];
    selectedItem: ScheduleTimelineItem | null;
    conflicts: ScheduleTimelineConflict[];
    resources: ScheduleTimelineResourceUtilization[];
    actionPending: boolean;
    onSelectItem: (item: ScheduleTimelineItem) => void;
    onSelectInspectorItem: (itemId: string) => void;
    onAction: (item: ScheduleTimelineItem, actionId: string) => void;
}) => (
    <section className={styles.mobileAgenda} aria-labelledby="mobile-agenda-heading">
        <div className={styles.mobileAgendaHeader}>
            <h3 id="mobile-agenda-heading">Повестка запусков</h3>
            <span>{items.length} задач</span>
        </div>
        <div className={styles.mobileAgendaList}>
            {[...items]
                .sort((left, right) => left.scheduledAt.localeCompare(right.scheduledAt))
                .map((item) => (
                    <button
                        key={item.itemId}
                        type="button"
                        className={`${styles.mobileAgendaItem} ${selectedItemId === item.itemId ? styles.mobileAgendaItemSelected : ''}`}
                        onClick={() => onSelectItem(item)}
                    >
                        <span className={styles.mobileAgendaTime}>{timeLabel(item.localStart)}</span>
                        <span className={styles.mobileAgendaCopy}>
                            <strong>{item.name}</strong>
                            <small>{item.triggerLabel} · {item.status}</small>
                        </span>
                    </button>
                ))}
        </div>
        <TimelineInspector
            mode={mode}
            interval={interval}
            items={selectedItems}
            selectedItem={selectedItem}
            conflicts={conflicts}
            resources={resources}
            actionPending={actionPending}
            onSelectItem={onSelectInspectorItem}
            onAction={onAction}
        />
    </section>
);

const TimelineCard: React.FC<{
    item: ScheduleTimelineItem;
    intervals: ScheduleTimelineInterval[];
    selected: boolean;
    onSelect: () => void;
}> = ({ item, intervals, selected, onSelect }) => {
    const placement = cardPlacement(item, intervals);
    return (
        <button
            type="button"
            className={`${styles.card} ${styles[`card_${item.severity}`] ?? ''} ${selected ? styles.selectedCard : ''}`}
            style={{ gridColumn: `${placement.start} / span ${placement.span}`, gridRow: `${2 + (item.laneIndex ?? 0)}` }}
            onClick={onSelect}
            title={`${item.name} ${item.localStart} - ${item.localEnd}`}
        >
            <span className={styles.cardTime}>{timeLabel(item.localStart)}</span>
            <strong>{item.name}</strong>
            <span>{item.triggerLabel}</span>
            {item.executionMode && item.executionMode !== 'AGENT' && (
                <span className={styles.modeBadge}>{executionModeLabel(item.executionMode)}</span>
            )}
            {(item.resourceRequirements?.length ?? 0) > 0 && (
                <span className={styles.cardResources}>
                    {item.resourceRequirements?.map(resource => resource.resourceCode).join(', ')}
                </span>
            )}
            <small>
                <Clock size={12} />
                {formatDuration(item.estimatedDurationMs)}
                {item.durationEstimated ? ' ~' : ''}
            </small>
            {item.warnings.length > 0 && <AlertTriangle className={styles.cardWarning} size={14} />}
        </button>
    );
};

const MonthCalendarView: React.FC<{
    data: ScheduleTimelineResponse;
    view: TimelineViewState;
    intervals: ScheduleTimelineInterval[];
    items: ScheduleTimelineItem[];
    selectedInterval: ScheduleTimelineInterval | null;
    selectedItemId: string | null;
    onSelectInterval: (intervalStart: string) => void;
    onSelectItem: (item: ScheduleTimelineItem) => void;
}> = ({ data, view, intervals, items, selectedInterval, selectedItemId, onSelectInterval, onSelectItem }) => {
    const days = calendarMonthDays(view.date);
    const intervalByDate = new Map(intervals.map(interval => [dateKeyFromLocalStart(interval.localStart), interval]));
    const itemsById = new Map(items.map(item => [item.itemId, item]));
    const selectedDate = selectedInterval ? dateKeyFromLocalStart(selectedInterval.localStart) : null;

    return (
        <div className={styles.monthCalendar}>
            <div className={styles.monthHeader}>
                <div>
                    <span>Календарь</span>
                    <strong>{monthTitle(view.date)}</strong>
                </div>
                <small>{data.summary.totalItems} запусков · {data.summary.conflictCount} конфликтов</small>
            </div>
            <div className={styles.weekdayHeader}>
                {WEEKDAY_LABELS.map(day => (
                    <span key={day}>{day}</span>
                ))}
            </div>
            <div className={styles.monthGrid}>
                {days.map(day => {
                    const dateKey = toDateInputValue(day);
                    const interval = intervalByDate.get(dateKey) ?? null;
                    const dayItems = interval
                        ? interval.itemIds
                            .map(itemId => itemsById.get(itemId))
                            .filter((item): item is ScheduleTimelineItem => Boolean(item))
                        : [];
                    const selected = selectedDate === dateKey;
                    const outside = !sameMonthDate(day, view.date);
                    const today = dateKey === toDateInputValue(new Date());

                    return (
                        <div
                            key={dateKey}
                            className={`${styles.monthDay} ${outside ? styles.monthDayOutside : ''} ${selected ? styles.selectedMonthDay : ''} ${interval ? styles[`cell_${interval.severity}`] ?? '' : ''}`}
                        >
                            <button
                                type="button"
                                className={styles.monthDayHeader}
                                disabled={!interval}
                                aria-label={day.toLocaleDateString('ru-RU', {
                                    weekday: 'long',
                                    day: 'numeric',
                                    month: 'long',
                                    year: 'numeric',
                                })}
                                onClick={() => interval && onSelectInterval(interval.intervalStart)}
                            >
                                <span className={today ? styles.todayMarker : ''}>{day.getDate()}</span>
                                {interval && interval.totalItems > 0 && <em>{interval.totalItems}</em>}
                                {interval && interval.conflictCount > 0 && <b>{interval.conflictCount}</b>}
                            </button>
                            <div className={styles.monthItemList}>
                                {dayItems.slice(0, 3).map(item => (
                                    <button
                                        key={item.itemId}
                                        type="button"
                                        className={`${styles.monthItem} ${styles[`card_${item.severity}`] ?? ''} ${selectedItemId === item.itemId ? styles.selectedMonthItem : ''}`}
                                        onClick={() => onSelectItem(item)}
                                        title={`${item.name} ${item.localStart}`}
                                    >
                                        <span>{timeLabel(item.localStart)}</span>
                                        <strong>{item.name}</strong>
                                    </button>
                                ))}
                                {dayItems.length > 3 && (
                                    <span className={styles.monthMore}>+{dayItems.length - 3}</span>
                                )}
                            </div>
                        </div>
                    );
                })}
            </div>
        </div>
    );
};

const TimelineInspector: React.FC<{
    mode: TimelineMode;
    interval: ScheduleTimelineInterval | null;
    items: ScheduleTimelineItem[];
    selectedItem: ScheduleTimelineItem | null;
    conflicts: ScheduleTimelineConflict[];
    resources: ScheduleTimelineResourceUtilization[];
    actionPending: boolean;
    onSelectItem: (itemId: string) => void;
    onAction: (item: ScheduleTimelineItem, actionId: string) => void;
}> = ({ mode, interval, items, selectedItem, conflicts, resources, actionPending, onSelectItem, onAction }) => (
    <aside className={styles.inspector}>
        <div className={styles.inspectorHeader}>
            <span>{mode === 'day' ? 'Интервал' : 'День'}</span>
            <strong>{interval ? intervalRangeLabel(interval, mode) : 'не выбран'}</strong>
        </div>
        <section className={styles.panelSection}>
            <h3>Запланированные задания ({items.length})</h3>
            <div className={styles.itemList}>
                {items.length === 0 ? (
                    <span className={styles.muted}>Нет запусков в интервале</span>
                ) : items.map(item => (
                    <button
                        key={item.itemId}
                        type="button"
                        className={`${styles.itemRow} ${selectedItem?.itemId === item.itemId ? styles.selectedItemRow : ''}`}
                        onClick={() => onSelectItem(item.itemId)}
                    >
                        <span className={`${styles.dot} ${styles[`dot_${item.severity}`] ?? ''}`} />
                        <span>
                            <strong>{item.name}</strong>
                            <small>{timeLabel(item.localStart)} · {item.triggerLabel}</small>
                        </span>
                        <em>{formatDuration(item.estimatedDurationMs)}</em>
                    </button>
                ))}
            </div>
        </section>
        <section className={styles.panelSection}>
            <h3>Перекрытия и конфликты</h3>
            {conflicts.length === 0 ? (
                <span className={styles.muted}>Конфликтов нет</span>
            ) : (
                <div className={styles.conflictList}>
                    {conflicts.map(conflict => (
                        <div key={conflict.id} className={styles.conflictItem}>
                            <AlertTriangle size={15} />
                            <span>
                                <strong>{conflictReasonLabel(conflict.conflictType ?? conflict.reason)}</strong>
                                <small>{conflict.scheduleNames.join(' / ')}</small>
                                {conflict.humanRecommendation && (
                                    <small>{conflict.humanRecommendation}</small>
                                )}
                            </span>
                        </div>
                    ))}
                </div>
            )}
        </section>
        <section className={styles.panelSection}>
            <h3>Конфликтующие ресурсы</h3>
            {resources.length === 0 ? (
                <span className={styles.muted}>Нет активной загрузки ресурсов</span>
            ) : resources.map(resource => (
                <div key={resource.id} className={styles.resourceRow}>
                    <div>
                        <strong>{resource.name}</strong>
                        <small>
                            {resource.usedUnits ?? resource.activeItems}/{resource.capacity} · {resource.utilizationPercent ?? 0}% · {resource.estimated ? 'оценка' : 'факт'}
                        </small>
                    </div>
                    <div className={styles.resourceBar}>
                        <span
                            className={styles[`resource_${resource.severity}`] ?? ''}
                            style={{ width: `${Math.min(100, resource.utilizationPercent ?? 0)}%` }}
                        />
                    </div>
                </div>
            ))}
        </section>
        {selectedItem && (
            <section className={styles.panelSection}>
                <h3>Следующий запуск</h3>
                <div className={styles.selectedBox}>
                    <strong>{selectedItem.name}</strong>
                    <span>{selectedItem.localStart}</span>
                    <span>Mode: {executionModeLabel(selectedItem.executionMode)}</span>
                    <small>{selectedItem.handlerClass ? shortName(selectedItem.handlerClass) : '-'}</small>
                </div>
                <div className={styles.actionGrid}>
                    {selectedItem.actions.map(action => (
                        <button
                            key={action.id}
                            type="button"
                            className={styles.actionButton}
                            disabled={actionPending || !action.enabled}
                            title={action.reason ?? action.label}
                            onClick={() => onAction(selectedItem, action.id)}
                        >
                            {actionIcon(action.id, selectedItem.enabled)}
                            {action.label}
                        </button>
                    ))}
                </div>
            </section>
        )}
    </aside>
);

const loadView = (): TimelineViewState => {
    if (typeof window === 'undefined') return defaultState();
    try {
        const saved = window.localStorage.getItem(STORAGE_KEY);
        return saved ? { ...defaultState(), ...JSON.parse(saved) } : defaultState();
    } catch {
        return defaultState();
    }
};

const timelineBucketMinutes = (mode: TimelineMode, bucketMinutes: number) =>
    mode === 'day' ? bucketMinutes : DAY_BUCKET_MINUTES;

const dateRange = (date: string, mode: TimelineMode) => {
    const selected = new Date(`${date}T00:00:00`);
    const start = new Date(selected);

    if (mode === 'week') {
        start.setDate(selected.getDate() - mondayOffset(selected));
    }

    if (mode === 'month') {
        start.setDate(1);
    }

    start.setHours(0, 0, 0, 0);
    const end = new Date(start);

    if (mode === 'month') {
        end.setMonth(start.getMonth() + 1, 1);
    } else {
        end.setDate(start.getDate() + (mode === 'week' ? 7 : 1));
    }

    return { from: start.toISOString(), to: end.toISOString() };
};

const shiftDate = (date: string, mode: TimelineMode, delta: number) => {
    const current = new Date(`${date}T00:00:00`);
    if (mode === 'month') {
        current.setDate(1);
        current.setMonth(current.getMonth() + delta);
    } else {
        current.setDate(current.getDate() + delta * (mode === 'week' ? 7 : 1));
    }
    return toDateInputValue(current);
};

const toDateInputValue = (date: Date) => {
    const year = date.getFullYear();
    const month = String(date.getMonth() + 1).padStart(2, '0');
    const day = String(date.getDate()).padStart(2, '0');
    return `${year}-${month}-${day}`;
};

const modeLabel = (mode: TimelineMode) => {
    if (mode === 'week') return 'Неделя';
    if (mode === 'month') return 'Месяц';
    return 'День';
};

const mondayOffset = (date: Date) => (date.getDay() + 6) % 7;

const dateKeyFromLocalStart = (value: string) => value.slice(0, 10);

const dateFromInput = (value: string) => new Date(`${value}T00:00:00`);

const sameMonthDate = (date: Date, selectedDate: string) => {
    const selected = dateFromInput(selectedDate);
    return date.getFullYear() === selected.getFullYear() && date.getMonth() === selected.getMonth();
};

const calendarMonthDays = (selectedDate: string) => {
    const selected = dateFromInput(selectedDate);
    const first = new Date(selected.getFullYear(), selected.getMonth(), 1);
    const gridStart = new Date(first);
    gridStart.setDate(first.getDate() - mondayOffset(first));
    const last = new Date(selected.getFullYear(), selected.getMonth() + 1, 0);
    const gridEnd = new Date(last);
    gridEnd.setDate(last.getDate() + (6 - mondayOffset(last)));

    const days: Date[] = [];
    const cursor = new Date(gridStart);
    while (cursor <= gridEnd) {
        days.push(new Date(cursor));
        cursor.setDate(cursor.getDate() + 1);
    }
    return days;
};

const monthTitle = (selectedDate: string) => {
    const date = dateFromInput(selectedDate);
    return `${MONTH_NAMES[date.getMonth()]} ${date.getFullYear()}`;
};

const shortDateLabel = (value: string) => {
    const dateKey = dateKeyFromLocalStart(value);
    const date = dateFromInput(dateKey);
    const weekday = WEEKDAY_LABELS[mondayOffset(date)];
    return `${weekday}, ${dateKey.slice(8, 10)}.${dateKey.slice(5, 7)}`;
};

const intervalLabel = (value: string, mode: TimelineMode) =>
    mode === 'day' ? timeLabel(value) : shortDateLabel(value);

const intervalRangeLabel = (interval: ScheduleTimelineInterval, mode: TimelineMode) =>
    mode === 'day'
        ? `${timeLabel(interval.localStart)} - ${timeLabel(interval.localEnd)}`
        : shortDateLabel(interval.localStart);

const within = (value: string, start: string, end: string) => {
    const time = new Date(value).getTime();
    return time >= new Date(start).getTime() && time < new Date(end).getTime();
};

const intervalForItem = (item: ScheduleTimelineItem, intervals: ScheduleTimelineInterval[]) =>
    intervals.find(interval => within(item.scheduledAt, interval.intervalStart, interval.intervalEnd));

const currentLinePosition = (now: string, start: string, end: string) => {
    const nowMs = new Date(now).getTime();
    const startMs = new Date(start).getTime();
    const endMs = new Date(end).getTime();
    if (nowMs < startMs || nowMs > endMs) return null;
    return (nowMs - startMs) / Math.max(1, endMs - startMs);
};

const cardPlacement = (item: ScheduleTimelineItem, intervals: ScheduleTimelineInterval[]) => {
    const start = intervalForItem(item, intervals);
    const startIndex = Math.max(0, intervals.findIndex(interval => interval.intervalStart === start?.intervalStart));
    const bucketMs = intervals[0] ? new Date(intervals[0].intervalEnd).getTime() - new Date(intervals[0].intervalStart).getTime() : 60 * 60 * 1000;
    const itemMs = new Date(item.estimatedEndAt).getTime() - new Date(item.scheduledAt).getTime();
    const computedSpan = Math.max(1, Math.ceil(itemMs / Math.max(1, bucketMs)));
    const remainingColumns = Math.max(1, intervals.length - startIndex);
    return {
        start: startIndex + 1,
        span: Math.min(remainingColumns, computedSpan),
    };
};

const gridStyle = (columns: number) => ({
    gridTemplateColumns: `repeat(${Math.max(1, columns)}, minmax(88px, 1fr))`,
}) as React.CSSProperties;

const groupLaneCount = (items: ScheduleTimelineItem[]) =>
    Math.max(1, ...items.map(item => item.laneCount ?? 1));

const groupGridStyle = (columns: number, items: ScheduleTimelineItem[]) => ({
    ...gridStyle(columns),
    gridTemplateRows: `24px repeat(${groupLaneCount(items)}, ${TIMELINE_LANE_HEIGHT}px) 24px`,
    minHeight: `${TIMELINE_ROW_VERTICAL_PADDING + groupLaneCount(items) * TIMELINE_LANE_HEIGHT}px`,
}) as React.CSSProperties;

const timeLabel = (value: string) => value.slice(11, 16);

const executionModeLabel = (mode: string | null | undefined) => mode || 'AGENT';

const formatDuration = (valueMs: number) => {
    if (valueMs < 60_000) return `${Math.round(valueMs / 1000)} сек`;
    if (valueMs < 3_600_000) return `${Math.round(valueMs / 60_000)} мин`;
    return `${Math.round(valueMs / 3_600_000)} ч`;
};

const shortName = (className: string) => className.split('.').pop() || className;

const conflictReasonLabel = (reason: string) => {
    if (reason === 'HANDLER_OVERLAP') return 'Пересечение по обработчику';
    if (reason === 'TARGET_OVERLAP') return 'Пересечение по целевому объекту';
    if (reason === 'RUNNING_OVERLAP') return 'Пересечение с выполняющимся запуском';
    if (reason === 'HANDLER_LOAD') return 'Превышена загрузка обработчика';
    if (reason === 'RESOURCE_OVERLOAD') return 'Конфликт ресурсов';
    if (reason === 'RESOURCE_CAPACITY') return 'Превышена емкость ресурса';
    if (reason === 'RESOURCE_EXCLUSIVE') return 'Эксклюзивный ресурс занят';
    if (reason === 'RESOURCE_SATURATION') return 'Ресурс близок к насыщению';
    return reason;
};

const actionIcon = (actionId: string, enabled: boolean) => {
    if (actionId === 'run_now') return <Play size={14} />;
    if (actionId === 'cancel') return <Ban size={14} />;
    if (actionId === 'toggle') return <Power size={14} data-enabled={enabled} />;
    return <CalendarDays size={14} />;
};
