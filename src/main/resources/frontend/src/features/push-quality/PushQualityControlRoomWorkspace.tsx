import {

  useQueries,
  useQuery,
} from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowDown,
  ArrowUp,
  ChevronDown,
  CircleHelp,
  Download,
  ExternalLink,
  RefreshCw,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
} from 'react';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import { TableStatusBadge } from '../../components/table';
import { DetailsDrawer } from '../../components';
import { ToggleGroup } from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import { formatCompactTableNumber } from '../../utils/formatters';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushEvaluatorResultsExportUrl,
  getPushEvaluatorResultsSummary,
  getPushEvaluatorRows,
  getPushMetricTrends,
  getPushScoreExplanation,
  listPushEvaluationHistory,
  listPushEvaluationProjects,
} from './api';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import {
  buildPushControlRoomCheckChanges,
  buildPushControlRoomTrustSignals,
  findPreviousComparablePushRun,
  hasPushControlRoomParadox,
  pushControlRoomCoveragePercent,
  pushControlRoomFailedDataSources,
  pushControlRoomVerdictCounts,
  type PushControlRoomCheckChange,
} from './pushQualityControlRoomModel';
import {
  buildUiGroupLanes,
  pushDynamicsDelta,
  pushDynamicsMetricValue,
  type PushDynamicsLane,
  type PushDynamicsMetric,
} from './pushQualityDynamicsModel';
import { formatPushDuration, humanizePushEvaluatorReason } from './pushQualityFormatting';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
  resolvePushQualityProjectId,
} from './pushQualityQueryKeys';
import {
  buildPushQualityEvaluatorAnalysisRoute,
  buildPushQualityRowNextRoute,
} from './pushQualityRowNextRoute';
import {
  PushSemanticButton,
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorRow,
  PushEvaluatorResultSummary,
} from './types';
import styles from './PushQualityControlRoom.module.css';

const WINDOWS = [7, 30, 90] as const;
type WindowDays = (typeof WINDOWS)[number];
type RunScope = 'batch' | 'all';

const HISTORY_SIZE = 100;
const MAX_RUNS = 16;
const TREND_METRIC = 'batch_quality_score';

const METRIC_OPTIONS = [
  { id: 'score', label: 'Оценка' },
  { id: 'delta', label: 'Изменение' },
  { id: 'coverage', label: 'Покрытие' },
];

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const formatScore = (value: number | null | undefined): string => (
  finite(value)
    ? value.toLocaleString('ru-RU', {
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    })
    : '—'
);

const formatPercent = (value: number | null | undefined): string => (
  finite(value)
    ? `${value.toLocaleString('ru-RU', { maximumFractionDigits: 1 })}%`
    : '—'
);

const formatDelta = (value: number | null | undefined): string => {
  if (!finite(value)) return '—';
  if (Math.abs(value) < 0.005) return '0,00';
  return `${value > 0 ? '+' : '−'}${Math.abs(value).toLocaleString('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`;
};

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
}).format(new Date(value));

const formatDateTime = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
}).format(new Date(value));

const formatFreshness = (value: string, nowIso: string): string => {
  const differenceMinutes = Math.max(
    0,
    Math.round((Date.parse(nowIso) - Date.parse(value)) / 60_000),
  );
  if (differenceMinutes < 1) return 'только что';
  if (differenceMinutes < 60) return `${differenceMinutes} мин назад`;
  const hours = Math.round(differenceMinutes / 60);
  if (hours < 24) return `${hours} ч назад`;
  return formatDate(value);
};

const formatComparisonGroupCount = (count: number): string => {
  const remainder100 = count % 100;
  const remainder10 = count % 10;
  const noun = remainder100 >= 11 && remainder100 <= 14
    ? 'групп сравнения'
    : remainder10 === 1
      ? 'группа сравнения'
      : remainder10 >= 2 && remainder10 <= 4
        ? 'группы сравнения'
        : 'групп сравнения';
  return `${count} ${noun}`;
};

const windowDaysFromSearch = (search: string): WindowDays => {
  const value = Number(new URLSearchParams(search).get('windowDays'));
  return WINDOWS.includes(value as WindowDays) ? value as WindowDays : 90;
};

const metricFromSearch = (search: string): PushDynamicsMetric => {
  const value = new URLSearchParams(search).get('metric');
  return value === 'score' || value === 'coverage' ? value : 'delta';
};

const runScopeFromSearch = (search: string): RunScope => (
  new URLSearchParams(search).get('runScope') === 'all' ? 'all' : 'batch'
);

const sourceFromSearch = (search: string): string => (
  new URLSearchParams(search).get('source') ?? 'all'
);

const runOccurredAt = (run: PushEvaluationHistoryItem): string => (
  run.completedAt ?? run.updatedAt ?? run.createdAt
);

const verdictTone = (verdict: string | null | undefined) => {
  if (verdict === 'PASS') return 'success' as const;
  if (verdict === 'BLOCK') return 'danger' as const;
  if (verdict === 'WARN' || verdict === 'REVIEW') return 'warning' as const;
  return 'neutral' as const;
};

const verdictLabel = (verdict: string | null | undefined): string => ({
  PASS: 'Готово',
  WARN: 'Замечания',
  REVIEW: 'Проверить',
  BLOCK: 'Блокировка',
}[verdict ?? ''] ?? 'Нет итога');

const coverageDetails = (counts: string): string => {
  const [expected, observed, scored, notApplicable, failed, missing] = counts.split('/');
  return [
    `ожидалось: ${expected ?? '—'}`,
    `получено: ${observed ?? '—'}`,
    `оценено: ${scored ?? '—'}`,
    `неприменимо: ${notApplicable ?? '—'}`,
    `с ошибкой: ${failed ?? '—'}`,
    `пропущено: ${missing ?? '—'}`,
  ].join('; ');
};

const coverageSummary = (counts: string): string => {
  const [expected, , scored] = counts.split('/');
  return expected && scored ? `${scored} из ${expected}` : counts;
};

const evaluatorStatusLabel = (status: PushControlRoomCheckChange['status']): string => ({
  COMPLETED: 'Завершена',
  PARTIAL: 'Частично',
  NOT_CALCULATED: 'Нет результата',
}[status]);

const evaluatorStatusTone = (
  status: PushControlRoomCheckChange['status'],
) => status === 'COMPLETED'
  ? 'success' as const
  : status === 'PARTIAL'
    ? 'warning' as const
    : 'neutral' as const;

const scoreStateLabel = (state: string | null | undefined): string => ({
  COMPLETE: 'Полный расчёт',
  INCOMPLETE: 'Неполный расчёт',
  PARTIAL: 'Частичный расчёт',
  NOT_CALCULATED: 'Не рассчитано',
}[state ?? ''] ?? 'Статус неизвестен');

const heatTone = (
  lane: PushDynamicsLane,
  index: number,
  metric: PushDynamicsMetric,
): string => {
  const value = pushDynamicsMetricValue(lane, index, metric);
  if (!finite(value)) return 'missing';
  if (metric === 'delta') {
    if (value <= -0.5) return 'risk';
    if (value < -0.05) return 'watch';
    if (value >= 0.2) return 'excellent';
    return 'stable';
  }
  if (value >= 99) return 'excellent';
  if (value >= 97) return 'good';
  if (value >= 90) return 'watch';
  return 'risk';
};

const metricText = (
  lane: PushDynamicsLane,
  index: number,
  metric: PushDynamicsMetric,
): string => {
  const value = pushDynamicsMetricValue(lane, index, metric);
  if (metric === 'delta') return formatDelta(value);
  if (metric === 'coverage') return formatPercent(value);
  return formatScore(value);
};

const checkNeedsAttention = (row: PushEvaluatorRow): boolean => (
  row.status !== 'COMPLETED' || row.score === null || row.score < 100
);

type SegmentBlock = {
  key: string;
  start: number;
  length: number;
  label: string;
};

const buildSegmentBlocks = (
  runs: PushEvaluationHistoryItem[],
  segmentByRun: ReadonlyMap<string, string>,
): SegmentBlock[] => {
  const labels = new Map<string, number>();
  const result: SegmentBlock[] = [];
  runs.forEach((run, index) => {
    const serverSegment = segmentByRun.get(run.runId);
    const key = serverSegment ?? `unknown:${run.runId}`;
    if (!labels.has(key)) labels.set(key, labels.size + 1);
    const current = result.at(-1);
    if (current?.key === key) {
      current.length += 1;
      return;
    }
    result.push({
      key,
      start: index,
      length: 1,
      label: serverSegment ? `Группа ${labels.get(key)}` : 'Сравнение недоступно',
    });
  });
  return result;
};

type ChangeListProps = {
  title: string;
  emptyText: string;
  items: PushControlRoomCheckChange[];
  value: (item: PushControlRoomCheckChange) => number | null;
  tone: 'down' | 'up' | 'coverage';
  onInspect: (item: PushControlRoomCheckChange) => void;
};

const ChangeList = ({
  title,
  emptyText,
  items,
  value,
  tone,
  onInspect,
}: ChangeListProps) => (
  <section className={styles.changeSection}>
    <h3>{title}</h3>
    {items.length > 0 ? (
      <ol>
        {items.slice(0, 3).map(item => (
          <li key={item.evaluatorCode}>
            <PushSemanticButton type="button" onClick={() => onInspect(item)}>
              <span className={styles.changeName}>{item.evaluatorName}</span>
              <strong data-tone={tone}>{formatDelta(value(item))}</strong>
              <small>{item.groupLabel}</small>
            </PushSemanticButton>
          </li>
        ))}
      </ol>
    ) : (
      <p>{emptyText}</p>
    )}
  </section>
);

export const PushQualityControlRoomWorkspace: React.FC = () => {
  const { pathname, search, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const requestedWindowDays = useMemo(() => windowDaysFromSearch(search), [search]);
  const requestedMetric = useMemo(() => metricFromSearch(search), [search]);
  const requestedRunScope = useMemo(() => runScopeFromSearch(search), [search]);
  const requestedSource = useMemo(() => sourceFromSearch(search), [search]);
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [windowDays, setWindowDays] = useState<WindowDays>(requestedWindowDays);
  const [metric, setMetric] = useState<PushDynamicsMetric>(requestedMetric);
  const [runScope, setRunScope] = useState<RunScope>(requestedRunScope);
  const [source, setSource] = useState(requestedSource);
  const [windowTo, setWindowTo] = useState(() => new Date().toISOString());
  const [inspectedRunId, setInspectedRunId] = useState<string | null>(null);
  const [selectedGroupId, setSelectedGroupId] = useState<string | null>(null);
  const [selectedEvaluatorCode, setSelectedEvaluatorCode] = useState<string | null>(null);
  const [drawerOpen, setDrawerOpen] = useState(false);
  const matrixScrollerRef = useRef<HTMLDivElement | null>(null);
  const selectedCellRef = useRef<HTMLButtonElement | null>(null);

  const dateWindow = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - windowDays);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowDays, windowTo]);

  const replaceFilters = useCallback((
    nextProjectId: string,
    nextWindowDays: WindowDays,
    nextMetric: PushDynamicsMetric,
    nextRunScope: RunScope,
    nextSource: string,
  ) => {
    const params = new URLSearchParams(search);
    if (nextProjectId) params.set('projectId', nextProjectId);
    else params.delete('projectId');
    params.set('windowDays', String(nextWindowDays));
    if (nextMetric === 'delta') params.delete('metric');
    else params.set('metric', nextMetric);
    if (nextRunScope === 'all') params.set('runScope', 'all');
    else params.delete('runScope');
    if (nextSource === 'all') params.delete('source');
    else params.set('source', nextSource);
    const query = params.toString();
    replace(`${pathname}${query ? `?${query}` : ''}`);
  }, [pathname, replace, search]);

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
    if (next !== requestedProjectId) {
      replaceFilters(next, windowDays, metric, runScope, source);
    }
  }, [
    metric,
    projectId,
    projects.data,
    replaceFilters,
    requestedProjectId,
    runScope,
    setStoredProjectId,
    source,
    storedProjectId,
    windowDays,
  ]);

  useEffect(() => setWindowDays(requestedWindowDays), [requestedWindowDays]);
  useEffect(() => setMetric(requestedMetric), [requestedMetric]);
  useEffect(() => setRunScope(requestedRunScope), [requestedRunScope]);
  useEffect(() => setSource(requestedSource), [requestedSource]);

  const history = useQuery({
    queryKey: pushQualityKeys.history(projectId, 0, HISTORY_SIZE),
    queryFn: () => listPushEvaluationHistory(projectId, 0, HISTORY_SIZE),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });
  const trend = useQuery({
    queryKey: pushQualityKeys.trends(
      projectId,
      TREND_METRIC,
      dateWindow.from,
      dateWindow.to,
    ),
    queryFn: () => getPushMetricTrends(
      projectId,
      TREND_METRIC,
      dateWindow.from,
      dateWindow.to,
    ),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });

  const eligibleRuns = useMemo(() => (history.data?.items ?? [])
    .filter(run => run.status === 'COMPLETED')
    .filter(run => runScope === 'all' || run.runType !== 'ROW_CORRECTION')
    .filter((run) => {
      const occurredAt = Date.parse(runOccurredAt(run));
      return occurredAt >= Date.parse(dateWindow.from)
        && occurredAt <= Date.parse(dateWindow.to);
    })
    .sort((left, right) => Date.parse(runOccurredAt(left)) - Date.parse(runOccurredAt(right))), [
    dateWindow.from,
    dateWindow.to,
    history.data?.items,
    runScope,
  ]);
  const sources = useMemo(() => Array.from(new Set(
    eligibleRuns.map(run => run.sourceFilename).filter(
      (value): value is string => Boolean(value),
    ),
  )).sort((left, right) => left.localeCompare(right, 'ru')), [eligibleRuns]);
  const runs = useMemo(() => eligibleRuns
    .filter(run => source === 'all' || run.sourceFilename === source)
    .slice(-MAX_RUNS), [eligibleRuns, source]);

  useEffect(() => {
    if (source === 'all' || sources.includes(source)) return;
    setSource('all');
    replaceFilters(projectId, windowDays, metric, runScope, 'all');
  }, [metric, projectId, replaceFilters, runScope, source, sources, windowDays]);

  const summaryQueries = useQueries({
    queries: runs.map(run => ({
      queryKey: pushQualityKeys.evaluatorResultsSummary(run.runId),
      queryFn: () => getPushEvaluatorResultsSummary(run.runId),
      ...pushIdentityQuery,
    })),
  });
  const summariesByRun = useMemo(() => new Map<string, PushEvaluatorResultSummary>(
    summaryQueries.flatMap((query, index) => query.data
      && query.isSuccess
      ? [[runs[index]!.runId, query.data] as const]
      : []),
  ), [runs, summaryQueries]);
  const segmentByRun = useMemo(() => new Map(
    (!trend.isError ? trend.data?.points ?? [] : [])
      .map(point => [point.runId, point.segment]),
  ), [trend.data?.points, trend.isError]);
  const lanes = useMemo(() => buildUiGroupLanes(
    runs,
    summariesByRun,
    segmentByRun,
  ), [runs, segmentByRun, summariesByRun]);

  const latestRunId = runs.at(-1)?.runId ?? null;
  useEffect(() => {
    if (!latestRunId) {
      setInspectedRunId(null);
      setDrawerOpen(false);
      return;
    }
    if (!runs.some(run => run.runId === inspectedRunId)) {
      setInspectedRunId(latestRunId);
      setSelectedGroupId(null);
      setSelectedEvaluatorCode(null);
      setDrawerOpen(false);
    }
  }, [inspectedRunId, latestRunId, runs]);

  const inspectedRun = runs.find(run => run.runId === inspectedRunId)
    ?? runs.at(-1)
    ?? null;
  const inspectedIndex = inspectedRun
    ? runs.findIndex(run => run.runId === inspectedRun.runId)
    : -1;
  const baselineRun = findPreviousComparablePushRun(
    runs,
    inspectedRun?.runId ?? null,
    segmentByRun,
  );
  const overallDelta = finite(inspectedRun?.totalScore) && finite(baselineRun?.totalScore)
    ? inspectedRun.totalScore - baselineRun.totalScore
    : null;

  const explanationQuery = useQuery({
    queryKey: pushQualityKeys.scoreExplanation(inspectedRun?.runId ?? ''),
    queryFn: () => getPushScoreExplanation(inspectedRun!.runId),
    enabled: Boolean(inspectedRun),
    ...pushIdentityQuery,
  });
  const explanation = explanationQuery.data && 'numericScore' in explanationQuery.data
    && !explanationQuery.isError
    ? explanationQuery.data as PushScoreExplanationV1
    : null;
  const currentSummaryQuery = inspectedIndex >= 0
    ? summaryQueries[inspectedIndex]
    : undefined;
  const currentSummary = inspectedRun
    ? summariesByRun.get(inspectedRun.runId) ?? null
    : null;
  const baselineIndex = baselineRun
    ? runs.findIndex(run => run.runId === baselineRun.runId)
    : -1;
  const baselineSummaryQuery = baselineIndex >= 0
    ? summaryQueries[baselineIndex]
    : undefined;
  const baselineSummary = baselineRun
    ? summariesByRun.get(baselineRun.runId) ?? null
    : null;
  const changes = useMemo(() => buildPushControlRoomCheckChanges(
    currentSummary,
    baselineSummary,
  ), [baselineSummary, currentSummary]);
  const regressions = changes.filter(item => finite(item.delta) && item.delta < -0.05);
  const improvements = [...changes]
    .filter(item => finite(item.delta) && item.delta > 0.05)
    .sort((left, right) => (right.delta ?? 0) - (left.delta ?? 0));
  const coverageLosses = [...changes]
    .filter(item => finite(item.coverageDelta) && item.coverageDelta < -0.05)
    .sort((left, right) => (left.coverageDelta ?? 0) - (right.coverageDelta ?? 0));
  const trustSignals = buildPushControlRoomTrustSignals(inspectedRun, explanation);
  const verdictCounts = pushControlRoomVerdictCounts(explanation);
  const formulaCoverage = pushControlRoomCoveragePercent(explanation);
  const paradox = hasPushControlRoomParadox(inspectedRun, explanation);
  const segmentBlocks = buildSegmentBlocks(runs, segmentByRun);
  const comparisonGroupLabelByKey = new Map(
    segmentBlocks.map(block => [block.key, block.label]),
  );
  const inspectedComparisonGroup = inspectedRun
    ? comparisonGroupLabelByKey.get(segmentByRun.get(inspectedRun.runId) ?? '')
      ?? 'Сравнение недоступно'
    : 'Сравнение недоступно';
  const explanationAvailable = explanationQuery.isSuccess && explanation !== null;
  const explanationUnavailable = explanationQuery.isError
    || (explanationQuery.isSuccess && explanation === null);
  const comparisonUnavailable = trend.isError
    || Boolean(currentSummaryQuery?.isError)
    || Boolean(baselineRun && baselineSummaryQuery?.isError);
  const comparisonPending = trend.isPending
    || Boolean(currentSummaryQuery?.isPending)
    || Boolean(baselineRun && baselineSummaryQuery?.isPending);
  const comparisonStateMessage = comparisonUnavailable
    ? 'Сравнение недоступно: часть данных не загрузилась.'
    : comparisonPending
      ? 'Сравниваем с предыдущим аудитом с теми же настройками…'
      : baselineRun
        ? null
        : 'Нет предыдущего аудита с теми же настройками.';

  const matrixMetricLabel = metric === 'delta'
    ? 'Изменение к предыдущему аудиту'
    : metric === 'coverage'
      ? 'Покрытие, %'
      : 'Оценка, от 0 до 100';
  const matrixLegendItems = metric === 'delta'
    ? [
      { tone: 'risk', label: 'снижение на 0,50 и больше' },
      { tone: 'watch', label: 'снижение менее чем на 0,50' },
      { tone: 'stable', label: 'без заметного изменения' },
      { tone: 'excellent', label: 'рост на 0,20 и больше' },
      { tone: 'missing', label: 'нет данных для сравнения' },
    ]
    : [
      { tone: 'risk', label: 'ниже 90' },
      { tone: 'watch', label: 'от 90 до 96,99' },
      { tone: 'good', label: 'от 97 до 98,99' },
      { tone: 'excellent', label: 'от 99 до 100' },
      { tone: 'missing', label: 'нет данных' },
    ];

  const selectedLane = lanes.find(lane => lane.id === selectedGroupId) ?? null;
  const selectedPoint = selectedLane?.points.find(
    point => point.runId === inspectedRun?.runId,
  ) ?? null;
  const selectedGroupChanges = changes.filter(item => item.groupCode === selectedGroupId);
  const primaryChange = selectedGroupChanges.find(
    item => item.evaluatorCode === selectedEvaluatorCode,
  ) ?? selectedGroupChanges[0] ?? null;

  const evaluatorRows = useQuery({
    queryKey: pushQualityKeys.evaluatorRows(
      inspectedRun?.runId ?? '',
      primaryChange?.evaluatorCode ?? '',
      0,
      25,
    ),
    queryFn: () => getPushEvaluatorRows(
      inspectedRun!.runId,
      primaryChange!.evaluatorCode,
      0,
      25,
    ),
    enabled: drawerOpen && Boolean(inspectedRun && primaryChange),
    ...pushIdentityQuery,
  });
  const attentionRows = (evaluatorRows.data?.items ?? []).filter(checkNeedsAttention);
  const reasonCounts = useMemo(() => {
    const counts = new Map<string, number>();
    attentionRows.forEach((row) => {
      const reason = humanizePushEvaluatorReason(row.reason)?.trim();
      if (reason) counts.set(reason, (counts.get(reason) ?? 0) + 1);
    });
    return Array.from(counts, ([reason, count]) => ({ reason, count }))
      .sort((left, right) => right.count - left.count)
      .slice(0, 4);
  }, [attentionRows]);

  const summariesLoading = summaryQueries.some(query => query.isPending);
  const summariesFailed = summaryQueries.filter(query => query.isError).length;
  const failedDataSources = pushControlRoomFailedDataSources({
    trendFailed: trend.isError,
    explanationFailed: explanationUnavailable,
    failedSummaryCount: summariesFailed,
  });
  const refreshing = history.isFetching
    || trend.isFetching
    || summaryQueries.some(query => query.isFetching)
    || explanationQuery.isFetching;
  const matrixStyle = {
    '--control-room-run-count': runs.length,
    minWidth: `${224 + runs.length * 84}px`,
  } as CSSProperties;
  const rovingGroupId = selectedGroupId ?? lanes[0]?.id ?? null;

  useEffect(() => {
    if (!inspectedRunId || !rovingGroupId) return undefined;
    const frame = window.requestAnimationFrame(() => {
      const scroller = matrixScrollerRef.current;
      const cell = selectedCellRef.current;
      if (!scroller || !cell) return;
      const frozenColumnWidth = 224;
      const visibleLeft = scroller.scrollLeft + frozenColumnWidth;
      const visibleRight = scroller.scrollLeft + scroller.clientWidth;
      const cellLeft = cell.offsetLeft;
      const cellRight = cellLeft + cell.offsetWidth;
      if (cellLeft < visibleLeft) {
        scroller.scrollTo({ left: Math.max(0, cellLeft - frozenColumnWidth - 8) });
      } else if (cellRight > visibleRight) {
        scroller.scrollTo({ left: cellRight - scroller.clientWidth + 8 });
      }
    });
    return () => window.cancelAnimationFrame(frame);
  }, [drawerOpen, inspectedRunId, rovingGroupId]);

  const changeProject = (next: string) => {
    setProjectId(next);
    if (next) setStoredProjectId(next);
    setWindowTo(new Date().toISOString());
    setInspectedRunId(null);
    setDrawerOpen(false);
    replaceFilters(next, windowDays, metric, runScope, source);
  };
  const changeWindow = (next: WindowDays) => {
    setWindowDays(next);
    setWindowTo(new Date().toISOString());
    setInspectedRunId(null);
    replaceFilters(projectId, next, metric, runScope, source);
  };
  const changeMetric = (next: string) => {
    const value = next as PushDynamicsMetric;
    setMetric(value);
    replaceFilters(projectId, windowDays, value, runScope, source);
  };
  const changeRunScope = (next: RunScope) => {
    setRunScope(next);
    setInspectedRunId(null);
    replaceFilters(projectId, windowDays, metric, next, source);
  };
  const changeSource = (next: string) => {
    setSource(next);
    setInspectedRunId(null);
    replaceFilters(projectId, windowDays, metric, runScope, next);
  };
  const refresh = () => {
    setWindowTo(new Date().toISOString());
    void Promise.all([
      history.refetch(),
      trend.refetch(),
      explanationQuery.refetch(),
      ...summaryQueries.map(query => query.refetch()),
    ]);
  };
  const retryFailedData = () => {
    const retries = [
      ...(trend.isError ? [trend.refetch()] : []),
      ...(explanationUnavailable ? [explanationQuery.refetch()] : []),
      ...summaryQueries.filter(query => query.isError).map(query => query.refetch()),
    ];
    void Promise.all(retries);
  };
  const focusMatrixCell = (rowIndex: number, columnIndex: number) => {
    window.requestAnimationFrame(() => {
      matrixScrollerRef.current
        ?.querySelector<HTMLButtonElement>(
          `[data-matrix-row="${rowIndex}"][data-matrix-column="${columnIndex}"]`,
        )
        ?.focus();
    });
  };
  const handleMatrixKeyDown = (
    event: React.KeyboardEvent<HTMLButtonElement>,
    rowIndex: number,
    columnIndex: number,
  ) => {
    let nextRow = rowIndex;
    let nextColumn = columnIndex;
    if (event.key === 'ArrowUp') nextRow = Math.max(0, rowIndex - 1);
    else if (event.key === 'ArrowDown') nextRow = Math.min(lanes.length - 1, rowIndex + 1);
    else if (event.key === 'ArrowLeft') nextColumn = Math.max(0, columnIndex - 1);
    else if (event.key === 'ArrowRight') nextColumn = Math.min(runs.length - 1, columnIndex + 1);
    else if (event.key === 'Home') nextColumn = 0;
    else if (event.key === 'End') nextColumn = runs.length - 1;
    else return;
    event.preventDefault();
    const nextLane = lanes[nextRow];
    const nextRun = runs[nextColumn];
    if (!nextLane || !nextRun) return;
    setSelectedGroupId(nextLane.id);
    setSelectedEvaluatorCode(null);
    setInspectedRunId(nextRun.runId);
    focusMatrixCell(nextRow, nextColumn);
  };
  const inspectCheck = (item: PushControlRoomCheckChange) => {
    setSelectedGroupId(item.groupCode);
    setSelectedEvaluatorCode(item.evaluatorCode);
    setDrawerOpen(true);
  };
  const inspectCell = (lane: PushDynamicsLane, runId: string) => {
    setInspectedRunId(runId);
    setSelectedGroupId(lane.id);
    setSelectedEvaluatorCode(null);
    setDrawerOpen(true);
  };
  const auditHref = inspectedRun
    ? `/ai-agent-testing/push-quality/${encodeURIComponent(inspectedRun.runId)}`
      + `?projectId=${encodeURIComponent(projectId)}`
    : null;
  const evaluatorHref = primaryChange
    ? `/ai-agent-testing/push-quality/evaluators?projectId=${encodeURIComponent(projectId)}`
      + `&peek=${encodeURIComponent(primaryChange.evaluatorCode)}`
    : null;
  const rowEvidenceHref = (row: PushEvaluatorRow): string => {
    const rowHref = buildPushQualityRowNextRoute({
      runId: inspectedRun!.runId,
      rowId: row.rowId,
      rowEvaluationId: row.rowEvaluationId ?? undefined,
    });
    const withProject = `${rowHref}?projectId=${encodeURIComponent(projectId)}`;
    return buildPushQualityEvaluatorAnalysisRoute(
      withProject,
      primaryChange!.evaluatorCode,
    );
  };
  const actionChecks = regressions.length > 0
    ? regressions
    : changes.filter(item => item.status !== 'COMPLETED' || item.affectedRows > 0);
  return (
    <PushQualitySectionShell
      activeSection="control-room"
      title="Диспетчерская"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div
        className={styles.page}
        data-push-quality-control-room
        data-drawer-open={drawerOpen && Boolean(inspectedRun && selectedLane) || undefined}
      >
        <div className={styles.inner}>
          <header className={styles.pageHeading}>
            <div>
              <h1>Обзор качества аудитов</h1>
              <p>
                Сравните оценки, полноту проверок и итоговые решения за выбранный период.
              </p>
            </div>
            <div className={styles.headingActions}>
              <PushButton
                appearance="secondary"
                icon={<RefreshCw aria-hidden="true" />}
                onClick={refresh}
                disabled={!projectId || refreshing}
              >
                {refreshing ? 'Обновляем…' : 'Обновить'}
              </PushButton>
              {inspectedRun && (
                <PushButton
                  as="a"
                  appearance="secondary"
                  icon={<Download aria-hidden="true" />}
                  href={getPushEvaluatorResultsExportUrl(inspectedRun.runId)}
                >
                  Экспорт аудита
                </PushButton>
              )}
            </div>
          </header>

          {projectId && (
            <section className={styles.toolbar} aria-label="Параметры диспетчерской качества">
              <div className={styles.filters}>
                <FilterField label="Период">
                  <FilterSelect
                    aria-label="Период"
                    value={windowDays}
                    onChange={event => changeWindow(Number(event.target.value) as WindowDays)}
                  >
                    {WINDOWS.map(days => (
                      <option key={days} value={days}>Последние {days} дней</option>
                    ))}
                  </FilterSelect>
                </FilterField>
                <FilterField label="Запуски">
                  <FilterSelect
                    aria-label="Тип запусков"
                    value={runScope}
                    onChange={event => changeRunScope(event.target.value as RunScope)}
                  >
                    <option value="batch">Только пакетные</option>
                    <option value="all">Включая коррекции</option>
                  </FilterSelect>
                </FilterField>
                <FilterField label="Источник">
                  <FilterSelect
                    aria-label="Источник"
                    value={source}
                    onChange={event => changeSource(event.target.value)}
                  >
                    <option value="all">Все источники</option>
                    {sources.map(value => (
                      <option key={value} value={value}>{value}</option>
                    ))}
                  </FilterSelect>
                </FilterField>
              </div>
              <div className={styles.metricControl}>
                <span className={styles.metricLabel}>Что показывать в ячейках</span>
                <ToggleGroup
                  options={METRIC_OPTIONS}
                  activeOption={metric}
                  onChange={changeMetric}
                  size="sm"
                  persistState={false}
                  ariaLabel="Показатель в ячейках"
                />
              </div>
              <details className={styles.readingGuide}>
                <summary>
                  <span>
                    <CircleHelp aria-hidden="true" />
                    Как читать показатели
                  </span>
                  <ChevronDown className={styles.guideChevron} aria-hidden="true" />
                </summary>
                <div className={styles.readingGuideContent}>
                  <p><strong>Оценка</strong> — средний результат от 0 до 100.</p>
                  <p><strong>Изменение</strong> — разница с предыдущим аудитом из той же группы сравнения.</p>
                  <p><strong>Покрытие</strong> — доля данных, вошедших в расчёт.</p>
                  <p><strong>Итог</strong> — решение системы; проверяйте его даже при высокой оценке.</p>
                </div>
              </details>
            </section>
          )}

          {!projectId && projects.isFetching && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Загружаем проекты…" />
            </div>
          )}
          {!projectId && projects.isError && (
            <PushFeedbackBanner intent="error" className={styles.pageState}>
              <PushFeedbackBody>
                {pushErrorText(projects.error, 'Не удалось загрузить список проектов')}
                <PushButton appearance="transparent" onClick={() => void projects.refetch()}>
                  Повторить
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {!projectId && projects.isSuccess && projects.data.length === 0 && (
            <PushFeedbackBanner intent="info" className={styles.pageState}>
              <PushFeedbackBody>Проектов для push-аудита пока нет.</PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && history.isPending && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Собираем историю аудитов…" />
            </div>
          )}
          {projectId && history.isError && (
            <PushFeedbackBanner intent="error" className={styles.pageState}>
              <PushFeedbackBody>
                {pushErrorText(history.error, 'Не удалось загрузить историю аудитов')}
                <PushButton appearance="transparent" onClick={() => void history.refetch()}>
                  Повторить
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && history.isSuccess && runs.length === 0 && (
            <PushFeedbackBanner intent="info" className={styles.pageState}>
              <PushFeedbackBody>
                За выбранный период нет завершённых аудитов с такими фильтрами.
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && runs.length > 0 && summariesLoading && summariesByRun.size === 0 && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Загружаем оценки и полноту проверок…" />
            </div>
          )}

          {projectId && runs.length > 0 && lanes.length > 0 && inspectedRun && (
            <>
              {failedDataSources.length > 0 && (
                <PushFeedbackBanner intent="warning" className={styles.partialBanner}>
                  <PushFeedbackBody>
                    <span>
                      Часть данных не загрузилась: {failedDataSources.join(', ')}. Зависимые
                      показатели скрыты; аудиты без подтверждённой группы не сравниваются.
                    </span>
                    <PushButton
                      appearance="transparent"
                      onClick={retryFailedData}
                      disabled={refreshing}
                    >
                      Повторить загрузку
                    </PushButton>
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}

              <section className={styles.balanceBand} aria-label="Баланс качества выбранного аудита">
                <dl className={styles.metricsRow}>
                  <div>
                    <dt>Аудитов в периоде</dt>
                    <dd>{runs.length}</dd>
                  </div>
                  <div>
                    <dt>Завершённых</dt>
                    <dd>{runs.filter(run => run.status === 'COMPLETED').length}</dd>
                  </div>
                  <div>
                    <dt>Итог</dt>
                    <dd>
                      <PushStatusBadge
                        tone={verdictTone(inspectedRun.verdict)}
                        title={pushMachineValueLabel(inspectedRun.verdict)}
                      >
                        {verdictLabel(inspectedRun.verdict)}
                      </PushStatusBadge>
                    </dd>
                  </div>
                  <div>
                    <dt>Оценка</dt>
                    <dd>{formatScore(inspectedRun.totalScore)}</dd>
                  </div>
                  <div>
                    <dt>Изменение к предыдущему</dt>
                    <dd data-tone={finite(overallDelta) ? overallDelta < -0.05 ? 'down' : 'up' : undefined}>
                      {formatDelta(overallDelta)}
                    </dd>
                  </div>
                  <div>
                    <dt>Данные в расчёте</dt>
                    <dd className={!explanationAvailable ? styles.unavailableValue : undefined}>
                      {explanationAvailable
                        ? formatPercent(formulaCoverage)
                        : explanationQuery.isPending ? 'Загрузка…' : 'Недоступно'}
                    </dd>
                    <small>
                      {explanationAvailable
                        ? scoreStateLabel(explanation?.numericScore?.scoreState)
                        : 'Нет подтверждённого расчёта'}
                    </small>
                  </div>
                  <div>
                    <dt>Выполнено проверок</dt>
                    <dd>{inspectedRun.completedChecks} из {inspectedRun.totalChecks}</dd>
                    <small>выполнено из запланированных</small>
                  </div>
                  <div className={styles.verdictMix}>
                    <dt>Решения по строкам</dt>
                    <dd>
                      {explanationAvailable ? (
                        <>
                          <span data-tone="pass">Пройдено: {verdictCounts.PASS}</span>
                          <span data-tone="warn">Замечания: {verdictCounts.WARN}</span>
                          <span data-tone="review">Проверить: {verdictCounts.REVIEW}</span>
                          <span data-tone="block">Заблокировано: {verdictCounts.BLOCK}</span>
                        </>
                      ) : (
                        <span className={styles.unavailableValue}>
                          {explanationQuery.isPending ? 'Загрузка…' : 'Недоступно'}
                        </span>
                      )}
                    </dd>
                  </div>
                  <div>
                    <dt>Причины проверить</dt>
                    <dd
                      className={!explanationAvailable ? styles.unavailableValue : undefined}
                      data-tone={explanationAvailable ? trustSignals.length > 0 ? 'down' : 'up' : undefined}
                    >
                      {explanationAvailable
                        ? trustSignals.length
                        : explanationQuery.isPending ? 'Загрузка…' : 'Недоступно'}
                    </dd>
                  </div>
                </dl>
                <div className={styles.balanceFooter}>
                  <span>Обновлено {formatFreshness(runOccurredAt(inspectedRun), windowTo)}</span>
                  <span>Токены модели: {formatCompactTableNumber(inspectedRun.totalTokens)}</span>
                  <span>Время аудита: {formatPushDuration(inspectedRun.durationMillis)}</span>
                  {paradox && (
                    <p role="status">
                      <AlertTriangle aria-hidden="true" />
                      Высокая средняя оценка не означает готовность: {trustSignals.map(item => item.label.toLocaleLowerCase('ru-RU')).join('; ')}.
                    </p>
                  )}
                </div>
              </section>

              <div className={styles.boardGrid}>
                <section className={styles.matrixPanel} aria-labelledby="control-room-matrix-title">
                  <header className={styles.panelHeader}>
                    <div>
                      <h2 id="control-room-matrix-title">Качество по группам и аудитам</h2>
                      <p>
                        {runs.length} аудитов · {formatComparisonGroupCount(segmentBlocks.length)} · штриховка означает, что сравнение недоступно
                      </p>
                    </div>
                    <span>{matrixMetricLabel}</span>
                  </header>
                  <div className={styles.matrixScroller} ref={matrixScrollerRef}>
                    <div
                      className={styles.matrixCanvas}
                      style={matrixStyle}
                      role="grid"
                      aria-label={`Качество по группам и аудитам, показатель: ${matrixMetricLabel.toLocaleLowerCase('ru-RU')}`}
                      aria-rowcount={lanes.length + 1}
                      aria-colcount={runs.length + 1}
                    >
                      <div className={`${styles.matrixGrid} ${styles.segmentRow}`} role="presentation">
                        <span className={styles.segmentCorner}>Группы сравнения</span>
                        {segmentBlocks.map(block => (
                          <span
                            key={`${block.key}-${block.start}`}
                            className={styles.segmentLabel}
                            style={{ gridColumn: `${block.start + 2} / span ${block.length}` }}
                            title={`${block.label}: аудиты с одинаковыми настройками`}
                          >
                            {block.label}
                          </span>
                        ))}
                      </div>
                      <div className={`${styles.matrixGrid} ${styles.runHeader}`} role="row">
                        <div className={styles.matrixCorner} role="columnheader">
                          <strong>Группа качества</strong>
                          <span>6 групп качества</span>
                        </div>
                        {runs.map((run, index) => (
                          <div
                            key={run.runId}
                            className={styles.runCellHeader}
                            role="columnheader"
                            data-active={run.runId === inspectedRun.runId || undefined}
                            title={`${run.sourceFilename ?? run.runId} · ${formatDateTime(runOccurredAt(run))}`}
                          >
                            <strong>Аудит {index + 1}</strong>
                            <span>{formatDate(runOccurredAt(run))}</span>
                            <small
                              data-tone={verdictTone(run.verdict)}
                              title={pushMachineValueLabel(run.verdict)}
                            >
                              {verdictLabel(run.verdict)}
                            </small>
                          </div>
                        ))}
                      </div>
                      <div className={styles.lanes} role="rowgroup">
                        {lanes.map((lane, laneIndex) => {
                          const selectedPointForLane = lane.points.find(
                            point => point.runId === inspectedRun.runId,
                          );
                          return (
                            <div key={lane.id} className={`${styles.matrixGrid} ${styles.laneRow}`} role="row">
                              <div className={styles.laneHeading} role="rowheader">
                                <strong>{lane.label}</strong>
                                <span>
                                  Проверок: {selectedPointForLane?.checkCount ?? 0} · оценка: {formatScore(selectedPointForLane?.score)}
                                </span>
                              </div>
                              {lane.points.map((point, index) => {
                                const segment = segmentByRun.get(point.runId) ?? `unknown:${point.runId}`;
                                const previousSegment = index > 0
                                  ? segmentByRun.get(lane.points[index - 1]!.runId)
                                    ?? `unknown:${lane.points[index - 1]!.runId}`
                                  : segment;
                                const active = rovingGroupId === lane.id
                                  && inspectedRun.runId === point.runId;
                                return (
                                  <PushSemanticButton
                                    key={point.runId}
                                    ref={active ? selectedCellRef : undefined}
                                    type="button"
                                    role="gridcell"
                                    className={styles.heatCell}
                                    data-tone={heatTone(lane, index, metric)}
                                    data-active={active || undefined}
                                    data-segment-start={index > 0 && segment !== previousSegment || undefined}
                                    data-matrix-row={laneIndex}
                                    data-matrix-column={index}
                                    tabIndex={active ? 0 : -1}
                                    onClick={() => inspectCell(lane, point.runId)}
                                    onKeyDown={event => handleMatrixKeyDown(event, laneIndex, index)}
                                    aria-label={`${lane.label}, аудит ${index + 1}, ${matrixMetricLabel.toLocaleLowerCase('ru-RU')}: ${metricText(lane, index, metric)}, ошибок: ${point.failedRows}`}
                                    aria-selected={active}
                                    aria-expanded={active ? drawerOpen : false}
                                    aria-controls={active ? 'control-room-cell-details' : undefined}
                                    title={`${lane.label} · ${formatDateTime(point.occurredAt)} · оценка ${formatScore(point.score)} · покрытие ${formatPercent(point.coverage)} · ошибок: ${point.failedRows}`}
                                  >
                                    <span>{metricText(lane, index, metric)}</span>
                                    {point.failedRows > 0 && <small>{point.failedRows}</small>}
                                  </PushSemanticButton>
                                );
                              })}
                            </div>
                          );
                        })}
                      </div>
                    </div>
                  </div>
                  <footer className={styles.matrixLegend}>
                    {matrixLegendItems.map(item => (
                      <span className={styles.legendItem} key={item.tone}>
                        <i data-tone={item.tone} aria-hidden="true" />
                        {item.label}
                      </span>
                    ))}
                  </footer>
                </section>

                <aside className={styles.changesPanel} aria-labelledby="control-room-changes-title">
                  <header>
                    <h2 id="control-room-changes-title">Сравнение с предыдущим аудитом</h2>
                    <span>{formatDateTime(runOccurredAt(inspectedRun))}</span>
                  </header>
                  {comparisonStateMessage ? (
                    <p className={styles.comparisonState}>{comparisonStateMessage}</p>
                  ) : (
                    <>
                      <ChangeList
                        title="Наибольшее снижение"
                        emptyText="Снижение не обнаружено."
                        items={regressions}
                        value={item => item.delta}
                        tone="down"
                        onInspect={inspectCheck}
                      />
                      <ChangeList
                        title="Наибольший рост"
                        emptyText="Рост не обнаружен."
                        items={improvements}
                        value={item => item.delta}
                        tone="up"
                        onInspect={inspectCheck}
                      />
                      <ChangeList
                        title="Снижение покрытия"
                        emptyText="Покрытие не снизилось."
                        items={coverageLosses}
                        value={item => item.coverageDelta}
                        tone="coverage"
                        onInspect={inspectCheck}
                      />
                    </>
                  )}
                </aside>
              </div>

              <section className={styles.tablePanel} aria-labelledby="control-room-table-title">
                <header className={styles.panelHeader}>
                  <div>
                    <h2 id="control-room-table-title">Проверки, требующие внимания</h2>
                    <p>
                      Сначала показаны ухудшения, затем ошибки и проверки с пропущенными строками.
                    </p>
                  </div>
                  <span>Найдено: {actionChecks.length}</span>
                </header>
                {actionChecks.length > 0 ? (
                  <div className={styles.tableScroller}>
                    <table>
                      <thead>
                        <tr>
                          <th>{PUSH_QUALITY_COLUMN_LABELS.evaluatorName}</th>
                          <th>Текущая оценка</th>
                          <th>Изменение</th>
                          <th title="Оценено строк из ожидавшихся; подробности доступны при наведении">Оценено строк</th>
                          <th>Проблемных строк</th>
                          <th>Группа</th>
                          <th>Статус</th>
                        </tr>
                      </thead>
                      <tbody>
                        {actionChecks.slice(0, 10).map(item => (
                          <tr key={item.evaluatorCode}>
                            <td>
                              <PushSemanticButton type="button" onClick={() => inspectCheck(item)}>
                                {item.evaluatorName}
                              </PushSemanticButton>
                            </td>
                            <td>{formatScore(item.currentScore)}</td>
                            <td data-tone={finite(item.delta) && item.delta < -0.05 ? 'down' : 'neutral'}>
                              {formatDelta(item.delta)}
                            </td>
                            <td title={coverageDetails(item.coverageCounts)}>
                              {coverageSummary(item.coverageCounts)}
                            </td>
                            <td>{item.affectedRows}</td>
                            <td>{item.groupLabel}</td>
                            <td>
                              <TableStatusBadge
                                tone={evaluatorStatusTone(item.status)}
                                data-status={item.status}
                                title={evaluatorStatusLabel(item.status)}
                              >
                                {evaluatorStatusLabel(item.status)}
                              </TableStatusBadge>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                ) : currentSummaryQuery?.isError ? (
                  <div className={styles.tableUnavailable}>
                    <p>Данные проверок выбранного аудита недоступны.</p>
                    <PushButton appearance="transparent" onClick={() => void currentSummaryQuery.refetch()}>
                      Повторить
                    </PushButton>
                  </div>
                ) : currentSummaryQuery?.isPending ? (
                  <p className={styles.tableEmpty}>Загружаем проверки выбранного аудита…</p>
                ) : (
                  <p className={styles.tableEmpty}>
                    В этом аудите нет проверок с ухудшением, ошибками или пропущенными строками.
                  </p>
                )}
              </section>
            </>
          )}
        </div>
      </div>

      <DetailsDrawer
        open={drawerOpen && Boolean(inspectedRun && selectedLane)}
        onOpenChange={setDrawerOpen}
        title={selectedLane && inspectedRun
          ? `${selectedLane.label} — аудит ${inspectedIndex + 1}`
          : 'Детали ячейки'}
        position="end"
        size="small"
        variant="peek"
        actions={(
          <>
            {evaluatorHref && (
              <PushButton as="a" appearance="secondary" href={evaluatorHref}>
                Открыть проверку
              </PushButton>
            )}
            {auditHref && (
              <PushButton
                as="a"
                appearance="primary"
                href={auditHref}
                icon={<ExternalLink aria-hidden="true" />}
              >
                Открыть аудит
              </PushButton>
            )}
          </>
        )}
        drawerClassName={styles.drawer}
      >
        {inspectedRun && selectedLane && (
          <div className={styles.drawerBody} id="control-room-cell-details">
            <section className={styles.drawerSection}>
              <dl className={styles.drawerFacts}>
                <div>
                  <dt>Аудит и файл</dt>
                  <dd>{inspectedRun.sourceFilename ?? inspectedRun.runId}</dd>
                </div>
                <div>
                  <dt>Группа сравнения</dt>
                  <dd>
                    {inspectedComparisonGroup} · {baselineRun ? 'есть предыдущий аудит' : 'нет предыдущего аудита'}
                  </dd>
                </div>
                <div>
                  <dt>Оценка группы</dt>
                  <dd>{formatScore(selectedPoint?.score)}</dd>
                </div>
                <div>
                  <dt>Изменение группы</dt>
                  <dd data-tone={selectedLane && inspectedIndex >= 0 && (pushDynamicsDelta(selectedLane.points, inspectedIndex) ?? 0) < -0.05 ? 'down' : 'neutral'}>
                    {selectedLane && inspectedIndex >= 0
                      ? formatDelta(pushDynamicsDelta(selectedLane.points, inspectedIndex))
                      : '—'}
                  </dd>
                </div>
                <div>
                  <dt>Покрытие группы</dt>
                  <dd>{formatPercent(selectedPoint?.coverage)}</dd>
                </div>
                <div>
                  <dt>Проверок</dt>
                  <dd>{selectedPoint?.checkCount ?? 0}</dd>
                </div>
                <div>
                  <dt>Ошибок</dt>
                  <dd>{selectedPoint?.failedRows ?? 0}</dd>
                </div>
              </dl>
            </section>

            {primaryChange && (
              <section className={styles.drawerSection}>
                <h3>{primaryChange.evaluatorName}</h3>
                <dl className={styles.checkFacts}>
                  <div><dt>Оценка</dt><dd>{formatScore(primaryChange.currentScore)}</dd></div>
                  <div><dt>Изменение</dt><dd>{formatDelta(primaryChange.delta)}</dd></div>
                  <div>
                    <dt>Оценено строк</dt>
                    <dd title={coverageDetails(primaryChange.coverageCounts)}>
                      {coverageSummary(primaryChange.coverageCounts)}
                    </dd>
                  </div>
                  <div><dt>Статус</dt><dd>{evaluatorStatusLabel(primaryChange.status)}</dd></div>
                  <div><dt>Токены</dt><dd>{formatCompactTableNumber(primaryChange.inputTokens + primaryChange.outputTokens)}</dd></div>
                  <div><dt>Длительность</dt><dd>{formatPushDuration(primaryChange.durationMillis)}</dd></div>
                </dl>
                {primaryChange.evaluatorDescription && (
                  <p className={styles.drawerDescription}>{primaryChange.evaluatorDescription}</p>
                )}
              </section>
            )}

            <section className={styles.drawerSection} id="control-room-rows">
              <h3>Причины и затронутые строки</h3>
              {!primaryChange && (
                <p className={styles.drawerEmpty}>В этой группе нет детализации проверок.</p>
              )}
              {primaryChange && evaluatorRows.isPending && (
                <PushSpinner label="Загружаем строки проверки…" />
              )}
              {primaryChange && evaluatorRows.isError && (
                <PushFeedbackBanner intent="error">
                  <PushFeedbackBody>
                    Не удалось загрузить строки проверки.
                    <PushButton appearance="transparent" onClick={() => void evaluatorRows.refetch()}>
                      Повторить
                    </PushButton>
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              {primaryChange && evaluatorRows.isSuccess && (
                <>
                  {reasonCounts.length > 0 && (
                    <ul className={styles.reasonList}>
                      {reasonCounts.map(item => (
                        <li key={item.reason}>
                          <span>{item.reason}</span>
                          <strong>{item.count}</strong>
                        </li>
                      ))}
                    </ul>
                  )}
                  {attentionRows.length > 0 ? (
                    <div className={styles.affectedRows}>
                      {attentionRows.slice(0, 6).map(row => (
                        <a key={row.rowId} href={rowEvidenceHref(row)}>
                          <span>Строка {row.rowNumber}</span>
                          <strong>
                            {row.score === null
                              ? pushMachineValueLabel(row.status)
                              : formatScore(row.score)}
                          </strong>
                          <ExternalLink aria-hidden="true" />
                        </a>
                      ))}
                    </div>
                  ) : (
                    <p className={styles.drawerEmpty}>
                      В первых 25 результатах нет строк, требующих внимания.
                    </p>
                  )}
                  <small className={styles.drawerFootnote}>
                    Показаны строки внимания из первых 25 результатов; полный список доступен в аудите.
                  </small>
                </>
              )}
            </section>

            {trustSignals.length > 0 && (
              <section className={`${styles.drawerSection} ${styles.trustWarning}`}>
                <AlertTriangle aria-hidden="true" />
                <div>
                  <h3>Высокая средняя оценка не означает готовность</h3>
                  <ul>
                    {trustSignals.map(signal => <li key={signal.code}>{signal.label}</li>)}
                  </ul>
                </div>
              </section>
            )}
          </div>
        )}
      </DetailsDrawer>
    </PushQualitySectionShell>
  );
};

export default PushQualityControlRoomWorkspace;
