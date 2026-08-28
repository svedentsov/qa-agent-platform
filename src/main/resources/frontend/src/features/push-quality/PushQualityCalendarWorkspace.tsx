import {
  useQuery } from '@tanstack/react-query';
import {
  AlertTriangle,
  CalendarDays,
  Clock3,
  ExternalLink,
  GitBranch,
  Info,
  LockKeyhole,
  RefreshCw,
  RotateCcw,
  TableProperties,
  X,
  XCircle,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent,
} from 'react';
import { Switch } from '../../components';
import { DataTable, type ColumnDef } from '../../components/table';
import { FilterField, FilterSelect } from '../../components/table-toolbar';
import { ToggleGroup } from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushQualityCalendar,
  listPushEvaluationProjects,
  type PushQualityCalendarFilters,
} from './api';
import {
  buildPushCalendarMonthBands,
  buildPushCalendarWeeks,
  formatPushCalendarDate,
  formatPushCalendarDelta,
  formatPushCalendarMetric,
  formatPushCalendarWeek,
  nearestPushCalendarAnomalyDate,
  PUSH_CALENDAR_WEEKDAYS,
  pushCalendarDayAccessibleLabel,
  pushCalendarDaySeverity,
} from './pushQualityCalendarModel';
import type {
  PushQualityCalendarAnomaly,
  PushQualityCalendarDay,
  PushQualityCalendarMetricDefinition,
  PushQualityCalendarRun,
  PushQualityCalendarWeekdaySummary,
} from './pushQualityApiContract.generated';
import { pushErrorText } from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import {
  PushSemanticButton,
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushPageState,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushQualityCalendar.module.css';

const WINDOW_OPTIONS = [7, 30, 90] as const;
type WindowDays = (typeof WINDOW_OPTIONS)[number];
type RunScope = PushQualityCalendarFilters['runScope'];
type CalendarMetric = PushQualityCalendarFilters['metric'];

const METRIC_OPTIONS: Array<{ id: CalendarMetric; label: string }> = [
  { id: 'overall-score', label: 'Итоговая оценка' },
  { id: 'review-block-rate', label: 'REVIEW / BLOCK' },
  { id: 'near-duplicate-rate', label: 'Близкие дубликаты' },
  { id: 'execution-completeness', label: 'Полнота выполнения' },
];

const WINDOW_TOGGLE_OPTIONS = WINDOW_OPTIONS.map(days => ({
  id: String(days),
  label: String(days),
}));

const VALID_METRICS = new Set<CalendarMetric>(METRIC_OPTIONS.map(option => option.id));
const VALID_SCOPES = new Set<RunScope>(['batch', 'all', 'corrections']);

const parseWindowDays = (search: string): WindowDays => {
  const value = Number(new URLSearchParams(search).get('windowDays'));
  return WINDOW_OPTIONS.includes(value as WindowDays) ? value as WindowDays : 90;
};

const parseRunScope = (search: string): RunScope => {
  const value = new URLSearchParams(search).get('runScope') as RunScope | null;
  return value && VALID_SCOPES.has(value) ? value : 'batch';
};

const parseMetric = (search: string): CalendarMetric => {
  const value = new URLSearchParams(search).get('metric') as CalendarMetric | null;
  return value && VALID_METRICS.has(value) ? value : 'overall-score';
};

const parseOnlyAnomalies = (search: string): boolean => (
  new URLSearchParams(search).get('onlyAnomalies') === '1'
);

const detectedTimeZone = (): string => {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'Europe/Moscow';
  } catch {
    return 'Europe/Moscow';
  }
};

const formatDateTime = (value: string, timeZone: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
  timeZone,
}).format(new Date(value));

const formatWatermark = (value: string, timeZone: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
  timeZone,
}).format(new Date(value));

const verdictTone = (verdict: PushQualityCalendarRun['verdict']): PushStatusTone => {
  if (verdict === 'PASS') return 'success';
  if (verdict === 'BLOCK') return 'danger';
  if (verdict === 'WARN' || verdict === 'REVIEW') return 'warning';
  return 'neutral';
};

const runStatusTone = (status: PushQualityCalendarRun['status']): PushStatusTone => {
  if (status === 'COMPLETED') return 'success';
  if (status === 'FAILED' || status === 'CANCELLED') return 'danger';
  if (status === 'UPLOADED' || status === 'VALIDATING'
    || status === 'EVALUATING' || status === 'AGGREGATING') return 'informative';
  return 'neutral';
};

const runStatusLabel = (status: PushQualityCalendarRun['status']): string => ({
  UPLOADED: 'ЗАГРУЖЕН',
  VALIDATING: 'ВАЛИДАЦИЯ',
  EVALUATING: 'ОЦЕНКА',
  AGGREGATING: 'АГРЕГАЦИЯ',
  COMPLETED: 'ЗАВЕРШЁН',
  FAILED: 'FAILED',
  CANCELLED: 'ОТМЕНЁН',
}[status]);

const weekdaySummaryById = (
  summary: readonly PushQualityCalendarWeekdaySummary[],
): Map<string, PushQualityCalendarWeekdaySummary> => new Map(
  summary.map(item => [item.dayOfWeek, item] as const),
);

const anomalyTone = (anomaly: PushQualityCalendarAnomaly): PushStatusTone => (
  anomaly.severity === 'danger' ? 'danger' : 'warning'
);

const runColumns = (
  definition: PushQualityCalendarMetricDefinition,
  projectId: string,
  timeZone: string,
): Array<ColumnDef<PushQualityCalendarRun>> => [
  {
    key: 'source',
    label: 'Файл / время',
    width: 'minmax(220px, 1.5fr)',
    sortable: false,
    visible: true,
    order: 0,
    render: run => (
      <span className={styles.runIdentity}>
        <strong title={run.sourceFilename ?? run.runId}>{run.sourceFilename ?? 'Без имени файла'}</strong>
        <small>{formatDateTime(run.occurredAt, timeZone)}</small>
      </span>
    ),
  },
  {
    key: 'progress',
    label: 'Строки / проверки',
    width: '154px',
    sortable: false,
    visible: true,
    order: 1,
    render: run => (
      <span className={styles.runFacts}>
        <strong>{run.processedRows} / {run.totalRows}</strong>
        <small>{run.completedChecks} / {run.totalChecks} проверок</small>
      </span>
    ),
  },
  {
    key: 'metric',
    label: definition.label,
    width: '116px',
    align: 'right',
    sortable: false,
    visible: true,
    order: 2,
    render: run => (
      <span className={styles.metricTableValue} data-band={run.metric.band}>
        {formatPushCalendarMetric(run.metric, definition)}
      </span>
    ),
  },
  {
    key: 'verdict',
    label: 'Verdict / статус',
    width: '150px',
    sortable: false,
    visible: true,
    order: 3,
    render: run => (
      <span className={styles.runBadges}>
        {run.verdict && <PushStatusBadge tone={verdictTone(run.verdict)}>{run.verdict}</PushStatusBadge>}
        <PushStatusBadge tone={runStatusTone(run.status)}>{runStatusLabel(run.status)}</PushStatusBadge>
      </span>
    ),
  },
  {
    key: 'segment',
    label: 'Segment',
    width: '112px',
    sortable: false,
    visible: true,
    order: 4,
    renderValue: run => run.segment ?? '—',
  },
  {
    key: 'delta',
    label: 'Δ к baseline',
    width: '132px',
    sortable: false,
    visible: true,
    order: 5,
    render: run => (
      <span
        className={styles.deltaValue}
        data-tone={run.delta != null && run.delta < 0 ? 'down' : run.delta != null && run.delta > 0 ? 'up' : undefined}
        title={run.comparisonReasons.join(', ') || undefined}
      >
        {formatPushCalendarDelta(run.delta)}
      </span>
    ),
  },
  {
    key: 'action',
    label: 'Действие',
    width: '132px',
    sortable: false,
    visible: true,
    order: 6,
    render: run => (
      <PushButton
        as="a"
        href={`/ai-agent-testing/push-quality/${encodeURIComponent(run.runId)}?projectId=${encodeURIComponent(projectId)}`}
        appearance="transparent"
        size="small"
        icon={<ExternalLink />}
      >
        Открыть аудит
      </PushButton>
    ),
  },
];

const DayGlyphs = ({ day }: { day: PushQualityCalendarDay }) => {
  const glyphs: React.ReactNode[] = [];
  const hardGate = day.signals.some(signal => signal.code.includes('HARD_GATE'));
  const warning = day.signals.some(signal => signal.severity === 'warning');
  if (day.failedRunCount > 0) glyphs.push(<XCircle key="failed" />);
  if (hardGate) glyphs.push(<LockKeyhole key="hard-gate" />);
  if (warning && glyphs.length < 2) glyphs.push(<AlertTriangle key="warning" />);
  if (day.segmentCount > 1 && glyphs.length < 2) glyphs.push(<GitBranch key="segments" />);
  if (day.activeRunCount > 0 && glyphs.length < 2) glyphs.push(<Clock3 key="active" />);
  const hidden = Math.max(0, day.signals.length - glyphs.length);
  return (
    <span className={styles.dayGlyphs} aria-hidden="true">
      {glyphs.slice(0, 2)}
      {hidden > 0 && <small>+{hidden}</small>}
    </span>
  );
};

export const PushQualityCalendarWorkspace: React.FC = () => {
  const { pathname, search, navigate, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const windowDays = useMemo(() => parseWindowDays(search), [search]);
  const runScope = useMemo(() => parseRunScope(search), [search]);
  const metric = useMemo(() => parseMetric(search), [search]);
  const onlyAnomalies = useMemo(() => parseOnlyAnomalies(search), [search]);
  const selectedDate = useMemo(
    () => new URLSearchParams(search).get('selectedDate'),
    [search],
  );
  const timeZone = useMemo(
    () => new URLSearchParams(search).get('timeZone') || detectedTimeZone(),
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [showAllAnomalies, setShowAllAnomalies] = useState(false);
  const [announcement, setAnnouncement] = useState('');
  const calendarScrollRef = useRef<HTMLDivElement>(null);
  const detailRef = useRef<HTMLElement>(null);
  const dayButtonRefs = useRef(new Map<string, HTMLButtonElement>());
  const openedAtNewestEdge = useRef(false);
  const pendingDetailScroll = useRef(false);

  const replaceParameters = useCallback((updates: Record<string, string | null>) => {
    const params = new URLSearchParams(search);
    Object.entries(updates).forEach(([key, value]) => {
      if (value == null || value === '') params.delete(key);
      else params.set(key, value);
    });
    const query = params.toString();
    replace(`${pathname}${query ? `?${query}` : ''}${globalThis.location.hash}`);
  }, [pathname, replace, search]);

  const navigateParameters = useCallback((updates: Record<string, string | null>) => {
    const params = new URLSearchParams(search);
    Object.entries(updates).forEach(([key, value]) => {
      if (value == null || value === '') params.delete(key);
      else params.set(key, value);
    });
    const query = params.toString();
    navigate(`${pathname}${query ? `?${query}` : ''}${globalThis.location.hash}`);
  }, [navigate, pathname, search]);

  const projects = useQuery({
    queryKey: pushQualityKeys.projects(),
    queryFn: listPushEvaluationProjects,
    ...pushIdentityQuery,
  });

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) setProjectId(next);
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) replaceParameters({ projectId: next });
  }, [
    projectId,
    projects.data,
    replaceParameters,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  const filters = useMemo<PushQualityCalendarFilters>(() => ({
    windowDays,
    timeZone,
    runScope,
    metric,
  }), [metric, runScope, timeZone, windowDays]);

  const calendar = useQuery({
    queryKey: pushQualityKeys.calendar(projectId, filters),
    queryFn: () => getPushQualityCalendar(projectId, filters),
    enabled: Boolean(projectId),
    placeholderData: previous => previous,
    ...pushIdentityQuery,
  });

  const weeks = useMemo(
    () => buildPushCalendarWeeks(calendar.data?.days ?? []),
    [calendar.data?.days],
  );
  const monthBands = useMemo(() => buildPushCalendarMonthBands(weeks), [weeks]);
  const dayByDate = useMemo(() => new Map(
    (calendar.data?.days ?? []).map(day => [day.date, day] as const),
  ), [calendar.data?.days]);
  const anomalyDates = useMemo(
    () => new Set((calendar.data?.anomalies ?? []).map(item => item.date)),
    [calendar.data?.anomalies],
  );
  const weekdayById = useMemo(
    () => weekdaySummaryById(calendar.data?.weekdaySummary ?? []),
    [calendar.data?.weekdaySummary],
  );
  const selectedDay = selectedDate ? dayByDate.get(selectedDate) ?? null : null;
  const visibleAnomalies = showAllAnomalies
    ? calendar.data?.anomalies ?? []
    : calendar.data?.anomalies.slice(0, 8) ?? [];
  const maxWeekdayRuns = Math.max(
    1,
    ...(calendar.data?.weekdaySummary ?? []).map(item => item.daysWithRuns),
  );
  const columns = useMemo(
    () => calendar.data
      ? runColumns(calendar.data.metricDefinition, projectId, calendar.data.window.timeZone)
      : [],
    [calendar.data, projectId],
  );

  useEffect(() => {
    if (!calendar.data || !selectedDate) return;
    if (!dayByDate.has(selectedDate)) replaceParameters({ selectedDate: null });
  }, [calendar.data, dayByDate, replaceParameters, selectedDate]);

  useEffect(() => {
    if (!calendar.data || selectedDate || openedAtNewestEdge.current) return;
    const scroller = calendarScrollRef.current;
    if (!scroller) return;
    scroller.scrollLeft = scroller.scrollWidth;
    openedAtNewestEdge.current = true;
  }, [calendar.data, selectedDate]);

  useEffect(() => {
    if (!selectedDay || !pendingDetailScroll.current) return;
    pendingDetailScroll.current = false;
    const frame = window.requestAnimationFrame(() => {
      detailRef.current?.scrollIntoView({
        behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth',
        block: 'start',
      });
    });
    return () => window.cancelAnimationFrame(frame);
  }, [selectedDay]);

  const selectDay = useCallback((date: string, announce = false) => {
    const day = dayByDate.get(date);
    if (!day) return;
    pendingDetailScroll.current = true;
    navigateParameters({ selectedDate: date });
    if (announce) setAnnouncement(`Выбран ${formatPushCalendarDate(date)}.`);
  }, [dayByDate, navigateParameters]);

  const closeDetail = () => {
    const date = selectedDate;
    navigateParameters({ selectedDate: null });
    window.requestAnimationFrame(() => {
      if (date) dayButtonRefs.current.get(date)?.focus();
    });
  };

  const handleOnlyAnomalies = (checked: boolean) => {
    const updates: Record<string, string | null> = {
      onlyAnomalies: checked ? '1' : null,
    };
    if (checked && selectedDate && !anomalyDates.has(selectedDate)) {
      const nearest = nearestPushCalendarAnomalyDate(selectedDate, [...anomalyDates]);
      updates.selectedDate = nearest;
      setAnnouncement(nearest
        ? `Обычный день скрыт. Выбрано ближайшее отклонение: ${formatPushCalendarDate(nearest)}.`
        : 'В периоде нет отклонений. Выбор дня снят.');
    }
    navigateParameters(updates);
  };

  const handleDayKeyDown = (
    event: KeyboardEvent<HTMLButtonElement>,
    date: string,
  ) => {
    const ordered = calendar.data?.days ?? [];
    const index = ordered.findIndex(day => day.date === date);
    if (index < 0) return;
    const weekday = index % 7;
    let nextIndex = index;
    if (event.key === 'ArrowLeft') nextIndex -= 7;
    else if (event.key === 'ArrowRight') nextIndex += 7;
    else if (event.key === 'ArrowUp') nextIndex -= 1;
    else if (event.key === 'ArrowDown') nextIndex += 1;
    else if (event.key === 'Home') nextIndex = event.ctrlKey ? 0 : index - weekday;
    else if (event.key === 'End') nextIndex = event.ctrlKey ? ordered.length - 1 : index + (6 - weekday);
    else return;
    event.preventDefault();
    nextIndex = Math.max(0, Math.min(ordered.length - 1, nextIndex));
    const nextDate = ordered[nextIndex]?.date;
    if (nextDate) dayButtonRefs.current.get(nextDate)?.focus();
  };

  const changeProject = (next: string) => {
    setProjectId(next);
    if (next) setStoredProjectId(next);
    openedAtNewestEdge.current = false;
    replaceParameters({ projectId: next, selectedDate: null });
  };

  const resetFilters = () => replaceParameters({
    windowDays: '90',
    runScope: null,
    metric: null,
    onlyAnomalies: null,
    selectedDate: null,
  });

  const auditsHref = `/ai-agent-testing/push-quality/audits${projectId
    ? `?projectId=${encodeURIComponent(projectId)}`
    : ''}`;
  const directionLabel = calendar.data?.metricDefinition.direction === 'LOWER_IS_BETTER'
    ? 'меньше — лучше'
    : 'больше — лучше';

  return (
    <PushQualitySectionShell
      activeSection="calendar"
      title="Календарь качества"
      projectId={projectId}
      onProjectChange={changeProject}
      actions={(
        <div className={styles.headerActions}>
          <PushButton
            appearance="secondary"
            icon={<RefreshCw />}
            loading={calendar.isFetching && !calendar.isPending}
            disabled={!projectId || calendar.isPending}
            onClick={() => void calendar.refetch()}
          >
            Обновить
          </PushButton>
          <div className={styles.viewNavigation} role="group" aria-label="Представление аудитов">
            <PushButton appearance="primary" icon={<CalendarDays />} aria-current="page">
              Календарь
            </PushButton>
            <PushButton as="a" href={auditsHref} appearance="secondary" icon={<TableProperties />}>
              Реестр аудитов
            </PushButton>
          </div>
        </div>
      )}
    >
      <main className={styles.page} data-push-quality-calendar>
        <div className={styles.inner}>
          <div className={styles.introRow}>
            <div>
              <p className={styles.lead}>Ритм запусков, качество и отклонения по дням</p>
              {calendar.data && (
                <p className={styles.watermark}>
                  Данные на {formatWatermark(calendar.data.dataWatermark, calendar.data.window.timeZone)} · {calendar.data.window.timeZone}
                </p>
              )}
            </div>
            {calendar.data && (
              <p className={styles.populationSummary}>
                {calendar.data.counts.runs} запусков · {calendar.data.counts.daysWithRuns} дней с запуском · {calendar.data.counts.anomalyDays} отклонений
              </p>
            )}
          </div>

          {projectId && (
            <section className={styles.filters} aria-label="Параметры календаря качества">
              <FilterField label="Период">
                <ToggleGroup
                  options={WINDOW_TOGGLE_OPTIONS}
                  activeOption={String(windowDays)}
                  onChange={value => replaceParameters({
                    windowDays: value,
                    selectedDate: null,
                  })}
                  size="sm"
                  persistState={false}
                  ariaLabel="Период в днях"
                />
              </FilterField>
              <FilterField label="Запуски">
                <FilterSelect
                  value={runScope}
                  aria-label="Тип запусков"
                  onChange={event => replaceParameters({
                    runScope: event.target.value === 'batch' ? null : event.target.value,
                    selectedDate: null,
                  })}
                >
                  <option value="batch">Основные</option>
                  <option value="all">Все</option>
                  <option value="corrections">Коррекции</option>
                </FilterSelect>
              </FilterField>
              <Switch
                className={styles.anomalySwitch}
                label="Только отклонения"
                checked={onlyAnomalies}
                onCheckedChange={handleOnlyAnomalies}
              />
              <PushButton
                className={styles.resetButton}
                appearance="transparent"
                size="small"
                icon={<RotateCcw />}
                onClick={resetFilters}
              >
                Сбросить
              </PushButton>
            </section>
          )}

          {projectId && (
            <section className={styles.metricBar} aria-label="Метрика календаря">
              <span className={styles.metricLabel}>Метрика</span>
              <div className={styles.metricDesktopControl}>
                <ToggleGroup
                  className={styles.metricToggle}
                  options={METRIC_OPTIONS}
                  activeOption={metric}
                  onChange={value => replaceParameters({
                    metric: value === 'overall-score' ? null : value,
                    selectedDate: null,
                  })}
                  size="sm"
                  persistState={false}
                  ariaLabel="Метрика календаря"
                />
              </div>
              <FilterSelect
                className={styles.metricMobileControl}
                value={metric}
                aria-label="Метрика календаря"
                onChange={event => replaceParameters({
                  metric: event.target.value === 'overall-score' ? null : event.target.value,
                  selectedDate: null,
                })}
              >
                {METRIC_OPTIONS.map(option => (
                  <option key={option.id} value={option.id}>{option.label}</option>
                ))}
              </FilterSelect>
              {calendar.data && (
                <span className={styles.metricDirection}>
                  <Info aria-hidden="true" /> {directionLabel}; цвет — величина, рамка и знак — состояние
                </span>
              )}
            </section>
          )}

          {!projectId && projects.isPending && (
            <div className={styles.state} aria-busy="true">
              <PushSpinner label="Загружаем проекты…" />
            </div>
          )}
          {!projectId && projects.isError && (
            <PushPageState
              className={styles.state}
              kind="error"
              title="Не удалось загрузить проекты"
              description={pushErrorText(projects.error, 'Повторите попытку')}
              actionLabel="Повторить"
              onAction={() => void projects.refetch()}
            />
          )}
          {!projectId && projects.isSuccess && projects.data.length === 0 && (
            <PushPageState
              className={styles.state}
              kind="empty"
              title="Нет доступных проектов"
              description="Календарь появится после подключения проекта push-аудита."
            />
          )}
          {projectId && calendar.isPending && (
            <div className={styles.calendarSkeleton} aria-busy="true" aria-label="Загрузка календаря">
              <span /><span /><span /><span /><span /><span /><span /><span /><span /><span />
            </div>
          )}
          {projectId && calendar.isError && (
            <PushPageState
              className={styles.state}
              kind="error"
              title="Не удалось собрать календарь"
              description={pushErrorText(calendar.error, 'Данные календаря временно недоступны')}
              actionLabel="Повторить"
              onAction={() => void calendar.refetch()}
            />
          )}

          {calendar.data?.completeness === 'PARTIAL' && (
            <PushFeedbackBanner intent="warning" className={styles.partialBanner} title="Показана доступная часть истории">
              <PushFeedbackBody>
                {calendar.data.completenessReasons.join(' · ') || 'Часть данных не вошла в серверный снимок.'}
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {calendar.data && calendar.data.counts.runs === 0 && (
            <PushFeedbackBanner intent="info" className={styles.emptyBanner} title="В периоде нет запусков">
              <PushFeedbackBody>Календарная ось сохранена: пустая дата не означает ошибку или нулевую оценку.</PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {calendar.data && onlyAnomalies && calendar.data.anomalies.length === 0 && (
            <PushFeedbackBanner intent="success" className={styles.emptyBanner} title="Отклонений не найдено">
              <PushFeedbackBody>Временная сетка сохранена, обычные дни приглушены.</PushFeedbackBody>
            </PushFeedbackBanner>
          )}

          {calendar.data && (
            <>
              <section className={styles.calendarWorkspace} aria-labelledby="push-calendar-title">
                <div className={styles.calendarColumn}>
                  <header className={styles.calendarHeading}>
                    <div>
                      <h2 id="push-calendar-title">Календарь аудитов</h2>
                      <p>
                        {formatPushCalendarDate(calendar.data.window.from)} — {formatPushCalendarDate(calendar.data.window.to)}
                      </p>
                    </div>
                    <div className={styles.legend} aria-label="Шкала метрики">
                      {calendar.data.metricDefinition.bands.map(band => (
                        <span key={band.id}>
                          <i data-band={band.id} />
                          {band.label}
                        </span>
                      ))}
                      <span><i data-band="missing" />N/A</span>
                    </div>
                  </header>

                  <div className={styles.calendarScroll} ref={calendarScrollRef}>
                    <table className={styles.calendarTable}>
                      <caption>
                        {calendar.data.metricDefinition.label} по дням, проект {calendar.data.projectId}, период {calendar.data.window.from} — {calendar.data.window.to}
                      </caption>
                      <thead>
                        <tr>
                          <th className={styles.stickyCorner} scope="col">День</th>
                          {monthBands.map(band => (
                            <th key={band.key} colSpan={band.weekCount} className={styles.monthBand} scope="colgroup">
                              {band.label}
                            </th>
                          ))}
                        </tr>
                        <tr>
                          <th className={styles.stickyWeekday} aria-hidden="true" />
                          {weeks.map(week => (
                            <th key={week.start} scope="col" className={styles.weekHeading}>
                              {formatPushCalendarWeek(week.start, week.end)}
                            </th>
                          ))}
                        </tr>
                      </thead>
                      <tbody>
                        {PUSH_CALENDAR_WEEKDAYS.map((weekday, weekdayIndex) => (
                          <tr key={weekday.id}>
                            <th className={styles.stickyWeekday} scope="row">{weekday.short}</th>
                            {weeks.map(week => {
                              const day = week.days[weekdayIndex];
                              if (!day) {
                                return <td key={`${week.start}-${weekday.id}`} className={styles.outOfRange} aria-hidden="true" />;
                              }
                              const anomaly = anomalyDates.has(day.date);
                              const selected = selectedDate === day.date;
                              return (
                                <td key={day.date}>
                                  <PushSemanticButton
                                    ref={(element) => {
                                      if (element) dayButtonRefs.current.set(day.date, element);
                                      else dayButtonRefs.current.delete(day.date);
                                    }}
                                    type="button"
                                    className={styles.dayButton}
                                    data-button-height="auto"
                                    data-band={day.metric.band}
                                    data-severity={pushCalendarDaySeverity(day)}
                                    data-empty={day.runCount === 0 || undefined}
                                    data-muted={onlyAnomalies && !anomaly || undefined}
                                    data-selected={selected || undefined}
                                    aria-label={pushCalendarDayAccessibleLabel(day, calendar.data.metricDefinition)}
                                    aria-pressed={selected}
                                    tabIndex={selected || (!selectedDate && day.date === calendar.data.window.to) ? 0 : -1}
                                    onClick={() => selectDay(day.date)}
                                    onKeyDown={event => handleDayKeyDown(event, day.date)}
                                  >
                                    <span className={styles.dayTopline}>
                                      <strong>{Number(day.date.slice(-2))}</strong>
                                      <DayGlyphs day={day} />
                                    </span>
                                    <span className={styles.dayValue}>
                                      {day.runCount === 0 ? '—' : formatPushCalendarMetric(day.metric, calendar.data.metricDefinition)}
                                    </span>
                                    <span className={styles.dayRunCount}>
                                      {day.runCount > 0 ? `${day.runCount} запуск${day.runCount === 1 ? '' : 'а'}` : 'нет запусков'}
                                    </span>
                                  </PushSemanticButton>
                                </td>
                              );
                            })}
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>

                  <div className={styles.mobileDays} aria-label="Дни календаря">
                    {[...calendar.data.days].reverse().map(day => {
                      const anomaly = anomalyDates.has(day.date);
                      if (onlyAnomalies && !anomaly) return null;
                      return (
                        <PushSemanticButton
                          key={day.date}
                          type="button"
                          className={styles.mobileDay}
                          data-button-height="auto"
                          data-band={day.metric.band}
                          data-severity={pushCalendarDaySeverity(day)}
                          data-selected={selectedDate === day.date || undefined}
                          aria-label={pushCalendarDayAccessibleLabel(day, calendar.data.metricDefinition)}
                          aria-pressed={selectedDate === day.date}
                          onClick={() => selectDay(day.date)}
                        >
                          <span>
                            <strong>{formatPushCalendarDate(day.date, { weekday: 'short', day: 'numeric', month: 'short' })}</strong>
                            <small>{day.runCount ? `${day.runCount} запуск${day.runCount === 1 ? '' : 'а'}` : 'нет запусков'}</small>
                          </span>
                          <span className={styles.mobileMetric}>{day.runCount ? formatPushCalendarMetric(day.metric, calendar.data.metricDefinition) : '—'}</span>
                          <DayGlyphs day={day} />
                        </PushSemanticButton>
                      );
                    })}
                    {onlyAnomalies && (
                      <p className={styles.hiddenDaysNote}>
                        {calendar.data.days.length - anomalyDates.size} обычных дней скрыто
                      </p>
                    )}
                  </div>
                  <p className={styles.keyboardHint}>
                    Стрелки перемещают фокус по календарю, Home и End — к границам недели. Значение дня относится к последнему подходящему завершённому запуску.
                  </p>
                </div>

                <aside className={styles.rail} aria-label="Ритм и отклонения">
                  <section className={styles.railSection}>
                    <div className={styles.railHeading}>
                      <h2>Ритм по дням недели</h2>
                      <span>наблюдаемый</span>
                    </div>
                    <table className={styles.rhythmTable}>
                      <thead>
                        <tr>
                          <th>День</th>
                          <th>Дни / запуски</th>
                          <th>Среднее</th>
                          <th>R / B</th>
                        </tr>
                      </thead>
                      <tbody>
                        {PUSH_CALENDAR_WEEKDAYS.map(weekday => {
                          const item = weekdayById.get(weekday.id);
                          return (
                            <tr key={weekday.id}>
                              <th scope="row">{weekday.short}</th>
                              <td>
                                <span className={styles.rhythmCount}>{item?.daysWithRuns ?? 0} / {item?.runs ?? 0}</span>
                                <i><span style={{ width: `${((item?.daysWithRuns ?? 0) / maxWeekdayRuns) * 100}%` }} /></i>
                              </td>
                              <td>{item?.averageValue == null
                                ? '—'
                                : formatPushCalendarMetric({
                                  status: 'AVAILABLE',
                                  value: item.averageValue,
                                  numerator: null,
                                  denominator: null,
                                  band: 'missing',
                                  reasonCode: null,
                                }, calendar.data.metricDefinition)}</td>
                              <td>{item?.reviewDays ?? 0} / {item?.blockDays ?? 0}</td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                    <p className={styles.railNote}>
                      Пробелы наблюдения не считаются инцидентом: ожидаемый ритм для проекта не настроен.
                    </p>
                  </section>

                  <section className={styles.railSection}>
                    <div className={styles.railHeading}>
                      <h2>Аномальные дни</h2>
                      <span>{calendar.data.anomalies.length}</span>
                    </div>
                    {visibleAnomalies.length === 0 ? (
                      <p className={styles.railEmpty}>В выбранном периоде отклонений нет.</p>
                    ) : (
                      <ol className={styles.anomalyList}>
                        {visibleAnomalies.map((anomaly, index) => (
                          <li key={`${anomaly.date}-${anomaly.code}-${index}`}>
                            <PushSemanticButton
                              type="button"
                              data-button-height="auto"
                              onClick={() => selectDay(anomaly.date, true)}
                            >
                              <span className={styles.anomalyDate}>
                                <i data-severity={anomaly.severity} />
                                {formatPushCalendarDate(anomaly.date, { day: '2-digit', month: 'short' })}
                              </span>
                              <span className={styles.anomalyReason}>{anomaly.label}</span>
                              <span className={styles.anomalyMeta}>
                                <PushStatusBadge tone={anomalyTone(anomaly)}>{anomaly.segment ?? 'без segment'}</PushStatusBadge>
                                <strong>{formatPushCalendarDelta(anomaly.delta)}</strong>
                                {anomaly.additionalReasons > 0 && <small>+{anomaly.additionalReasons}</small>}
                              </span>
                            </PushSemanticButton>
                          </li>
                        ))}
                      </ol>
                    )}
                    {calendar.data.anomalies.length > 8 && (
                      <PushButton
                        appearance="transparent"
                        size="small"
                        onClick={() => setShowAllAnomalies(value => !value)}
                      >
                        {showAllAnomalies ? 'Свернуть' : `Все отклонения (${calendar.data.anomalies.length})`}
                      </PushButton>
                    )}
                  </section>
                </aside>
              </section>

              {selectedDay && (
                <section className={styles.dayDetail} ref={detailRef} aria-labelledby="selected-day-heading">
                  <header className={styles.detailHeading}>
                    <div>
                      <h2 id="selected-day-heading">
                        {formatPushCalendarDate(selectedDay.date)} · {selectedDay.runCount} {selectedDay.runCount === 1 ? 'запуск' : 'запуска'}
                      </h2>
                      <p>Все запуски дня; дельта показана только для сопоставимого segment и population.</p>
                    </div>
                    <PushButton
                      appearance="transparent"
                      size="small"
                      icon={<X />}
                      onClick={closeDetail}
                    >
                      Закрыть
                    </PushButton>
                  </header>
                  {selectedDay.runs.length === 0 ? (
                    <PushPageState
                      className={styles.detailEmpty}
                      kind="empty"
                      variant="compact"
                      title="В этот день запусков не было"
                      description="Это нейтральный пробел наблюдения, а не ошибка качества."
                    />
                  ) : (
                    <DataTable<PushQualityCalendarRun>
                      data={selectedDay.runs}
                      columns={columns}
                      getItemId={run => run.runId}
                      getRowLabel={run => `${run.sourceFilename ?? run.runId}, ${formatDateTime(run.occurredAt, calendar.data.window.timeZone)}`}
                      ariaLabel={`Запуски за ${formatPushCalendarDate(selectedDay.date)}`}
                      pagination={false}
                      compact
                      responsiveCards
                      enableColumnResizing={false}
                      className={`data-table-frame ${styles.detailTable}`}
                    />
                  )}
                </section>
              )}
            </>
          )}
          <span className={styles.liveRegion} aria-live="polite">{announcement}</span>
        </div>
      </main>
    </PushQualitySectionShell>
  );
};
