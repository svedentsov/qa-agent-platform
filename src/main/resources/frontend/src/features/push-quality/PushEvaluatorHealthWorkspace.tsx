import {
  useQueries,
  useQuery,
} from '@tanstack/react-query';
import {
  ChevronDown,
  ChevronRight,
  ExternalLink,
  RefreshCw,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import { SearchInput } from '../../components/SearchInput';
import { ToggleGroup } from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushEvaluationStatus,
  getPushEvaluatorResultsSummary,
  getPushEvaluatorRows,
  getPushScoreExplanation,
  listPushEvaluationHistory,
  listPushEvaluationProjects,
} from './api';
import {
  getPushEvaluatorExecution,
  listPushEvaluatorExecutions,
} from './pushEvaluatorApi';
import {
  compactPushEvaluatorRateCardId,
  formatPushEvaluatorAllocation,
  formatPushEvaluatorAuthoritativeTokens,
  formatPushEvaluatorAttributedCost,
  formatPushEvaluatorLineageCost,
  formatPushEvaluatorLineageUsage,
  pushEvaluatorAttributionStatusLabel,
  selectPushEvaluatorAuthoritativeUsage,
  selectPushEvaluatorSummaryUsage,
} from './pushEvaluatorUsageAttributionPresentation';
import {
  buildPushEvaluatorGroupHealth,
  buildPushEvaluatorHealthRows,
  pushEvaluatorHealthPriority,
  summarizePushEvaluatorHealth,
  type PushEvaluatorGroupHealth,
  type PushEvaluatorHealthPoint,
  type PushEvaluatorHealthRow,
  type PushEvaluatorHealthState,
  type PushEvaluatorVersionIndex,
} from './pushEvaluatorHealthModel';
import { PUSH_EVALUATOR_GROUPS } from './pushQualityEvaluatorGroups';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  pushMachineValueLabel,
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
} from './PushQualityPlatformUi';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
import type {
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushEvaluatorResultSummaryItem,
} from './types';
import styles from './PushEvaluatorHealth.module.css';

const WINDOWS = [7, 30, 90] as const;
type WindowDays = (typeof WINDOWS)[number];
type RunScope = 'batch' | 'all';
type HealthMetric = 'score' | 'delta';
type HealthSort = 'regression' | 'score' | 'coverage' | 'load' | 'name';
type HealthLens =
  | 'all'
  | PushEvaluatorHealthState
  | 'unstable'
  | 'low-coverage'
  | 'low-score'
  | 'high-load';

const MAX_RUNS = 8;
const HISTORY_SIZE = 100;

const METRIC_OPTIONS = [
  { id: 'score', label: 'Оценка' },
  { id: 'delta', label: 'Δ' },
];

const QUICK_LENSES: Array<{ id: HealthLens; label: string }> = [
  { id: 'regressed', label: 'Новые регрессии' },
  { id: 'low-coverage', label: 'Низкое покрытие' },
  { id: 'unstable', label: 'Нестабильные' },
  { id: 'failed', label: 'Ошибки' },
  { id: 'low-score', label: 'Провалы' },
  { id: 'version-changed', label: 'Смена версии' },
  { id: 'high-load', label: 'Высокая нагрузка' },
];

const STATE_META: Record<PushEvaluatorHealthState | 'unstable', {
  label: string;
  tone: 'success' | 'warning' | 'danger' | 'neutral' | 'informative';
}> = {
  stable: { label: 'Стабильно', tone: 'success' },
  regressed: { label: 'Регрессия', tone: 'danger' },
  incomplete: { label: 'Неполно', tone: 'warning' },
  failed: { label: 'Ошибка', tone: 'danger' },
  'version-changed': { label: 'Новая версия', tone: 'informative' },
  unstable: { label: 'Нестабильно', tone: 'warning' },
};

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const formatNumber = (
  value: number | null | undefined,
  maximumFractionDigits = 1,
): string => finite(value)
  ? new Intl.NumberFormat('ru-RU', { maximumFractionDigits }).format(value)
  : '—';

const formatScore = (value: number | null | undefined): string => (
  formatNumber(value, 1)
);

const formatPercent = (value: number | null | undefined): string => (
  finite(value) ? `${formatNumber(value, 1)}%` : '—'
);

const formatDelta = (value: number | null | undefined): string => {
  if (!finite(value)) return 'н/с';
  if (Math.abs(value) < 0.05) return '0,0';
  return `${value > 0 ? '+' : '−'}${formatNumber(Math.abs(value), 1)}`;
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

const formatDuration = (value: number | null | undefined): string => {
  if (!finite(value)) return '—';
  if (value < 1_000) return `${Math.round(value)} мс`;
  const seconds = Math.round(value / 1_000);
  if (seconds < 60) return `${seconds} с`;
  return `${Math.floor(seconds / 60)}м ${String(seconds % 60).padStart(2, '0')}с`;
};

const runOccurredAt = (run: PushEvaluationHistoryItem): string => (
  run.completedAt ?? run.updatedAt ?? run.createdAt
);

const windowDaysFromSearch = (search: string): WindowDays => {
  const value = Number(new URLSearchParams(search).get('windowDays'));
  return WINDOWS.includes(value as WindowDays) ? value as WindowDays : 30;
};

const runScopeFromSearch = (search: string): RunScope => (
  new URLSearchParams(search).get('runScope') === 'all' ? 'all' : 'batch'
);

const metricFromSearch = (search: string): HealthMetric => (
  new URLSearchParams(search).get('metric') === 'delta' ? 'delta' : 'score'
);

const lensFromSearch = (search: string): HealthLens => {
  const value = new URLSearchParams(search).get('lens') as HealthLens | null;
  return value && [
    'stable', 'regressed', 'incomplete', 'failed', 'version-changed',
    'unstable', 'low-coverage', 'low-score', 'high-load',
  ].includes(value) ? value : 'all';
};

const scoreTone = (value: number | null | undefined): string => {
  if (!finite(value)) return 'missing';
  if (value >= 98) return 'excellent';
  if (value >= 95) return 'healthy';
  if (value >= 90) return 'watch';
  return 'risk';
};

const deltaTone = (value: number | null | undefined): string => {
  if (!finite(value)) return 'missing';
  if (value >= 0.5) return 'excellent';
  if (value > -0.5) return 'healthy';
  if (value > -1) return 'watch';
  return 'risk';
};

const pointTone = (
  point: PushEvaluatorHealthPoint | undefined,
  metric: HealthMetric,
): string => {
  if (!point?.summary) return 'missing';
  if (point.state === 'failed') return 'failed';
  if (point.state === 'incomplete') return 'incomplete';
  return metric === 'score'
    ? scoreTone(point.summary.averageScore)
    : deltaTone(point.delta);
};

const cellText = (
  point: PushEvaluatorHealthPoint | undefined,
  metric: HealthMetric,
): string => {
  if (!point?.summary) return '—';
  if (point.state === 'failed') return 'ERR';
  if (metric === 'delta') return formatDelta(point.delta);
  return formatScore(point.summary.averageScore);
};

const stateBadge = (state: PushEvaluatorHealthState | 'unstable') => (
  <PushStatusBadge tone={STATE_META[state].tone}>
    {STATE_META[state].label}
  </PushStatusBadge>
);

const healthLensMatches = (
  row: PushEvaluatorHealthRow,
  lens: HealthLens,
): boolean => {
  if (lens === 'all') return true;
  if (lens === 'low-coverage') {
    return (row.latestPoint.summary?.coveragePercent ?? 100) < 95;
  }
  if (lens === 'low-score') {
    const score = row.latestPoint.summary?.averageScore;
    return finite(score) && score < 90;
  }
  if (lens === 'high-load') {
    const usage = selectPushEvaluatorSummaryUsage(row.latestPoint.summary);
    if (!usage) return false;
    return usage.inputTokens + usage.outputTokens >= 10_000
      || usage.latencyMillis >= 60_000;
  }
  if (lens === 'unstable') return row.unstable;
  return row.state === lens;
};

const sortRows = (
  rows: PushEvaluatorHealthRow[],
  sort: HealthSort,
): PushEvaluatorHealthRow[] => [...rows].sort((left, right) => {
  if (sort === 'name') return left.evaluatorName.localeCompare(right.evaluatorName, 'ru');
  if (sort === 'score') {
    return (left.latestPoint.summary?.averageScore ?? Infinity)
      - (right.latestPoint.summary?.averageScore ?? Infinity);
  }
  if (sort === 'coverage') {
    return (left.latestPoint.summary?.coveragePercent ?? Infinity)
      - (right.latestPoint.summary?.coveragePercent ?? Infinity);
  }
  if (sort === 'load') {
    const load = (row: PushEvaluatorHealthRow) => {
      const usage = selectPushEvaluatorSummaryUsage(row.latestPoint.summary);
      return usage
        ? usage.inputTokens + usage.outputTokens
          + (usage.latencyMillis / 100)
        : Number.NEGATIVE_INFINITY;
    };
    return load(right) - load(left);
  }
  const priority = pushEvaluatorHealthPriority(left.state, left.unstable)
    - pushEvaluatorHealthPriority(right.state, right.unstable);
  if (priority) return priority;
  return (left.latestPoint.delta ?? Infinity) - (right.latestPoint.delta ?? Infinity);
});

const groupLatestDelta = (group: PushEvaluatorGroupHealth): number | null => {
  const latest = group.points.at(-1)?.score;
  const previous = group.points.at(-2)?.score;
  return finite(latest) && finite(previous) ? latest - previous : null;
};

const ContextHeatmap = ({
  groups,
  runs,
}: {
  groups: PushEvaluatorGroupHealth[];
  runs: PushEvaluationHistoryItem[];
}) => {
  const weakest = [...groups]
    .filter(group => finite(group.points.at(-1)?.score))
    .sort((left, right) => left.points.at(-1)!.score! - right.points.at(-1)!.score!)[0];
  return (
    <section className={styles.groupContext} aria-labelledby="push-health-group-context">
      <header className={styles.groupContextHeader}>
        <div>
          <h2 id="push-health-group-context">Качество по макрогруппам</h2>
          <span>{runs.length} последних запусков</span>
        </div>
        <p>
          {weakest
            ? <>Слабее остальных: <strong>{weakest.label} — {formatScore(weakest.points.at(-1)?.score)}</strong></>
            : 'Нет данных для сравнения'}
        </p>
      </header>
      <div className={styles.groupHeatmap}>
        {groups.map(group => (
          <div key={group.groupCode} className={styles.groupHeatmapRow}>
            <span>{group.label}</span>
            <div aria-label={`${group.label}: история качества`}>
              {group.points.map((point, index) => (
                <span
                  key={point.runId}
                  data-tone={scoreTone(point.score)}
                  title={`${formatDate(runOccurredAt(runs[index]!))}: ${formatScore(point.score)}`}
                />
              ))}
            </div>
          </div>
        ))}
      </div>
      <footer className={styles.heatLegend}>
        <span data-tone="risk">ниже 90</span>
        <span data-tone="watch">90–95</span>
        <span data-tone="healthy">95–98</span>
        <span data-tone="excellent">98–100</span>
      </footer>
    </section>
  );
};

const TrendChart = ({ row }: { row: PushEvaluatorHealthRow }) => {
  const points = row.points.flatMap((point, index) => finite(point.summary?.averageScore)
    ? [{ point, index, score: point.summary.averageScore }]
    : []);
  if (points.length === 0) return <p className={styles.sectionEmpty}>Оценок пока нет.</p>;
  const x = (index: number) => row.points.length <= 1
    ? 50
    : 6 + (index / (row.points.length - 1)) * 88;
  const y = (value: number) => 64 - (Math.max(0, Math.min(100, value)) / 100) * 48;
  const line = points.map(({ index, score }) => `${x(index)},${y(score)}`).join(' ');
  return (
    <div className={styles.trendChart}>
      <div className={styles.chartLegend}>
        <span><i data-series="score" />Оценка</span>
        <span><i data-series="coverage" />Покрытие</span>
        <span className={styles.chartScale}>единая шкала 0–100</span>
      </div>
      <svg
        viewBox="0 0 100 72"
        role="img"
        aria-label="Динамика оценки и покрытия по единой шкале от 0 до 100"
      >
        <line x1="6" y1="16" x2="94" y2="16" />
        <line x1="6" y1="40" x2="94" y2="40" />
        <line x1="6" y1="64" x2="94" y2="64" />
        {row.points.map((point, index) => finite(point.summary?.coveragePercent) && (
          <rect
            key={point.runId}
            x={x(index) - 2.2}
            y={y(point.summary.coveragePercent)}
            width="4.4"
            height={64 - y(point.summary.coveragePercent)}
          />
        ))}
        {points.length > 1 && <polyline points={line} />}
        {points.map(({ point, index, score }) => (
          <circle key={point.runId} cx={x(index)} cy={y(score)} r="1.8" />
        ))}
      </svg>
      <div className={styles.chartAxis}>
        <span>{formatDate(row.points[0]!.occurredAt)}</span>
        <span>{formatDate(row.points.at(-1)!.occurredAt)}</span>
      </div>
    </div>
  );
};

const OutcomeDistribution = ({
  summary,
}: {
  summary: PushEvaluatorResultSummaryItem;
}) => {
  const outcomes = [
    ['Оценено', summary.scoredRows],
    ['Неприменимо', summary.notApplicableRows],
    ['Ошибка', summary.failedRows],
    ['Не покрыто', summary.missingRows],
    ['Наблюдалось', summary.observedRows],
    ['Ожидалось', summary.expectedRows],
  ] as const;
  return (
    <dl className={styles.distributionList}>
      {outcomes.map(([label, value]) => (
        <div key={label}>
          <dt>{label}</dt>
          <dd>{value}</dd>
        </div>
      ))}
    </dl>
  );
};

const InlineQueryError = ({
  children,
  onRetry,
}: {
  children: React.ReactNode;
  onRetry: () => void;
}) => (
  <div className={styles.inlineError} role="alert">
    <span>{children}</span>
    <PushSemanticButton type="button" onClick={onRetry}>Повторить</PushSemanticButton>
  </div>
);

const MatrixCell = ({
  point,
  metric,
  selected,
  label,
  onSelect,
}: {
  point: PushEvaluatorHealthPoint | undefined;
  metric: HealthMetric;
  selected: boolean;
  label: string;
  onSelect: () => void;
}) => {
  if (!point?.summary) {
    return <span className={styles.emptyCell} aria-label={`${label}: нет данных`}>—</span>;
  }
  return (
    <PushSemanticButton
      type="button"
      data-button-height="auto"
      className={styles.scoreCell}
      data-tone={pointTone(point, metric)}
      data-segment-start={point.versionChanged || undefined}
      aria-label={`${label}: ${cellText(point, metric)}`}
      aria-pressed={selected}
      onClick={onSelect}
    >
      {cellText(point, metric)}
    </PushSemanticButton>
  );
};

export const PushEvaluatorHealthWorkspace: React.FC = () => {
  const { pathname, search, replace } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [windowDays, setWindowDays] = useState<WindowDays>(() => windowDaysFromSearch(search));
  const [runScope, setRunScope] = useState<RunScope>(() => runScopeFromSearch(search));
  const [metric, setMetric] = useState<HealthMetric>(() => metricFromSearch(search));
  const reliabilityHeadingRef = useRef<HTMLHeadingElement>(null);
  const [lens, setLens] = useState<HealthLens>(() => lensFromSearch(search));
  const [groupFilter, setGroupFilter] = useState(
    () => new URLSearchParams(search).get('group') ?? '',
  );
  const [familyFilter, setFamilyFilter] = useState(
    () => new URLSearchParams(search).get('family') ?? '',
  );
  const [query, setQuery] = useState(() => new URLSearchParams(search).get('q') ?? '');
  const [sort, setSort] = useState<HealthSort>('regression');
  const [windowTo, setWindowTo] = useState(() => new Date().toISOString());
  const [selectedEvaluatorCode, setSelectedEvaluatorCode] = useState<string | null>(null);
  const [selectedRunId, setSelectedRunId] = useState<string | null>(null);
  const [expandedGroups, setExpandedGroups] = useState<Set<string>>(
    () => new Set(PUSH_EVALUATOR_GROUPS.map(group => group.groupCode)),
  );

  const replaceFilters = useCallback((next: {
    projectId: string;
    windowDays: WindowDays;
    runScope: RunScope;
    metric: HealthMetric;
    lens: HealthLens;
    group: string;
    family: string;
    q: string;
  }) => {
    const params = new URLSearchParams(search);
    if (next.projectId) params.set('projectId', next.projectId);
    else params.delete('projectId');
    params.set('windowDays', String(next.windowDays));
    if (next.runScope === 'all') params.set('runScope', 'all');
    else params.delete('runScope');
    if (next.metric === 'delta') params.set('metric', 'delta');
    else params.delete('metric');
    if (next.lens !== 'all') params.set('lens', next.lens);
    else params.delete('lens');
    if (next.group) params.set('group', next.group);
    else params.delete('group');
    if (next.family) params.set('family', next.family);
    else params.delete('family');
    if (next.q.trim()) params.set('q', next.q.trim());
    else params.delete('q');
    const nextSearch = params.toString();
    replace(`${pathname}${nextSearch ? `?${nextSearch}` : ''}`);
  }, [pathname, replace, search]);

  const currentFilters = useCallback((overrides: Partial<{
    projectId: string;
    windowDays: WindowDays;
    runScope: RunScope;
    metric: HealthMetric;
    lens: HealthLens;
    group: string;
    family: string;
    q: string;
  }> = {}) => ({
    projectId,
    windowDays,
    runScope,
    metric,
    lens,
    group: groupFilter,
    family: familyFilter,
    q: query,
    ...overrides,
  }), [familyFilter, groupFilter, lens, metric, projectId, query, runScope, windowDays]);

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
    if (next !== requestedProjectId) replaceFilters(currentFilters({ projectId: next }));
  }, [
    currentFilters,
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

  const runs = useMemo(() => (history.data?.items ?? [])
    .filter(run => run.status === 'COMPLETED')
    .filter(run => runScope === 'all' || run.runType !== 'ROW_CORRECTION')
    .filter((run) => {
      const timestamp = Date.parse(runOccurredAt(run));
      return timestamp >= Date.parse(dateWindow.from) && timestamp <= Date.parse(dateWindow.to);
    })
    .sort((left, right) => Date.parse(runOccurredAt(left)) - Date.parse(runOccurredAt(right)))
    .slice(-MAX_RUNS), [dateWindow.from, dateWindow.to, history.data?.items, runScope]);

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
    summaryQueries.flatMap((result, index) => result.data
      ? [[runs[index]!.runId, result.data] as const]
      : []),
  ), [runs, summaryQueries]);
  const versionsByRun = useMemo<PushEvaluatorVersionIndex>(() => new Map(
    runQueries.map((result, index) => [
      runs[index]!.runId,
      new Map<string, number>((result.data?.evaluatorPlan?.bindings ?? []).map(binding => [
        binding.evaluatorCode,
        binding.evaluatorVersion,
      ])),
    ] as const),
  ), [runQueries, runs]);

  const healthRows = useMemo(() => buildPushEvaluatorHealthRows(
    runs,
    summariesByRun,
    versionsByRun,
  ), [runs, summariesByRun, versionsByRun]);
  const groupHealth = useMemo(
    () => buildPushEvaluatorGroupHealth(runs, healthRows),
    [healthRows, runs],
  );
  const familyOptions = useMemo(() => [...new Set(
    healthRows
      .filter(row => !groupFilter || row.groupCode === groupFilter)
      .map(row => row.familyCode),
  )].sort((left, right) => pushMachineValueLabel(left).localeCompare(
    pushMachineValueLabel(right),
    'ru',
  )), [groupFilter, healthRows]);
  const normalizedQuery = query.trim().toLocaleLowerCase('ru-RU');
  const baseRows = useMemo(() => healthRows.filter(row => (
    (!groupFilter || row.groupCode === groupFilter)
    && (!familyFilter || row.familyCode === familyFilter)
    && (!normalizedQuery || [
      row.evaluatorName,
      row.evaluatorCode,
      row.evaluatorDescription ?? '',
      pushMachineValueLabel(row.familyCode),
    ].some(value => value.toLocaleLowerCase('ru-RU').includes(normalizedQuery)))
  )), [familyFilter, groupFilter, healthRows, normalizedQuery]);
  const counts = useMemo(() => summarizePushEvaluatorHealth(baseRows), [baseRows]);
  const visibleRows = useMemo(
    () => sortRows(baseRows.filter(row => healthLensMatches(row, lens)), sort),
    [baseRows, lens, sort],
  );
  const groupedRows = useMemo(() => PUSH_EVALUATOR_GROUPS.map(definition => ({
    definition,
    rows: visibleRows.filter(row => row.groupCode === definition.groupCode),
  })).filter(group => group.rows.length > 0), [visibleRows]);

  useEffect(() => {
    if (visibleRows.length === 0) {
      setSelectedEvaluatorCode(null);
      setSelectedRunId(null);
      return;
    }
    if (!visibleRows.some(row => row.evaluatorCode === selectedEvaluatorCode)) {
      setSelectedEvaluatorCode(visibleRows[0]!.evaluatorCode);
    }
  }, [selectedEvaluatorCode, visibleRows]);

  const selectedRow = healthRows.find(row => row.evaluatorCode === selectedEvaluatorCode) ?? null;
  useEffect(() => {
    if (!selectedRow) return;
    if (!selectedRow.points.some(point => point.runId === selectedRunId && point.summary)) {
      setSelectedRunId(selectedRow.latestPoint.runId);
    }
  }, [selectedRow, selectedRunId]);

  const selectedPoint = selectedRow?.points.find(point => point.runId === selectedRunId);
  const selectedRun = runs.find(run => run.runId === selectedRunId);
  const selectedSummary = selectedPoint?.summary ?? null;

  const executionFilters = useMemo(() => ({
    from: dateWindow.from,
    to: dateWindow.to,
    limit: 25,
  }), [dateWindow.from, dateWindow.to]);
  const executionHistory = useQuery({
    queryKey: selectedEvaluatorCode
      ? pushQualityKeys.evaluatorExecutions(projectId, selectedEvaluatorCode, executionFilters)
      : ['push-evaluator-executions', projectId, 'none'],
    queryFn: () => listPushEvaluatorExecutions(
      projectId,
      selectedEvaluatorCode!,
      executionFilters,
    ),
    enabled: Boolean(projectId && selectedEvaluatorCode),
    ...pushIdentityQuery,
  });
  const executionDetail = useQuery({
    queryKey: selectedEvaluatorCode && selectedRunId
      ? pushQualityKeys.evaluatorExecution(projectId, selectedEvaluatorCode, selectedRunId)
      : ['push-evaluator-execution', projectId, 'none'],
    queryFn: () => getPushEvaluatorExecution(
      projectId,
      selectedEvaluatorCode!,
      selectedRunId!,
    ),
    enabled: Boolean(projectId && selectedEvaluatorCode && selectedRunId && selectedSummary),
    ...pushIdentityQuery,
  });
  const usageAttribution = executionDetail.data?.execution.usageAttribution;
  const selectedUsage = selectPushEvaluatorAuthoritativeUsage(
    selectedSummary?.usageAvailable,
    executionDetail.data?.execution,
  );
  const evaluatorRows = useQuery({
    queryKey: selectedEvaluatorCode && selectedRunId
      ? pushQualityKeys.evaluatorRows(selectedRunId, selectedEvaluatorCode, 0, 100)
      : ['push-quality-evaluator-rows', 'none'],
    queryFn: () => getPushEvaluatorRows(selectedRunId!, selectedEvaluatorCode!, 0, 100),
    enabled: Boolean(selectedEvaluatorCode && selectedRunId && selectedSummary),
    ...pushIdentityQuery,
  });
  const scoreExplanation = useQuery({
    queryKey: selectedRunId
      ? pushQualityKeys.scoreExplanation(selectedRunId)
      : ['push-quality-score-explanation', 'none'],
    queryFn: () => getPushScoreExplanation(selectedRunId!),
    enabled: Boolean(selectedRunId && selectedSummary),
    ...pushIdentityQuery,
  });

  const explanation = scoreExplanation.data && 'numericScore' in scoreExplanation.data
    ? scoreExplanation.data as PushScoreExplanationV1
    : null;
  const formulaGroup = explanation?.numericScore?.groups.find(
    group => group.groupId === selectedRow?.scoreGroupId,
  ) ?? null;
  const reasonCounts = useMemo(() => {
    const countsByReason = new Map<string, number>();
    (evaluatorRows.data?.items ?? []).forEach((row) => {
      const reason = row.reason?.trim();
      if (reason) countsByReason.set(reason, (countsByReason.get(reason) ?? 0) + 1);
    });
    return [...countsByReason.entries()].sort((left, right) => right[1] - left[1]);
  }, [evaluatorRows.data?.items]);
  const affectedRows = useMemo(() => (evaluatorRows.data?.items ?? [])
    .filter(row => row.status !== 'COMPLETED' || (row.score ?? 100) < 100 || row.reason)
    .sort((left, right) => (left.score ?? -1) - (right.score ?? -1))
    .slice(0, 5), [evaluatorRows.data?.items]);
  const evaluatorRowsTruncated = Boolean(
    evaluatorRows.data
    && evaluatorRows.data.totalItems > evaluatorRows.data.items.length,
  );

  const summariesLoading = summaryQueries.some(result => result.isPending);
  const allSummariesFailed = runs.length > 0
    && summaryQueries.length > 0
    && !summariesLoading
    && summariesByRun.size === 0
    && summaryQueries.every(result => result.isError);
  const summariesLoadedWithoutEvaluators = runs.length > 0
    && !summariesLoading
    && summariesByRun.size > 0
    && healthRows.length === 0;
  const partialFailures = summaryQueries.filter(result => result.isError).length
    + runQueries.filter(result => result.isError).length;
  const refreshing = history.isFetching
    || summaryQueries.some(result => result.isFetching)
    || runQueries.some(result => result.isFetching);

  const changeProject = (next: string) => {
    setProjectId(next);
    if (next) setStoredProjectId(next);
    setSelectedEvaluatorCode(null);
    replaceFilters(currentFilters({ projectId: next }));
  };
  const changeWindow = (next: WindowDays) => {
    setWindowDays(next);
    setWindowTo(new Date().toISOString());
    replaceFilters(currentFilters({ windowDays: next }));
  };
  const changeRunScope = (next: RunScope) => {
    setRunScope(next);
    setSelectedEvaluatorCode(null);
    replaceFilters(currentFilters({ runScope: next }));
  };
  const changeMetric = (next: string) => {
    const value = next as HealthMetric;
    setMetric(value);
    replaceFilters(currentFilters({ metric: value }));
  };
  const changeLens = (next: HealthLens) => {
    const value = lens === next ? 'all' : next;
    setLens(value);
    replaceFilters(currentFilters({ lens: value }));
  };
  const changeGroup = (next: string) => {
    setGroupFilter(next);
    setFamilyFilter('');
    replaceFilters(currentFilters({ group: next, family: '' }));
  };
  const changeFamily = (next: string) => {
    setFamilyFilter(next);
    replaceFilters(currentFilters({ family: next }));
  };
  const commitQuery = () => replaceFilters(currentFilters());
  const refresh = () => {
    setWindowTo(new Date().toISOString());
    void Promise.all([
      history.refetch(),
      ...summaryQueries.map(result => result.refetch()),
      ...runQueries.map(result => result.refetch()),
    ]);
  };
  const toggleGroup = (groupCode: string) => setExpandedGroups((current) => {
    const next = new Set(current);
    if (next.has(groupCode)) next.delete(groupCode);
    else next.add(groupCode);
    return next;
  });
  const selectCell = (row: PushEvaluatorHealthRow, runId: string) => {
    setSelectedEvaluatorCode(row.evaluatorCode);
    setSelectedRunId(runId);
    if (globalThis.matchMedia?.('(max-width: 760px)').matches) {
      requestAnimationFrame(() => requestAnimationFrame(() => {
        reliabilityHeadingRef.current?.scrollIntoView({
          behavior: 'auto',
          block: 'start',
        });
        reliabilityHeadingRef.current?.focus({ preventScroll: true });
      }));
    }
  };

  const auditHref = selectedRun
    ? `/ai-agent-testing/push-quality/${encodeURIComponent(selectedRun.runId)}`
      + `?projectId=${encodeURIComponent(projectId)}`
    : null;
  const evaluatorHref = selectedRow
    ? `/ai-agent-testing/push-quality/evaluators?projectId=${encodeURIComponent(projectId)}`
      + `&peek=${encodeURIComponent(selectedRow.evaluatorCode)}`
    : null;

  return (
    <PushQualitySectionShell
      activeSection="health"
      title="Здоровье проверок"
      projectId={projectId}
      onProjectChange={changeProject}
    >
      <div className={styles.page} data-push-evaluator-health>
        <div className={styles.inner}>
          {projectId && (
            <section className={styles.toolbar} aria-label="Параметры здоровья проверок">
              <div className={styles.primaryFilters}>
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
                <FilterField label="Макрогруппа">
                  <FilterSelect
                    aria-label="Макрогруппа"
                    value={groupFilter}
                    onChange={event => changeGroup(event.target.value)}
                  >
                    <option value="">Все</option>
                    {PUSH_EVALUATOR_GROUPS.map(group => (
                      <option key={group.groupCode} value={group.groupCode}>{group.label}</option>
                    ))}
                  </FilterSelect>
                </FilterField>
                <FilterField label="Family">
                  <FilterSelect
                    aria-label="Family"
                    value={familyFilter}
                    onChange={event => changeFamily(event.target.value)}
                  >
                    <option value="">Все</option>
                    {familyOptions.map(family => (
                      <option key={family} value={family}>{pushMachineValueLabel(family)}</option>
                    ))}
                  </FilterSelect>
                </FilterField>
                <FilterField label="Поиск">
                  <SearchInput
                    wrapperClassName={styles.searchField}
                    size="default"
                    aria-label="Поиск проверки"
                    placeholder="Название или код"
                    value={query}
                    onChange={setQuery}
                    onBlur={commitQuery}
                    onKeyDown={(event) => {
                      if (event.key === 'Enter') commitQuery();
                    }}
                  />
                </FilterField>
              </div>
              <div className={styles.toolbarActions}>
                <ToggleGroup
                  options={METRIC_OPTIONS}
                  activeOption={metric}
                  onChange={changeMetric}
                  size="sm"
                  persistState={false}
                  ariaLabel="Показатель матрицы"
                />
                <PushButton
                  appearance="secondary"
                  icon={<RefreshCw />}
                  className={styles.refreshButton}
                  aria-label={refreshing ? 'Обновление данных' : 'Обновить данные'}
                  title={refreshing ? 'Обновление данных' : 'Обновить данные'}
                  aria-busy={refreshing}
                  disabled={refreshing}
                  onClick={refresh}
                />
              </div>
              <div className={styles.quickFilters} aria-label="Быстрые фильтры">
                {QUICK_LENSES.map(option => (
                  <PushSemanticButton
                    key={option.id}
                    type="button"
                    aria-pressed={lens === option.id}
                    onClick={() => changeLens(option.id)}
                  >
                    {option.label}
                  </PushSemanticButton>
                ))}
              </div>
            </section>
          )}

          {!projectId && projects.isFetching && (
            <div className={styles.pageState}><PushSpinner label="Загружаем проекты…" /></div>
          )}
          {!projectId && projects.isError && (
            <PushFeedbackBanner intent="error" className={styles.pageState}>
              <PushFeedbackBody>Не удалось загрузить список проектов.</PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && history.isPending && (
            <div className={styles.pageState}><PushSpinner label="Собираем историю запусков…" /></div>
          )}
          {projectId && history.isError && (
            <PushFeedbackBanner intent="error" className={styles.pageState}>
              <PushFeedbackBody>
                Не удалось загрузить историю запусков.
                <PushButton appearance="transparent" onClick={() => void history.refetch()}>Повторить</PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && history.isSuccess && runs.length === 0 && (
            <PushFeedbackBanner intent="info" className={styles.pageState}>
              <PushFeedbackBody>За выбранный период нет завершённых запусков.</PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {projectId && runs.length > 0 && summariesLoading && summariesByRun.size === 0 && (
            <div className={styles.pageState}><PushSpinner label="Строим evaluator × run матрицу…" /></div>
          )}
          {projectId && allSummariesFailed && (
            <div className={styles.noResults} role="alert">
              <strong>Не удалось загрузить результаты проверок</strong>
              <span>
                Матрица не построена: все summary-запросы завершились ошибкой.
                Отсутствие данных не считается успешным результатом.
              </span>
              <PushButton
                appearance="secondary"
                onClick={() => void Promise.all(summaryQueries.map(result => result.refetch()))}
              >
                Повторить загрузку
              </PushButton>
            </div>
          )}
          {projectId && summariesLoadedWithoutEvaluators && (
            <PushFeedbackBanner intent="info" className={styles.pageState}>
              <PushFeedbackBody>
                В загруженных запусках нет результатов отдельных проверок.
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}

          {projectId && healthRows.length > 0 && (
            <>
              {partialFailures > 0 && (
                <PushFeedbackBanner intent="warning" className={styles.partialBanner}>
                  <PushFeedbackBody>
                    Часть запусков недоступна. Пустые ячейки не интерполируются,
                    а сравнение версий выполняется только по загруженным данным.
                  </PushFeedbackBody>
                </PushFeedbackBanner>
              )}

              <div className={styles.summaryGrid}>
                <section className={styles.healthStrip} aria-labelledby="push-health-summary-title">
                  <h2 id="push-health-summary-title" className={styles.visuallyHidden}>Сводка здоровья проверок</h2>
                  {[
                    { id: 'all' as HealthLens, value: counts.total, label: 'Проверок' },
                    { id: 'stable' as HealthLens, value: counts.stable, label: 'Стабильно' },
                    { id: 'regressed' as HealthLens, value: counts.regressed, label: 'Регрессии' },
                    { id: 'incomplete' as HealthLens, value: counts.incomplete, label: 'Неполно' },
                    { id: 'failed' as HealthLens, value: counts.failed, label: 'Ошибки' },
                    { id: 'version-changed' as HealthLens, value: counts['version-changed'], label: 'Смена версии' },
                  ].map(item => (
                    <PushSemanticButton
                      key={item.id}
                      type="button"
                      data-button-height="auto"
                      data-state={item.id === 'all' ? 'all' : item.id}
                      aria-pressed={lens === item.id || (item.id === 'all' && lens === 'all')}
                      onClick={() => changeLens(item.id)}
                    >
                      <strong>{item.value}</strong>
                      <span>{item.label}</span>
                    </PushSemanticButton>
                  ))}
                </section>
                <ContextHeatmap groups={groupHealth} runs={runs} />
              </div>

              <section className={styles.matrixPanel} aria-labelledby="push-health-matrix-title">
                <header className={styles.matrixHeader}>
                  <div>
                    <h2 id="push-health-matrix-title">Evaluator × Run</h2>
                    <p>
                      {visibleRows.length} из {baseRows.length} проверок · baseline — предыдущий запуск той же версии
                    </p>
                  </div>
                  <div className={styles.matrixControls}>
                    <label>
                      <span>Сортировка</span>
                      <select
                        aria-label="Сортировка проверок"
                        value={sort}
                        onChange={event => setSort(event.target.value as HealthSort)}
                      >
                        <option value="regression">Критичность</option>
                        <option value="score">Низкая оценка</option>
                        <option value="coverage">Низкое покрытие</option>
                        <option value="load">Tokens / time</option>
                        <option value="name">Название</option>
                      </select>
                    </label>
                  </div>
                </header>
                {visibleRows.length === 0 ? (
                  <div className={styles.noResults}>
                    <strong>Проверки не найдены</strong>
                    <span>Сбросьте быстрый фильтр или измените условия поиска.</span>
                    <PushButton appearance="secondary" onClick={() => changeLens('all')}>Сбросить фильтр</PushButton>
                  </div>
                ) : (
                  <>
                    <div className={styles.tableScroller} data-push-quality-scroll-container="true">
                      <table className={styles.healthTable}>
                        <thead>
                          <tr>
                            <th className={styles.nameColumn}>
                              {PUSH_QUALITY_COLUMN_LABELS.evaluatorName}
                            </th>
                            <th className={styles.codeColumn}>Код</th>
                            {runs.map((run, index) => (
                              <th key={run.runId} className={styles.runColumn}>
                                <span>{formatDate(runOccurredAt(run))}</span>
                                <small>R-{String(index + 1).padStart(2, '0')}</small>
                              </th>
                            ))}
                            <th>Latest</th>
                            <th>Δ</th>
                            <th>Покрытие</th>
                            <th>Строки</th>
                            <th>Версия</th>
                            <th>Tokens</th>
                            <th>Время</th>
                          </tr>
                        </thead>
                        <tbody>
                          {groupedRows.flatMap(({ definition, rows: rowsInGroup }) => {
                            const expanded = expandedGroups.has(definition.groupCode);
                            const group = groupHealth.find(item => item.groupCode === definition.groupCode)!;
                            const latestGroup = group.points.at(-1);
                            return [
                              <tr key={`group-${definition.groupCode}`} className={styles.groupRow}>
                                <th className={styles.nameColumn} scope="row">
                                  <PushSemanticButton
                                    type="button"
                                    data-button-height="auto"
                                    aria-expanded={expanded}
                                    onClick={() => toggleGroup(definition.groupCode)}
                                  >
                                    {expanded ? <ChevronDown aria-hidden="true" /> : <ChevronRight aria-hidden="true" />}
                                    <span>{definition.label}</span>
                                    <small>{rowsInGroup.length}</small>
                                  </PushSemanticButton>
                                </th>
                                <td className={styles.codeColumn}><code>{definition.groupCode}</code></td>
                                {group.points.map(point => (
                                  <td key={point.runId} data-tone={scoreTone(point.score)}>
                                    {formatScore(point.score)}
                                  </td>
                                ))}
                                <td><strong>{formatScore(latestGroup?.score)}</strong></td>
                                <td data-delta={finite(groupLatestDelta(group)) && groupLatestDelta(group)! < -0.05 ? 'down' : 'neutral'}>
                                  {formatDelta(groupLatestDelta(group))}
                                </td>
                                <td>{formatPercent(latestGroup?.coverage)}</td>
                                <td>{latestGroup?.evaluatorCount ?? 0}</td>
                                <td>—</td>
                                <td>—</td>
                                <td>—</td>
                              </tr>,
                              ...(expanded ? rowsInGroup.map(row => {
                                const latest = row.latestPoint.summary;
                                const latestUsage = selectPushEvaluatorSummaryUsage(latest);
                                const selected = row.evaluatorCode === selectedEvaluatorCode;
                                return (
                                  <tr
                                    key={row.evaluatorCode}
                                    className={styles.evaluatorRow}
                                    data-selected={selected || undefined}
                                  >
                                    <th className={styles.nameColumn} scope="row">
                                      <PushSemanticButton
                                        type="button"
                                        data-button-height="auto"
                                        title={row.evaluatorDescription ?? undefined}
                                        onClick={() => selectCell(row, row.latestPoint.runId)}
                                      >
                                        <span>{row.evaluatorName}</span>
                                        {stateBadge(row.state === 'stable' && row.unstable ? 'unstable' : row.state)}
                                      </PushSemanticButton>
                                    </th>
                                    <td className={styles.codeColumn}><code>{row.evaluatorCode}</code></td>
                                    {row.points.map(point => (
                                      <td key={point.runId}>
                                        <MatrixCell
                                          point={point}
                                          metric={metric}
                                          selected={selected && point.runId === selectedRunId}
                                          label={`${row.evaluatorName}, ${formatDateTime(point.occurredAt)}`}
                                          onSelect={() => selectCell(row, point.runId)}
                                        />
                                      </td>
                                    ))}
                                    <td><strong>{formatScore(latest?.averageScore)}</strong></td>
                                    <td data-delta={finite(row.latestPoint.delta) && row.latestPoint.delta < -0.05 ? 'down' : 'neutral'}>
                                      {formatDelta(row.latestPoint.delta)}
                                    </td>
                                    <td>{latest ? `${latest.scoredRows}/${latest.expectedRows}` : '—'}<small>{formatPercent(latest?.coveragePercent)}</small></td>
                                    <td>{latest?.observedRows ?? '—'}</td>
                                    <td>{row.latestPoint.version === null ? '—' : `v${row.latestPoint.version}`}</td>
                                    <td>{formatPushEvaluatorAuthoritativeTokens(latestUsage)}</td>
                                    <td>{formatDuration(latestUsage?.latencyMillis)}</td>
                                  </tr>
                                );
                              }) : []),
                            ];
                          })}
                        </tbody>
                      </table>
                    </div>

                    <div className={styles.mobileMatrix}>
                      {groupedRows.map(({ definition, rows: rowsInGroup }) => {
                        const expanded = expandedGroups.has(definition.groupCode);
                        return (
                          <section key={definition.groupCode} className={styles.mobileGroup}>
                            <PushSemanticButton
                              type="button"
                              data-button-height="auto"
                              className={styles.mobileGroupHeader}
                              aria-expanded={expanded}
                              onClick={() => toggleGroup(definition.groupCode)}
                            >
                              <span>{expanded ? <ChevronDown /> : <ChevronRight />}{definition.label}</span>
                              <strong>{rowsInGroup.length}</strong>
                            </PushSemanticButton>
                            {expanded && rowsInGroup.map(row => (
                              <article
                                key={row.evaluatorCode}
                                className={styles.mobileEvaluator}
                                data-selected={row.evaluatorCode === selectedEvaluatorCode || undefined}
                              >
                                <PushSemanticButton
                                  type="button"
                                  data-button-height="auto"
                                  className={styles.mobileEvaluatorHeader}
                                  onClick={() => selectCell(row, row.latestPoint.runId)}
                                >
                                  <span><strong>{row.evaluatorName}</strong><code>{row.evaluatorCode}</code></span>
                                  <span><b>{formatScore(row.latestPoint.summary?.averageScore)}</b>{stateBadge(row.state === 'stable' && row.unstable ? 'unstable' : row.state)}</span>
                                </PushSemanticButton>
                                <div className={styles.mobileHeatStrip}>
                                  {row.points.map(point => (
                                    <MatrixCell
                                      key={point.runId}
                                      point={point}
                                      metric={metric}
                                      selected={row.evaluatorCode === selectedEvaluatorCode && point.runId === selectedRunId}
                                      label={`${row.evaluatorName}, ${formatDateTime(point.occurredAt)}`}
                                      onSelect={() => selectCell(row, point.runId)}
                                    />
                                  ))}
                                </div>
                                <dl className={styles.mobileFacts}>
                                  <div><dt>Δ</dt><dd>{formatDelta(row.latestPoint.delta)}</dd></div>
                                  <div><dt>Покрытие</dt><dd>{formatPercent(row.latestPoint.summary?.coveragePercent)}</dd></div>
                                  <div><dt>Версия</dt><dd>{row.latestPoint.version === null ? '—' : `v${row.latestPoint.version}`}</dd></div>
                                  <div><dt>Время</dt><dd>{formatDuration(selectPushEvaluatorSummaryUsage(row.latestPoint.summary)?.latencyMillis)}</dd></div>
                                </dl>
                              </article>
                            ))}
                          </section>
                        );
                      })}
                    </div>
                  </>
                )}
              </section>

              {selectedRow && selectedPoint?.summary && (
                <div className={styles.reliabilityWorkspace}>
                  <section className={styles.reliabilityPanel} aria-labelledby="push-health-reliability-title">
                    <header className={styles.reliabilityHeader}>
                      <div>
                        <h2
                          id="push-health-reliability-title"
                          ref={reliabilityHeadingRef}
                          tabIndex={-1}
                        >
                          Надёжность — {selectedRow.evaluatorName}
                        </h2>
                        <code>{selectedRow.evaluatorCode}</code>
                      </div>
                      <div>{stateBadge(selectedRow.state === 'stable' && selectedRow.unstable ? 'unstable' : selectedRow.state)}</div>
                    </header>
                    <div className={styles.reliabilityGrid}>
                      <section>
                        <h3>Оценка и покрытие</h3>
                        <TrendChart row={selectedRow} />
                      </section>
                      <section>
                        <h3>Распределение исходов</h3>
                        <OutcomeDistribution summary={selectedSummary} />
                      </section>
                      <section>
                        <h3>История версий</h3>
                        {executionHistory.isPending ? (
                          <PushSpinner size="small" label="Загрузка…" />
                        ) : executionHistory.isError ? (
                          <InlineQueryError onRetry={() => void executionHistory.refetch()}>
                            Не удалось загрузить историю версий.
                          </InlineQueryError>
                        ) : (
                          <ul className={styles.executionList}>
                            {(executionHistory.data?.items ?? []).slice(0, 5).map(execution => (
                              <li key={execution.runId} data-active={execution.runId === selectedRunId || undefined}>
                                <span>{formatDateTime(execution.completedAt ?? execution.startedAt)}</span>
                                <code>v{execution.evaluatorVersion}</code>
                                <small>{execution.outcomeState}</small>
                              </li>
                            ))}
                            {!executionHistory.data?.items.length && <li>Запусков за период нет.</li>}
                          </ul>
                        )}
                      </section>
                      <section>
                        <h3>Частые причины</h3>
                        {evaluatorRows.isPending ? (
                          <PushSpinner size="small" label="Загрузка…" />
                        ) : evaluatorRows.isError ? (
                          <InlineQueryError onRetry={() => void evaluatorRows.refetch()}>
                            Не удалось загрузить причины.
                          </InlineQueryError>
                        ) : (
                          <>
                            <ol className={styles.reasonList}>
                              {reasonCounts.slice(0, 4).map(([reason, count]) => (
                                <li key={reason}><span>{reason}</span><strong>{count}</strong></li>
                              ))}
                              {reasonCounts.length === 0 && <li>Причины не зафиксированы.</li>}
                            </ol>
                            {evaluatorRowsTruncated && (
                              <p className={styles.sampleNotice}>
                                Частоты рассчитаны по первым {evaluatorRows.data!.items.length}
                                {' '}из {evaluatorRows.data!.totalItems} строк.
                              </p>
                            )}
                          </>
                        )}
                      </section>
                      <section>
                        <h3>Затронутые push</h3>
                        {evaluatorRows.isPending ? (
                          <PushSpinner size="small" label="Загрузка…" />
                        ) : evaluatorRows.isError ? (
                          <InlineQueryError onRetry={() => void evaluatorRows.refetch()}>
                            Не удалось загрузить затронутые push.
                          </InlineQueryError>
                        ) : (
                          <>
                            <ul className={styles.affectedList}>
                              {affectedRows.map(row => (
                                <li key={row.rowId}>
                                  <a href={row.detailUrl}>{row.content?.title || row.id || `Строка ${row.rowNumber}`}</a>
                                  <span>{formatScore(row.score)}</span>
                                </li>
                              ))}
                              {affectedRows.length === 0 && <li>Отклонений в загруженной выборке нет.</li>}
                            </ul>
                            {evaluatorRowsTruncated && (
                              <p className={styles.sampleNotice}>
                                Показаны первые {evaluatorRows.data!.items.length}
                                {' '}из {evaluatorRows.data!.totalItems} строк; полный список — в аудите.
                              </p>
                            )}
                          </>
                        )}
                      </section>
                      <section>
                        <h3>Вклад в формулу</h3>
                        {scoreExplanation.isPending ? (
                          <PushSpinner size="small" label="Загрузка…" />
                        ) : scoreExplanation.isError ? (
                          <InlineQueryError onRetry={() => void scoreExplanation.refetch()}>
                            Не удалось загрузить вклад в формулу.
                          </InlineQueryError>
                        ) : formulaGroup ? (
                          <dl className={styles.formulaFacts}>
                            <div><dt>Группа</dt><dd>{formulaGroup.label}</dd></div>
                            <div><dt>Вес</dt><dd>{formatPercent(formulaGroup.configuredWeightPercent)}</dd></div>
                            <div><dt>Вклад</dt><dd>{formatNumber(formulaGroup.weightedContribution, 2)}</dd></div>
                            <div><dt>Покрытие</dt><dd>{formatPercent(formulaGroup.coverage)}</dd></div>
                          </dl>
                        ) : (
                          <p className={styles.sectionEmpty}>
                            Для этой проверки отдельный вклад формулы не опубликован.
                          </p>
                        )}
                      </section>
                    </div>
                  </section>

                  <aside className={styles.selectionRail} aria-label="Выбранный запуск и проверка">
                    <header>
                      <div>
                        <h2>Run + evaluator</h2>
                        <span>{selectedRun ? formatDateTime(runOccurredAt(selectedRun)) : '—'}</span>
                      </div>
                    </header>
                    <section>
                      <span className={styles.compatibility} data-compatible={selectedPoint.comparableRunId ? 'true' : 'false'}>
                        {selectedPoint.comparableRunId
                          ? 'Сопоставимо с предыдущим запуском этой версии'
                          : selectedPoint.versionChanged
                            ? 'Новый сегмент после смены версии'
                            : 'Нет сопоставимого baseline'}
                      </span>
                      <h3>{selectedRow.evaluatorName}</h3>
                      <code>{selectedRow.evaluatorCode}</code>
                      {executionDetail.isError && (
                        <InlineQueryError onRetry={() => void executionDetail.refetch()}>
                          Не удалось загрузить профиль и модель этого выполнения.
                        </InlineQueryError>
                      )}
                      <dl className={styles.selectionFacts}>
                        <div><dt>Оценка</dt><dd>{formatScore(selectedSummary.averageScore)}</dd></div>
                        <div><dt>Δ</dt><dd data-delta={finite(selectedPoint.delta) && selectedPoint.delta < -0.05 ? 'down' : 'neutral'}>{formatDelta(selectedPoint.delta)}</dd></div>
                        <div><dt>Покрытие</dt><dd>{selectedSummary.scoredRows}/{selectedSummary.expectedRows} ({formatPercent(selectedSummary.coveragePercent)})</dd></div>
                        <div><dt>Версия</dt><dd>{selectedPoint.version === null ? '—' : `v${selectedPoint.version}`}</dd></div>
                        <div>
                          <dt>Профиль</dt>
                          <dd>{executionDetail.isPending ? 'Загрузка…' : executionDetail.data?.execution.profileName ?? '—'}</dd>
                        </div>
                        <div>
                          <dt>Модель</dt>
                          <dd>{executionDetail.isPending ? 'Загрузка…' : executionDetail.data?.llmExchanges[0]?.model ?? '—'}</dd>
                        </div>
                        <div>
                          <dt>Tokens</dt>
                          <dd>{executionDetail.isPending
                            ? 'Загрузка…'
                            : formatPushEvaluatorAuthoritativeTokens(selectedUsage)}</dd>
                        </div>
                        <div>
                          <dt>Время</dt>
                          <dd>{executionDetail.isPending
                            ? 'Загрузка…'
                            : formatDuration(selectedUsage?.latencyMillis)}</dd>
                        </div>
                        <div>
                          <dt>Атрибуция</dt>
                          <dd aria-live="polite">
                            {executionDetail.isPending
                              ? 'Загрузка…'
                              : pushEvaluatorAttributionStatusLabel(usageAttribution?.status)}
                          </dd>
                        </div>
                        <div>
                          <dt>Стоимость</dt>
                          <dd aria-live="polite">
                            {executionDetail.isPending
                              ? 'Загрузка…'
                              : formatPushEvaluatorAttributedCost(
                                  usageAttribution,
                                  selectedSummary.usageAvailable,
                                )}
                          </dd>
                        </div>
                      </dl>
                      <details className={styles.attributionLineage}>
                        <summary>
                          Тарифная цепочка
                          <span>{usageAttribution?.lineage.length ?? 0}</span>
                        </summary>
                        {executionDetail.isPending ? (
                          <p>Загрузка источников расчёта…</p>
                        ) : !usageAttribution?.lineage.length ? (
                          <p>Подтверждённая тарифная цепочка не опубликована.</p>
                        ) : (
                          <ul>
                            {usageAttribution.lineage.map(lineage => (
                              <li key={[
                                lineage.rateCardVersionId ?? 'unrated',
                                lineage.provider,
                                lineage.model,
                                lineage.status,
                                lineage.allocationMethod ?? 'none',
                                lineage.allocationFraction ?? 'none',
                              ].join('-')}>
                                <strong>{lineage.provider} · {lineage.model}</strong>
                                <span>
                                  {pushEvaluatorAttributionStatusLabel(lineage.status)}
                                  {' · '}{lineage.currency}
                                </span>
                                <span>
                                  Тариф:{' '}
                                  <code
                                    aria-label={lineage.rateCardVersionId
                                      ? `Версия тарифа ${lineage.rateCardVersionId}`
                                      : 'Версия тарифа не привязана'}
                                  >
                                    {compactPushEvaluatorRateCardId(lineage.rateCardVersionId)}
                                  </code>
                                </span>
                                <span>
                                  {formatPushEvaluatorLineageUsage(
                                    lineage,
                                    selectedSummary.usageAvailable,
                                  )}
                                  {' · '}{formatDuration(
                                    selectedSummary.usageAvailable
                                      ? lineage.latencyMillis
                                      : null,
                                  )}
                                </span>
                                <span>
                                  {formatPushEvaluatorAllocation(lineage)}
                                  {' · '}{formatPushEvaluatorLineageCost(
                                    lineage,
                                    selectedSummary.usageAvailable,
                                  )}
                                </span>
                              </li>
                            ))}
                          </ul>
                        )}
                      </details>
                    </section>
                    <footer>
                      {auditHref && (
                        <PushButton as="a" href={auditHref} appearance="primary" icon={<ExternalLink />}>
                          Открыть аудит
                        </PushButton>
                      )}
                      {evaluatorHref && (
                        <PushButton as="a" href={evaluatorHref} appearance="secondary">
                          Карточка проверки
                        </PushButton>
                      )}
                    </footer>
                  </aside>
                </div>
              )}
            </>
          )}
        </div>
      </div>
    </PushQualitySectionShell>
  );
};

export default PushEvaluatorHealthWorkspace;
