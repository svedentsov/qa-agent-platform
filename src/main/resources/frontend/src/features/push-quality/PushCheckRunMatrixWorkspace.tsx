import {
  useInfiniteQuery, useQueries, useQuery } from '@tanstack/react-query';
import {
  ChevronDown,
  ChevronRight,
  ExternalLink,
  PanelRightClose,
  PanelRightOpen,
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
import { SearchInput } from '../../components/SearchInput';
import { FilterField, FilterSelect } from '../../components/table-toolbar';
import { ToggleGroup } from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushEvaluationStatus,
  getPushEvaluatorResultsSummary,
  getPushEvaluatorRows,
  getPushMetricTrends,
  getPushScoreExplanation,
  listPushEvaluationHistory,
  listPushEvaluationProjects,
} from './api';
import {
  buildPushCheckMatrixHierarchy,
  buildPushCheckMatrixRows,
  pushCheckMatrixCellDisplayKind,
  pushCheckMatrixCellTone,
  pushCheckMatrixRunOccurredAt,
  pushCheckMatrixSortRows,
  pushCheckMatrixStatusMatches,
  type PushCheckMatrixMetric,
  type PushCheckMatrixPoint,
  type PushCheckMatrixRow,
  type PushCheckMatrixVersionIndex,
} from './pushCheckRunMatrixModel';
import {
  pushControlRoomCoveragePercent,
  pushControlRoomVerdictCounts,
} from './pushQualityControlRoomModel';
import { formatPushDuration } from './pushQualityFormatting';
import { PUSH_QUALITY_COLUMN_LABELS } from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys, resolvePushQualityProjectId } from './pushQualityQueryKeys';
import { buildPushQualityRowNextRoute } from './pushQualityRowNextRoute';
import {
  PushSemanticButton,
  PushButton,
  PushFeedbackBanner,
  PushPageState,
  PushSpinner,
  PushStatusBadge,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorRow,
} from './types';
import styles from './PushCheckRunMatrix.module.css';

const WINDOWS = [7, 30, 90] as const;
type WindowDays = (typeof WINDOWS)[number];

const HISTORY_PAGE_SIZE = 200;
const EVALUATOR_ROWS_PAGE_SIZE = 200;
const MAX_RUNS = 16;
const TREND_METRIC = 'batch_quality_score';
const COMPACT_RAIL_QUERY = '(max-width: 767px)';

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const windowDaysFromSearch = (search: string): WindowDays => {
  const value = Number(new URLSearchParams(search).get('windowDays'));
  return WINDOWS.includes(value as WindowDays) ? value as WindowDays : 90;
};

const metricFromSearch = (search: string): PushCheckMatrixMetric => {
  const value = new URLSearchParams(search).get('metric');
  return value === 'score' || value === 'state' ? value : 'delta';
};

const formatScore = (value: number | null | undefined): string => finite(value)
  ? value.toLocaleString('ru-RU', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
  : '—';

const formatPercent = (value: number | null | undefined): string => finite(value)
  ? `${value.toLocaleString('ru-RU', { maximumFractionDigits: 1 })}%`
  : '—';

const formatDelta = (value: number | null | undefined): string => {
  if (!finite(value)) return 'нет BL';
  if (Math.abs(value) < 0.005) return '0,00';
  return `${value > 0 ? '+' : '−'}${Math.abs(value).toLocaleString('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })}`;
};

const compactRailViewport = (): boolean => (
  typeof window !== 'undefined' && window.matchMedia(COMPACT_RAIL_QUERY).matches
);

const listPushCheckMatrixHistory = async (projectId: string) => {
  const first = await listPushEvaluationHistory(projectId, 0, HISTORY_PAGE_SIZE);
  if (first.items.length >= first.totalItems) return first;
  return listPushEvaluationHistory(projectId, 0, first.totalItems);
};

const formatDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: '2-digit',
}).format(new Date(value));

const formatDateTime = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
}).format(new Date(value));

const shortRunId = (runId: string): string => runId.length > 14
  ? `${runId.slice(0, 7)}…${runId.slice(-4)}`
  : runId;

const verdictTone = (value: string | null | undefined) => {
  if (value === 'PASS') return 'success' as const;
  if (value === 'BLOCK') return 'danger' as const;
  if (value === 'WARN' || value === 'REVIEW') return 'warning' as const;
  return 'neutral' as const;
};

const summaryStatusTone = (point: PushCheckMatrixPoint) => {
  if (point.state === 'completed') return 'success' as const;
  if (point.state === 'failed') return 'danger' as const;
  if (point.state === 'partial') return 'warning' as const;
  return 'neutral' as const;
};

const summaryStatusLabel = (point: PushCheckMatrixPoint): string => ({
  completed: 'COMPLETED',
  partial: 'PARTIAL',
  failed: 'FAILED',
  'not-calculated': 'NOT CALCULATED',
  missing: 'НЕТ ДАННЫХ',
}[point.state]);

const metricText = (
  point: PushCheckMatrixPoint,
  metric: PushCheckMatrixMetric,
): string => {
  const displayKind = pushCheckMatrixCellDisplayKind(point, metric);
  if (displayKind === 'missing-result') return 'нет данных';
  if (displayKind === 'failed') return 'FAILED';
  if (displayKind === 'not-calculated') return 'N/C';
  if (displayKind === 'no-baseline') return 'нет BL';
  if (metric === 'delta') return formatDelta(point.delta);
  if (metric === 'state') return ({
    completed: 'OK',
    partial: 'PARTIAL',
    failed: 'FAILED',
    'not-calculated': 'N/C',
    missing: '—',
  }[point.state]);
  return formatScore(point.summary?.averageScore);
};

type SegmentBlock = {
  key: string;
  label: string;
  start: number;
  length: number;
  known: boolean;
};

const buildSegmentBlocks = (
  runs: readonly PushEvaluationHistoryItem[],
  segmentByRun: ReadonlyMap<string, string>,
): SegmentBlock[] => {
  const knownLabels = new Map<string, number>();
  const blocks: SegmentBlock[] = [];
  runs.forEach((run, index) => {
    const segment = segmentByRun.get(run.runId) ?? null;
    if (segment && !knownLabels.has(segment)) knownLabels.set(segment, knownLabels.size + 1);
    const key = segment ?? `unknown:${run.runId}`;
    const current = blocks.at(-1);
    if (current?.key === key) {
      current.length += 1;
      return;
    }
    blocks.push({
      key,
      start: index,
      length: 1,
      known: Boolean(segment),
      label: segment ? `S${knownLabels.get(segment)}` : 'Без сегмента',
    });
  });
  return blocks;
};

const affectedRow = (row: PushEvaluatorRow): boolean => (
  row.status !== 'COMPLETED' || !finite(row.score) || row.score < 100 || Boolean(row.reason)
);

const evaluatorTitle = (row: PushEvaluatorRow): string => (
  row.content?.title?.trim()
  || row.content?.description?.trim()
  || row.id
  || `Строка ${row.rowNumber}`
);

const linePath = (row: PushCheckMatrixRow): string => {
  const values = row.points.flatMap((point, index) => finite(point.summary?.averageScore)
    ? [{ index, value: point.summary.averageScore }]
    : []);
  if (values.length < 2) return '';
  const min = Math.min(...values.map(point => point.value));
  const max = Math.max(...values.map(point => point.value));
  const span = Math.max(1, max - min);
  return values.map((point, index) => {
    const x = row.points.length === 1 ? 140 : (point.index / (row.points.length - 1)) * 280;
    const y = 58 - ((point.value - min) / span) * 42;
    return `${index === 0 ? 'M' : 'L'} ${x.toFixed(2)} ${y.toFixed(2)}`;
  }).join(' ');
};

export const PushCheckRunMatrixWorkspace: React.FC = () => {
  const { pathname, search, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const requestedWindowDays = useMemo(() => windowDaysFromSearch(search), [search]);
  const requestedMetric = useMemo(() => metricFromSearch(search), [search]);
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [windowDays, setWindowDays] = useState<WindowDays>(requestedWindowDays);
  const [metric, setMetric] = useState<PushCheckMatrixMetric>(requestedMetric);
  const [windowTo, setWindowTo] = useState(() => new Date().toISOString());
  const [groupFilter, setGroupFilter] = useState(
    () => new URLSearchParams(search).get('group') ?? '',
  );
  const [familyFilter, setFamilyFilter] = useState(
    () => new URLSearchParams(search).get('family') ?? '',
  );
  const [statusFilter, setStatusFilter] = useState(
    () => new URLSearchParams(search).get('status') ?? 'all',
  );
  const [query, setQuery] = useState(
    () => new URLSearchParams(search).get('q') ?? '',
  );
  const [sort, setSort] = useState(
    () => new URLSearchParams(search).get('sort') ?? 'regression',
  );
  const [changesOnly, setChangesOnly] = useState(
    () => new URLSearchParams(search).get('changesOnly') === 'true',
  );
  const [compactRail, setCompactRail] = useState(compactRailViewport);
  const [selectedEvaluatorCode, setSelectedEvaluatorCode] = useState<string | null>(null);
  const [selectedRunId, setSelectedRunId] = useState<string | null>(null);
  const [railOpen, setRailOpen] = useState(() => !compactRailViewport());
  const [railTab, setRailTab] = useState<'overview' | 'versions'>('overview');
  const [expandedGroups, setExpandedGroups] = useState<Set<string>>(() => new Set());
  const [expandedFamilies, setExpandedFamilies] = useState<Set<string>>(() => new Set());
  const matrixScrollerRef = useRef<HTMLDivElement | null>(null);
  const detailRailRef = useRef<HTMLElement | null>(null);
  const detailCloseRef = useRef<HTMLButtonElement | null>(null);
  const railReturnFocusRef = useRef<HTMLElement | null>(null);

  const replaceFilters = useCallback((overrides: Partial<{
    projectId: string;
    windowDays: WindowDays;
    metric: PushCheckMatrixMetric;
    group: string;
    family: string;
    status: string;
    query: string;
    sort: string;
    changesOnly: boolean;
  }> = {}) => {
    const values = {
      projectId,
      windowDays,
      metric,
      group: groupFilter,
      family: familyFilter,
      status: statusFilter,
      query,
      sort,
      changesOnly,
      ...overrides,
    };
    const params = new URLSearchParams();
    if (values.projectId) params.set('projectId', values.projectId);
    params.set('windowDays', String(values.windowDays));
    if (values.metric !== 'delta') params.set('metric', values.metric);
    if (values.group) params.set('group', values.group);
    if (values.family) params.set('family', values.family);
    if (values.status !== 'all') params.set('status', values.status);
    if (values.query.trim()) params.set('q', values.query.trim());
    if (values.sort !== 'regression') params.set('sort', values.sort);
    if (values.changesOnly) params.set('changesOnly', 'true');
    replace(`${pathname}?${params}`);
  }, [
    changesOnly,
    familyFilter,
    groupFilter,
    metric,
    pathname,
    projectId,
    query,
    replace,
    sort,
    statusFilter,
    windowDays,
  ]);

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
    if (next !== requestedProjectId) replaceFilters({ projectId: next });
  }, [
    projectId,
    projects.data,
    replaceFilters,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => setWindowDays(requestedWindowDays), [requestedWindowDays]);
  useEffect(() => setMetric(requestedMetric), [requestedMetric]);

  useEffect(() => {
    const media = window.matchMedia(COMPACT_RAIL_QUERY);
    const handleChange = (event: MediaQueryListEvent) => {
      setCompactRail(event.matches);
      if (event.matches) setRailOpen(false);
    };
    setCompactRail(media.matches);
    media.addEventListener('change', handleChange);
    return () => media.removeEventListener('change', handleChange);
  }, []);

  useEffect(() => {
    if (!compactRail || !railOpen) return;
    const frame = window.requestAnimationFrame(() => detailCloseRef.current?.focus());
    return () => window.cancelAnimationFrame(frame);
  }, [compactRail, railOpen]);

  const dateWindow = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - windowDays);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowDays, windowTo]);

  const history = useQuery({
    queryKey: [...pushQualityKeys.history(projectId, 0, HISTORY_PAGE_SIZE), 'check-matrix-complete'],
    queryFn: () => listPushCheckMatrixHistory(projectId),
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

  const runs = useMemo(() => (history.data?.items ?? [])
    .filter(run => run.status === 'COMPLETED' && run.runType !== 'ROW_CORRECTION')
    .filter((run) => {
      const time = Date.parse(pushCheckMatrixRunOccurredAt(run));
      return time >= Date.parse(dateWindow.from) && time <= Date.parse(dateWindow.to);
    })
    .sort((left, right) => Date.parse(pushCheckMatrixRunOccurredAt(left))
      - Date.parse(pushCheckMatrixRunOccurredAt(right)))
    .slice(-MAX_RUNS), [dateWindow.from, dateWindow.to, history.data?.items]);

  const summaryQueries = useQueries({
    queries: runs.map(run => ({
      queryKey: pushQualityKeys.evaluatorResultsSummary(run.runId),
      queryFn: () => getPushEvaluatorResultsSummary(run.runId),
      ...pushIdentityQuery,
    })),
  });
  const runQueries = useQueries({
    queries: runs.map(run => ({
      queryKey: pushQualityKeys.run(run.runId),
      queryFn: () => getPushEvaluationStatus(run.runId),
      ...pushIdentityQuery,
    })),
  });
  const summariesByRun = useMemo(() => new Map<string, PushEvaluatorResultSummary>(
    summaryQueries.flatMap((result, index) => result.data && result.isSuccess
      ? [[runs[index]!.runId, result.data] as const]
      : []),
  ), [runs, summaryQueries]);
  const versionsByRun = useMemo<PushCheckMatrixVersionIndex>(() => new Map(
    runQueries.map((result, index) => [
      runs[index]!.runId,
      new Map((result.data?.evaluatorPlan?.bindings ?? []).map(binding => [
        binding.evaluatorCode,
        binding.evaluatorVersion,
      ])),
    ] as const),
  ), [runQueries, runs]);
  const segmentByRun = useMemo(() => new Map(
    (!trend.isError ? trend.data?.points ?? [] : []).map(point => [
      point.runId,
      point.segment,
    ]),
  ), [trend.data?.points, trend.isError]);

  const rows = useMemo(() => buildPushCheckMatrixRows(
    runs,
    summariesByRun,
    segmentByRun,
    versionsByRun,
  ), [runs, segmentByRun, summariesByRun, versionsByRun]);
  const hierarchy = useMemo(() => buildPushCheckMatrixHierarchy(rows), [rows]);
  const familyOptions = useMemo(() => [...new Set(rows
    .filter(row => !groupFilter || row.groupCode === groupFilter)
    .map(row => row.familyCode))].sort((left, right) => left.localeCompare(right, 'ru')),
  [groupFilter, rows]);
  const normalizedQuery = query.trim().toLocaleLowerCase('ru-RU');
  const visibleRows = useMemo(() => pushCheckMatrixSortRows(rows.filter(row => (
    (!groupFilter || row.groupCode === groupFilter)
    && (!familyFilter || row.familyCode === familyFilter)
    && pushCheckMatrixStatusMatches(row, statusFilter)
    && (!changesOnly || pushCheckMatrixStatusMatches(row, 'changed'))
    && (!normalizedQuery || [
      row.evaluatorName,
      row.evaluatorCode,
      row.evaluatorDescription ?? '',
      row.familyCode,
      row.groupLabel,
    ].some(value => value.toLocaleLowerCase('ru-RU').includes(normalizedQuery)))
  )), sort), [
    changesOnly,
    familyFilter,
    groupFilter,
    normalizedQuery,
    rows,
    sort,
    statusFilter,
  ]);

  useEffect(() => {
    if (visibleRows.length === 0 || runs.length === 0) {
      setSelectedEvaluatorCode(null);
      setSelectedRunId(null);
      return;
    }
    if (!visibleRows.some(row => row.evaluatorCode === selectedEvaluatorCode)) {
      setSelectedEvaluatorCode(visibleRows[0]!.evaluatorCode);
    }
    if (!runs.some(run => run.runId === selectedRunId)) {
      setSelectedRunId(runs.at(-1)!.runId);
    }
  }, [runs, selectedEvaluatorCode, selectedRunId, visibleRows]);

  const selectedRow = rows.find(row => row.evaluatorCode === selectedEvaluatorCode) ?? null;
  const selectedRun = runs.find(run => run.runId === selectedRunId) ?? runs.at(-1) ?? null;
  const selectedRunIndex = selectedRun
    ? runs.findIndex(run => run.runId === selectedRun.runId)
    : -1;
  const selectedPoint = selectedRow?.points.find(point => point.runId === selectedRun?.runId)
    ?? null;
  const selectedSummary = selectedPoint?.summary ?? null;
  const selectedRunSummary = selectedRun
    ? summariesByRun.get(selectedRun.runId) ?? null
    : null;
  const selectedRunSummaryQuery = selectedRunIndex >= 0
    ? summaryQueries[selectedRunIndex]
    : null;

  const explanationQuery = useQuery({
    queryKey: pushQualityKeys.scoreExplanation(selectedRun?.runId ?? ''),
    queryFn: () => getPushScoreExplanation(selectedRun!.runId),
    enabled: Boolean(selectedRun),
    ...pushIdentityQuery,
  });
  const explanation = explanationQuery.data
    && 'numericScore' in explanationQuery.data
    && !explanationQuery.isError
    ? explanationQuery.data as PushScoreExplanationV1
    : null;
  const verdictCounts = pushControlRoomVerdictCounts(explanation);
  const formulaCoverage = pushControlRoomCoveragePercent(explanation);

  const evaluatorRows = useInfiniteQuery({
    queryKey: selectedRun && selectedRow
      ? [
        ...pushQualityKeys.evaluatorRowsRoot(selectedRun.runId),
        selectedRow.evaluatorCode,
        'check-matrix-all',
        EVALUATOR_ROWS_PAGE_SIZE,
      ]
      : ['push-quality-evaluator-rows', 'matrix-none'],
    queryFn: ({ pageParam }) => getPushEvaluatorRows(
      selectedRun!.runId,
      selectedRow!.evaluatorCode,
      pageParam,
      EVALUATOR_ROWS_PAGE_SIZE,
    ),
    initialPageParam: 0,
    getNextPageParam: lastPage => (
      lastPage.page + 1 < lastPage.totalPages ? lastPage.page + 1 : undefined
    ),
    enabled: Boolean(selectedRun && selectedRow && selectedSummary && railOpen),
    ...pushIdentityQuery,
  });
  const evaluatorRowItems = useMemo(() => {
    const unique = new Map<string, PushEvaluatorRow>();
    evaluatorRows.data?.pages.forEach(page => page.items.forEach((row) => {
      unique.set(`${row.rowId}:${row.rowEvaluationId ?? 'none'}`, row);
    }));
    return [...unique.values()];
  }, [evaluatorRows.data?.pages]);
  const evaluatorRowsTotal = evaluatorRows.data?.pages[0]?.totalItems ?? null;
  const affectedRows = useMemo(() => evaluatorRowItems
    .filter(affectedRow)
    .sort((left, right) => (left.score ?? -1) - (right.score ?? -1)),
  [evaluatorRowItems]);

  useEffect(() => {
    if (
      railOpen
      && selectedSummary
      && evaluatorRows.hasNextPage
      && !evaluatorRows.isFetchingNextPage
      && !evaluatorRows.isError
    ) {
      void evaluatorRows.fetchNextPage();
    }
  }, [
    evaluatorRows.fetchNextPage,
    evaluatorRows.hasNextPage,
    evaluatorRows.isError,
    evaluatorRows.isFetchingNextPage,
    evaluatorRows.data?.pages.length,
    railOpen,
    selectedSummary,
  ]);

  const segmentBlocks = useMemo(
    () => buildSegmentBlocks(runs, segmentByRun),
    [runs, segmentByRun],
  );
  const segmentStartIndexes = useMemo(
    () => new Set(segmentBlocks.slice(1).map(block => block.start)),
    [segmentBlocks],
  );
  const matrixStyle = {
    '--check-matrix-run-count': runs.length,
    minWidth: `${214 + runs.length * 78}px`,
  } as CSSProperties;

  const summaryLoading = summaryQueries.some(result => result.isPending);
  const failedSummaries = summaryQueries.filter(result => result.isError).length;
  const allSummariesFailed = runs.length > 0
    && !summaryLoading
    && summariesByRun.size === 0
    && failedSummaries > 0;
  const refreshing = history.isFetching
    || trend.isFetching
    || summaryQueries.some(result => result.isFetching)
    || runQueries.some(result => result.isFetching)
    || explanationQuery.isFetching
    || evaluatorRows.isFetching;

  const refresh = () => {
    setWindowTo(new Date().toISOString());
    void Promise.all([
      history.refetch(),
      trend.refetch(),
      ...summaryQueries.map(result => result.refetch()),
      ...runQueries.map(result => result.refetch()),
      ...(selectedRun ? [explanationQuery.refetch()] : []),
      ...(selectedRun && selectedRow && selectedSummary && railOpen
        ? [evaluatorRows.refetch()]
        : []),
    ]);
  };
  const changeProject = (next: string) => {
    setProjectId(next);
    if (next) setStoredProjectId(next);
    setSelectedEvaluatorCode(null);
    setSelectedRunId(null);
    setWindowTo(new Date().toISOString());
    replaceFilters({ projectId: next });
  };
  const changeWindow = (next: WindowDays) => {
    setWindowDays(next);
    setWindowTo(new Date().toISOString());
    setSelectedRunId(null);
    replaceFilters({ windowDays: next });
  };
  const changeMetric = (next: string) => {
    const value = next as PushCheckMatrixMetric;
    setMetric(value);
    replaceFilters({ metric: value });
  };
  const chooseGroup = (next: string) => {
    const value = groupFilter === next ? '' : next;
    setGroupFilter(value);
    setFamilyFilter('');
    replaceFilters({ group: value, family: '' });
  };
  const chooseFamily = (groupCode: string, familyCode: string) => {
    setGroupFilter(groupCode);
    setFamilyFilter(familyCode);
    replaceFilters({ group: groupCode, family: familyCode });
  };
  const toggleGroup = (groupCode: string) => {
    setExpandedGroups((current) => {
      const next = new Set(current);
      if (next.has(groupCode)) next.delete(groupCode);
      else next.add(groupCode);
      return next;
    });
  };
  const toggleFamily = (familyCode: string) => {
    setExpandedFamilies((current) => {
      const next = new Set(current);
      if (next.has(familyCode)) next.delete(familyCode);
      else next.add(familyCode);
      return next;
    });
  };
  const focusCell = (rowIndex: number, columnIndex: number) => {
    window.requestAnimationFrame(() => {
      matrixScrollerRef.current?.querySelector<HTMLButtonElement>(
        `[data-matrix-row="${rowIndex}"][data-matrix-column="${columnIndex}"]`,
      )?.focus();
    });
  };
  const openRail = (opener: HTMLElement) => {
    railReturnFocusRef.current = opener;
    setRailOpen(true);
  };
  const closeRail = () => {
    setRailOpen(false);
    window.requestAnimationFrame(() => railReturnFocusRef.current?.focus());
  };
  const handleRailKeyDown = (event: React.KeyboardEvent<HTMLElement>) => {
    if (event.key === 'Escape') {
      event.preventDefault();
      closeRail();
      return;
    }
    if (!compactRail || event.key !== 'Tab') return;
    const focusable = [...(detailRailRef.current?.querySelectorAll<HTMLElement>(
      'button:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])',
    ) ?? [])].filter(element => element.getClientRects().length > 0);
    if (focusable.length === 0) return;
    const first = focusable[0]!;
    const last = focusable.at(-1)!;
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  };
  const handleCellKeyDown = (
    event: React.KeyboardEvent<HTMLButtonElement>,
    rowIndex: number,
    columnIndex: number,
  ) => {
    let nextRow = rowIndex;
    let nextColumn = columnIndex;
    if (event.key === 'ArrowUp') nextRow = Math.max(0, rowIndex - 1);
    else if (event.key === 'ArrowDown') nextRow = Math.min(visibleRows.length - 1, rowIndex + 1);
    else if (event.key === 'ArrowLeft') nextColumn = Math.max(0, columnIndex - 1);
    else if (event.key === 'ArrowRight') nextColumn = Math.min(runs.length - 1, columnIndex + 1);
    else if (event.key === 'Home') nextColumn = 0;
    else if (event.key === 'End') nextColumn = runs.length - 1;
    else if (event.key === 'PageUp') nextRow = Math.max(0, rowIndex - 10);
    else if (event.key === 'PageDown') nextRow = Math.min(visibleRows.length - 1, rowIndex + 10);
    else return;
    event.preventDefault();
    const nextEvaluator = visibleRows[nextRow];
    const nextRun = runs[nextColumn];
    if (!nextEvaluator || !nextRun) return;
    setSelectedEvaluatorCode(nextEvaluator.evaluatorCode);
    setSelectedRunId(nextRun.runId);
    focusCell(nextRow, nextColumn);
  };
  const inspectCell = (row: PushCheckMatrixRow, runId: string, opener: HTMLElement) => {
    setSelectedEvaluatorCode(row.evaluatorCode);
    setSelectedRunId(runId);
    openRail(opener);
  };

  const dateRangeLabel = runs.length > 0
    ? `${formatDate(pushCheckMatrixRunOccurredAt(runs[0]!))} — ${formatDate(pushCheckMatrixRunOccurredAt(runs.at(-1)!))}`
    : 'Нет завершённых запусков';
  const executionPercent = selectedRun && selectedRun.totalChecks > 0
    ? (selectedRun.completedChecks / selectedRun.totalChecks) * 100
    : null;
  const resultCount = selectedRunSummary
    ? selectedRunSummary.items.reduce((sum, item) => sum + item.expectedRows, 0)
    : null;
  const resultCountLabel = resultCount !== null
    ? resultCount.toLocaleString('ru-RU')
    : selectedRunSummaryQuery?.isError ? 'недоступно' : '—';
  const selectedAuditHref = selectedRun
    ? `/ai-agent-testing/push-quality/${encodeURIComponent(selectedRun.runId)}`
      + `?projectId=${encodeURIComponent(projectId)}`
    : null;
  const selectedEvaluatorHref = selectedRow
    ? `/ai-agent-testing/push-quality/evaluators/${encodeURIComponent(selectedRow.evaluatorCode)}`
      + `?projectId=${encodeURIComponent(projectId)}`
    : null;
  const firstAffectedRow = affectedRows[0] ?? null;
  const selectedRowHref = selectedRun && firstAffectedRow
    ? `${buildPushQualityRowNextRoute({
      runId: selectedRun.runId,
      rowId: firstAffectedRow.rowId,
      rowEvaluationId: firstAffectedRow.rowEvaluationId ?? undefined,
    })}?projectId=${encodeURIComponent(projectId)}`
    : null;
  const distribution = selectedRow?.points.reduce((counts, point) => {
    const score = point.summary?.averageScore;
    if (!finite(score)) counts.missing += 1;
    else if (score >= 95) counts.high += 1;
    else if (score >= 80) counts.mid += 1;
    else counts.low += 1;
    return counts;
  }, { high: 0, mid: 0, low: 0, missing: 0 }) ?? {
    high: 0, mid: 0, low: 0, missing: 0,
  };
  const distributionTotal = Math.max(1, runs.length);

  return (
    <PushQualitySectionShell
      activeSection="matrix"
      title="Матрица проверок"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div className={styles.page} data-rail-open={railOpen || undefined}>
        <div className={styles.topChrome} aria-hidden={compactRail && railOpen ? true : undefined}>
          <header className={styles.heading}>
            <div>
              <h1>Матрица проверок</h1>
              <p>
                Аудит push-контента · {selectedRun?.totalRows ?? '—'} строк ·{' '}
                {rows.length || '—'} проверок · {resultCountLabel} результатов
              </p>
            </div>
            <div className={styles.headingActions}>
              {failedSummaries > 0 && (
                <span className={styles.partialSource}>
                  {failedSummaries} {failedSummaries === 1 ? 'сводка недоступна' : 'сводки недоступны'}
                </span>
              )}
              <PushButton
                appearance="subtle"
                icon={<RefreshCw aria-hidden="true" />}
                onClick={refresh}
                disabled={refreshing}
              >
                {refreshing ? 'Обновляем' : 'Обновить'}
              </PushButton>
              <PushButton
                appearance="subtle"
                icon={railOpen
                  ? <PanelRightClose aria-hidden="true" />
                  : <PanelRightOpen aria-hidden="true" />}
                onClick={(event) => {
                  railReturnFocusRef.current = event.currentTarget;
                  if (railOpen) closeRail();
                  else openRail(event.currentTarget);
                }}
                aria-expanded={railOpen}
              >
                Детали
              </PushButton>
            </div>
          </header>

          <section className={styles.kpiLedger} aria-label="Сводка выбранного запуска">
            <dl className={styles.rangeMetric}>
              <dt>Выбранный диапазон</dt>
              <dd>{dateRangeLabel}</dd>
              <small>{runs.length} запусков · {segmentBlocks.length} сегментов</small>
            </dl>
            <dl>
              <dt>Общий score</dt>
              <dd>{formatScore(selectedRun?.totalScore)}</dd>
              <small>{selectedRun ? formatDateTime(pushCheckMatrixRunOccurredAt(selectedRun)) : '—'}</small>
            </dl>
            <dl>
              <dt>System verdict</dt>
              <dd><PushStatusBadge tone={verdictTone(selectedRun?.verdict)}>{selectedRun?.verdict ?? 'N/A'}</PushStatusBadge></dd>
              <small>выбранный запуск</small>
            </dl>
            <dl>
              <dt>Score / formula coverage</dt>
              <dd>{formatPercent(selectedSummary?.coveragePercent)} / {formatPercent(formulaCoverage)}</dd>
              <small>проверка / формула</small>
            </dl>
            <dl>
              <dt>Выполнение проверок</dt>
              <dd>{formatPercent(executionPercent)}</dd>
              <small>{selectedRun?.completedChecks ?? 0} / {selectedRun?.totalChecks ?? 0}</small>
            </dl>
            <dl className={styles.verdictMix}>
              <dt>Verdict distribution</dt>
              <dd>
                {explanation ? (
                  <>
                    <span data-tone="pass">● {verdictCounts.PASS}</span>
                    <span data-tone="review">● {verdictCounts.REVIEW + verdictCounts.WARN}</span>
                    <span data-tone="block">● {verdictCounts.BLOCK}</span>
                  </>
                ) : (
                  <span>{explanationQuery.isError ? 'Недоступно' : '—'}</span>
                )}
              </dd>
              <small>{explanationQuery.isPending
                ? 'загружаем распределение'
                : explanationQuery.isError
                  ? 'ошибка загрузки — используйте «Обновить»'
                  : explanation
                    ? 'PASS · REVIEW · BLOCK'
                    : 'распределение недоступно'}</small>
            </dl>
          </section>

          <section className={styles.filters} aria-label="Фильтры матрицы">
            <div className={styles.filterGrid}>
              <FilterField label="Период">
                <FilterSelect value={windowDays} onChange={event => changeWindow(Number(event.target.value) as WindowDays)}>
                  {WINDOWS.map(days => <option key={days} value={days}>До {days} дней</option>)}
                </FilterSelect>
              </FilterField>
              <FilterField label="Baseline">
                <FilterSelect defaultValue="segment" aria-label="Baseline: предыдущий в сегменте">
                  <option value="segment">Авто по сегменту</option>
                </FilterSelect>
              </FilterField>
              <FilterField label="Макрогруппа">
                <FilterSelect
                  value={groupFilter}
                  onChange={(event) => chooseGroup(event.target.value)}
                >
                  <option value="">Все</option>
                  {hierarchy.map(group => (
                    <option key={group.groupCode} value={group.groupCode}>{group.label}</option>
                  ))}
                </FilterSelect>
              </FilterField>
              <FilterField label="Family">
                <FilterSelect
                  value={familyFilter}
                  onChange={(event) => {
                    const value = event.target.value;
                    setFamilyFilter(value);
                    replaceFilters({ family: value });
                  }}
                >
                  <option value="">Все</option>
                  {familyOptions.map(family => <option key={family} value={family}>{family}</option>)}
                </FilterSelect>
              </FilterField>
              <FilterField label="Статус">
                <FilterSelect
                  value={statusFilter}
                  onChange={(event) => {
                    setStatusFilter(event.target.value);
                    replaceFilters({ status: event.target.value });
                  }}
                >
                  <option value="all">Все</option>
                  <option value="regressed">Регрессии</option>
                  <option value="partial">Частичные</option>
                  <option value="failed">Ошибки</option>
                  <option value="not-calculated">Не рассчитано</option>
                </FilterSelect>
              </FilterField>
              <label className={styles.changeToggle}>
                <span>Только изменения</span>
                <input
                  type="checkbox"
                  checked={changesOnly}
                  onChange={(event) => {
                    setChangesOnly(event.target.checked);
                    replaceFilters({ changesOnly: event.target.checked });
                  }}
                />
              </label>
              <SearchInput
                wrapperClassName={styles.searchField}
                size="default"
                value={query}
                placeholder="Поиск по evaluator…"
                aria-label="Поиск по evaluator"
                onChange={setQuery}
                onBlur={() => replaceFilters({ query })}
                onKeyDown={(event) => {
                  if (event.key === 'Enter') replaceFilters({ query });
                }}
              />
              <FilterField label="Сортировка">
                <FilterSelect
                  value={sort}
                  onChange={(event) => {
                    setSort(event.target.value);
                    replaceFilters({ sort: event.target.value });
                  }}
                >
                  <option value="regression">Крупнейшая регрессия</option>
                  <option value="score">Минимальный score</option>
                  <option value="name">По названию</option>
                </FilterSelect>
              </FilterField>
            </div>
            <ToggleGroup
              options={[
                { id: 'delta', label: 'Δ baseline' },
                { id: 'score', label: 'Оценка' },
                { id: 'state', label: 'Состояние' },
              ]}
              activeOption={metric}
              onChange={changeMetric}
              persistState={false}
              ariaLabel="Метрика ячеек"
              className={styles.metricToggle}
            />
          </section>
        </div>

        {trend.isError && (
          <PushFeedbackBanner intent="warning" className={styles.feedback}>
            Сегменты сопоставимости недоступны. Матрица показывает score и состояния, но не вычисляет Δ baseline.
          </PushFeedbackBanner>
        )}
        {failedSummaries > 0 && !allSummariesFailed && (
          <PushFeedbackBanner intent="warning" className={styles.feedback}>
            Часть запусков не загружена. Пустые ячейки обозначают недоступный источник, а не нулевой score.
          </PushFeedbackBanner>
        )}

        <div className={styles.workbench}>
          <aside
            className={styles.navigator}
            aria-label="Иерархия проверок"
            aria-hidden={compactRail && railOpen ? true : undefined}
          >
            <header>
              <div>
                <strong>Иерархия</strong>
                <span>{visibleRows.length} из {rows.length}</span>
              </div>
              {(groupFilter || familyFilter) && (
                <PushSemanticButton
                  type="button"
                  onClick={() => {
                    setGroupFilter('');
                    setFamilyFilter('');
                    replaceFilters({ group: '', family: '' });
                  }}
                >
                  Сбросить
                </PushSemanticButton>
              )}
            </header>
            <div className={styles.tree} role="tree" aria-label="Макрогруппы, family и evaluator">
              {hierarchy.map(group => {
                const expanded = expandedGroups.has(group.groupCode);
                return (
                  <React.Fragment key={group.groupCode}>
                    <div className={styles.treeRow} data-depth="0" data-active={groupFilter === group.groupCode || undefined}>
                      <PushSemanticButton
                        type="button"
                        className={styles.expandButton}
                        aria-label={`${expanded ? 'Свернуть' : 'Развернуть'} ${group.label}`}
                        aria-expanded={expanded}
                        onClick={() => toggleGroup(group.groupCode)}
                      >
                        {expanded ? <ChevronDown aria-hidden="true" /> : <ChevronRight aria-hidden="true" />}
                      </PushSemanticButton>
                      <PushSemanticButton type="button" role="treeitem" onClick={() => chooseGroup(group.groupCode)}>
                        <span>{group.label}</span><small>{group.count}</small>
                      </PushSemanticButton>
                    </div>
                    {expanded && group.families.map((family) => {
                      const familyExpanded = expandedFamilies.has(family.familyCode);
                      const familyRows = rows.filter(row => row.groupCode === group.groupCode && row.familyCode === family.familyCode);
                      return (
                        <React.Fragment key={family.familyCode}>
                          <div className={styles.treeRow} data-depth="1" data-active={familyFilter === family.familyCode || undefined}>
                            <PushSemanticButton
                              type="button"
                              className={styles.expandButton}
                              aria-label={`${familyExpanded ? 'Свернуть' : 'Развернуть'} ${family.familyCode}`}
                              aria-expanded={familyExpanded}
                              onClick={() => toggleFamily(family.familyCode)}
                            >
                              {familyExpanded ? <ChevronDown aria-hidden="true" /> : <ChevronRight aria-hidden="true" />}
                            </PushSemanticButton>
                            <PushSemanticButton type="button" role="treeitem" onClick={() => chooseFamily(group.groupCode, family.familyCode)}>
                              <span>{family.familyCode}</span><small>{family.count}</small>
                            </PushSemanticButton>
                          </div>
                          {familyExpanded && familyRows.map(row => (
                            <PushSemanticButton
                              type="button"
                              role="treeitem"
                              key={row.evaluatorCode}
                              className={styles.evaluatorLeaf}
                              data-active={selectedEvaluatorCode === row.evaluatorCode || undefined}
                              onClick={(event) => {
                                setSelectedEvaluatorCode(row.evaluatorCode);
                                setSelectedRunId(runs.at(-1)?.runId ?? null);
                                openRail(event.currentTarget);
                              }}
                              title={row.evaluatorName}
                            >
                              <span>{row.evaluatorCode}</span>
                            </PushSemanticButton>
                          ))}
                        </React.Fragment>
                      );
                    })}
                  </React.Fragment>
                );
              })}
            </div>
            <footer>Всего evaluators: {rows.length}</footer>
          </aside>

          <section
            className={styles.matrixPanel}
            aria-labelledby="check-matrix-title"
            aria-hidden={compactRail && railOpen ? true : undefined}
          >
            <header className={styles.matrixHeader}>
              <div>
                <h2 id="check-matrix-title">Evaluator × Run</h2>
                <p>Δ только внутри подтверждённого server compare сегмента</p>
              </div>
              <span>{visibleRows.length} × {runs.length}</span>
            </header>

            {history.isPending || (summaryLoading && rows.length === 0) ? (
              <div className={styles.pageState}>
                <PushSpinner label="Собираем матрицу проверок…" />
              </div>
            ) : history.isError || allSummariesFailed ? (
              <PushPageState
                kind="error"
                title="Матрица не загрузилась"
                description="История запусков или сводки проверок недоступны. Повторите запрос."
                actionLabel="Повторить"
                onAction={refresh}
                className={styles.pageState}
              />
            ) : runs.length === 0 ? (
              <PushPageState
                kind="empty"
                title="Нет завершённых запусков"
                description="В выбранном периоде нет запусков, которые можно разместить в матрице."
                className={styles.pageState}
              />
            ) : visibleRows.length === 0 ? (
              <PushPageState
                kind="no-results"
                title="Проверки не найдены"
                description="Измените фильтры, строку поиска или режим «Только изменения»."
                className={styles.pageState}
              />
            ) : (
              <div
                ref={matrixScrollerRef}
                className={styles.matrixScroller}
                data-testid="check-run-matrix-scroll"
                role="region"
                aria-label={`Матрица ${visibleRows.length} проверок по ${runs.length} запускам`}
                tabIndex={0}
              >
                <div className={styles.matrixCanvas} style={matrixStyle}>
                  <div className={`${styles.matrixGrid} ${styles.segmentRow}`}>
                    <div className={styles.segmentCorner}>Сопоставимость</div>
                    {segmentBlocks.map(block => (
                      <div
                        key={block.key}
                        className={styles.segmentLabel}
                        data-known={block.known || undefined}
                        style={{ gridColumn: `${block.start + 2} / span ${block.length}` }}
                      >
                        <span>{block.label}</span>
                        <small>{block.known ? 'COMPARABLE' : 'Δ недоступна'}</small>
                      </div>
                    ))}
                  </div>
                  <div className={`${styles.matrixGrid} ${styles.runHeaderRow}`}>
                    <div className={styles.matrixCorner}>
                      <strong>
                        {PUSH_QUALITY_COLUMN_LABELS.evaluatorName}
                        {' ('}{visibleRows.length})
                      </strong>
                      <span>
                        {PUSH_QUALITY_COLUMN_LABELS.evaluatorName} / код / группа
                      </span>
                    </div>
                    {runs.map((run, columnIndex) => (
                      <PushSemanticButton
                        type="button"
                        key={run.runId}
                        className={styles.runHeader}
                        data-active={selectedRun?.runId === run.runId || undefined}
                        data-segment-start={segmentStartIndexes.has(columnIndex) || undefined}
                        onClick={(event) => {
                          setSelectedRunId(run.runId);
                          openRail(event.currentTarget);
                        }}
                        title={`${run.runId}, ${formatDateTime(pushCheckMatrixRunOccurredAt(run))}`}
                      >
                        <strong>{shortRunId(run.runId)}</strong>
                        <span>{formatDateTime(pushCheckMatrixRunOccurredAt(run))}</span>
                        <b>{formatScore(run.totalScore)}</b>
                        <PushStatusBadge tone={verdictTone(run.verdict)}>{run.verdict ?? 'N/A'}</PushStatusBadge>
                      </PushSemanticButton>
                    ))}
                  </div>
                  {visibleRows.map((row, rowIndex) => (
                    <div className={`${styles.matrixGrid} ${styles.dataRow}`} key={row.evaluatorCode}>
                      <PushSemanticButton
                        type="button"
                        className={styles.rowHeading}
                        data-active={selectedEvaluatorCode === row.evaluatorCode || undefined}
                        onClick={(event) => {
                          setSelectedEvaluatorCode(row.evaluatorCode);
                          openRail(event.currentTarget);
                        }}
                        title={`${row.evaluatorName} (${row.evaluatorCode})`}
                      >
                        <strong>{row.evaluatorName}</strong>
                        <span>{row.evaluatorCode} · {row.familyCode}</span>
                      </PushSemanticButton>
                      {row.points.map((point, columnIndex) => {
                        const active = selectedEvaluatorCode === row.evaluatorCode
                          && selectedRun?.runId === point.runId;
                        return (
                          <PushSemanticButton
                            type="button"
                            key={point.runId}
                            className={styles.matrixCell}
                            data-tone={pushCheckMatrixCellTone(point, metric)}
                            data-state={point.state}
                            data-active={active || undefined}
                            data-segment-start={segmentStartIndexes.has(columnIndex) || undefined}
                            data-matrix-row={rowIndex}
                            data-matrix-column={columnIndex}
                            tabIndex={active || (!selectedEvaluatorCode && rowIndex === 0 && columnIndex === runs.length - 1) ? 0 : -1}
                            aria-label={`${row.evaluatorName}, ${formatDateTime(point.occurredAt)}: ${metricText(point, metric)}, coverage ${formatPercent(point.summary?.coveragePercent)}, ${summaryStatusLabel(point)}`}
                            title={point.summary
                              ? `${formatDelta(point.delta)} · score ${formatScore(point.summary.averageScore)} · coverage ${formatPercent(point.summary.coveragePercent)}`
                              : 'Результат проверки отсутствует'}
                            onClick={event => inspectCell(row, point.runId, event.currentTarget)}
                            onKeyDown={event => handleCellKeyDown(event, rowIndex, columnIndex)}
                          >
                            <span>{metricText(point, metric)}</span>
                            <i data-tone={summaryStatusTone(point)} aria-hidden="true" />
                            {point.versionChanged && <small title="Версия проверки изменилась">v</small>}
                          </PushSemanticButton>
                        );
                      })}
                    </div>
                  ))}
                </div>
              </div>
            )}
            <footer className={styles.legend}>
              {metric === 'delta' && (
                <>
                  <b>Δ к baseline:</b>
                  <span data-tone="risk" /> ≤ −0,10
                  <span data-tone="watch" /> −0,10…−0,02
                  <span data-tone="neutral" /> −0,02…+0,02
                  <span data-tone="good" /> +0,02…+0,10
                  <span data-tone="excellent" /> ≥ +0,10
                  <span data-tone="missing" /> нет baseline
                </>
              )}
              {metric === 'score' && (
                <>
                  <b>Score:</b>
                  <span data-tone="risk" /> &lt;80
                  <span data-tone="watch" /> 80–95
                  <span data-tone="good" /> 95–99
                  <span data-tone="excellent" /> ≥99
                </>
              )}
              {metric === 'state' && <b>Состояние результата:</b>}
              <i data-state="completed" /> COMPLETED
              <i data-state="partial" /> PARTIAL
              <i data-state="failed" /> FAILED
              <i data-state="not-calculated" /> NOT CALCULATED
              <i data-state="missing" /> НЕТ ДАННЫХ
            </footer>
          </section>

          <aside
            ref={detailRailRef}
            className={styles.detailRail}
            data-testid="check-run-matrix-detail"
            role={compactRail ? 'dialog' : 'complementary'}
            aria-modal={compactRail ? true : undefined}
            aria-label="Детали выбранной ячейки"
            aria-hidden={!railOpen}
            onKeyDown={handleRailKeyDown}
          >
            <header className={styles.railHeader}>
              <div>
                <h2>{selectedRow?.evaluatorCode ?? 'Проверка не выбрана'}</h2>
                <p>{selectedRow?.evaluatorName ?? 'Выберите ячейку матрицы'}</p>
              </div>
              <PushSemanticButton
                ref={detailCloseRef}
                type="button"
                aria-label="Закрыть детали"
                onClick={closeRail}
              >
                <PanelRightClose aria-hidden="true" />
              </PushSemanticButton>
            </header>
            {selectedRow && selectedPoint && selectedRun ? (
              <>
                <div className={styles.railBadges}>
                  <span>Family: {selectedRow.familyCode}</span>
                  <span>{selectedRow.groupLabel}</span>
                  {selectedPoint.version !== null && <span>v{selectedPoint.version}</span>}
                  <PushStatusBadge tone={summaryStatusTone(selectedPoint)}>{summaryStatusLabel(selectedPoint)}</PushStatusBadge>
                </div>
                <ToggleGroup
                  options={[
                    { id: 'overview', label: 'Обзор' },
                    { id: 'versions', label: 'История версий' },
                  ]}
                  activeOption={railTab}
                  onChange={value => setRailTab(value as 'overview' | 'versions')}
                  persistState={false}
                  semanticRole="tablist"
                  ariaLabel="Разделы деталей проверки"
                  className={styles.railTabs}
                />
                <div className={styles.railScroll}>
                  {railTab === 'overview' ? (
                    <>
                      <section className={styles.trendPanel}>
                        <h3>Тренд внутри истории запусков</h3>
                        <svg viewBox="0 0 280 70" role="img" aria-label={`История score проверки ${selectedRow.evaluatorName}`}>
                          <line x1="0" y1="58" x2="280" y2="58" />
                          <path d={linePath(selectedRow)} />
                          {selectedRow.points.map((point, index) => {
                            if (!finite(point.summary?.averageScore)) return null;
                            const values = selectedRow.points.flatMap(item => finite(item.summary?.averageScore)
                              ? [item.summary.averageScore]
                              : []);
                            const min = Math.min(...values);
                            const max = Math.max(...values);
                            const span = Math.max(1, max - min);
                            const x = selectedRow.points.length === 1 ? 140 : (index / (selectedRow.points.length - 1)) * 280;
                            const y = 58 - ((point.summary.averageScore - min) / span) * 42;
                            return <circle key={point.runId} cx={x} cy={y} r={point.runId === selectedRun.runId ? 4 : 2.5} data-tone={pushCheckMatrixCellTone(point, 'delta')} />;
                          })}
                        </svg>
                      </section>
                      <section className={styles.distributionPanel}>
                        <h3>Распределение score по запускам</h3>
                        <div className={styles.distributionBar} aria-label="Распределение score">
                          <span data-tone="high" style={{ flexGrow: distribution.high }} />
                          <span data-tone="mid" style={{ flexGrow: distribution.mid }} />
                          <span data-tone="low" style={{ flexGrow: distribution.low }} />
                          <span data-tone="missing" style={{ flexGrow: distribution.missing }} />
                        </div>
                        <div className={styles.distributionLegend}>
                          <span>≥95: {Math.round((distribution.high / distributionTotal) * 100)}%</span>
                          <span>80–95: {Math.round((distribution.mid / distributionTotal) * 100)}%</span>
                          <span>&lt;80: {Math.round((distribution.low / distributionTotal) * 100)}%</span>
                          <span>нет данных: {Math.round((distribution.missing / distributionTotal) * 100)}%</span>
                        </div>
                      </section>
                      <section className={styles.affectedPanel}>
                        <h3>Затронутые push-сообщения</h3>
                        {!selectedSummary ? (
                          <p>Результат этой проверки отсутствует; строки и coverage недоступны.</p>
                        ) : evaluatorRows.isPending ? (
                          <PushSpinner size="small" label="Загружаем строки…" />
                        ) : evaluatorRows.isError ? (
                          <div className={styles.railError}>
                            <p>Строки проверки недоступны.</p>
                            <PushButton
                              appearance="subtle"
                              onClick={() => void evaluatorRows.refetch()}
                            >
                              Повторить
                            </PushButton>
                          </div>
                        ) : affectedRows.length > 0 ? (
                          <ol>
                            {affectedRows.slice(0, 5).map(row => (
                              <li key={`${row.rowId}:${row.rowEvaluationId ?? 'none'}`}>
                                <span title={evaluatorTitle(row)}>{evaluatorTitle(row)}</span>
                                <strong>{formatScore(row.score)}</strong>
                                <small>{row.status}</small>
                              </li>
                            ))}
                          </ol>
                        ) : (
                          <p>В загруженных строках нет отклонений по этой проверке.</p>
                        )}
                        {selectedSummary && !evaluatorRows.isError && evaluatorRowsTotal !== null && (
                          <small>{evaluatorRows.hasNextPage || evaluatorRows.isFetchingNextPage
                            ? `Загружено ${evaluatorRowItems.length} из ${evaluatorRowsTotal} строк…`
                            : `Проанализированы все ${evaluatorRowsTotal} строк.`}</small>
                        )}
                      </section>
                      <section className={styles.cellFacts}>
                        <h3>Выбранная ячейка</h3>
                        <dl>
                          <div><dt>Run</dt><dd>{shortRunId(selectedRun.runId)}</dd></div>
                          <div><dt>Score</dt><dd>{formatScore(selectedSummary?.averageScore)}</dd></div>
                          <div><dt>Δ к baseline</dt><dd data-tone={finite(selectedPoint.delta) && selectedPoint.delta < 0 ? 'risk' : undefined}>{metricText(selectedPoint, 'delta')}</dd></div>
                          <div><dt>Coverage</dt><dd>{formatPercent(selectedSummary?.coveragePercent)}</dd></div>
                          <div><dt>Expected / observed / scored</dt><dd>{selectedSummary ? `${selectedSummary.expectedRows} / ${selectedSummary.observedRows} / ${selectedSummary.scoredRows}` : '—'}</dd></div>
                          <div><dt>N/A / failed / missing</dt><dd>{selectedSummary ? `${selectedSummary.notApplicableRows} / ${selectedSummary.failedRows} / ${selectedSummary.missingRows}` : '—'}</dd></div>
                          <div><dt>Tokens in / out</dt><dd>{selectedSummary ? `${selectedSummary.inputTokens.toLocaleString('ru-RU')} / ${selectedSummary.outputTokens.toLocaleString('ru-RU')}` : '—'}</dd></div>
                          <div><dt>Duration</dt><dd>{selectedSummary ? formatPushDuration(selectedSummary.processingDurationMillis) : '—'}</dd></div>
                        </dl>
                      </section>
                    </>
                  ) : (
                    <section className={styles.versionHistory}>
                      <h3>Версии по запускам</h3>
                      <ol>
                        {[...selectedRow.points].reverse().map((point) => (
                          <li key={point.runId} data-changed={point.versionChanged || undefined}>
                            <div>
                              <strong>{point.version === null ? 'Версия неизвестна' : `v${point.version}`}</strong>
                              <span>{formatDateTime(point.occurredAt)}</span>
                            </div>
                            <small>{shortRunId(point.runId)}</small>
                            {point.versionChanged && <b>Изменена</b>}
                          </li>
                        ))}
                      </ol>
                    </section>
                  )}
                </div>
                <footer className={styles.railActions}>
                  {selectedAuditHref && <PushButton as="a" href={selectedAuditHref} icon={<ExternalLink aria-hidden="true" />}>Открыть аудит</PushButton>}
                  {selectedEvaluatorHref && <PushButton as="a" appearance="secondary" href={selectedEvaluatorHref}>Открыть проверку</PushButton>}
                  {selectedRowHref && <PushButton as="a" appearance="subtle" href={selectedRowHref}>Показать строки</PushButton>}
                </footer>
              </>
            ) : (
              <div className={styles.railEmpty}>Выберите ячейку, чтобы увидеть coverage, строки и версию проверки.</div>
            )}
          </aside>
        </div>
      </div>
    </PushQualitySectionShell>
  );
};

export default PushCheckRunMatrixWorkspace;
