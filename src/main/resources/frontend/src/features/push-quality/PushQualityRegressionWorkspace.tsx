import {
  useQuery } from '@tanstack/react-query';
import {
  ArrowDown,
  ArrowRight,
  ArrowUp,
  Check,
  ChevronRight,
  CircleAlert,
  ExternalLink,
  FileSearch,
  Info,
  Pin,
  RefreshCw,
  Rows3,
  Search,
  ShieldCheck,
  TriangleAlert,
  X,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  comparePushEvaluationRuns,
  getPushEvaluatorResultsSummary,
  getPushEvaluatorRows,
  getPushMetricTrends,
  getPushScoreExplanation,
  listPushEvaluationHistory,
  listPushEvaluationProjects,
} from './api';
import {
  buildPushRegressionRows,
  buildPushWeightedContributions,
  previousComparablePushRunId,
  runOccurredAt,
  type PushRegressionEvaluatorRow,
  type PushRegressionGroupMode,
} from './pushQualityRegressionModel';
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
  PushCompareResponse,
  PushEvaluationHistoryItem,
  PushEvaluatorResultSummary,
  PushMetricComparison,
} from './types';
import styles from './PushQualityRegression.module.css';

const HISTORY_SIZE = 100;
const MAX_RUNS = 24;
const TREND_METRIC = 'batch_quality_score';
const WINDOW_DAYS = 90;

type SeverityFilter = 'all' | 'review' | 'block';

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const formatScore = (value: number | null | undefined): string => finite(value)
  ? new Intl.NumberFormat('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(value)
  : '—';

const formatDelta = (value: number | null | undefined): string => {
  if (!finite(value)) return '—';
  if (Math.abs(value) < 0.005) return '0,00';
  return `${value > 0 ? '+' : '−'}${formatScore(Math.abs(value))}`;
};

const formatPercent = (value: number | null | undefined): string => (
  finite(value) ? `${formatScore(value)}%` : '—'
);

const formatInteger = (value: number | null | undefined): string => finite(value)
  ? new Intl.NumberFormat('ru-RU').format(value)
  : '—';

const formatCompact = (value: number | null | undefined): string => finite(value)
  ? new Intl.NumberFormat('ru-RU', {
    notation: value >= 10_000 ? 'compact' : 'standard',
    maximumFractionDigits: 1,
  }).format(value)
  : '—';

const formatDuration = (value: number | null | undefined): string => {
  if (!finite(value)) return '—';
  if (value < 1000) return `${Math.round(value)} мс`;
  const totalSeconds = Math.round(value / 1000);
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return minutes ? `${minutes} мин ${seconds} с` : `${seconds} с`;
};

const formatDateTime = (value: string | null | undefined): string => {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '—';
  return new Intl.DateTimeFormat('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
};

const verdictTone = (verdict: string | null | undefined): PushStatusTone => {
  if (verdict === 'PASS') return 'success';
  if (verdict === 'WARN' || verdict === 'REVIEW') return 'warning';
  if (verdict === 'BLOCK' || verdict === 'FAILED') return 'danger';
  return 'neutral';
};

const runLabel = (run: PushEvaluationHistoryItem): string => (
  `${run.sourceFilename ?? `Аудит ${run.runId.slice(0, 8)}`} · `
  + `${formatDateTime(runOccurredAt(run))} · ${formatScore(run.totalScore)} · `
  + `${run.verdict ?? 'без verdict'}`
);

const demoNearDuplicates = (run: PushEvaluationHistoryItem, latest: boolean): number => {
  if (latest) return 94.03;
  const seed = Array.from(run.runId).reduce((total, character) => (
    total + character.charCodeAt(0)
  ), 0);
  return 91.2 + (seed % 190) / 100;
};

const demoEffectiveVariants = (run: PushEvaluationHistoryItem, latest: boolean): number => {
  if (latest) return 18.31;
  const seed = Array.from(run.runId).reduce((total, character) => (
    total + character.charCodeAt(0)
  ), 0);
  return 18.8 + (seed % 150) / 100;
};

const normalizeCoverage = (value: number | null | undefined): number | null => {
  if (!finite(value)) return null;
  return value >= 0 && value <= 1 ? value * 100 : value;
};

const summaryCoverage = (summary: PushEvaluatorResultSummary | undefined): number | null => {
  if (!summary) return null;
  const expected = summary.items.reduce((total, item) => total + item.expectedRows, 0);
  const scored = summary.items.reduce((total, item) => total + item.scoredRows, 0);
  return expected > 0 ? (scored / expected) * 100 : null;
};

const metricDeltaLabel = (metric: PushMetricComparison): string => {
  if (metric.comparabilityStatus !== 'COMPARABLE' || metric.delta === null) return 'N/A';
  return typeof metric.delta === 'number' ? formatDelta(metric.delta) : String(metric.delta);
};

const metricName = (key: string): string => ({
  batch_quality_score: 'Score',
  score_formula_coverage: 'Score/formula coverage',
  execution_completeness: 'Execution completeness',
  effective_verdict: 'Effective verdict',
  system_verdict: 'System verdict',
  near_duplicate_rate: 'Near duplicates',
}[key] ?? key.replaceAll('_', ' '));

const verdictCount = (
  explanation: Awaited<ReturnType<typeof getPushScoreExplanation>> | undefined,
  verdict: string,
): number | null => explanation
  ? explanation.verdicts.find(item => item.verdict === verdict)?.rowCount ?? 0
  : null;

const MetricLine = ({
  label,
  children,
  badge,
}: {
  label: string;
  children: ReactNode;
  badge?: ReactNode;
}) => (
  <div className={styles.metricLine}>
    <span>{label}{badge}</span>
    <strong>{children}</strong>
  </div>
);

const RunSummary = ({
  title,
  run,
  summary,
  explanation,
  latest,
}: {
  title: string;
  run: PushEvaluationHistoryItem | undefined;
  summary: PushEvaluatorResultSummary | undefined;
  explanation: Awaited<ReturnType<typeof getPushScoreExplanation>> | undefined;
  latest: boolean;
}) => {
  if (!run) return <section className={styles.summaryPanel}><h2>{title}</h2><p>Запуск не выбран.</p></section>;
  const coverage = normalizeCoverage(explanation?.numericScore?.coverage)
    ?? summaryCoverage(summary);
  return (
    <section className={styles.summaryPanel} aria-label={`${title}: ${runLabel(run)}`}>
      <div className={styles.panelHeading}>
        <h2>{title}</h2>
        <PushStatusBadge tone={verdictTone(explanation?.verdict ?? run.verdict)}>
          {explanation?.verdict ?? run.verdict ?? '—'}
        </PushStatusBadge>
      </div>
      <MetricLine label="Score">{formatScore(explanation?.totalScore ?? run.totalScore)}</MetricLine>
      <MetricLine label="Score/formula coverage">{formatPercent(coverage)}</MetricLine>
      <MetricLine label="Execution completeness">
        {formatInteger(run.completedChecks)} / {formatInteger(run.totalChecks)}
      </MetricLine>
      <MetricLine label="System verdict">
        <PushStatusBadge tone={verdictTone(run.verdict)}>{run.verdict ?? '—'}</PushStatusBadge>
      </MetricLine>
      <MetricLine label="Effective verdict">
        <PushStatusBadge tone={verdictTone(explanation?.verdict)}>{explanation?.verdict ?? '—'}</PushStatusBadge>
      </MetricLine>
      <MetricLine label="PASS / WARN / REVIEW / BLOCK">
        {(['PASS', 'WARN', 'REVIEW', 'BLOCK'] as const).map((verdict, index) => (
          <React.Fragment key={verdict}>
            {index > 0 && <span className={styles.metricSeparator}>/</span>}
            <span data-verdict={verdict}>{formatInteger(verdictCount(explanation, verdict))}</span>
          </React.Fragment>
        ))}
      </MetricLine>
      <MetricLine label="Hard gates">нет server metric</MetricLine>
      <MetricLine label="Rows / checks">
        {formatInteger(run.totalRows)} / {formatInteger(summary?.totalEvaluators ?? run.totalChecks)}
      </MetricLine>
      <MetricLine
        label="Near duplicates"
        badge={<span className={styles.demoMark} title="Демонстрационное значение">demo</span>}
      >
        {formatPercent(demoNearDuplicates(run, latest))}
      </MetricLine>
      <MetricLine
        label="Effective variants"
        badge={<span className={styles.demoMark} title="Демонстрационное значение">demo</span>}
      >
        {formatScore(demoEffectiveVariants(run, latest))}
      </MetricLine>
    </section>
  );
};

const Waterfall = ({
  baselineScore,
  candidateScore,
  contribution,
}: {
  baselineScore: number | null | undefined;
  candidateScore: number | null | undefined;
  contribution: ReturnType<typeof buildPushWeightedContributions>;
}) => {
  const maximum = Math.max(0.01, ...contribution.items.map(item => Math.abs(item.delta)));
  return (
    <section className={styles.waterfallPanel}>
      <div className={styles.panelHeading}>
        <h2>Вклад в изменение score</h2>
        <span className={styles.secondary}>weighted contributions</span>
      </div>
      {!contribution.available ? (
        <div className={styles.unavailableState}>
          <CircleAlert aria-hidden="true" />
          <p>{contribution.reason}</p>
        </div>
      ) : (
        <div className={styles.waterfallChart}>
          {contribution.items.slice(0, 7).map(item => (
            <div className={styles.waterfallRow} key={item.groupId}>
              <span title={item.label}>{item.label}</span>
              <div className={styles.waterfallTrack}>
                <i className={styles.waterfallZero} />
                <i
                  data-direction={item.delta < 0 ? 'negative' : 'positive'}
                  style={{ '--bar-size': `${Math.max(4, Math.abs(item.delta) / maximum * 46)}%` } as React.CSSProperties}
                />
              </div>
              <strong data-direction={item.delta < 0 ? 'negative' : 'positive'}>
                {formatDelta(item.delta)}
              </strong>
            </div>
          ))}
          <div className={styles.waterfallTotals}>
            <span>Baseline <strong>{formatScore(baselineScore)}</strong></span>
            <span>Итого <strong>{formatDelta(
              finite(baselineScore) && finite(candidateScore)
                ? candidateScore - baselineScore : null,
            )}</strong></span>
            <span>Candidate <strong>{formatScore(candidateScore)}</strong></span>
          </div>
        </div>
      )}
    </section>
  );
};

const DeltaSummary = ({ compare }: { compare: PushCompareResponse | undefined }) => (
  <section className={styles.deltaPanel}>
    <div className={styles.panelHeading}>
      <h2>Delta / compare</h2>
      <span className={styles.secondary}>canonical metrics</span>
    </div>
    {!compare ? (
      <div className={styles.summaryLoading}><PushSpinner size="small" label="Сравниваем" /></div>
    ) : compare.metrics.length === 0 ? (
      <p className={styles.secondary}>Сервер не вернул метрики сравнения.</p>
    ) : (
      <div className={styles.compareMetricList}>
        {compare.metrics.slice(0, 10).map(metric => (
          <div className={styles.compareMetric} key={metric.metricKey}>
            <span title={metric.metricKey}>{metricName(metric.metricKey)}</span>
            <strong>{metricDeltaLabel(metric)}</strong>
            <PushStatusBadge
              tone={metric.comparabilityStatus === 'COMPARABLE' ? 'brand' : 'warning'}
              title={metric.reasons.join('; ') || undefined}
            >
              {metric.comparabilityStatus}
            </PushStatusBadge>
          </div>
        ))}
      </div>
    )}
  </section>
);

const stateDeltaTone = (row: PushRegressionEvaluatorRow): 'positive' | 'negative' | 'neutral' => (
  row.state === 'REGRESSION' ? 'negative'
    : row.state === 'IMPROVED' ? 'positive' : 'neutral'
);

const severityFor = (row: PushRegressionEvaluatorRow): SeverityFilter => (
  (finite(row.delta) && row.delta <= -5) || row.failedRows >= 3 ? 'block' : 'review'
);

export const PushQualityRegressionWorkspace: React.FC = () => {
  const { pathname, search, replace, navigate } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [candidateRunId, setCandidateRunId] = useState<string | null>(
    () => new URLSearchParams(search).get('candidate'),
  );
  const [baselineRunId, setBaselineRunId] = useState<string | null>(
    () => new URLSearchParams(search).get('baseline'),
  );
  const [windowTo] = useState(() => new Date().toISOString());
  const [groupMode, setGroupMode] = useState<PushRegressionGroupMode>('ui-groups');
  const [onlyChanges, setOnlyChanges] = useState(true);
  const [severity, setSeverity] = useState<SeverityFilter>('all');
  const [selectedEvaluatorCode, setSelectedEvaluatorCode] = useState<string | null>(null);
  const [selectedRowId, setSelectedRowId] = useState<string | null>(null);
  const [pinnedBaselineId, setPinnedBaselineId] = useState<string | null>(null);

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

  useEffect(() => {
    if (!projectId) return;
    try {
      setPinnedBaselineId(globalThis.localStorage?.getItem(
        `push-quality-regression-baseline:${projectId}`,
      ) ?? null);
    } catch {
      setPinnedBaselineId(null);
    }
  }, [projectId]);

  const dateWindow = useMemo(() => {
    const to = new Date(windowTo);
    const from = new Date(to);
    from.setUTCDate(from.getUTCDate() - WINDOW_DAYS);
    return { from: from.toISOString(), to: to.toISOString() };
  }, [windowTo]);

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

  const runs = useMemo(() => (history.data?.items ?? [])
    .filter(run => run.status === 'COMPLETED' && run.runType !== 'ROW_CORRECTION')
    .sort((left, right) => Date.parse(runOccurredAt(left)) - Date.parse(runOccurredAt(right)))
    .slice(-MAX_RUNS), [history.data?.items]);
  const segmentByRun = useMemo(() => new Map(
    (trend.data?.points ?? []).map(point => [point.runId, point.segment]),
  ), [trend.data?.points]);
  const trendPointByRun = useMemo(() => new Map(
    (trend.data?.points ?? []).map(point => [point.runId, point]),
  ), [trend.data?.points]);

  useEffect(() => {
    if (history.isPending || runs.length === 0) return;
    const nextCandidate = runs.some(run => run.runId === candidateRunId)
      ? candidateRunId : runs.at(-1)!.runId;
    if (nextCandidate !== candidateRunId) {
      setCandidateRunId(nextCandidate);
      replaceFilters({ candidate: nextCandidate });
    }
  }, [candidateRunId, history.isPending, replaceFilters, runs]);

  const previousComparableId = previousComparablePushRunId(
    runs,
    candidateRunId,
    segmentByRun,
  );

  useEffect(() => {
    if (history.isPending || trend.isPending || !candidateRunId) return;
    const candidateIndex = runs.findIndex(run => run.runId === candidateRunId);
    const immediatePrevious = candidateIndex > 0 ? runs[candidateIndex - 1]!.runId : null;
    const validBaseline = runs.some(run => (
      run.runId === baselineRunId && run.runId !== candidateRunId
    ));
    if (validBaseline) return;
    const nextBaseline = previousComparableId ?? immediatePrevious;
    setBaselineRunId(nextBaseline);
    replaceFilters({ baseline: nextBaseline });
  }, [
    baselineRunId,
    candidateRunId,
    history.isPending,
    previousComparableId,
    replaceFilters,
    runs,
    trend.isPending,
  ]);

  const candidateRun = runs.find(run => run.runId === candidateRunId);
  const baselineRun = runs.find(run => run.runId === baselineRunId);
  const pairReady = Boolean(projectId && candidateRun && baselineRun
    && candidateRun.runId !== baselineRun.runId);

  const compare = useQuery({
    queryKey: pushQualityKeys.compare(projectId, baselineRunId ?? '', candidateRunId ?? ''),
    queryFn: () => comparePushEvaluationRuns(projectId, baselineRunId!, candidateRunId!),
    enabled: pairReady,
    ...pushIdentityQuery,
  });
  const baselineSummary = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(baselineRunId ?? ''),
    queryFn: () => getPushEvaluatorResultsSummary(baselineRunId!),
    enabled: Boolean(baselineRunId),
    ...pushIdentityQuery,
  });
  const candidateSummary = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(candidateRunId ?? ''),
    queryFn: () => getPushEvaluatorResultsSummary(candidateRunId!),
    enabled: Boolean(candidateRunId),
    ...pushIdentityQuery,
  });
  const baselineExplanation = useQuery({
    queryKey: pushQualityKeys.scoreExplanation(baselineRunId ?? ''),
    queryFn: () => getPushScoreExplanation(baselineRunId!),
    enabled: Boolean(baselineRunId),
    ...pushIdentityQuery,
  });
  const candidateExplanation = useQuery({
    queryKey: pushQualityKeys.scoreExplanation(candidateRunId ?? ''),
    queryFn: () => getPushScoreExplanation(candidateRunId!),
    enabled: Boolean(candidateRunId),
    ...pushIdentityQuery,
  });

  const baselineTrend = baselineRunId ? trendPointByRun.get(baselineRunId) : undefined;
  const candidateTrend = candidateRunId ? trendPointByRun.get(candidateRunId) : undefined;
  const knownSegments = Boolean(
    baselineTrend?.segment && candidateTrend?.segment
    && baselineTrend.segment !== 'unknown' && candidateTrend.segment !== 'unknown',
  );
  const pairComparable = compare.data?.populationCompatibilityStatus === 'COMPATIBLE'
    && (!knownSegments || baselineTrend?.segment === candidateTrend?.segment);

  const rows = useMemo(() => buildPushRegressionRows(
    baselineSummary.data?.items ?? [],
    candidateSummary.data?.items ?? [],
    pairComparable,
    groupMode,
  ), [
    baselineSummary.data?.items,
    candidateSummary.data?.items,
    groupMode,
    pairComparable,
  ]);
  const filteredRows = useMemo(() => rows.filter((row) => {
    if (onlyChanges && row.state === 'STABLE') return false;
    if (severity === 'all') return true;
    return row.state === 'REGRESSION' && severityFor(row) === severity;
  }), [onlyChanges, rows, severity]);

  useEffect(() => {
    if (filteredRows.length === 0) {
      setSelectedEvaluatorCode(null);
      return;
    }
    if (!filteredRows.some(row => row.code === selectedEvaluatorCode)) {
      setSelectedEvaluatorCode(filteredRows[0]!.code);
    }
  }, [filteredRows, selectedEvaluatorCode]);

  useEffect(() => setSelectedRowId(null), [candidateRunId, selectedEvaluatorCode]);

  const selectedEvaluator = rows.find(row => row.code === selectedEvaluatorCode) ?? null;
  const evaluatorRows = useQuery({
    queryKey: pushQualityKeys.evaluatorRows(
      candidateRunId ?? '',
      selectedEvaluatorCode ?? '',
      0,
      12,
    ),
    queryFn: () => getPushEvaluatorRows(candidateRunId!, selectedEvaluatorCode!, 0, 12),
    enabled: Boolean(candidateRunId && selectedEvaluatorCode),
    ...pushIdentityQuery,
  });
  const selectedSourceRow = evaluatorRows.data?.items.find(row => row.rowId === selectedRowId);

  const contribution = useMemo(() => buildPushWeightedContributions(
    baselineExplanation.data,
    candidateExplanation.data,
    pairComparable,
  ), [baselineExplanation.data, candidateExplanation.data, pairComparable]);
  const regressions = rows.filter(row => row.state === 'REGRESSION');
  const improvements = rows.filter(row => row.state === 'IMPROVED');

  const compatibilityReasons = useMemo(() => {
    const reasons: Array<{ label: string; ok: boolean }> = [];
    if (compare.data?.populationReasons.length) {
      compare.data.populationReasons.forEach(reason => reasons.push({
        label: reason.replaceAll('_', ' ').toLowerCase(),
        ok: compare.data?.populationCompatibilityStatus === 'COMPATIBLE',
      }));
    }
    if (baselineTrend && candidateTrend) {
      reasons.push({
        label: baselineTrend.configFingerprint === candidateTrend.configFingerprint
          ? 'config fingerprint совпадает' : 'config fingerprint различается',
        ok: baselineTrend.configFingerprint === candidateTrend.configFingerprint,
      });
      reasons.push({
        label: baselineTrend.populationFingerprint === candidateTrend.populationFingerprint
          ? 'population fingerprint совпадает' : 'population fingerprint различается',
        ok: baselineTrend.populationFingerprint === candidateTrend.populationFingerprint,
      });
      reasons.push({
        label: baselineTrend.segment === candidateTrend.segment
          ? `server segment ${candidateTrend.segment}` : 'server segment различается',
        ok: baselineTrend.segment === candidateTrend.segment,
      });
    }
    if (baselineExplanation.data && candidateExplanation.data) {
      reasons.push({
        label: baselineExplanation.data.scoreDefinitionVersion
          === candidateExplanation.data.scoreDefinitionVersion
          ? `score definition ${candidateExplanation.data.scoreDefinitionVersion}`
          : 'score definition различается',
        ok: baselineExplanation.data.scoreDefinitionVersion
          === candidateExplanation.data.scoreDefinitionVersion,
      });
    }
    return reasons;
  }, [
    baselineExplanation.data,
    baselineTrend,
    candidateExplanation.data,
    candidateTrend,
    compare.data,
  ]);

  const selectRun = (
    kind: 'baseline' | 'candidate',
    runId: string,
  ) => {
    setSelectedEvaluatorCode(null);
    setSelectedRowId(null);
    if (kind === 'baseline') setBaselineRunId(runId);
    else setCandidateRunId(runId);
    replaceFilters({ [kind]: runId });
  };

  const pinBaseline = () => {
    if (!projectId || !baselineRunId) return;
    try {
      globalThis.localStorage?.setItem(
        `push-quality-regression-baseline:${projectId}`,
        baselineRunId,
      );
      setPinnedBaselineId(baselineRunId);
    } catch {
      // The current comparison remains usable without persistence.
    }
  };

  const refresh = () => {
    void Promise.all([
      history.refetch(),
      trend.refetch(),
      compare.refetch(),
      baselineSummary.refetch(),
      candidateSummary.refetch(),
      baselineExplanation.refetch(),
      candidateExplanation.refetch(),
    ]);
  };

  const loading = history.isPending || trend.isPending;
  const pairLoading = pairReady && (
    compare.isPending || baselineSummary.isPending || candidateSummary.isPending
  );
  const primaryError = projects.error ?? history.error ?? trend.error;

  return (
    <PushQualitySectionShell
      activeSection="regressions"
      title="Центр регрессий"
      projectId={projectId}
      onProjectChange={(nextProjectId) => {
        setProjectId(nextProjectId);
        setBaselineRunId(null);
        setCandidateRunId(null);
        replaceFilters({ projectId: nextProjectId, baseline: null, candidate: null });
      }}
      navigationActions={(
        <PushButton
          appearance="transparent"
          icon={<RefreshCw aria-hidden="true" />}
          aria-label="Обновить сравнение"
          title="Обновить сравнение"
          onClick={refresh}
        />
      )}
      contentClassName={styles.shellContent}
    >
      <main className={styles.page} data-regression-center="true">
        <header className={styles.pageIntro}>
          <div>
            <h1>Регрессии качества</h1>
            <p>Сравнение baseline и candidate аудита с контролем сопоставимости</p>
          </div>
          <span className={styles.windowLabel}>Последние {WINDOW_DAYS} дней</span>
        </header>

        {primaryError && (
          <PushFeedbackBanner intent="error" title="Не удалось загрузить запуски">
            <PushFeedbackBody>
              <span>{pushErrorText(primaryError, 'История аудитов временно недоступна.')}</span>
              <PushButton appearance="transparent" onClick={() => void history.refetch()}>
                Повторить
              </PushButton>
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}

        <section className={styles.pairControls} aria-label="Выбор запусков для сравнения">
          <label className={styles.runPicker}>
            <span>Baseline audit</span>
            <div className={styles.selectFrame}>
              <Search aria-hidden="true" />
              <select
                value={baselineRunId ?? ''}
                onChange={event => selectRun('baseline', event.currentTarget.value)}
                disabled={loading || runs.length < 2}
                aria-label="Baseline audit; список поддерживает поиск вводом"
              >
                <option value="" disabled>Выберите baseline</option>
                {runs.filter(run => run.runId !== candidateRunId).map(run => (
                  <option key={run.runId} value={run.runId}>{runLabel(run)}</option>
                ))}
              </select>
              <PushSemanticButton
                type="button"
                className={styles.pinButton}
                onClick={pinBaseline}
                disabled={!baselineRunId}
                aria-label="Закрепить текущий baseline"
                title="Закрепить текущий baseline"
              >
                <Pin aria-hidden="true" />
              </PushSemanticButton>
            </div>
            <small>{baselineRun?.runId ?? 'UUID появится после выбора'}</small>
          </label>

          <label className={styles.runPicker}>
            <span>Candidate audit</span>
            <div className={styles.selectFrame}>
              <Search aria-hidden="true" />
              <select
                value={candidateRunId ?? ''}
                onChange={event => selectRun('candidate', event.currentTarget.value)}
                disabled={loading || runs.length < 2}
                aria-label="Candidate audit; список поддерживает поиск вводом"
              >
                <option value="" disabled>Выберите candidate</option>
                {runs.filter(run => run.runId !== baselineRunId).map(run => (
                  <option key={run.runId} value={run.runId}>{runLabel(run)}</option>
                ))}
              </select>
            </div>
            <small>{candidateRun?.runId ?? 'UUID появится после выбора'}</small>
          </label>

          <div className={styles.quickBaselineActions} aria-label="Быстрый выбор baseline">
            <PushButton
              appearance="secondary"
              disabled={!previousComparableId}
              onClick={() => previousComparableId && selectRun('baseline', previousComparableId)}
            >
              предыдущий совместимый
            </PushButton>
            <PushButton
              appearance="secondary"
              disabled={!pinnedBaselineId || pinnedBaselineId === candidateRunId
                || !runs.some(run => run.runId === pinnedBaselineId)}
              onClick={() => pinnedBaselineId && selectRun('baseline', pinnedBaselineId)}
            >
              закреплённый baseline
            </PushButton>
            <PushButton
              appearance="secondary"
              disabled
              title="История пока не содержит profile lineage для поиска предыдущей версии"
            >
              предыдущая версия профиля
            </PushButton>
          </div>
        </section>

        {!pairReady && !loading ? (
          <div className={styles.emptyPair}>
            <FileSearch aria-hidden="true" />
            <div>
              <strong>Выберите два завершённых batch-аудита</strong>
              <span>Candidate и baseline должны быть разными запусками.</span>
            </div>
          </div>
        ) : (
          <>
            <section
              className={styles.compatibilityRail}
              data-status={pairLoading ? 'loading' : pairComparable ? 'compatible' : 'different'}
              aria-live="polite"
            >
              <div className={styles.compatibilityHeadline}>
                {pairLoading ? <PushSpinner size="small" />
                  : pairComparable ? <ShieldCheck aria-hidden="true" />
                    : <TriangleAlert aria-hidden="true" />}
                <strong>{pairLoading ? 'ПРОВЕРЯЕМ'
                  : pairComparable ? 'COMPATIBLE' : 'DIFFERENT'}</strong>
                <span>
                  {pairLoading ? 'Сервер проверяет пару запусков'
                    : pairComparable
                      ? `Сегмент сопоставимости: ${candidateTrend?.segment ?? 'подтверждён сервером'}`
                      : 'Дельты скрыты: популяция или конфигурация различается'}
                </span>
              </div>
              <div className={styles.compatibilityReasons}>
                {compatibilityReasons.length > 0 ? compatibilityReasons.map(reason => (
                  <span key={reason.label} data-ok={reason.ok}>
                    {reason.ok ? <Check aria-hidden="true" /> : <X aria-hidden="true" />}
                    {reason.label}
                  </span>
                )) : !pairLoading && (
                  <span data-ok={pairComparable}>
                    {pairComparable ? <Check aria-hidden="true" /> : <Info aria-hidden="true" />}
                    {compare.data?.populationCompatibilityStatus
                      ?? 'Причины сопоставимости не предоставлены'}
                  </span>
                )}
              </div>
              <p><Info aria-hidden="true" /> Pair-level статус не заменяет per-metric compare.</p>
            </section>

            {compare.error && (
              <PushFeedbackBanner intent="error" title="Сравнение запусков недоступно">
                <PushFeedbackBody>
                  <span>{pushErrorText(compare.error, 'Сервер не смог сравнить выбранные запуски.')}</span>
                  <PushButton appearance="transparent" onClick={() => void compare.refetch()}>
                    Повторить
                  </PushButton>
                </PushFeedbackBody>
              </PushFeedbackBanner>
            )}

            <section className={styles.summaryGrid} aria-label="Сводка baseline и candidate">
              <RunSummary
                title="Baseline"
                run={baselineRun}
                summary={baselineSummary.data}
                explanation={baselineExplanation.data}
                latest={false}
              />
              <DeltaSummary compare={compare.data} />
              <RunSummary
                title="Candidate"
                run={candidateRun}
                summary={candidateSummary.data}
                explanation={candidateExplanation.data}
                latest
              />
              <Waterfall
                baselineScore={baselineExplanation.data?.totalScore ?? baselineRun?.totalScore}
                candidateScore={candidateExplanation.data?.totalScore ?? candidateRun?.totalScore}
                contribution={contribution}
              />
            </section>

            <section className={styles.analysisGrid}>
              <div className={styles.heatPanel}>
                <div className={styles.heatToolbar}>
                  <div>
                    <h2>Delta heatmap</h2>
                    <span className={styles.demoBadge}>Демонстрационный read model</span>
                  </div>
                  <div className={styles.segmented} role="group" aria-label="Группировка heatmap">
                    <PushSemanticButton
                      type="button"
                      aria-pressed={groupMode === 'ui-groups'}
                      onClick={() => setGroupMode('ui-groups')}
                    >
                      UI-макрогруппа → familyCode → evaluator
                    </PushSemanticButton>
                    <PushSemanticButton
                      type="button"
                      aria-pressed={groupMode === 'formula-groups'}
                      onClick={() => setGroupMode('formula-groups')}
                    >
                      scoreGroupId → evaluator
                    </PushSemanticButton>
                  </div>
                  <label className={styles.changeToggle}>
                    <input
                      type="checkbox"
                      checked={onlyChanges}
                      onChange={event => setOnlyChanges(event.currentTarget.checked)}
                    />
                    <span>Показать только изменения</span>
                  </label>
                  <div className={styles.severityFilters} role="group" aria-label="Фильтр критичности">
                    {(['all', 'review', 'block'] as const).map(value => (
                      <PushSemanticButton
                        key={value}
                        type="button"
                        aria-pressed={severity === value}
                        onClick={() => setSeverity(value)}
                      >
                        {value === 'all' ? 'Все' : value.toUpperCase()}
                      </PushSemanticButton>
                    ))}
                  </div>
                </div>

                <div className={styles.tableScroller}>
                  <table className={styles.heatTable}>
                    <thead>
                      <tr>
                        <th>Группа</th>
                        <th>familyCode</th>
                        <th>{PUSH_QUALITY_COLUMN_LABELS.evaluatorName}</th>
                        <th>Baseline</th>
                        <th>Candidate</th>
                        <th>Переход</th>
                        <th>Δ</th>
                        <th>Маркеры</th>
                      </tr>
                    </thead>
                    <tbody>
                      {filteredRows.map(row => (
                        <tr
                          key={row.code}
                          data-selected={row.code === selectedEvaluatorCode}
                          onClick={() => setSelectedEvaluatorCode(row.code)}
                        >
                          <td>{row.groupLabel}</td>
                          <td>{row.familyCode}</td>
                          <th scope="row">
                            <PushSemanticButton type="button" onClick={() => setSelectedEvaluatorCode(row.code)}>
                              <span>{row.name}</span>
                              <small>{row.code}</small>
                            </PushSemanticButton>
                          </th>
                          <td>{formatScore(row.baselineScore)}</td>
                          <td>{formatScore(row.candidateScore)}</td>
                          <td className={styles.transitionCell}>
                            <span>{formatScore(row.baselineScore)}</span>
                            <ArrowRight aria-hidden="true" />
                            <strong>{formatScore(row.candidateScore)}</strong>
                          </td>
                          <td data-delta={stateDeltaTone(row)}>{formatDelta(row.delta)}</td>
                          <td>
                            <span className={styles.markerList}>
                              {finite(row.coverageDelta) && Math.abs(row.coverageDelta) >= 0.5 ? (
                                <span data-tone={row.coverageDelta < 0 ? 'negative' : 'positive'}>
                                  coverage {row.coverageDelta < 0
                                    ? <ArrowDown aria-hidden="true" /> : <ArrowUp aria-hidden="true" />}
                                </span>
                              ) : <span data-tone="neutral">coverage =</span>}
                              <span data-tone="neutral" title="Версия evaluator отсутствует в summary endpoint">
                                version N/A
                              </span>
                            </span>
                          </td>
                        </tr>
                      ))}
                      {filteredRows.length === 0 && (
                        <tr><td colSpan={8} className={styles.noRows}>Нет проверок для выбранного фильтра.</td></tr>
                      )}
                    </tbody>
                  </table>
                </div>
                <p className={styles.tableFootnote}>
                  Score и coverage взяты из evaluator summary. Группировка и affected-row сигнал — клиентская проекция до появления server-owned compare read model.
                </p>
              </div>

              <aside className={styles.changeRail} aria-label="Сводка изменений">
                <section>
                  <div className={styles.panelHeading}>
                    <h2>Новые регрессии</h2>
                    <span className={styles.demoMark}>derived</span>
                  </div>
                  {regressions.length ? regressions.slice(0, 5).map(row => (
                    <PushSemanticButton key={row.code} type="button" onClick={() => setSelectedEvaluatorCode(row.code)}>
                      <span>{row.name}</span>
                      <PushStatusBadge tone={severityFor(row) === 'block' ? 'danger' : 'warning'}>
                        {severityFor(row).toUpperCase()}
                      </PushStatusBadge>
                      <strong data-direction="negative">{formatDelta(row.delta)}</strong>
                      <small>{row.affectedRows} сигналов</small>
                    </PushSemanticButton>
                  )) : <p>Новых регрессий не найдено.</p>}
                </section>
                <section>
                  <div className={styles.panelHeading}>
                    <h2>Исправлено</h2>
                    <span className={styles.demoMark}>derived</span>
                  </div>
                  {improvements.length ? improvements.slice(0, 5).map(row => (
                    <PushSemanticButton key={row.code} type="button" onClick={() => setSelectedEvaluatorCode(row.code)}>
                      <span>{row.name}</span>
                      <strong data-direction="positive">{formatDelta(row.delta)}</strong>
                      <small>{row.affectedRows} сигналов</small>
                    </PushSemanticButton>
                  )) : <p>Исправленных проверок не найдено.</p>}
                </section>
                <section>
                  <div className={styles.panelHeading}><h2>Hard gates</h2></div>
                  <div className={styles.unavailableCompact}>
                    <Info aria-hidden="true" />
                    <span>Список новых и исчезнувших hard gates появится после server read model.</span>
                  </div>
                </section>
              </aside>
            </section>

            <section className={styles.detailPanel} aria-label="Детали evaluator">
              <div className={styles.detailHeader}>
                <div>
                  <h2>{selectedEvaluator?.name ?? 'Выберите evaluator'}</h2>
                  {selectedEvaluator && (
                    <span>{selectedEvaluator.groupLabel} / {selectedEvaluator.familyCode} / evaluator detail</span>
                  )}
                </div>
                {selectedEvaluator && (
                  <div className={styles.detailSignals}>
                    <strong data-direction={stateDeltaTone(selectedEvaluator)}>
                      {formatDelta(selectedEvaluator.delta)}
                    </strong>
                    <PushStatusBadge tone={selectedEvaluator.state === 'REGRESSION' ? 'warning'
                      : selectedEvaluator.state === 'IMPROVED' ? 'success' : 'neutral'}>
                      {selectedEvaluator.state}
                    </PushStatusBadge>
                    {finite(selectedEvaluator.coverageDelta) && (
                      <span>coverage {formatDelta(selectedEvaluator.coverageDelta)} п.п.</span>
                    )}
                  </div>
                )}
              </div>

              {!selectedEvaluator ? (
                <div className={styles.detailEmpty}><Rows3 aria-hidden="true" /> Выберите строку heatmap.</div>
              ) : (
                <div className={styles.detailGrid}>
                  <section className={styles.affectedRows}>
                    <h3>Affected rows</h3>
                    {evaluatorRows.isPending ? <PushSpinner size="small" label="Загружаем строки" />
                      : evaluatorRows.error ? (
                        <PushFeedbackBanner intent="error" title="Строки недоступны">
                          <PushFeedbackBody>
                            <span>{pushErrorText(evaluatorRows.error, 'Не удалось загрузить строки evaluator.')}</span>
                            <PushButton appearance="transparent" onClick={() => void evaluatorRows.refetch()}>
                              Повторить
                            </PushButton>
                          </PushFeedbackBody>
                        </PushFeedbackBanner>
                      ) : evaluatorRows.data?.items.length ? (
                        <div className={styles.rowList}>
                          {evaluatorRows.data.items.map(row => (
                            <PushSemanticButton
                              key={row.rowId}
                              type="button"
                              aria-pressed={row.rowId === selectedRowId}
                              onClick={() => setSelectedRowId(row.rowId)}
                            >
                              <strong>{String(row.rowNumber).padStart(3, '0')}</strong>
                              <span>{row.content?.title ?? row.content?.description ?? row.id ?? 'Контент недоступен'}</span>
                              <ChevronRight aria-hidden="true" />
                            </PushSemanticButton>
                          ))}
                        </div>
                      ) : <p>Для evaluator нет доступных строк.</p>}
                  </section>

                  <section className={styles.reasonCounts}>
                    <h3>Aggregate reasons / counts</h3>
                    {Array.from((evaluatorRows.data?.items ?? []).reduce((counts, row) => {
                      const reason = row.reason?.trim() || 'без причины';
                      counts.set(reason, (counts.get(reason) ?? 0) + 1);
                      return counts;
                    }, new Map<string, number>())).slice(0, 5).map(([reason, count]) => (
                      <div key={reason}><span>{reason}</span><strong>{count}</strong></div>
                    ))}
                    {!evaluatorRows.data?.items.length && <p>Данные появятся после загрузки строк.</p>}
                  </section>

                  <section className={styles.denominator}>
                    <h3>Evaluator coverage denominator</h3>
                    {([
                      ['expected', selectedEvaluator.expectedRows],
                      ['observed', selectedEvaluator.observedRows],
                      ['scored', selectedEvaluator.scoredRows],
                      ['notApplicable', selectedEvaluator.notApplicableRows],
                      ['failed', selectedEvaluator.failedRows],
                      ['missing', selectedEvaluator.missingRows],
                    ] as const).map(([label, value]) => (
                      <div key={label}><span>{label}</span><strong>{formatInteger(value)}</strong></div>
                    ))}
                  </section>

                  <section className={styles.baselineCandidateDetail}>
                    <h3>Baseline / Candidate</h3>
                    <table>
                      <thead><tr><th /><th>Baseline</th><th>Candidate</th></tr></thead>
                      <tbody>
                        <tr><th>score</th><td>{formatScore(selectedEvaluator.baselineScore)}</td><td>{formatScore(selectedEvaluator.candidateScore)}</td></tr>
                        <tr><th>coverage</th><td>{formatPercent(selectedEvaluator.baselineCoverage)}</td><td>{formatPercent(selectedEvaluator.candidateCoverage)}</td></tr>
                        <tr><th>tokens</th><td>{formatCompact(selectedEvaluator.baselineTokens)}</td><td>{formatCompact(selectedEvaluator.candidateTokens)}</td></tr>
                        <tr><th>latency</th><td>{formatDuration(selectedEvaluator.baselineDurationMillis)}</td><td>{formatDuration(selectedEvaluator.candidateDurationMillis)}</td></tr>
                      </tbody>
                    </table>
                  </section>

                  <section className={styles.rowControl}>
                    <h3>Конкретная строка</h3>
                    <p>Выберите строку слева, чтобы связать агрегат с исходным контентом.</p>
                    <div>
                      <span>Row</span>
                      <strong>{selectedSourceRow ? String(selectedSourceRow.rowNumber).padStart(3, '0') : '—'}</strong>
                    </div>
                    {selectedSourceRow?.detailUrl && (
                      <PushButton
                        as="a"
                        appearance="secondary"
                        href={selectedSourceRow.detailUrl}
                        icon={<ExternalLink aria-hidden="true" />}
                      >
                        Открыть строку
                      </PushButton>
                    )}
                  </section>

                  <section className={styles.evidencePreview}>
                    {!selectedSourceRow ? (
                      <>
                        <FileSearch aria-hidden="true" />
                        <strong>Structured evidence</strong>
                        <span>загрузится после выбора конкретной строки</span>
                      </>
                    ) : (
                      <>
                        <FileSearch aria-hidden="true" />
                        <strong>{selectedSourceRow.content?.title ?? `Строка ${selectedSourceRow.rowNumber}`}</strong>
                        <span>{selectedSourceRow.reason ?? 'Причина evaluator не указана'}</span>
                        <small>{selectedSourceRow.content?.description ?? 'Исходный текст недоступен'}</small>
                      </>
                    )}
                  </section>
                </div>
              )}
              {candidateRun && (
                <div className={styles.detailLinks}>
                  <PushSemanticButton
                    type="button"
                    onClick={() => navigate(`/ai-agent-testing/push-quality/${encodeURIComponent(candidateRun.runId)}?projectId=${encodeURIComponent(projectId)}`)}
                  >
                    Открыть аудит <ExternalLink aria-hidden="true" />
                  </PushSemanticButton>
                  {selectedEvaluator && (
                    <PushSemanticButton
                      type="button"
                      onClick={() => navigate(`/ai-agent-testing/push-quality/health?projectId=${encodeURIComponent(projectId)}&run=${encodeURIComponent(candidateRun.runId)}&evaluator=${encodeURIComponent(selectedEvaluator.code)}`)}
                    >
                      Detail проверки <ExternalLink aria-hidden="true" />
                    </PushSemanticButton>
                  )}
                </div>
              )}
            </section>
          </>
        )}
      </main>
    </PushQualitySectionShell>
  );
};

export default PushQualityRegressionWorkspace;
