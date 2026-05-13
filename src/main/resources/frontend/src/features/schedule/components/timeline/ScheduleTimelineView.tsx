import React, { useEffect, useMemo, useState } from 'react';
import {
    AlertTriangle,
    Ban,
    CalendarDays,
    ChevronLeft,
    ChevronRight,
    Clock,
    Filter,
    Loader2,
    Play,
    Power,
    RotateCcw,
    Save,
    Search,
} from 'lucide-react';
import { useScheduleTimeline } from '../../hooks/useScheduleJobs';
import {
    JobStatus,
    JobTriggerType,
    ScheduleTargetType,
    ScheduleTimelineConflict,
    ScheduleTimelineInterval,
    ScheduleTimelineItem,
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
    const params = useMemo(() => ({
        from: range.from,
        to: range.to,
        timeZone: view.timeZone,
        bucketMinutes: view.bucketMinutes,
        status: view.status ? [view.status] : undefined,
        handler: view.handler || undefined,
        triggerType: view.triggerType ? [view.triggerType] : undefined,
        enabled: view.enabled === 'all' ? undefined : view.enabled === 'true',
        targetType: view.targetType ? [view.targetType] : undefined,
        query: view.query || undefined,
    }), [range.from, range.to, view]);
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

    return (
        <div className={styles.workspace}>
            <TimelineToolbar
                view={view}
                handlers={data?.filters.handlers ?? []}
                onChange={updateView}
                onShiftDate={(delta) => updateView({ date: shiftDate(view.date, view.mode, delta) })}
                onToday={() => updateView({ date: toDateInputValue(new Date()) })}
                onResetFilters={resetFilters}
                onSaveView={saveView}
            />

            {isLoading ? (
                <div className={styles.state}>
                    <Loader2 className={styles.spinner} size={28} />
                    <span>Загрузка ленты расписания...</span>
                </div>
            ) : isError || !data ? (
                <div className={styles.state}>
                    <AlertTriangle size={30} />
                    <span>Лента расписания недоступна</span>
                    <button className={styles.secondaryButton} onClick={() => refetch()}>
                        <RotateCcw size={15} />
                        Повторить
                    </button>
                </div>
            ) : data.summary.totalItems === 0 ? (
                <div className={styles.state}>
                    <CalendarDays size={34} />
                    <span>В выбранном окне нет запланированных запусков</span>
                </div>
            ) : (
                <div className={styles.timelineLayout}>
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
                                        <span>{timeLabel(interval.localStart)}</span>
                                        {interval.conflictCount > 0 && <b>{interval.conflictCount}</b>}
                                    </button>
                                ))}
                            </div>
                        </div>
                        <div className={styles.rows}>
                            {data.groups.map(group => (
                                <div key={group.id} className={styles.groupRow}>
                                    <div className={styles.groupLabel}>
                                        <strong>{group.label}</strong>
                                        <span>{group.totalItems} заданий</span>
                                    </div>
                                    <div
                                        className={styles.groupGrid}
                                        style={gridStyle(intervals.length)}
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
                                                onSelect={() => {
                                                    setSelectedItemId(item.itemId);
                                                    const interval = intervalForItem(item, intervals);
                                                    setSelectedIntervalStart(interval?.intervalStart ?? selectedIntervalStart);
                                                }}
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
}) => (
    <div className={styles.toolbar}>
        <div className={styles.modeTabs}>
            {(['day', 'week', 'month'] as TimelineMode[]).map(mode => (
                <button
                    key={mode}
                    type="button"
                    className={`${styles.modeButton} ${view.mode === mode ? styles.activeMode : ''}`}
                    onClick={() => onChange({ mode })}
                >
                    {modeLabel(mode)}
                </button>
            ))}
        </div>
        <div className={styles.dateNav}>
            <button type="button" className={styles.iconButton} onClick={() => onShiftDate(-1)} title="Назад">
                <ChevronLeft size={16} />
            </button>
            <button type="button" className={styles.secondaryButton} onClick={onToday}>Сегодня</button>
            <button type="button" className={styles.iconButton} onClick={() => onShiftDate(1)} title="Вперед">
                <ChevronRight size={16} />
            </button>
            <input
                type="date"
                className={styles.dateInput}
                value={view.date}
                onChange={(event) => onChange({ date: event.target.value })}
            />
        </div>
        <select className={styles.select} value={view.timeZone} onChange={(event) => onChange({ timeZone: event.target.value })}>
            <option value="Europe/Moscow">Europe/Moscow</option>
            <option value="UTC">UTC</option>
            <option value="Europe/Berlin">Europe/Berlin</option>
        </select>
        <select className={styles.select} value={view.bucketMinutes} onChange={(event) => onChange({ bucketMinutes: Number(event.target.value) })}>
            <option value={15}>15 мин</option>
            <option value={30}>30 мин</option>
            <option value={60}>1 час</option>
            <option value={120}>2 часа</option>
            <option value={360}>6 часов</option>
        </select>
        <div className={styles.filterStrip}>
            <Filter size={15} />
            <select className={styles.select} value={view.status} onChange={(event) => onChange({ status: event.target.value as JobStatus | '' })}>
                <option value="">Все статусы</option>
                <option value="PENDING">Ожидание</option>
                <option value="RUNNING">Выполняется</option>
                <option value="COMPLETED">Завершено</option>
                <option value="WARNING">Предупреждение</option>
                <option value="FAILED">Ошибка</option>
                <option value="CANCELLED">Отменено</option>
            </select>
            <select className={styles.select} value={view.triggerType} onChange={(event) => onChange({ triggerType: event.target.value as JobTriggerType | '' })}>
                <option value="">Все триггеры</option>
                <option value="CRON">CRON</option>
                <option value="INTERVAL">Интервал</option>
                <option value="ONE_TIME">Однократно</option>
            </select>
            <select className={styles.select} value={view.enabled} onChange={(event) => onChange({ enabled: event.target.value as TimelineViewState['enabled'] })}>
                <option value="all">Включено: все</option>
                <option value="true">Только включенные</option>
                <option value="false">Только выключенные</option>
            </select>
            <select className={styles.select} value={view.targetType} onChange={(event) => onChange({ targetType: event.target.value as ScheduleTargetType | '' })}>
                <option value="">Все цели</option>
                <option value="AGENT">Агенты</option>
                <option value="PIPELINE">Пайплайны</option>
            </select>
            <select className={styles.select} value={view.handler} onChange={(event) => onChange({ handler: event.target.value })}>
                <option value="">Все обработчики</option>
                {handlers.map(handler => (
                    <option key={handler} value={handler}>{shortName(handler)}</option>
                ))}
            </select>
            <div className={styles.search}>
                <Search size={14} />
                <input
                    value={view.query}
                    onChange={(event) => onChange({ query: event.target.value })}
                    placeholder="Поиск..."
                />
            </div>
        </div>
        <button type="button" className={styles.secondaryButton} onClick={onResetFilters}>
            <RotateCcw size={15} />
            Сбросить
        </button>
        <button type="button" className={styles.secondaryButton} onClick={onSaveView}>
            <Save size={15} />
            Сохранить вид
        </button>
    </div>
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
            style={{ gridColumn: `${placement.start} / span ${placement.span}` }}
            onClick={onSelect}
            title={`${item.name} ${item.localStart} - ${item.localEnd}`}
        >
            <span className={styles.cardTime}>{timeLabel(item.localStart)}</span>
            <strong>{item.name}</strong>
            <span>{item.triggerLabel}</span>
            <small>
                <Clock size={12} />
                {formatDuration(item.estimatedDurationMs)}
                {item.durationEstimated ? ' ~' : ''}
            </small>
            {item.warnings.length > 0 && <AlertTriangle className={styles.cardWarning} size={14} />}
        </button>
    );
};

const TimelineInspector: React.FC<{
    interval: ScheduleTimelineInterval | null;
    items: ScheduleTimelineItem[];
    selectedItem: ScheduleTimelineItem | null;
    conflicts: ScheduleTimelineConflict[];
    resources: ScheduleTimelineResourceUtilization[];
    actionPending: boolean;
    onSelectItem: (itemId: string) => void;
    onAction: (item: ScheduleTimelineItem, actionId: string) => void;
}> = ({ interval, items, selectedItem, conflicts, resources, actionPending, onSelectItem, onAction }) => (
    <aside className={styles.inspector}>
        <div className={styles.inspectorHeader}>
            <span>Интервал</span>
            <strong>{interval ? `${timeLabel(interval.localStart)} - ${timeLabel(interval.localEnd)}` : 'не выбран'}</strong>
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
                                <strong>{conflictReasonLabel(conflict.reason)}</strong>
                                <small>{conflict.scheduleNames.join(' / ')}</small>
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
                        <small>{resource.activeItems}/{resource.capacity} · {resource.estimated ? 'оценка' : 'факт'}</small>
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

const dateRange = (date: string, mode: TimelineMode) => {
    const start = new Date(`${date}T00:00:00`);
    const end = new Date(start);
    end.setDate(start.getDate() + (mode === 'month' ? 30 : mode === 'week' ? 7 : 1));
    return { from: start.toISOString(), to: end.toISOString() };
};

const shiftDate = (date: string, mode: TimelineMode, delta: number) => {
    const current = new Date(`${date}T00:00:00`);
    current.setDate(current.getDate() + delta * (mode === 'month' ? 30 : mode === 'week' ? 7 : 1));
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

const timeLabel = (value: string) => value.slice(11, 16);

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
    return reason;
};

const actionIcon = (actionId: string, enabled: boolean) => {
    if (actionId === 'run_now') return <Play size={14} />;
    if (actionId === 'cancel') return <Ban size={14} />;
    if (actionId === 'toggle') return <Power size={14} data-enabled={enabled} />;
    return <CalendarDays size={14} />;
};
