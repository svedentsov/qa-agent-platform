import { useMemo } from 'react';
import {
    Button,
    Field,
    Menu,
    MenuItem,
    MenuList,
    MenuPopover,
    MenuTrigger,
    Select,
    tokens,
} from '@fluentui/react-components';
import { MoreHorizontal20Regular } from '@fluentui/react-icons';
import {
    Bar,
    BarChart,
    CartesianGrid,
    Cell,
    Line,
    LineChart,
    Pie,
    PieChart,
    ResponsiveContainer,
    Tooltip,
    XAxis,
    YAxis,
} from 'recharts';
import {
    AppDataGrid,
    AppPageState,
    AppStatusBadge,
    type AppDataGridColumn,
} from '../../../components/fluent';
import type {
    DashboardKpi,
    JobStatus,
    ScheduleDashboardRow,
    ScheduleReliabilityLoadDashboardResponse,
} from '../types/schedule.types';
import {
    formatScheduleBucket,
    formatScheduleDateTime,
    formatScheduleDuration,
    formatScheduleMoney,
    formatScheduleNumber,
    formatSchedulePercent,
    formatScheduleRelativeTime,
    scheduleStatusLabels,
    scheduleWindowOptions,
    shortScheduleClassName,
} from './scheduleViewModel';
import styles from '../pages/SchedulePage.module.css';

export interface ScheduleReliabilityViewProps {
    dashboard?: ScheduleReliabilityLoadDashboardResponse;
    isLoading: boolean;
    isError: boolean;
    window: string;
    actionPending: boolean;
    onWindowChange: (value: string) => void;
    onOpenDetails: (scheduledJobId: number) => void;
    onOpenFailures: (jobName: string) => void;
    onOpenTimeline: () => void;
    onRunJob: (scheduledJobId: number) => void;
    onCancelJob: (scheduledJobId: number) => void;
}

const kpiLabels: Record<string, string> = {
    successRate: 'Успешность',
    failedRuns: 'Неудачные запуски',
    averageDuration: 'Средняя длит.',
    p95Duration: 'p95 длит.',
    retryRate: 'Повторные попытки',
    timeoutRate: 'Таймауты',
    queueDelay: 'Задержка в очереди',
    missedRuns: 'Пропущенные',
    runCost: 'Стоимость',
};

const chartColors = {
    success: tokens.colorPaletteGreenForeground1,
    failed: tokens.colorPaletteRedForeground1,
    missed: tokens.colorNeutralForeground3,
    primary: tokens.colorBrandForeground1,
    secondary: tokens.colorBrandForeground2,
    orange: tokens.colorPaletteMarigoldForeground2,
    warning: tokens.colorPaletteMarigoldForeground1,
};

const formatKpiValue = (kpi: DashboardKpi) => {
    if (kpi.value === null || kpi.dataQuality === 'no_data') return 'нет данных';
    if (kpi.unit === '%') return `${formatScheduleNumber(kpi.value)}%`;
    if (kpi.unit === 'ms') return formatScheduleDuration(kpi.value);
    if (kpi.unit === 'currency') return formatScheduleMoney(kpi.value);
    return formatScheduleNumber(kpi.value);
};

const formatDelta = (delta: number | null, unit: string) => {
    if (delta === null || Math.abs(delta) < 0.001) return 'без изменений';
    const sign = delta > 0 ? '+' : '';
    if (unit === '%') return `${sign}${formatScheduleNumber(delta)}%`;
    if (unit === 'ms') return `${sign}${formatScheduleDuration(delta)}`;
    if (unit === 'currency') return `${sign}${formatScheduleMoney(delta)}`;
    return `${sign}${formatScheduleNumber(delta)}`;
};

const KpiTile = ({ kpi }: { kpi: DashboardKpi }) => {
    const title = kpiLabels[kpi.id] ?? kpi.title;
    return (
        <div className={`${styles.kpiTile} ${styles[`kpi_${kpi.severity}`] ?? ''}`} title={kpi.hint ?? title}>
            <div className={styles.kpiHeader}>{title}</div>
            <div className={styles.kpiValue}>{formatKpiValue(kpi)}</div>
            <div className={`${styles.kpiDelta} ${styles[kpi.direction] ?? ''}`}>{formatDelta(kpi.delta, kpi.unit)}</div>
        </div>
    );
};

const ChartEmpty = () => <div className={styles.chartEmpty}>Нет данных за выбранный период</div>;

const RetryLegend = ({ items }: { items: Array<{ name: string; value: number; percent: number | null }> }) => (
    <div className={styles.retryLegend}>
        {items.map((item, index) => (
            <div key={item.name} className={styles.retryLegendItem}>
                <span
                    className={styles.retryLegendSwatch}
                    style={{ backgroundColor: [chartColors.primary, '#60a5fa', chartColors.orange, chartColors.failed][index] }}
                />
                <span>{item.name}</span>
                <strong>{formatSchedulePercent(item.percent)} ({item.value})</strong>
            </div>
        ))}
    </div>
);

interface DiagnosticItem {
    id: string;
    label: string;
    value: string;
    severity: string;
}

const DiagnosticList = ({ title, items }: { title: string; items: DiagnosticItem[] }) => (
    <section className={styles.diagnosticPanel}>
        <div className={styles.panelHeading}><h3>{title}</h3></div>
        {items.length === 0 ? (
            <div className={styles.compactEmpty}>Нет данных</div>
        ) : (
            <div className={styles.diagnosticList}>
                {items.slice(0, 5).map((item) => (
                    <div key={item.id} className={styles.diagnosticItem}>
                        <span className={`${styles.severityDot} ${styles[`severity_${item.severity}`] ?? ''}`} />
                        <div>
                            <div className={styles.diagnosticLabel}>{item.label}</div>
                            <div className={styles.diagnosticValue}>{item.value}</div>
                        </div>
                    </div>
                ))}
            </div>
        )}
    </section>
);

const reliabilityTone = (row: ScheduleDashboardRow) => {
    if (row.reliability === null) return 'neutral' as const;
    if (row.reliability < 80) return 'danger' as const;
    if (row.reliability < 95) return 'warning' as const;
    return 'success' as const;
};

const statusTone = (status: string | null) => {
    if (status === 'COMPLETED') return 'success' as const;
    if (status === 'FAILED' || status === 'CANCELLED') return 'danger' as const;
    if (status === 'WARNING') return 'warning' as const;
    if (status === 'RUNNING') return 'brand' as const;
    return 'neutral' as const;
};

const TrendSparkline = ({ values }: { values: number[] }) => {
    if (!values.length) return <span className={styles.sparklineEmpty}>—</span>;

    const width = 72;
    const height = 26;
    const normalized = values.map((value) => Math.max(0, Math.min(100, value)));
    const points = normalized.map((value, index) => {
        const x = normalized.length === 1 ? width / 2 : (index / (normalized.length - 1)) * width;
        const y = height - (value / 100) * height;
        return `${x.toFixed(1)},${y.toFixed(1)}`;
    }).join(' ');
    const last = normalized[normalized.length - 1];

    return (
        <svg className={styles.sparkline} viewBox={`0 0 ${width} ${height}`} role="img" aria-label={`Тренд надёжности ${formatSchedulePercent(last)}`}>
            <polyline points={points} fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
        </svg>
    );
};

const RowActions = ({
    row,
    disabled,
    onOpenDetails,
    onOpenFailures,
    onOpenTimeline,
    onRunJob,
    onCancelJob,
}: {
    row: ScheduleDashboardRow;
    disabled: boolean;
    onOpenDetails: (scheduledJobId: number) => void;
    onOpenFailures: (jobName: string) => void;
    onOpenTimeline: () => void;
    onRunJob: (scheduledJobId: number) => void;
    onCancelJob: (scheduledJobId: number) => void;
}) => {
    const isRunning = row.status === 'RUNNING';
    return (
        <Menu>
            <MenuTrigger disableButtonEnhancement>
                <Button
                    appearance="subtle"
                    icon={<MoreHorizontal20Regular />}
                    aria-label={`Действия для расписания ${row.name}`}
                />
            </MenuTrigger>
            <MenuPopover>
                <MenuList>
                    <MenuItem onClick={() => onOpenDetails(row.scheduledJobId)}>Открыть детали</MenuItem>
                    <MenuItem onClick={() => onOpenFailures(row.name)}>Открыть сбои</MenuItem>
                    <MenuItem onClick={onOpenTimeline}>Открыть ленту</MenuItem>
                    <MenuItem disabled={disabled || !row.enabled || isRunning} onClick={() => onRunJob(row.scheduledJobId)}>
                        Запустить сейчас
                    </MenuItem>
                    <MenuItem disabled={disabled || !isRunning} onClick={() => onCancelJob(row.scheduledJobId)}>
                        Отменить
                    </MenuItem>
                </MenuList>
            </MenuPopover>
        </Menu>
    );
};

export const ScheduleReliabilityView = ({
    dashboard,
    isLoading,
    isError,
    window,
    actionPending,
    onWindowChange,
    onOpenDetails,
    onOpenFailures,
    onOpenTimeline,
    onRunJob,
    onCancelJob,
}: ScheduleReliabilityViewProps) => {
    const columns = useMemo<AppDataGridColumn<ScheduleDashboardRow>[]>(() => [
        {
            columnId: 'schedule',
            label: 'Расписание',
            minWidth: 230,
            compare: (left, right) => left.name.localeCompare(right.name, 'ru'),
            renderCell: (row) => <span className={styles.jobName}>{row.name}</span>,
        },
        {
            columnId: 'status',
            label: 'Статус',
            minWidth: 135,
            renderCell: (row) => (
                <AppStatusBadge tone={statusTone(row.status)}>
                    {row.status ? scheduleStatusLabels[row.status as JobStatus] ?? row.status : 'Не указан'}
                </AppStatusBadge>
            ),
        },
        {
            columnId: 'owner',
            label: 'Владелец',
            minWidth: 140,
            renderCell: (row) => row.ownerTeam ?? '—',
        },
        {
            columnId: 'lastFailureType',
            label: 'Последний тип сбоя',
            minWidth: 165,
            renderCell: (row) => row.lastFailureType ?? '—',
        },
        {
            columnId: 'handler',
            label: 'Обработчик',
            minWidth: 150,
            renderCell: (row) => <span title={row.handlerClass}>{shortScheduleClassName(row.handlerClass)}</span>,
        },
        {
            columnId: 'reliability',
            label: 'Надёжность',
            minWidth: 125,
            compare: (left, right) => (left.reliability ?? -1) - (right.reliability ?? -1),
            renderCell: (row) => <AppStatusBadge tone={reliabilityTone(row)}>{formatSchedulePercent(row.reliability)}</AppStatusBadge>,
        },
        {
            columnId: 'failed',
            label: 'Сбои',
            minWidth: 90,
            compare: (left, right) => left.failedRuns - right.failedRuns,
            renderCell: (row) => <span className={styles.metricCell}>{row.failedRuns}</span>,
        },
        {
            columnId: 'lastError',
            label: 'Последняя ошибка',
            minWidth: 220,
            renderCell: (row) => <span title={row.lastError ?? undefined}>{row.lastError ?? '—'}</span>,
        },
        {
            columnId: 'averageDuration',
            label: 'Средняя длительность',
            minWidth: 170,
            renderCell: (row) => formatScheduleDuration(row.averageDurationMs),
        },
        {
            columnId: 'p95Duration',
            label: 'Длительность p95',
            minWidth: 150,
            renderCell: (row) => formatScheduleDuration(row.p95DurationMs),
        },
        {
            columnId: 'nextRunRelative',
            label: 'До запуска',
            minWidth: 120,
            renderCell: (row) => row.nextExecutionAt ? formatScheduleRelativeTime(row.nextExecutionAt) : '—',
        },
        {
            columnId: 'nextRunAt',
            label: 'Следующий запуск',
            minWidth: 175,
            renderCell: (row) => row.nextExecutionAt ? formatScheduleDateTime(row.nextExecutionAt) : '—',
        },
        {
            columnId: 'cost',
            label: 'Общая стоимость',
            minWidth: 140,
            compare: (left, right) => (left.cost ?? -1) - (right.cost ?? -1),
            renderCell: (row) => <span className={styles.metricCell}>{formatScheduleMoney(row.cost)}</span>,
        },
        {
            columnId: 'costPerSuccess',
            label: 'Стоимость успешного запуска',
            minWidth: 210,
            renderCell: (row) => formatScheduleMoney(row.costPerSuccessfulRun),
        },
        {
            columnId: 'trend',
            label: 'Тренд',
            minWidth: 100,
            renderCell: (row) => <TrendSparkline values={row.trend} />,
        },
        {
            columnId: 'actions',
            label: 'Действия',
            minWidth: 82,
            renderCell: (row) => (
                <RowActions
                    row={row}
                    disabled={actionPending}
                    onOpenDetails={onOpenDetails}
                    onOpenFailures={onOpenFailures}
                    onOpenTimeline={onOpenTimeline}
                    onRunJob={onRunJob}
                    onCancelJob={onCancelJob}
                />
            ),
        },
    ], [actionPending, onCancelJob, onOpenDetails, onOpenFailures, onOpenTimeline, onRunJob]);

    if (isLoading) return <AppPageState kind="loading" title="Загружаем метрики надёжности…" />;
    if (isError || !dashboard) {
        return <AppPageState kind="error" title="Метрики недоступны" description="Проверьте серверный раздел метрик надёжности расписаний." />;
    }

    const runsData = dashboard.runsOverTime.map((point) => ({
        id: point.bucketStart,
        time: formatScheduleBucket(point.bucketStart),
        successful: point.successfulRuns,
        failed: point.failedRuns,
        missed: point.missedRuns,
    }));
    const durationData = dashboard.durationTrend.map((point) => ({
        id: point.bucketStart,
        time: formatScheduleBucket(point.bucketStart),
        average: point.averageDurationMs === null ? null : point.averageDurationMs / 60_000,
        p95: point.p95DurationMs === null ? null : point.p95DurationMs / 60_000,
    }));
    const retryData = dashboard.retryDistribution.map((bucket) => ({
        name: bucket.label,
        value: bucket.runs,
        percent: bucket.percent,
    }));
    const forecastData = dashboard.loadForecast.map((point) => ({
        id: point.bucketStart,
        time: formatScheduleBucket(point.bucketStart),
        actual: point.actualRuns,
        forecast: point.forecastRuns,
    }));

    return (
        <div className={styles.dashboard} data-schedule-view="reliability">
            <div className={styles.dashboardToolbar} data-schedule-filter="reliability">
                <div>
                    <h2 className={styles.dashboardTitle}>Расписания: надежность и нагрузка</h2>
                    <span className={styles.dashboardMeta}>
                        {formatScheduleDateTime(dashboard.windowStart)} — {formatScheduleDateTime(dashboard.windowEnd)} · обновлено {formatScheduleDateTime(dashboard.generatedAt)}
                    </span>
                </div>
                <Field label="Период">
                    <Select value={window} onChange={(event) => onWindowChange(event.target.value)}>
                        {scheduleWindowOptions.map((option) => (
                            <option key={option.value} value={option.value}>{option.label}</option>
                        ))}
                    </Select>
                </Field>
            </div>

            <div className={styles.kpiGrid}>
                {dashboard.kpis.map((kpi) => <KpiTile key={kpi.id} kpi={kpi} />)}
            </div>

            <div className={styles.reliabilityWorkspace}>
                <div className={styles.reliabilityMain}>
                    <div className={styles.dashboardGrid}>
                        <section className={styles.chartPanel}>
                            <div className={styles.panelHeading}><h3>Запуски во времени</h3><span className={styles.panelMeta}>успешные, сбои и пропуски</span></div>
                            {runsData.length === 0 ? <ChartEmpty /> : (
                                <>
                                    <div role="img" aria-label={`Запуски во времени: ${runsData.length} периодов.`}>
                                        <ResponsiveContainer width="100%" height={260}>
                                            <BarChart data={runsData}>
                                                <CartesianGrid strokeDasharray="3 3" vertical={false} />
                                                <XAxis dataKey="time" tick={{ fontSize: 11 }} />
                                                <YAxis tick={{ fontSize: 11 }} width={42} />
                                                <Tooltip />
                                                <Bar dataKey="successful" stackId="runs" fill={chartColors.success} name="Успешные" isAnimationActive={false} />
                                                <Bar dataKey="failed" stackId="runs" fill={chartColors.failed} name="Сбои" isAnimationActive={false} />
                                                <Bar dataKey="missed" stackId="runs" fill={chartColors.missed} name="Пропуски" isAnimationActive={false} />
                                            </BarChart>
                                        </ResponsiveContainer>
                                    </div>
                                    <table className={styles.visuallyHidden}>
                                        <caption>Данные запусков во времени</caption>
                                        <thead><tr><th>Период</th><th>Успешные</th><th>Сбои</th><th>Пропуски</th></tr></thead>
                                        <tbody>{runsData.map((point) => <tr key={point.id}><th scope="row">{point.time}</th><td>{point.successful}</td><td>{point.failed}</td><td>{point.missed}</td></tr>)}</tbody>
                                    </table>
                                </>
                            )}
                        </section>

                        <section className={styles.chartPanel}>
                            <div className={styles.panelHeading}><h3>Длительность запусков</h3><span className={styles.panelMeta}>средняя и p95, минуты</span></div>
                            {durationData.length === 0 ? <ChartEmpty /> : (
                                <>
                                    <div role="img" aria-label={`Длительность запусков: ${durationData.length} периодов, средняя и p95.`}>
                                        <ResponsiveContainer width="100%" height={260}>
                                            <LineChart data={durationData}>
                                                <CartesianGrid strokeDasharray="3 3" vertical={false} />
                                                <XAxis dataKey="time" tick={{ fontSize: 11 }} />
                                                <YAxis tick={{ fontSize: 11 }} width={42} />
                                                <Tooltip />
                                                <Line type="monotone" dataKey="average" stroke={chartColors.primary} name="Средняя" dot={false} strokeWidth={2} connectNulls isAnimationActive={false} />
                                                <Line type="monotone" dataKey="p95" stroke={chartColors.warning} name="p95" dot={false} strokeWidth={2} connectNulls isAnimationActive={false} />
                                            </LineChart>
                                        </ResponsiveContainer>
                                    </div>
                                    <table className={styles.visuallyHidden}>
                                        <caption>Данные длительности запусков</caption>
                                        <thead><tr><th>Период</th><th>Средняя, мин</th><th>p95, мин</th></tr></thead>
                                        <tbody>{durationData.map((point) => <tr key={point.id}><th scope="row">{point.time}</th><td>{point.average ?? '—'}</td><td>{point.p95 ?? '—'}</td></tr>)}</tbody>
                                    </table>
                                </>
                            )}
                        </section>
                    </div>

                    <div className={styles.dashboardLowerGrid}>
                        <section className={styles.chartPanel}>
                            <div className={styles.panelHeading}><h3>Повторные попытки</h3><span className={styles.panelMeta}>распределение запусков</span></div>
                            {retryData.length === 0 ? <ChartEmpty /> : (
                                <div role="img" aria-label={`Распределение повторных попыток: ${retryData.map((item) => `${item.name} — ${item.value}`).join(', ')}.`}>
                                    <ResponsiveContainer width="100%" height={230}>
                                        <PieChart>
                                            <Pie data={retryData} dataKey="value" nameKey="name" innerRadius={54} outerRadius={82} paddingAngle={2} isAnimationActive={false}>
                                                {retryData.map((_, index) => (
                                                    <Cell key={`retry-${index}`} fill={[chartColors.primary, chartColors.secondary, chartColors.orange, chartColors.failed][index]} />
                                                ))}
                                            </Pie>
                                            <Tooltip />
                                        </PieChart>
                                    </ResponsiveContainer>
                                </div>
                            )}
                            <RetryLegend items={retryData} />
                        </section>

                        <section className={styles.chartPanel}>
                            <div className={styles.panelHeading}><h3>Прогноз нагрузки</h3><span className={styles.panelMeta}>факт и ближайший прогноз</span></div>
                            {forecastData.length === 0 ? <ChartEmpty /> : (
                                <>
                                    <div role="img" aria-label={`Прогноз нагрузки: ${forecastData.length} периодов, фактические и прогнозные запуски.`}>
                                        <ResponsiveContainer width="100%" height={230}>
                                            <LineChart data={forecastData}>
                                                <CartesianGrid strokeDasharray="3 3" vertical={false} />
                                                <XAxis dataKey="time" tick={{ fontSize: 11 }} />
                                                <YAxis tick={{ fontSize: 11 }} width={42} />
                                                <Tooltip />
                                                <Line type="monotone" dataKey="actual" stroke={chartColors.primary} name="Факт" dot={false} strokeWidth={2} connectNulls isAnimationActive={false} />
                                                <Line type="monotone" dataKey="forecast" stroke={chartColors.warning} name="Прогноз" dot={false} strokeWidth={2} strokeDasharray="5 5" connectNulls isAnimationActive={false} />
                                            </LineChart>
                                        </ResponsiveContainer>
                                    </div>
                                    <table className={styles.visuallyHidden}>
                                        <caption>Данные прогноза нагрузки</caption>
                                        <thead><tr><th>Период</th><th>Факт</th><th>Прогноз</th></tr></thead>
                                        <tbody>{forecastData.map((point) => <tr key={point.id}><th scope="row">{point.time}</th><td>{point.actual ?? '—'}</td><td>{point.forecast ?? '—'}</td></tr>)}</tbody>
                                    </table>
                                </>
                            )}
                        </section>
                    </div>

                    <section className={styles.tablePanel} aria-labelledby="schedule-reliability-heading" data-schedule-table="reliability">
                        <div className={styles.panelHeading}>
                            <h3 id="schedule-reliability-heading">Расписания</h3>
                        </div>
                        <AppDataGrid
                            items={dashboard.scheduleRows}
                            columns={columns}
                            getRowId={(row) => row.scheduledJobId}
                            ariaLabel="Надёжность расписаний"
                            getRowLabel={(row) => `${row.name}, надёжность ${formatSchedulePercent(row.reliability)}`}
                            pageSize={25}
                            responsiveCards
                            emptyTitle="Нет расписаний для выбранного периода"
                            emptyDescription="Выберите другой период, чтобы проверить надёжность задач."
                        />
                    </section>
                </div>

                <aside className={styles.reliabilityRail} aria-label="Диагностика надёжности">
                    <DiagnosticList
                        title="Топ нестабильных расписаний"
                        items={dashboard.unstableSchedules.map((item) => ({
                            id: String(item.scheduledJobId),
                            label: item.name,
                            value: `${formatSchedulePercent(item.reliability)} · ${item.failedRuns} сбоев · p95 ${formatScheduleDuration(item.p95DurationMs)}`,
                            severity: item.reliability !== null && item.reliability < 80 ? 'critical' : 'warning',
                        }))}
                    />
                    <DiagnosticList
                        title="Узкие места обработчиков"
                        items={dashboard.handlerBottlenecks.map((item) => ({
                            id: item.handlerClass,
                            label: shortScheduleClassName(item.handlerClass),
                            value: `${formatSchedulePercent(item.utilization)} · p95 ${formatScheduleDuration(item.p95DurationMs)} · активно ${item.activeRuns}`,
                            severity: item.utilization !== null && item.utilization > 90 ? 'critical' : 'warning',
                        }))}
                    />
                    <DiagnosticList
                        title="Конфликты расписаний"
                        items={dashboard.scheduleConflicts.map((item) => ({
                            id: `${item.conflictType ?? 'conflict'}-${item.conflictAt}`,
                            label: item.resourceCodes?.length ? item.resourceCodes.join(', ') : shortScheduleClassName(item.handlerClass),
                            value: `${item.scheduleNames.join(' и ')} · ${formatScheduleDateTime(item.conflictAt)} · ${item.recommendation ?? item.reason}`,
                            severity: item.conflictType === 'RESOURCE_CAPACITY' || item.conflictType === 'RESOURCE_EXCLUSIVE' ? 'critical' : 'warning',
                        }))}
                    />
                    <DiagnosticList
                        title="Рекомендации"
                        items={dashboard.recommendations.map((item) => ({
                            id: item.id,
                            label: item.title,
                            value: `${item.suggestedAction}${item.impact ? ` · ${item.impact}` : ''}`,
                            severity: item.severity,
                        }))}
                    />
                </aside>
            </div>
        </div>
    );
};
