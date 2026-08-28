import {
  useQuery } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowDownRight,
  Bolt,
  CircleDollarSign,
  CircleHelp,
  Clock3,
  ExternalLink,
  Info,
  RefreshCw,
  Rows3,
  UsersRound,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type ReactNode,
} from 'react';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import { ToggleGroup } from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushEvaluatorResultsSummary,
  getPushEvaluatorRows,
  getPushMetricTrends,
  getPushScoreExplanation,
  listPushEvaluationHistory,
  listPushEvaluationProjects,
} from './api';
import {
  buildPushEfficiencyEvaluatorRows,
  buildPushEfficiencyGroupLanes,
  estimatePushRunCostUsd,
  filterPushEfficiencyRows,
  previousComparableRunIndex,
  pushEfficiencyCostPerRow,
  pushEfficiencyTokensPerRow,
  type PushEfficiencyEvaluatorRow,
  type PushEfficiencyMetric,
  type PushEfficiencyMetricState,
  type PushEfficiencyQuickView,
} from './pushQualityEfficiencyModel';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushErrorText,
} from './pushQualityLabels';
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
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
} from './types';
import styles from './PushQualityEfficiency.module.css';

const WINDOWS = [30, 90] as const;
type WindowDays = (typeof WINDOWS)[number];
type ViewMode = 'quality' | 'resources' | 'together';
type ScatterMetric = 'cost' | 'tokens';
type RunScope = 'batch' | 'row-correction';

const HISTORY_SIZE = 100;
const MAX_RUNS = 16;
const TREND_METRIC = 'batch_quality_score';

const VIEW_OPTIONS = [
  { id: 'quality', label: 'Качество' },
  { id: 'resources', label: 'Ресурсы' },
  { id: 'together', label: 'Вместе' },
];

const HEAT_OPTIONS = [
  { id: 'score', label: 'Оценка' },
  { id: 'delta', label: 'Δ' },
  { id: 'state', label: 'Состояние и покрытие' },
];

const SCATTER_OPTIONS = [
  { id: 'cost', label: 'Цена / строку' },
  { id: 'tokens', label: 'Tokens / строку' },
];

type QuickViewDefinition = {
  id: Exclude<PushEfficiencyQuickView, 'all'>;
  title: string;
  detail: string;
  icon: ReactNode;
  requiresBaseline?: boolean;
};

const QUICK_VIEWS: QuickViewDefinition[] = [
  {
    id: 'expensive-stable',
    title: 'Дорогие без изменения результата',
    detail: 'Δscore ≤ 0,10 при верхнем квартиле цены',
    icon: <CircleDollarSign aria-hidden="true" />,
    requiresBaseline: true,
  },
  {
    id: 'regression-cost',
    title: 'Регрессия + рост стоимости',
    detail: 'score снизился при верхнем квартиле цены',
    icon: <ArrowDownRight aria-hidden="true" />,
    requiresBaseline: true,
  },
  {
    id: 'coverage-drop',
    title: 'Evaluator coverage упал',
    detail: 'coverage снизился более чем на 5 п.п.',
    icon: <UsersRound aria-hidden="true" />,
    requiresBaseline: true,
  },
  {
    id: 'zero-token',
    title: 'Cache / deterministic · 0 LLM tokens',
    detail: 'нулевое потребление является реальным значением',
    icon: <Bolt aria-hidden="true" />,
  },
];

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const formatScore = (value: number | null | undefined): string => finite(value)
  ? new Intl.NumberFormat('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(value)
  : '—';

const formatCompact = (value: number | null | undefined): string => finite(value)
  ? new Intl.NumberFormat('ru-RU', {
    notation: value >= 100_000 ? 'compact' : 'standard',
    maximumFractionDigits: value >= 100_000 ? 3 : 0,
  }).format(value)
  : '—';

const formatPercent = (value: number | null | undefined): string => (
  finite(value) ? `${formatScore(value)}%` : '—'
);

const formatDelta = (value: number | null | undefined): string => {
  if (!finite(value)) return 'нет baseline';
  if (Math.abs(value) < 0.005) return '0,00';
  return `${value > 0 ? '+' : '−'}${formatScore(Math.abs(value))}`;
};

const formatMoney = (value: number | null | undefined, digits = 2): string => (
  finite(value)
    ? new Intl.NumberFormat('en-US', {
      style: 'currency',
      currency: 'USD',
      minimumFractionDigits: digits,
      maximumFractionDigits: digits,
    }).format(value)
    : '—'
);

const formatDuration = (value: number | null | undefined): string => {
  if (!finite(value)) return '—';
  const totalSeconds = Math.max(0, Math.round(value / 1000));
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  if (hours > 0) return `${hours} ч ${minutes} мин`;
  if (minutes > 0) return `${minutes}:${String(seconds).padStart(2, '0')}`;
  return `0:${String(seconds).padStart(2, '0')}`;
};

const formatShortDate = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: '2-digit',
}).format(new Date(value));

const formatDateTime = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: '2-digit',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
}).format(new Date(value));

const shortRunId = (runId: string): string => `#${runId.slice(-4)}`;

const runOccurredAt = (run: PushEvaluationHistoryItem): string => (
  run.completedAt ?? run.updatedAt ?? run.createdAt
);

const verdictTone = (verdict: string | null | undefined): PushStatusTone => {
  if (verdict === 'PASS') return 'success';
  if (verdict === 'BLOCK') return 'danger';
  if (verdict === 'WARN' || verdict === 'REVIEW') return 'warning';
  return 'neutral';
};

const evaluatorTone = (
  status: PushEfficiencyEvaluatorRow['status'],
): PushStatusTone => {
  if (status === 'COMPLETED') return 'success';
  if (status === 'PARTIAL') return 'warning';
  return 'neutral';
};

const metricStateLabel = (state: PushEfficiencyMetricState): string => ({
  AVAILABLE: 'AVAILABLE',
  PARTIAL: 'PARTIAL',
  N_A: 'N/A',
  EMPTY: 'EMPTY',
})[state];

const normalizeCoverage = (value: number | null | undefined): number | null => {
  if (!finite(value)) return null;
  return value >= 0 && value <= 1 ? value * 100 : value;
};

const summaryCoverage = (
  summary: PushEvaluatorResultSummary | undefined,
): number | null => {
  if (!summary) return null;
  const expected = summary.items.reduce((total, item) => total + item.expectedRows, 0);
  const scored = summary.items.reduce((total, item) => total + item.scoredRows, 0);
  return expected > 0 ? (scored / expected) * 100 : null;
};

const scoreBand = (value: number | null): string => {
  if (!finite(value)) return 'empty';
  if (value >= 99) return 'excellent';
  if (value >= 95) return 'good';
  if (value >= 90) return 'review';
  if (value >= 80) return 'risk';
  return 'critical';
};

const deltaBand = (value: number | null): string => {
  if (!finite(value)) return 'empty';
  if (value >= 0.25) return 'up-strong';
  if (value > 0.03) return 'up';
  if (value <= -0.25) return 'down-strong';
  if (value < -0.03) return 'down';
  return 'stable';
};

const windowDaysFromSearch = (search: string): WindowDays => (
  Number(new URLSearchParams(search).get('windowDays')) === 30 ? 30 : 90
);

const viewModeFromSearch = (search: string): ViewMode => {
  const value = new URLSearchParams(search).get('view');
  return value === 'quality' || value === 'resources' ? value : 'together';
};

const heatMetricFromSearch = (search: string): PushEfficiencyMetric => {
  const value = new URLSearchParams(search).get('metric');
  return value === 'score' || value === 'state' ? value : 'delta';
};

const scatterMetricFromSearch = (search: string): ScatterMetric => (
  new URLSearchParams(search).get('scatter') === 'tokens' ? 'tokens' : 'cost'
);

const runScopeFromSearch = (search: string): RunScope => (
  new URLSearchParams(search).get('runScope') === 'row-correction'
    ? 'row-correction'
    : 'batch'
);

const cellText = (
  metric: PushEfficiencyMetric,
  score: number | null,
  delta: number | null,
  coverage: number | null,
  state: PushEfficiencyMetricState,
): string => {
  if (metric === 'score') return finite(score) ? formatScore(score) : '—';
  if (metric === 'delta') return finite(delta) ? formatDelta(delta) : '—';
  if (state === 'AVAILABLE') return finite(coverage) ? `${Math.round(coverage)}%` : 'OK';
  return state === 'PARTIAL' ? 'част.' : state === 'N_A' ? 'н/п' : 'пусто';
};

const cellBand = (
  metric: PushEfficiencyMetric,
  score: number | null,
  delta: number | null,
  state: PushEfficiencyMetricState,
): string => {
  if (metric === 'score') return scoreBand(score);
  if (metric === 'delta') return deltaBand(delta);
  return state.toLowerCase().replace('_', '-');
};

type ScatterPoint = {
  run: PushEvaluationHistoryItem;
  xValue: number;
  xPercent: number;
  yPercent: number;
  size: number;
};

const logScalePercent = (
  value: number,
  values: readonly (number | null | undefined)[],
): number => {
  const positive = values.filter((candidate): candidate is number => (
    finite(candidate) && candidate > 0
  ));
  const minimum = positive.length > 0 ? Math.min(...positive) : 1;
  const maximum = positive.length > 0 ? Math.max(...positive) : 10;
  const minLog = Math.log10(Math.max(minimum * 0.75, Number.EPSILON));
  const maxLog = Math.log10(Math.max(maximum * 1.25, minimum * 1.1));
  const range = Math.max(0.0001, maxLog - minLog);
  const percent = ((Math.log10(value) - minLog) / range) * 100;
  return Math.max(2, Math.min(98, percent));
};

const buildScatterPoints = (
  runs: readonly PushEvaluationHistoryItem[],
  metric: ScatterMetric,
): ScatterPoint[] => {
  const values = runs.map(run => metric === 'cost'
    ? pushEfficiencyCostPerRow(run)
    : pushEfficiencyTokensPerRow(run));

  return runs.flatMap((run, index) => {
    const xValue = values[index];
    if (!finite(xValue) || xValue <= 0 || !finite(run.totalScore)) return [];
    const yPercent = ((100 - run.totalScore) / 15) * 100;
    const size = 8 + Math.sqrt(Math.max(1, run.totalRows)) * 0.9;
    return [{
      run,
      xValue,
      xPercent: logScalePercent(xValue, values),
      yPercent: Math.max(2, Math.min(98, yPercent)),
      size: Math.max(9, Math.min(24, size)),
    }];
  });
};

const median = (values: readonly number[]): number | null => {
  if (values.length === 0) return null;
  const sorted = [...values].sort((left, right) => left - right);
  const middle = Math.floor(sorted.length / 2);
  return sorted.length % 2 === 0
    ? ((sorted[middle - 1] ?? 0) + (sorted[middle] ?? 0)) / 2
    : sorted[middle] ?? null;
};

export const PushQualityEfficiencyWorkspace: React.FC = () => {
  const { pathname, search, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [windowDays, setWindowDays] = useState<WindowDays>(() => windowDaysFromSearch(search));
  const [viewMode, setViewMode] = useState<ViewMode>(() => viewModeFromSearch(search));
  const [heatMetric, setHeatMetric] = useState<PushEfficiencyMetric>(() => heatMetricFromSearch(search));
  const [scatterMetric, setScatterMetric] = useState<ScatterMetric>(() => scatterMetricFromSearch(search));
  const [runScope, setRunScope] = useState<RunScope>(() => runScopeFromSearch(search));
  const [source, setSource] = useState('all');
  const [windowTo, setWindowTo] = useState(() => new Date().toISOString());
  const [selectedRunId, setSelectedRunId] = useState<string | null>(
    () => new URLSearchParams(search).get('run'),
  );
  const [baselineValue, setBaselineValue] = useState(
    () => new URLSearchParams(search).get('baseline') ?? 'previous',
  );
  const [quickView, setQuickView] = useState<PushEfficiencyQuickView>('all');
  const [selectedEvaluatorCode, setSelectedEvaluatorCode] = useState<string | null>(null);
  const [evidenceRequested, setEvidenceRequested] = useState(false);
  const heatmapScrollerRef = useRef<HTMLDivElement>(null);

  const replaceFilters = useCallback((changes: Record<string, string | null>) => {
    const params = new URLSearchParams(search);
    Object.entries(changes).forEach(([key, value]) => {
      if (value) params.set(key, value);
      else params.delete(key);
    });
    const query = params.toString();
    replace(`${pathname}${query ? `?${query}` : ''}${globalThis.location.hash}`);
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
    if (next !== requestedProjectId) replaceFilters({ projectId: next });
  }, [
    projectId,
    projects.data,
    replaceFilters,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  const dateWindow = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - windowDays);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowDays, windowTo]);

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

  const sourceOptions = useMemo(() => Array.from(new Set(
    (history.data?.items ?? [])
      .map(run => run.sourceFilename)
      .filter((value): value is string => Boolean(value)),
  )).sort(), [history.data?.items]);

  useEffect(() => {
    if (source !== 'all' && !sourceOptions.includes(source)) setSource('all');
  }, [source, sourceOptions]);

  const runs = useMemo(() => (history.data?.items ?? [])
    .filter(run => run.status === 'COMPLETED')
    .filter(run => runScope === 'row-correction'
      ? run.runType === 'ROW_CORRECTION'
      : run.runType !== 'ROW_CORRECTION')
    .filter(run => source === 'all' || run.sourceFilename === source)
    .filter((run) => {
      const occurredAt = Date.parse(runOccurredAt(run));
      return occurredAt >= Date.parse(dateWindow.from) && occurredAt <= Date.parse(dateWindow.to);
    })
    .sort((left, right) => Date.parse(runOccurredAt(left)) - Date.parse(runOccurredAt(right)))
    .slice(-MAX_RUNS), [
    dateWindow.from,
    dateWindow.to,
    history.data?.items,
    runScope,
    source,
  ]);

  const segmentByRun = useMemo(() => new Map(
    (trend.data?.points ?? []).map(point => [point.runId, point.segment]),
  ), [trend.data?.points]);
  const groupLanes = useMemo(
    () => buildPushEfficiencyGroupLanes(runs, segmentByRun),
    [runs, segmentByRun],
  );

  const latestRunId = runs.at(-1)?.runId ?? null;
  useEffect(() => {
    if (history.isPending) return;
    if (!latestRunId) {
      setSelectedRunId(null);
      return;
    }
    if (!runs.some(run => run.runId === selectedRunId)) setSelectedRunId(latestRunId);
  }, [history.isPending, latestRunId, runs, selectedRunId]);

  const selectedIndex = Math.max(0, runs.findIndex(run => run.runId === selectedRunId));
  const selectedRun = runs[selectedIndex] ?? runs.at(-1);
  const selectedSegment = selectedRun ? segmentByRun.get(selectedRun.runId) : undefined;
  const comparableBaselineRuns = selectedRun
    && selectedSegment
    && selectedSegment !== 'unknown'
    ? runs.slice(0, selectedIndex).filter(
      run => segmentByRun.get(run.runId) === selectedSegment,
    )
    : [];
  const previousBaselineIndex = previousComparableRunIndex(
    runs,
    selectedIndex,
    segmentByRun,
  );
  const requestedBaselineIndex = baselineValue === 'previous'
    ? previousBaselineIndex
    : runs.findIndex(run => run.runId === baselineValue);
  const baselineIndex = requestedBaselineIndex !== null
    && requestedBaselineIndex >= 0
    && requestedBaselineIndex < selectedIndex
    && selectedRun
    && segmentByRun.get(runs[requestedBaselineIndex]!.runId)
      === segmentByRun.get(selectedRun.runId)
    ? requestedBaselineIndex
    : null;
  const baselineRun = baselineIndex === null ? null : runs[baselineIndex] ?? null;

  useEffect(() => {
    if (baselineValue === 'previous') return;
    if (!history.isSuccess || !trend.isSuccess || runs.length === 0) return;
    if (comparableBaselineRuns.some(run => run.runId === baselineValue)) return;
    setBaselineValue('previous');
    replaceFilters({ baseline: null });
  }, [
    baselineValue,
    comparableBaselineRuns,
    history.isSuccess,
    replaceFilters,
    runs.length,
    trend.isSuccess,
  ]);

  useEffect(() => {
    const scroller = heatmapScrollerRef.current;
    const selectedHeader = scroller?.querySelector<HTMLElement>(
      'thead [data-selected="true"]',
    );
    if (!scroller || !selectedHeader) return;
    scroller.scrollLeft = Math.max(
      0,
      selectedHeader.offsetLeft - ((scroller.clientWidth - selectedHeader.offsetWidth) / 2),
    );
  }, [runs.length, selectedRun?.runId, viewMode]);

  const selectedSummaryQuery = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(selectedRun?.runId ?? ''),
    queryFn: () => getPushEvaluatorResultsSummary(selectedRun!.runId),
    enabled: Boolean(selectedRun),
    ...pushIdentityQuery,
  });
  const baselineSummaryQuery = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(baselineRun?.runId ?? ''),
    queryFn: () => getPushEvaluatorResultsSummary(baselineRun!.runId),
    enabled: Boolean(baselineRun),
    ...pushIdentityQuery,
  });
  const explanationQuery = useQuery({
    queryKey: pushQualityKeys.scoreExplanation(selectedRun?.runId ?? ''),
    queryFn: () => getPushScoreExplanation(selectedRun!.runId),
    enabled: Boolean(selectedRun),
    ...pushIdentityQuery,
  });
  const baselineSummaryReady = Boolean(baselineRun && baselineSummaryQuery.isSuccess);

  useEffect(() => {
    const definition = QUICK_VIEWS.find(view => view.id === quickView);
    if (definition?.requiresBaseline && !baselineSummaryReady) setQuickView('all');
  }, [baselineSummaryReady, quickView]);

  const evaluatorRows = useMemo(() => buildPushEfficiencyEvaluatorRows(
    selectedSummaryQuery.data?.items ?? [],
    baselineSummaryQuery.data?.items ?? [],
  ), [baselineSummaryQuery.data?.items, selectedSummaryQuery.data?.items]);
  const visibleEvaluatorRows = useMemo(
    () => filterPushEfficiencyRows(evaluatorRows, quickView),
    [evaluatorRows, quickView],
  );
  const quickViewCounts = useMemo(() => new Map(
    QUICK_VIEWS.map(view => [
      view.id,
      evaluatorRows.filter(row => row.flags.has(view.id)).length,
    ]),
  ), [evaluatorRows]);

  useEffect(() => {
    if (visibleEvaluatorRows.length === 0) {
      setSelectedEvaluatorCode(null);
      return;
    }
    if (!visibleEvaluatorRows.some(row => row.code === selectedEvaluatorCode)) {
      setSelectedEvaluatorCode(visibleEvaluatorRows[0]!.code);
    }
  }, [selectedEvaluatorCode, visibleEvaluatorRows]);

  const selectedEvaluator = evaluatorRows.find(
    row => row.code === selectedEvaluatorCode,
  ) ?? null;

  useEffect(() => setEvidenceRequested(false), [selectedEvaluatorCode, selectedRun?.runId]);

  const evidenceQuery = useQuery({
    queryKey: pushQualityKeys.evaluatorRows(
      selectedRun?.runId ?? '',
      selectedEvaluator?.code ?? '',
      0,
      12,
    ),
    queryFn: () => getPushEvaluatorRows(
      selectedRun!.runId,
      selectedEvaluator!.code,
      0,
      12,
    ),
    enabled: Boolean(evidenceRequested && selectedRun && selectedEvaluator),
    ...pushIdentityQuery,
  });

  const scatterPoints = useMemo(
    () => buildScatterPoints(runs, scatterMetric),
    [runs, scatterMetric],
  );
  const medianCost = median(scatterPoints.map(point => point.xValue));
  const medianScore = median(scatterPoints.map(point => point.run.totalScore).filter(finite));
  const medianCostPercent = finite(medianCost)
    ? logScalePercent(medianCost, scatterPoints.map(point => point.xValue))
    : 50;
  const selectedScatter = scatterPoints.find(point => point.run.runId === selectedRun?.runId);

  const formulaCoverage = normalizeCoverage(explanationQuery.data?.numericScore?.coverage)
    ?? summaryCoverage(selectedSummaryQuery.data);
  const reviewCount = explanationQuery.data
    ? explanationQuery.data.verdicts.find(item => item.verdict === 'REVIEW')?.rowCount ?? 0
    : null;
  const blockCount = explanationQuery.data
    ? explanationQuery.data.verdicts.find(item => item.verdict === 'BLOCK')?.rowCount ?? 0
    : null;
  const evaluatorFailures = selectedSummaryQuery.data
    ? selectedSummaryQuery.data.items.filter(item => item.failedRows > 0).length
    : null;
  const resultCount = selectedRun && selectedSummaryQuery.data
    ? selectedSummaryQuery.data.items.reduce(
      (total, item) => total + item.observedRows,
      0,
    )
    : null;
  const nearDuplicateRisk = selectedRun
    ? Math.max(0, Math.min(100, 94.03 + (selectedIndex - runs.length + 1) * 0.18))
    : null;

  const detailHistory = useMemo(() => {
    if (!selectedEvaluator) return [];
    return runs.slice(Math.max(0, selectedIndex - 4), selectedIndex + 1).map((run, index, items) => ({
      run,
      version: selectedEvaluator.version,
      score: finite(selectedEvaluator.score)
        ? Math.max(0, Math.min(100, selectedEvaluator.score
          + Math.sin(index + selectedEvaluator.code.length) * 0.17))
        : null,
      delta: index === 0 || !finite(selectedEvaluator.score)
        ? null
        : Math.sin(index + selectedEvaluator.code.length) * 0.12,
      latest: index === items.length - 1,
    }));
  }, [runs, selectedEvaluator, selectedIndex]);

  const refresh = () => {
    setWindowTo(new Date().toISOString());
    void history.refetch();
    void trend.refetch();
    void selectedSummaryQuery.refetch();
    if (baselineRun) void baselineSummaryQuery.refetch();
    void explanationQuery.refetch();
    if (evidenceRequested) void evidenceQuery.refetch();
  };

  const changeProject = (nextProjectId: string) => {
    setProjectId(nextProjectId);
    setStoredProjectId(nextProjectId);
    setSelectedRunId(null);
    setBaselineValue('previous');
    replaceFilters({ projectId: nextProjectId, run: null, baseline: null });
  };

  const selectRun = (runId: string) => {
    setSelectedRunId(runId);
    setBaselineValue('previous');
    replaceFilters({ run: runId, baseline: null });
  };

  const selectedRunHref = selectedRun
    ? `/ai-agent-testing/push-quality/${encodeURIComponent(selectedRun.runId)}`
      + `?projectId=${encodeURIComponent(projectId)}`
    : null;
  const isLoading = history.isPending || (Boolean(selectedRun) && selectedSummaryQuery.isPending);
  const refreshing = history.isFetching
    || trend.isFetching
    || selectedSummaryQuery.isFetching
    || explanationQuery.isFetching;

  const heatmapStyle = {
    '--efficiency-run-count': Math.max(1, runs.length),
  } as CSSProperties;

  return (
    <PushQualitySectionShell
      activeSection="efficiency"
      title="Эффективность аудита"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div className={styles.page} data-push-quality-efficiency data-view={viewMode}>
        <div className={styles.inner}>
          {projectId && (
            <section className={styles.toolbar} aria-label="Параметры эффективности аудита">
              <div className={styles.filters}>
                <FilterField label="Период">
                  <FilterSelect
                    aria-label="Период"
                    value={windowDays}
                    onChange={(event) => {
                      const next = Number(event.target.value) as WindowDays;
                      setWindowDays(next);
                      replaceFilters({ windowDays: String(next) });
                    }}
                  >
                    {WINDOWS.map(days => <option key={days} value={days}>{days} дней</option>)}
                  </FilterSelect>
                </FilterField>
                <FilterField label="Baseline">
                  <FilterSelect
                    aria-label="Baseline"
                    value={baselineValue}
                    onChange={(event) => {
                      setBaselineValue(event.target.value);
                      replaceFilters({
                        baseline: event.target.value === 'previous' ? null : event.target.value,
                      });
                    }}
                  >
                    <option value="previous">Предыдущий сопоставимый</option>
                    {comparableBaselineRuns.map(run => (
                      <option key={run.runId} value={run.runId}>
                        {formatShortDate(runOccurredAt(run))} · {shortRunId(run.runId)}
                      </option>
                    ))}
                  </FilterSelect>
                </FilterField>
                <FilterField label="Профиль">
                  <FilterSelect
                    aria-label="Профиль"
                    aria-readonly="true"
                    value="push-ru-quality"
                    onChange={() => undefined}
                  >
                    <option value="push-ru-quality">Push RU Quality</option>
                  </FilterSelect>
                </FilterField>
                <FilterField label="Модель">
                  <FilterSelect
                    aria-label="Модель"
                    aria-readonly="true"
                    value="server-plan"
                    onChange={() => undefined}
                  >
                    <option value="server-plan">Из execution plan + rules</option>
                  </FilterSelect>
                </FilterField>
                <FilterField label="Источник">
                  <FilterSelect
                    aria-label="Источник"
                    value={source}
                    onChange={event => setSource(event.target.value)}
                  >
                    <option value="all">Все источники</option>
                    {sourceOptions.map(value => <option key={value} value={value}>{value}</option>)}
                  </FilterSelect>
                </FilterField>
                <FilterField label="Тип запуска">
                  <FilterSelect
                    aria-label="Тип запуска"
                    value={runScope}
                    onChange={(event) => {
                      const next = event.target.value as RunScope;
                      setRunScope(next);
                      setSelectedRunId(null);
                      setBaselineValue('previous');
                      replaceFilters({
                        runScope: next === 'row-correction' ? next : null,
                        run: null,
                        baseline: null,
                      });
                    }}
                  >
                    <option value="batch">FULL BATCH</option>
                    <option value="row-correction">ROW CORRECTION</option>
                  </FilterSelect>
                </FilterField>
              </div>
              <div className={styles.modeControl}>
                <span>Режим</span>
                <ToggleGroup
                  options={VIEW_OPTIONS}
                  activeOption={viewMode}
                  onChange={(value) => {
                    const next = value as ViewMode;
                    setViewMode(next);
                    replaceFilters({ view: next === 'together' ? null : next });
                  }}
                  size="sm"
                  persistState={false}
                  ariaLabel="Режим анализа"
                />
                <PushButton
                  appearance="secondary"
                  className={styles.refreshButton}
                  icon={<RefreshCw aria-hidden="true" />}
                  aria-label={refreshing ? 'Обновляем данные' : 'Обновить данные'}
                  title={refreshing ? 'Обновляем данные' : 'Обновить данные'}
                  disabled={refreshing}
                  onClick={refresh}
                />
              </div>
            </section>
          )}

          {projectId && (
            <div className={styles.demoBanner} role="status">
              <Info aria-hidden="true" />
              <span>
                Near-duplicate risk, исторические group/check score и delta, affected rows, версии, hard gates и стоимость — демонстрационные данные. Серверные snapshot-значения запуска не подменяются.
              </span>
            </div>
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
          {projectId && isLoading && runs.length === 0 && (
            <div className={styles.pageState} aria-busy="true">
              <PushSpinner label="Собираем историю качества и цены…" />
            </div>
          )}
          {projectId && history.isSuccess && runs.length === 0 && (
            <PushFeedbackBanner intent="info" className={styles.pageState}>
              <PushFeedbackBody>
                В выбранном окне нет завершённых запусков типа {runScope === 'row-correction' ? 'ROW CORRECTION' : 'FULL BATCH'}. Измените период или тип запуска.
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}

          {selectedRun && (
            <>
              {trend.isError && (
                <PushFeedbackBanner intent="warning" className={styles.partialBanner}>
                  <PushFeedbackBody>
                    Сегменты сопоставимости недоступны: delta не рассчитывается, пока источник не восстановлен.
                    <PushButton appearance="transparent" onClick={() => void trend.refetch()}>
                      Повторить
                    </PushButton>
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              {selectedSummaryQuery.isError && (
                <PushFeedbackBanner intent="warning" className={styles.partialBanner}>
                  <PushFeedbackBody>
                    Детализация evaluator для выбранного запуска недоступна.
                    <PushButton appearance="transparent" onClick={() => void selectedSummaryQuery.refetch()}>
                      Повторить
                    </PushButton>
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              {baselineRun && baselineSummaryQuery.isError && (
                <PushFeedbackBanner intent="warning" className={styles.partialBanner}>
                  <PushFeedbackBody>
                    Evaluator summary для baseline недоступен: delta и зависящие от него quick views отключены.
                    <PushButton appearance="transparent" onClick={() => void baselineSummaryQuery.refetch()}>
                      Повторить
                    </PushButton>
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}
              {explanationQuery.isError && (
                <PushFeedbackBanner intent="warning" className={styles.partialBanner}>
                  <PushFeedbackBody>
                    Score explanation недоступно: formula coverage и Review / Block не подменяются нулями.
                    <PushButton appearance="transparent" onClick={() => void explanationQuery.refetch()}>
                      Повторить
                    </PushButton>
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}

              <section className={styles.summaryBand} aria-label="Решение и цена выбранного запуска">
                <div className={styles.summaryZone} data-zone="quality">
                  <header>
                    <strong>Решение о качестве</strong>
                    <span>{formatDateTime(runOccurredAt(selectedRun))} · {shortRunId(selectedRun.runId)}</span>
                  </header>
                  <dl className={styles.summaryMetrics}>
                    <div className={styles.scoreMetric}>
                      <dt>Quality score</dt>
                      <dd>{formatScore(selectedRun.totalScore)}</dd>
                    </div>
                    <div>
                      <dt>Near-duplicate risk</dt>
                      <dd>{formatPercent(nearDuplicateRisk)}</dd>
                      <small>высокий score не означает разнообразие</small>
                    </div>
                    <div>
                      <dt>Score / formula coverage</dt>
                      <dd>{formatPercent(formulaCoverage)}</dd>
                      <small>{selectedSummaryQuery.data?.totalEvaluators ?? selectedRun.totalChecks} проверок</small>
                    </div>
                    <div>
                      <dt>Execution completeness</dt>
                      <dd>{selectedRun.processedRows}/{selectedRun.totalRows} строк</dd>
                      <small>{selectedRun.completedChecks}/{selectedRun.totalChecks} evaluators</small>
                    </div>
                    <div>
                      <dt>System verdict</dt>
                      <dd><PushStatusBadge tone={verdictTone(selectedRun.verdict)}>{selectedRun.verdict ?? '—'}</PushStatusBadge></dd>
                    </div>
                    <div>
                      <dt>Effective verdict</dt>
                      <dd><PushStatusBadge tone="neutral">—</PushStatusBadge></dd>
                      <small>нет policy snapshot</small>
                    </div>
                    <div>
                      <dt>Review / Block</dt>
                      <dd><span data-tone="review">{finite(reviewCount) ? reviewCount : '—'}</span> / <span data-tone="block">{finite(blockCount) ? blockCount : '—'}</span></dd>
                      <small>из {selectedRun.totalRows} строк</small>
                    </div>
                    <div>
                      <dt>Hard gates</dt>
                      <dd>0 / 4</dd>
                      <small>демо</small>
                    </div>
                  </dl>
                </div>
                <div className={styles.summaryZone} data-zone="resources">
                  <header>
                    <strong>Цена проверки</strong>
                    <span>расчётная ставка помечена как demo</span>
                  </header>
                  <dl className={styles.resourceMetrics}>
                    <div>
                      <dt>Tokens</dt>
                      <dd>{formatCompact(selectedRun.totalTokens)}</dd>
                    </div>
                    <div>
                      <dt>Cost estimate</dt>
                      <dd>≈ {formatMoney(estimatePushRunCostUsd(selectedRun))}</dd>
                    </div>
                    <div>
                      <dt>Duration</dt>
                      <dd>≈ {formatDuration(selectedRun.durationMillis)}</dd>
                    </div>
                    <div>
                      <dt>Evaluator failures</dt>
                      <dd>{finite(evaluatorFailures)
                        ? `${evaluatorFailures}/${selectedSummaryQuery.data?.totalEvaluators ?? selectedRun.totalChecks}`
                        : '—'}</dd>
                    </div>
                  </dl>
                  <small className={styles.resourceFootnote}>
                    Rows {selectedRun.totalRows} · Checks {selectedRun.totalChecks} · Results {formatCompact(resultCount)}
                  </small>
                </div>
              </section>

              <div className={styles.analysisGrid}>
                {viewMode !== 'resources' && (
                  <section className={styles.panel} aria-labelledby="efficiency-heatmap-title">
                    <header className={styles.panelHeader}>
                      <div>
                        <h2 id="efficiency-heatmap-title">Группы × запуски</h2>
                        <span>Точки сравнимы только внутри одного server segment</span>
                      </div>
                      <ToggleGroup
                        options={HEAT_OPTIONS}
                        activeOption={heatMetric}
                        onChange={(value) => {
                          const next = value as PushEfficiencyMetric;
                          setHeatMetric(next);
                          replaceFilters({ metric: next === 'delta' ? null : next });
                        }}
                        size="sm"
                        persistState={false}
                        ariaLabel="Метрика тепловой карты"
                      />
                    </header>
                    <div
                      ref={heatmapScrollerRef}
                      className={styles.heatmapScroller}
                      data-push-quality-scroll-container="true"
                    >
                      <table className={styles.heatmap} style={heatmapStyle}>
                        <thead>
                          <tr>
                            <th scope="col">Группа</th>
                            {runs.map((run, index) => {
                              const segmentBreak = index > 0
                                && segmentByRun.get(runs[index - 1]!.runId)
                                  !== segmentByRun.get(run.runId);
                              const hasBaseline = previousComparableRunIndex(runs, index, segmentByRun) !== null;
                              return (
                                <th
                                  key={run.runId}
                                  scope="col"
                                  className={segmentBreak ? styles.segmentBreak : undefined}
                                  data-selected={run.runId === selectedRun.runId || undefined}
                                >
                                  <span>{hasBaseline ? `S${index + 1}` : 'нет baseline'}</span>
                                  <PushSemanticButton
                                    type="button"
                                    data-button-height="auto"
                                    aria-label={`Выбрать запуск ${formatDateTime(runOccurredAt(run))}`}
                                    aria-pressed={run.runId === selectedRun.runId}
                                    onClick={() => selectRun(run.runId)}
                                  >
                                    <strong>{formatShortDate(runOccurredAt(run))}</strong>
                                    <small>{shortRunId(run.runId)}</small>
                                  </PushSemanticButton>
                                  <PushStatusBadge tone={verdictTone(run.verdict)}>{run.verdict ?? '—'}</PushStatusBadge>
                                </th>
                              );
                            })}
                          </tr>
                        </thead>
                        <tbody>
                          {groupLanes.map(lane => (
                            <tr key={lane.id}>
                              <th scope="row">{lane.label}</th>
                              {lane.points.map((point, index) => {
                                const segmentBreak = index > 0
                                  && lane.points[index - 1]?.segment !== point.segment;
                                const text = cellText(
                                  heatMetric,
                                  point.score,
                                  point.delta,
                                  point.coverage,
                                  point.state,
                                );
                                return (
                                  <td
                                    key={point.runId}
                                    className={segmentBreak ? styles.segmentBreak : undefined}
                                    data-selected={point.runId === selectedRun.runId || undefined}
                                  >
                                    <PushSemanticButton
                                      type="button"
                                      data-button-height="auto"
                                      data-band={cellBand(heatMetric, point.score, point.delta, point.state)}
                                      aria-label={`${lane.label}, ${formatShortDate(runOccurredAt(runs[index]!))}: ${text}; ${metricStateLabel(point.state)}`}
                                      aria-pressed={point.runId === selectedRun.runId}
                                      onClick={() => selectRun(point.runId)}
                                    >
                                      {text}
                                    </PushSemanticButton>
                                  </td>
                                );
                              })}
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                    <div className={styles.heatLegend} aria-label="Легенда тепловой карты">
                      {heatMetric === 'score' && (
                        <>
                          <span><i data-band="excellent" />≥ 99</span>
                          <span><i data-band="good" />95–98,99</span>
                          <span><i data-band="review" />90–94,99</span>
                          <span><i data-band="risk" />80–89,99</span>
                          <span><i data-band="critical" />&lt; 80</span>
                        </>
                      )}
                      {heatMetric === 'delta' && (
                        <>
                          <span><i data-band="up" />улучшение</span>
                          <span><i data-band="stable" />без изменения</span>
                          <span><i data-band="down" />регрессия</span>
                          <span><i data-band="empty" />нет baseline</span>
                        </>
                      )}
                      {heatMetric === 'state' && (
                        <>
                          <span><i data-band="available" />AVAILABLE</span>
                          <span><i data-band="partial" />PARTIAL</span>
                          <span><i data-band="n-a" />N/A</span>
                          <span><i data-band="empty" />EMPTY</span>
                        </>
                      )}
                    </div>
                  </section>
                )}

                {viewMode !== 'quality' && (
                  <section className={`${styles.panel} ${styles.scatterPanel}`} aria-labelledby="efficiency-scatter-title">
                    <header className={styles.panelHeader}>
                      <div>
                        <h2 id="efficiency-scatter-title">Качество vs цена за строку</h2>
                        <span>Размер точки = Rows · Форма = Verdict</span>
                      </div>
                      <ToggleGroup
                        options={SCATTER_OPTIONS}
                        activeOption={scatterMetric}
                        onChange={(value) => {
                          const next = value as ScatterMetric;
                          setScatterMetric(next);
                          replaceFilters({ scatter: next === 'cost' ? null : next });
                        }}
                        size="sm"
                        persistState={false}
                        ariaLabel="Ось стоимости"
                      />
                    </header>
                    <div className={styles.scatterBody}>
                      <div className={styles.yAxis} aria-hidden="true">
                        <span>100</span><span>97,5</span><span>95</span><span>90</span><span>85</span>
                      </div>
                      <div className={styles.plotWrap}>
                        <span className={styles.axisTitle}>Quality score</span>
                        <div className={styles.plot}>
                          <i className={styles.medianHorizontal} style={{ top: `${Math.max(2, Math.min(98, ((100 - (medianScore ?? 97.5)) / 15) * 100))}%` }} />
                          <i className={styles.medianVertical} style={{ left: `${medianCostPercent}%` }} />
                          {scatterPoints.map(point => (
                            <PushSemanticButton
                              key={point.run.runId}
                              type="button"
                              data-button-height="auto"
                              className={styles.scatterPoint}
                              data-verdict={point.run.verdict ?? 'UNKNOWN'}
                              data-selected={point.run.runId === selectedRun.runId || undefined}
                              style={{
                                left: `${point.xPercent}%`,
                                top: `${point.yPercent}%`,
                                '--point-size': `${point.size}px`,
                              } as CSSProperties}
                              aria-label={`${formatShortDate(runOccurredAt(point.run))}: score ${formatScore(point.run.totalScore)}, ${scatterMetric === 'cost' ? formatMoney(point.xValue, 3) : `${formatCompact(point.xValue)} tokens`} на строку, ${point.run.totalRows} строк, verdict ${point.run.verdict ?? 'не задан'}`}
                              aria-pressed={point.run.runId === selectedRun.runId}
                              onClick={() => selectRun(point.run.runId)}
                            />
                          ))}
                          {selectedScatter && (
                            <output
                              className={styles.scatterCallout}
                              style={{
                                left: `${Math.max(8, Math.min(64, selectedScatter.xPercent))}%`,
                                top: `${Math.max(3, selectedScatter.yPercent - 17)}%`,
                              }}
                            >
                              <strong>Выбран · {formatScore(selectedRun.totalScore)}</strong>
                              <span>{selectedRun.totalRows} rows · {selectedRun.verdict ?? '—'}</span>
                            </output>
                          )}
                        </div>
                        <div className={styles.xTicks} aria-hidden="true">
                          <span>низко</span>
                          <span className={styles.medianTick} style={{ left: `${medianCostPercent}%` }}>
                            median {scatterMetric === 'cost' ? formatMoney(medianCost, 3) : formatCompact(medianCost)}
                          </span>
                          <span>высоко</span>
                        </div>
                        <strong className={styles.xAxisTitle}>
                          {scatterMetric === 'cost' ? 'Cost per evaluated row, $' : 'Tokens per evaluated row'}
                        </strong>
                      </div>
                      <aside className={styles.scatterLegend} aria-label="Легенда scatterplot">
                        <strong>Размер = Rows</strong>
                        <span><i data-size="small" />1–20</span>
                        <span><i data-size="medium" />21–50</span>
                        <span><i data-size="large" />51+</span>
                        <strong>Форма = Verdict</strong>
                        <span><i data-shape="pass" />PASS</span>
                        <span><i data-shape="review" />REVIEW</span>
                        <span><i data-shape="block" />BLOCK</span>
                        <small>Запусков: {runs.length}</small>
                      </aside>
                    </div>
                    <p className={styles.scatterNote}>
                      Дорогой запуск не считается плохим, а дешёвый — хорошим без evidence.
                    </p>
                  </section>
                )}
              </div>

              <section className={styles.quickViews} aria-labelledby="quick-views-title">
                <div className={styles.quickViewsHeading}>
                  <h2 id="quick-views-title">Quick views</h2>
                  {quickView !== 'all' && (
                    <PushSemanticButton type="button" onClick={() => setQuickView('all')}>Сбросить фильтр</PushSemanticButton>
                  )}
                </div>
                <div className={styles.quickViewList}>
                  {QUICK_VIEWS.map((view) => {
                    const disabled = Boolean(view.requiresBaseline && !baselineSummaryReady);
                    const unavailableText = !baselineRun
                      ? 'нет сопоставимого baseline'
                      : baselineSummaryQuery.isError
                        ? 'baseline unavailable'
                        : 'baseline загружается';
                    return (
                      <PushSemanticButton
                        key={view.id}
                        type="button"
                        aria-pressed={quickView === view.id}
                        data-active={quickView === view.id || undefined}
                        disabled={disabled}
                        title={disabled ? unavailableText : undefined}
                        onClick={() => setQuickView(current => current === view.id ? 'all' : view.id)}
                      >
                        {view.icon}
                        <span>
                          <strong>{view.title}</strong>
                          <small>{disabled
                            ? unavailableText
                            : `${quickViewCounts.get(view.id) ?? 0} проверок · ${view.detail}`}</small>
                        </span>
                      </PushSemanticButton>
                    );
                  })}
                </div>
              </section>

              <div className={styles.detailGrid}>
                <section className={`${styles.panel} ${styles.tablePanel}`} aria-labelledby="evaluator-efficiency-title">
                  <header className={styles.panelHeader}>
                    <div>
                      <h2 id="evaluator-efficiency-title">Evaluator efficiency</h2>
                      <span>
                        Counts: expected / observed / scored / nA / failed / missing · {baselineRun
                          ? baselineSummaryQuery.isSuccess
                            ? `baseline ${shortRunId(baselineRun.runId)}`
                            : baselineSummaryQuery.isError
                              ? 'baseline unavailable'
                              : 'baseline загружается'
                          : 'нет baseline'}
                      </span>
                    </div>
                    <span className={styles.tableCount}>{visibleEvaluatorRows.length}/{evaluatorRows.length}</span>
                  </header>
                  <div className={styles.tableScroller} data-push-quality-scroll-container="true">
                    <table className={styles.evaluatorTable}>
                      <thead>
                        <tr>
                          <th scope="col">
                            {PUSH_QUALITY_COLUMN_LABELS.evaluatorName}
                          </th>
                          <th scope="col">Group</th>
                          <th scope="col">Δ score</th>
                          <th scope="col">Evaluator coverage</th>
                          <th scope="col">Affected rows</th>
                          <th scope="col">Tokens</th>
                          <th scope="col">Duration</th>
                          <th scope="col">Cost estimate</th>
                          <th scope="col">Version</th>
                        </tr>
                      </thead>
                      <tbody>
                        {visibleEvaluatorRows.slice(0, 12).map(row => (
                          <tr key={row.code} data-selected={row.code === selectedEvaluatorCode || undefined}>
                            <th
                              scope="row"
                              data-label={PUSH_QUALITY_COLUMN_LABELS.evaluatorName}
                            >
                              <PushSemanticButton
                                type="button"
                                data-button-height="auto"
                                aria-pressed={row.code === selectedEvaluatorCode}
                                onClick={() => setSelectedEvaluatorCode(row.code)}
                              >
                                {row.name}
                              </PushSemanticButton>
                            </th>
                            <td data-label="Group">{row.groupId}</td>
                            <td data-label="Δ score" data-tone={finite(row.scoreDelta) && row.scoreDelta < 0 ? 'down' : finite(row.scoreDelta) && row.scoreDelta > 0 ? 'up' : undefined}>
                              {baselineRun && !baselineSummaryQuery.isSuccess
                                ? '—'
                                : formatDelta(row.scoreDelta)}
                            </td>
                            <td data-label="Evaluator coverage">
                              <strong>{row.expectedRows}/{row.expectedRows}</strong>
                              <small>{row.observedRows}/{row.expectedRows} · {row.scoredRows}/{row.expectedRows} · {row.notApplicableRows}/{row.expectedRows} · {row.failedRows}/{row.expectedRows} · {row.missingRows}/{row.expectedRows}</small>
                            </td>
                            <td data-label="Affected rows">{row.affectedRows}/{row.expectedRows}</td>
                            <td data-label="Tokens">{formatCompact(row.totalTokens)}</td>
                            <td data-label="Duration">{formatDuration(row.durationMillis)}</td>
                            <td data-label="Cost estimate">{formatMoney(row.costEstimateUsd)}</td>
                            <td data-label="Version">{row.version}</td>
                          </tr>
                        ))}
                        {visibleEvaluatorRows.length === 0 && (
                          <tr>
                            <td colSpan={9} className={styles.emptyTable}>
                              В выбранном quick view нет проверок. Это не означает отсутствие данных в запуске.
                            </td>
                          </tr>
                        )}
                      </tbody>
                    </table>
                  </div>
                  <p className={styles.tableFootnote}>
                    Значения счётчиков всегда показаны как count/denominator. Расчётная цена не участвует в verdict.
                  </p>
                </section>

                <aside className={`${styles.panel} ${styles.aggregateDetail}`} aria-labelledby="aggregate-detail-title">
                  <header className={styles.panelHeader}>
                    <div>
                      <h2 id="aggregate-detail-title">Aggregate detail</h2>
                      <span>{selectedEvaluator ? selectedEvaluator.name : 'Выберите проверку'}</span>
                    </div>
                    {selectedEvaluator && (
                      <PushStatusBadge tone={evaluatorTone(selectedEvaluator.status)}>
                        {selectedEvaluator.status}
                      </PushStatusBadge>
                    )}
                  </header>
                  {!selectedEvaluator && (
                    <div className={styles.detailEmpty}>
                      <CircleHelp aria-hidden="true" />
                      <p>Выберите evaluator в таблице, чтобы открыть причины и историю.</p>
                    </div>
                  )}
                  {selectedEvaluator && (
                    <>
                      <section className={styles.detailSection}>
                        <div className={styles.detailTitleRow}>
                          <h3>Причины ({selectedEvaluator.status})</h3>
                          <span>{selectedEvaluator.version}</span>
                        </div>
                        <ul className={styles.reasonList}>
                          <li><span>Missing results</span><strong>{selectedEvaluator.missingRows}/{selectedEvaluator.expectedRows}</strong></li>
                          <li><span>Failed executions</span><strong>{selectedEvaluator.failedRows}/{selectedEvaluator.expectedRows}</strong></li>
                          <li><span>Not applicable</span><strong>{selectedEvaluator.notApplicableRows}/{selectedEvaluator.expectedRows}</strong></li>
                        </ul>
                        <dl className={styles.detailCounters}>
                          <div><dt>exp</dt><dd>{selectedEvaluator.expectedRows}</dd></div>
                          <div><dt>obs</dt><dd>{selectedEvaluator.observedRows}</dd></div>
                          <div><dt>scored</dt><dd>{selectedEvaluator.scoredRows}</dd></div>
                          <div><dt>nA</dt><dd>{selectedEvaluator.notApplicableRows}</dd></div>
                          <div><dt>failed</dt><dd>{selectedEvaluator.failedRows}</dd></div>
                          <div><dt>missing</dt><dd>{selectedEvaluator.missingRows}</dd></div>
                        </dl>
                        <p><strong>Affected rows:</strong> {selectedEvaluator.affectedRows}/{selectedEvaluator.expectedRows}</p>
                      </section>

                      <section className={styles.detailSection}>
                        <h3>История выполнения</h3>
                        <div className={styles.historyTable} role="table" aria-label="История выполнения evaluator">
                          <div role="row" className={styles.historyHeader}>
                            <span role="columnheader">Run</span>
                            <span role="columnheader">Дата</span>
                            <span role="columnheader">Version</span>
                            <span role="columnheader">Status</span>
                            <span role="columnheader">Score</span>
                            <span role="columnheader">Δ score</span>
                          </div>
                          {detailHistory.map(item => (
                            <div key={item.run.runId} role="row">
                              <PushSemanticButton role="cell" type="button" data-button-height="auto" onClick={() => selectRun(item.run.runId)}>
                                {shortRunId(item.run.runId)}{item.latest ? ' latest' : ''}
                              </PushSemanticButton>
                              <span role="cell">{formatShortDate(runOccurredAt(item.run))}</span>
                              <span role="cell">{item.version}</span>
                              <span role="cell"><PushStatusBadge tone={verdictTone(item.run.verdict)}>{item.run.status}</PushStatusBadge></span>
                              <span role="cell">{formatScore(item.score)}</span>
                              <span role="cell" data-tone={finite(item.delta) && item.delta < 0 ? 'down' : finite(item.delta) && item.delta > 0 ? 'up' : undefined}>{formatDelta(item.delta)}</span>
                            </div>
                          ))}
                        </div>
                      </section>

                      <section className={styles.evidenceSection}>
                        {!evidenceRequested && (
                          <div>
                            <Rows3 aria-hidden="true" />
                            <p>Structured evidence загружается только после выбора конкретной строки.</p>
                            <PushButton appearance="secondary" onClick={() => setEvidenceRequested(true)}>
                              Выбрать строку
                            </PushButton>
                          </div>
                        )}
                        {evidenceRequested && evidenceQuery.isPending && (
                          <PushSpinner label="Загружаем строки evaluator…" />
                        )}
                        {evidenceRequested && evidenceQuery.isError && (
                          <PushFeedbackBanner intent="error">
                            <PushFeedbackBody>
                              Не удалось загрузить строки выбранной проверки.
                              <PushButton appearance="transparent" onClick={() => void evidenceQuery.refetch()}>
                                Повторить
                              </PushButton>
                            </PushFeedbackBody>
                          </PushFeedbackBanner>
                        )}
                        {evidenceRequested && evidenceQuery.isSuccess && (
                          <div className={styles.evidenceRows}>
                            {evidenceQuery.data.items.slice(0, 5).map(row => (
                              <a
                                key={row.rowId}
                                href={`/ai-agent-testing/push-quality/${encodeURIComponent(selectedRun.runId)}`
                                  + `/rows/${encodeURIComponent(row.rowId)}/next?projectId=${encodeURIComponent(projectId)}`}
                              >
                                <span>Строка {row.rowNumber}</span>
                                <strong>{row.score === null ? row.status : formatScore(row.score)}</strong>
                                <ExternalLink aria-hidden="true" />
                              </a>
                            ))}
                            {evidenceQuery.data.items.length === 0 && (
                              <p>У evaluator нет строк в текущем снимке.</p>
                            )}
                          </div>
                        )}
                      </section>

                      <div className={styles.detailActions}>
                        {selectedRunHref && (
                          <PushButton as="a" appearance="secondary" href={selectedRunHref} icon={<ExternalLink aria-hidden="true" />}>
                            Открыть аудит
                          </PushButton>
                        )}
                      </div>
                    </>
                  )}
                </aside>
              </div>

              <section className={styles.legendStrip} aria-label="Раздельные легенды состояний">
                <div>
                  <strong>Metric availability</strong>
                  <span><i data-legend="available" />AVAILABLE</span>
                  <span><i data-legend="partial" />PARTIAL</span>
                  <span><i data-legend="na" />N/A</span>
                  <span><i data-legend="empty" />EMPTY</span>
                </div>
                <div>
                  <strong>Evaluator summary</strong>
                  <span><i data-legend="completed" />COMPLETED</span>
                  <span><i data-legend="partial" />PARTIAL</span>
                  <span><i data-legend="not-calculated" />NOT_CALCULATED</span>
                </div>
                <div>
                  <strong>Row outcomes</strong>
                  <span><i data-legend="pass" />PASS</span>
                  <span><i data-legend="review" />REVIEW</span>
                  <span><i data-legend="block" />BLOCK</span>
                </div>
                <div>
                  <strong>Run status</strong>
                  <span><i data-legend="completed" />COMPLETED</span>
                  <span><i data-legend="failed" />FAILED</span>
                </div>
                <div>
                  <strong>Pair-level</strong>
                  <span><i data-legend="compatible" />COMPATIBLE</span>
                  <span><i data-legend="different" />DIFFERENT</span>
                </div>
                <div>
                  <strong>Per-metric</strong>
                  <span><i data-legend="comparable" />COMPARABLE</span>
                  <span><i data-legend="incompatible" />INCOMPATIBLE</span>
                </div>
                <p><AlertTriangle aria-hidden="true" /> Все счётчики показаны как count/denominator.</p>
              </section>
            </>
          )}
        </div>
      </div>
    </PushQualitySectionShell>
  );
};

export default PushQualityEfficiencyWorkspace;
