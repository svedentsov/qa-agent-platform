import {

  useInfiniteQuery,
  useQueries,
  useQuery,
} from '@tanstack/react-query';
import {
  ArrowRight,
  ChevronLeft,
  ChevronRight,
  ExternalLink,
  Info,
  RefreshCw,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import {
  FilterField,
  FilterSelect,
} from '../../components/table-toolbar';
import { TableStatusBadge } from '../../components/table';
import { ToggleGroup } from '../../components/toggle-group';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import {
  getPushEvaluatorResultsSummary,
  getPushEvaluatorRows,
  getPushRowDetail,
  getPushScoreExplanation,
  listPushEvaluationHistory,
  listPushEvaluationProjects,
} from './api';
import {
  buildPushCoverageLossReasons,
  buildPushCoverageTrust,
  buildPushFormulaGroupRows,
  prioritizePushCoverageEvaluators,
  pushCoverageExpectedResults,
  pushCoveragePercent,
  type PushCoverageTrust,
  type PushCoverageTrustTone,
  type PushFormulaGroupState,
} from './pushCoverageDebuggerModel';
import type { PushScoreExplanationV1 } from './pushQualityAuditApiContract.generated';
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
  PushEvaluatorResultSummaryItem,
  PushEvaluatorRow,
} from './types';
import styles from './PushCoverageDebugger.module.css';

type AnalysisLevel = 'formula' | 'evaluator';
type ComparisonMode = 'current' | 'compare';
type MatrixView = 'heatmap' | 'table';

type SelectedCell = {
  evaluatorCode: string;
  rowId: string;
  rowEvaluationId: string | null;
  rowNumber: number;
  status: PushEvaluatorRow['status'];
  score: number | null;
  reason: string | null;
};

const HISTORY_SIZE = 100;
const MATRIX_EVALUATOR_LIMIT = 12;
const MATRIX_PAGE_SIZE = 40;
const SELECTED_ROWS_PAGE_SIZE = 100;

const LEVEL_OPTIONS = [
  { id: 'formula', label: 'Формула' },
  { id: 'evaluator', label: 'Проверка' },
];

const MODE_OPTIONS = [
  { id: 'current', label: 'Текущий запуск' },
  { id: 'compare', label: 'Сравнение' },
];

const MATRIX_OPTIONS = [
  { id: 'heatmap', label: 'Карта пропусков' },
  { id: 'table', label: 'Таблица' },
];

const terminalRun = (run: PushEvaluationHistoryItem): boolean => (
  run.status === 'COMPLETED' || run.status === 'FAILED'
);

const runOccurredAt = (run: PushEvaluationHistoryItem): string => (
  run.completedAt ?? run.updatedAt ?? run.createdAt
);

const finite = (value: number | null | undefined): value is number => (
  typeof value === 'number' && Number.isFinite(value)
);

const formatNumber = (
  value: number | null | undefined,
  maximumFractionDigits = 1,
): string => finite(value)
  ? new Intl.NumberFormat('ru-RU', { maximumFractionDigits }).format(value)
  : '—';

const formatInteger = (value: number | null | undefined): string => (
  finite(value) ? new Intl.NumberFormat('ru-RU').format(value) : '—'
);

const formatPercent = (value: number | null | undefined): string => {
  const percent = pushCoveragePercent(value);
  return percent === null ? '—' : `${formatNumber(percent, 1)}%`;
};

const formatDateTime = (value: string): string => new Intl.DateTimeFormat('ru-RU', {
  day: '2-digit',
  month: 'short',
  year: 'numeric',
  hour: '2-digit',
  minute: '2-digit',
}).format(new Date(value));

const formatRun = (run: PushEvaluationHistoryItem): string => (
  `${formatDateTime(runOccurredAt(run))} · ${run.sourceFilename ?? run.runId.slice(0, 8)}`
);

const formatDelta = (
  current: number | null | undefined,
  baseline: number | null | undefined,
  scale = 1,
): string | null => {
  if (!finite(current) || !finite(baseline)) return null;
  const delta = (current - baseline) * scale;
  if (Math.abs(delta) < 0.005) return '0';
  return `${delta > 0 ? '+' : '−'}${formatNumber(Math.abs(delta), 1)}`;
};

const scoreExplanation = (value: unknown): PushScoreExplanationV1 | null => (
  value && typeof value === 'object' && 'numericScore' in value
    ? value as PushScoreExplanationV1
    : null
);

const statusLabel = (status: PushEvaluatorRow['status']): string => ({
  COMPLETED: 'Завершено',
  ABSTAINED: 'Воздержалась',
  SKIPPED: 'Пропущено',
  UNAVAILABLE: 'Недоступно',
  FAILED: 'Ошибка',
  NOT_CALCULATED: 'Не рассчитано',
}[status]);

const statusTone = (
  status: PushEvaluatorRow['status'],
): PushCoverageTrustTone | 'neutral' | 'informative' => ({
  COMPLETED: 'success',
  ABSTAINED: 'informative',
  SKIPPED: 'warning',
  UNAVAILABLE: 'neutral',
  FAILED: 'danger',
  NOT_CALCULATED: 'neutral',
}[status] as PushCoverageTrustTone | 'neutral' | 'informative');

const groupStateLabel = (state: PushFormulaGroupState): string => ({
  AVAILABLE: 'Доступно',
  PARTIAL: 'Частично',
  'N/A': 'Не применимо',
  EMPTY: 'Пусто',
}[state]);

const groupStateTone = (
  state: PushFormulaGroupState,
): PushCoverageTrustTone | 'neutral' => ({
  AVAILABLE: 'success',
  PARTIAL: 'warning',
  'N/A': 'neutral',
  EMPTY: 'neutral',
}[state] as PushCoverageTrustTone | 'neutral');

const evaluatorSummaryStatusLabel = (
  item: PushEvaluatorResultSummaryItem | null,
): string => {
  if (!item) return 'Нет данных';
  return {
    COMPLETED: 'Завершено',
    PARTIAL: 'Частично',
    NOT_CALCULATED: 'Не рассчитано',
  }[item.status];
};

const evaluatorSummaryStatusTone = (
  item: PushEvaluatorResultSummaryItem | null,
): PushCoverageTrustTone | 'neutral' => {
  if (!item) return 'neutral';
  if (item.status === 'COMPLETED') return 'success';
  if (item.status === 'PARTIAL') return 'warning';
  return 'neutral';
};

const FlowNode = ({
  label,
  value,
  note,
  tone = 'neutral',
  delta,
}: {
  label: string;
  value: string;
  note?: string;
  tone?: PushCoverageTrustTone | 'neutral' | 'informative';
  delta?: string | null;
}) => (
  <div className={styles.flowNode} data-tone={tone}>
    <span>{label}</span>
    <strong>{value}</strong>
    {(note || delta) && (
      <small>
        {note}
        {delta ? `${note ? ' · ' : ''}Δ ${delta}` : ''}
      </small>
    )}
  </div>
);

const FlowArrow = () => (
  <span className={styles.flowArrow} aria-hidden="true"><ArrowRight /></span>
);

const SurfaceHeading = ({
  title,
  description,
  actions,
}: {
  title: string;
  description?: string;
  actions?: React.ReactNode;
}) => (
  <header className={styles.surfaceHeading}>
    <div>
      <h3>{title}</h3>
      {description && <p>{description}</p>}
    </div>
    {actions && <div className={styles.surfaceActions}>{actions}</div>}
  </header>
);

const TrustSurface = ({
  trust,
  score,
}: {
  trust: PushCoverageTrust;
  score: number | null | undefined;
}) => (
  <section className={`${styles.surface} ${styles.trustSurface}`} data-tone={trust.tone}>
    <SurfaceHeading title="Сигналы доверия" />
    <div className={styles.scoreVerdict}>
      <div>
        <span>Оценка</span>
        <strong>{formatNumber(score, 2)}</strong>
      </div>
      <div>
        <PushStatusBadge tone={trust.tone}>{trust.label}</PushStatusBadge>
        <p>{trust.summary}</p>
      </div>
    </div>
    <dl className={styles.signalList}>
      {trust.signals.map(signal => (
        <div key={signal.id} data-tone={signal.tone}>
          <dt>{signal.label}</dt><dd>{signal.value}</dd>
        </div>
      ))}
      <div data-tone={trust.hardGateCount > 0 ? 'danger' : 'neutral'}>
        <dt>Блокирующие сигналы</dt><dd>{trust.hardGateCount}</dd>
      </div>
    </dl>
  </section>
);

export const PushCoverageDebuggerWorkspace: React.FC = () => {
  const { pathname, search, replace, navigate } = useRouter();
  const storedProjectId = useTestCasesStore(state => state.selectedProjectId);
  const setStoredProjectId = useTestCasesStore(state => state.setSelectedProjectId);
  const initialParameters = useMemo(() => new URLSearchParams(search), [search]);
  const requestedProjectId = initialParameters.get('projectId') ?? '';
  const [projectId, setProjectId] = useState(requestedProjectId || storedProjectId || '');
  const [selectedRunId, setSelectedRunId] = useState<string | null>(
    initialParameters.get('runId'),
  );
  const [baselineRunId, setBaselineRunId] = useState<string | null>(
    initialParameters.get('baselineId'),
  );
  const [analysisLevel, setAnalysisLevel] = useState<AnalysisLevel>(
    initialParameters.get('level') === 'formula' ? 'formula' : 'evaluator',
  );
  const [comparisonMode, setComparisonMode] = useState<ComparisonMode>(
    initialParameters.get('mode') === 'compare' ? 'compare' : 'current',
  );
  const [matrixView, setMatrixView] = useState<MatrixView>('heatmap');
  const [matrixPage, setMatrixPage] = useState(0);
  const [selectedEvaluatorCode, setSelectedEvaluatorCode] = useState<string | null>(
    initialParameters.get('evaluator'),
  );
  const [selectedFormulaGroupId, setSelectedFormulaGroupId] = useState<string>(
    initialParameters.get('group') ?? '',
  );
  const [selectedCell, setSelectedCell] = useState<SelectedCell | null>(null);

  const replaceParameters = useCallback((updates: Record<string, string | null>) => {
    const parameters = new URLSearchParams(search);
    Object.entries(updates).forEach(([key, value]) => {
      if (value) parameters.set(key, value);
      else parameters.delete(key);
    });
    const nextSearch = parameters.toString();
    replace(`${pathname}${nextSearch ? `?${nextSearch}` : ''}`);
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
    if (next !== requestedProjectId) replaceParameters({ projectId: next });
  }, [
    projectId,
    projects.data,
    replaceParameters,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  const history = useQuery({
    queryKey: pushQualityKeys.history(projectId, 0, HISTORY_SIZE),
    queryFn: () => listPushEvaluationHistory(projectId, 0, HISTORY_SIZE),
    enabled: Boolean(projectId),
    ...pushIdentityQuery,
  });

  const runs = useMemo(() => (history.data?.items ?? [])
    .filter(terminalRun)
    .sort((left, right) => Date.parse(runOccurredAt(right)) - Date.parse(runOccurredAt(left))),
  [history.data?.items]);

  useEffect(() => {
    if (runs.length === 0) return;
    if (!selectedRunId || !runs.some(run => run.runId === selectedRunId)) {
      const nextRunId = runs[0]!.runId;
      setSelectedRunId(nextRunId);
      replaceParameters({ runId: nextRunId });
    }
  }, [replaceParameters, runs, selectedRunId]);

  const selectedRun = runs.find(run => run.runId === selectedRunId) ?? null;
  const availableBaselines = runs.filter(run => run.runId !== selectedRunId);

  useEffect(() => {
    if (comparisonMode !== 'compare' || availableBaselines.length === 0) return;
    if (!baselineRunId || !availableBaselines.some(run => run.runId === baselineRunId)) {
      const selectedIndex = runs.findIndex(run => run.runId === selectedRunId);
      const nextBaseline = runs[selectedIndex + 1] ?? availableBaselines[0];
      if (!nextBaseline) return;
      setBaselineRunId(nextBaseline.runId);
      replaceParameters({ baselineId: nextBaseline.runId });
    }
  }, [
    availableBaselines,
    baselineRunId,
    comparisonMode,
    replaceParameters,
    runs,
    selectedRunId,
  ]);

  const currentSummary = useQuery({
    queryKey: selectedRunId
      ? pushQualityKeys.evaluatorResultsSummary(selectedRunId)
      : ['push-quality-evaluator-results-summary', 'none'],
    queryFn: () => getPushEvaluatorResultsSummary(selectedRunId!),
    enabled: Boolean(selectedRunId),
    ...pushIdentityQuery,
  });
  const currentExplanation = useQuery({
    queryKey: selectedRunId
      ? pushQualityKeys.scoreExplanation(selectedRunId)
      : ['push-quality-score-explanation', 'none'],
    queryFn: () => getPushScoreExplanation(selectedRunId!),
    enabled: Boolean(selectedRunId),
    ...pushIdentityQuery,
  });
  const baselineSummary = useQuery({
    queryKey: baselineRunId
      ? pushQualityKeys.evaluatorResultsSummary(baselineRunId)
      : ['push-quality-evaluator-results-summary', 'baseline-none'],
    queryFn: () => getPushEvaluatorResultsSummary(baselineRunId!),
    enabled: comparisonMode === 'compare' && Boolean(baselineRunId),
    ...pushIdentityQuery,
  });
  const baselineExplanationQuery = useQuery({
    queryKey: baselineRunId
      ? pushQualityKeys.scoreExplanation(baselineRunId)
      : ['push-quality-score-explanation', 'baseline-none'],
    queryFn: () => getPushScoreExplanation(baselineRunId!),
    enabled: comparisonMode === 'compare' && Boolean(baselineRunId),
    ...pushIdentityQuery,
  });

  const explanation = scoreExplanation(currentExplanation.data);
  const baselineExplanation = scoreExplanation(baselineExplanationQuery.data);
  const numeric = explanation?.numericScore ?? null;
  const baselineNumeric = baselineExplanation?.numericScore ?? null;
  const formulaGroups = useMemo(
    () => buildPushFormulaGroupRows(numeric),
    [numeric],
  );
  const prioritizedEvaluators = useMemo(
    () => prioritizePushCoverageEvaluators(currentSummary.data?.items ?? []),
    [currentSummary.data?.items],
  );

  useEffect(() => {
    if (prioritizedEvaluators.length === 0) return;
    if (!selectedEvaluatorCode || !prioritizedEvaluators.some(
      item => item.evaluatorCode === selectedEvaluatorCode,
    )) {
      const next = prioritizedEvaluators[0]!.evaluatorCode;
      setSelectedEvaluatorCode(next);
      replaceParameters({ evaluator: next });
    }
  }, [prioritizedEvaluators, replaceParameters, selectedEvaluatorCode]);

  useEffect(() => {
    if (formulaGroups.length === 0) return;
    if (!selectedFormulaGroupId || !formulaGroups.some(
      group => group.groupId === selectedFormulaGroupId,
    )) {
      const next = formulaGroups[0]!.groupId;
      setSelectedFormulaGroupId(next);
      replaceParameters({ group: next });
    }
  }, [formulaGroups, replaceParameters, selectedFormulaGroupId]);

  const selectedEvaluator = currentSummary.data?.items.find(
    item => item.evaluatorCode === selectedEvaluatorCode,
  ) ?? null;
  const baselineEvaluator = baselineSummary.data?.items.find(
    item => item.evaluatorCode === selectedEvaluatorCode,
  ) ?? null;
  const selectedFormulaGroup = formulaGroups.find(
    group => group.groupId === selectedFormulaGroupId,
  ) ?? null;
  const baselineFormulaGroup = baselineNumeric?.groups.find(
    group => group.groupId === selectedFormulaGroupId,
  ) ?? null;

  const matrixEvaluators = useMemo(() => {
    const highestAttention = prioritizedEvaluators.slice(0, MATRIX_EVALUATOR_LIMIT);
    const selected = prioritizedEvaluators.find(
      item => item.evaluatorCode === selectedEvaluatorCode,
    );
    if (!selected || highestAttention.some(
      item => item.evaluatorCode === selected.evaluatorCode,
    )) return highestAttention;
    return [selected, ...highestAttention.slice(0, MATRIX_EVALUATOR_LIMIT - 1)];
  }, [prioritizedEvaluators, selectedEvaluatorCode]);
  const matrixQueries = useQueries({
    queries: matrixEvaluators.map(item => ({
      queryKey: selectedRunId
        ? pushQualityKeys.evaluatorRows(
          selectedRunId,
          item.evaluatorCode,
          matrixPage,
          MATRIX_PAGE_SIZE,
        )
        : ['push-quality-evaluator-rows', 'none', item.evaluatorCode],
      queryFn: () => getPushEvaluatorRows(
        selectedRunId!,
        item.evaluatorCode,
        matrixPage,
        MATRIX_PAGE_SIZE,
      ),
      enabled: Boolean(selectedRunId),
      ...pushIdentityQuery,
    })),
  });

  const selectedRows = useInfiniteQuery({
    queryKey: selectedRunId && selectedEvaluatorCode
      ? [
        ...pushQualityKeys.evaluatorRowsRoot(selectedRunId),
        selectedEvaluatorCode,
        'coverage-debugger',
        SELECTED_ROWS_PAGE_SIZE,
      ]
      : ['push-quality-evaluator-rows', 'none', 'selected'],
    queryFn: ({ pageParam }) => getPushEvaluatorRows(
      selectedRunId!,
      selectedEvaluatorCode!,
      pageParam,
      SELECTED_ROWS_PAGE_SIZE,
    ),
    initialPageParam: 0,
    getNextPageParam: lastPage => (
      lastPage.page + 1 < lastPage.totalPages ? lastPage.page + 1 : undefined
    ),
    enabled: Boolean(selectedRunId && selectedEvaluatorCode),
    ...pushIdentityQuery,
  });

  const selectedRowItems = useMemo(
    () => selectedRows.data?.pages.flatMap(page => page.items) ?? [],
    [selectedRows.data?.pages],
  );
  const selectedRowsTotal = selectedRows.data?.pages[0]?.totalItems ?? 0;

  useEffect(() => {
    const items = selectedRowItems;
    if (items.length === 0 || !selectedEvaluatorCode) {
      setSelectedCell(null);
      return;
    }
    if (
      selectedCell?.evaluatorCode === selectedEvaluatorCode
      && items.some(item => item.rowId === selectedCell.rowId)
    ) return;
    const next = items.find(item => item.status === 'FAILED')
      ?? items.find(item => item.status === 'NOT_CALCULATED')
      ?? items.find(item => item.status === 'UNAVAILABLE')
      ?? items.find(item => item.status !== 'COMPLETED')
      ?? items.find(item => finite(item.score) && item.score < 100)
      ?? items.find(item => Boolean(item.reason))
      ?? items[0]!;
    setSelectedCell({
      evaluatorCode: selectedEvaluatorCode,
      rowId: next.rowId,
      rowEvaluationId: next.rowEvaluationId,
      rowNumber: next.rowNumber,
      status: next.status,
      score: next.score,
      reason: next.reason,
    });
  }, [selectedCell, selectedEvaluatorCode, selectedRowItems]);

  const rowDetail = useQuery({
    queryKey: selectedRunId && selectedCell
      ? pushQualityKeys.row(
        selectedRunId,
        selectedCell.rowId,
        selectedCell.rowEvaluationId,
      )
      : ['push-quality-row', 'none'],
    queryFn: () => getPushRowDetail(
      selectedRunId!,
      selectedCell!.rowId,
      selectedCell!.rowEvaluationId ?? undefined,
    ),
    enabled: Boolean(selectedRunId && selectedCell),
    ...pushIdentityQuery,
  });

  const trust = useMemo(
    () => buildPushCoverageTrust(
      selectedRun,
      explanation,
      currentSummary.data ?? null,
    ),
    [currentSummary.data, explanation, selectedRun],
  );
  const lossReasons = useMemo(
    () => buildPushCoverageLossReasons(currentSummary.data ?? null),
    [currentSummary.data],
  );
  const expectedResults = pushCoverageExpectedResults(currentSummary.data ?? null);
  const baselineRun = runs.find(run => run.runId === baselineRunId) ?? null;
  const matrixRows = useMemo(() => matrixEvaluators.map((evaluator, index) => ({
    evaluator,
    rows: matrixQueries[index]?.data?.items ?? [],
    loading: matrixQueries[index]?.isPending ?? false,
    error: (matrixQueries[index]?.isError || matrixQueries[index]?.isRefetchError) ?? false,
  })), [matrixEvaluators, matrixQueries]);
  const matrixErrorRows = matrixRows.filter(entry => entry.error);
  const allMatrixRowsFailed = matrixRows.length > 0
    && matrixErrorRows.length === matrixRows.length;
  const matrixRowNumbers = useMemo(() => [...new Set(
    matrixRows.flatMap(entry => entry.rows.map(row => row.rowNumber)),
  )].sort((left, right) => left - right), [matrixRows]);
  const matrixTotalItems = Math.max(
    0,
    ...matrixQueries.map(query => query.data?.totalItems ?? 0),
  );
  const matrixTotalPages = Math.max(
    1,
    ...matrixQueries.map(query => query.data?.totalPages ?? 0),
  );
  const matrixRangeStart = matrixRowNumbers.length > 0
    ? matrixPage * MATRIX_PAGE_SIZE + 1
    : 0;
  const matrixRangeEnd = matrixRowNumbers.length > 0
    ? Math.min(matrixPage * MATRIX_PAGE_SIZE + matrixRowNumbers.length, matrixTotalItems)
    : 0;
  const affectedRows = useMemo(() => selectedRowItems
    .filter(row => (
      row.status !== 'COMPLETED'
      || Boolean(row.reason)
      || (finite(row.score) && row.score < 100)
    ))
    .sort((left, right) => (
      Number(left.status === 'COMPLETED') - Number(right.status === 'COMPLETED')
      || (left.score ?? -1) - (right.score ?? -1)
    )), [selectedRowItems]);
  const selectedStage = rowDetail.data?.semanticStages.find(
    stage => stage.evaluatorCode === selectedEvaluatorCode,
  ) ?? rowDetail.data?.semanticStages.find(stage => stage.failureReasonCode) ?? null;
  const structuredEvidence = rowDetail.data && selectedCell ? {
    row: {
      rowNumber: rowDetail.data.rowNumber,
      rowId: rowDetail.data.rowId,
      rowEvaluationId: rowDetail.data.rowEvaluationId,
      evaluationStatus: rowDetail.data.evaluationStatus,
    },
    evaluatorResult: {
      evaluatorCode: selectedEvaluatorCode,
      status: selectedCell.status,
      score: selectedCell.score,
      reason: selectedCell.reason,
    },
    stage: selectedStage ? {
      status: selectedStage.status,
      failureReasonCode: selectedStage.failureReasonCode,
      modelFingerprint: selectedStage.modelFingerprint,
      inputTokens: selectedStage.inputTokens,
      outputTokens: selectedStage.outputTokens,
      latencyMillis: selectedStage.latencyMillis,
    } : null,
    content: rowDetail.data.content,
  } : null;

  const refreshing = history.isFetching
    || currentSummary.isFetching
    || currentExplanation.isFetching
    || baselineSummary.isFetching
    || baselineExplanationQuery.isFetching
    || selectedRows.isFetching
    || matrixQueries.some(query => query.isFetching);

  const changeProject = (nextProjectId: string) => {
    setProjectId(nextProjectId);
    setStoredProjectId(nextProjectId);
    setSelectedRunId(null);
    setBaselineRunId(null);
    setSelectedEvaluatorCode(null);
    setSelectedCell(null);
    setMatrixPage(0);
    replaceParameters({
      projectId: nextProjectId,
      runId: null,
      baselineId: null,
      evaluator: null,
    });
  };

  const changeRun = (runId: string) => {
    setSelectedRunId(runId);
    setBaselineRunId(null);
    setSelectedCell(null);
    setMatrixPage(0);
    replaceParameters({ runId, baselineId: null });
  };

  const changeLevel = (value: string) => {
    const next = value === 'formula' ? 'formula' : 'evaluator';
    setAnalysisLevel(next);
    replaceParameters({ level: next });
  };

  const changeMode = (value: string) => {
    const next = value === 'compare' ? 'compare' : 'current';
    setComparisonMode(next);
    replaceParameters({ mode: next, baselineId: next === 'compare' ? baselineRunId : null });
  };

  const changeEntity = (value: string) => {
    if (analysisLevel === 'formula') {
      setSelectedFormulaGroupId(value);
      replaceParameters({ group: value });
      return;
    }
    setSelectedEvaluatorCode(value);
    setSelectedCell(null);
    setMatrixPage(0);
    replaceParameters({ evaluator: value });
  };

  const selectCell = (
    evaluator: PushEvaluatorResultSummaryItem,
    row: PushEvaluatorRow,
  ) => {
    setSelectedEvaluatorCode(evaluator.evaluatorCode);
    setSelectedCell({
      evaluatorCode: evaluator.evaluatorCode,
      rowId: row.rowId,
      rowEvaluationId: row.rowEvaluationId,
      rowNumber: row.rowNumber,
      status: row.status,
      score: row.score,
      reason: row.reason,
    });
    replaceParameters({ evaluator: evaluator.evaluatorCode });
  };

  const refresh = () => {
    void Promise.all([
      history.refetch(),
      currentSummary.refetch(),
      currentExplanation.refetch(),
      ...(comparisonMode === 'compare'
        ? [baselineSummary.refetch(), baselineExplanationQuery.refetch()]
        : []),
      selectedRows.refetch(),
      ...matrixQueries.map(query => query.refetch()),
    ]);
  };

  const rowEvidenceHref = selectedRunId && selectedCell
    ? buildPushQualityEvaluatorAnalysisRoute(
      buildPushQualityRowNextRoute({
        runId: selectedRunId,
        rowId: selectedCell.rowId,
        rowEvaluationId: selectedCell.rowEvaluationId ?? undefined,
      }),
      selectedCell.evaluatorCode,
    )
    : null;

  return (
    <PushQualitySectionShell
      activeSection="coverage"
      title="Отладчик coverage и знаменателей"
      projectId={projectId}
      onProjectChange={changeProject}
      contentClassName={styles.sectionContent}
    >
      <div className={styles.workspace} data-push-quality-scroll-container="true">
        <section className={styles.controlSurface} aria-label="Контекст анализа знаменателей">
          <div className={styles.titleRow}>
            <div className={styles.pageIntro}>
              <h2>Почему этому score можно или нельзя доверять</h2>
              <p>
                От веса формулы до конкретного результата проверки — без подмены пропусков нулями.
              </p>
            </div>
            <div className={styles.titleActions}>
              <PushStatusBadge tone={trust.tone}>{trust.label}</PushStatusBadge>
              <PushButton
                appearance="secondary"
                icon={<RefreshCw />}
                aria-label={refreshing ? 'Данные обновляются' : 'Обновить данные'}
                title={refreshing ? 'Данные обновляются' : 'Обновить данные'}
                disabled={refreshing}
                aria-busy={refreshing}
                onClick={refresh}
              />
            </div>
          </div>

          <div className={styles.controlGrid}>
            <FilterField label="Запуск">
              <FilterSelect
                aria-label="Запуск"
                value={selectedRunId ?? ''}
                onChange={event => changeRun(event.currentTarget.value)}
              >
                {runs.map(run => (
                  <option key={run.runId} value={run.runId}>{formatRun(run)}</option>
                ))}
              </FilterSelect>
            </FilterField>
            <FilterField label="Уровень анализа">
              <ToggleGroup
                options={LEVEL_OPTIONS}
                activeOption={analysisLevel}
                onChange={changeLevel}
                size="sm"
                persistState={false}
                ariaLabel="Уровень анализа"
              />
            </FilterField>
            <FilterField label={analysisLevel === 'formula' ? 'Группа формулы' : 'Проверка'}>
              <FilterSelect
                aria-label={analysisLevel === 'formula' ? 'Группа формулы' : 'Проверка'}
                value={analysisLevel === 'formula'
                  ? selectedFormulaGroupId
                  : selectedEvaluatorCode ?? ''}
                onChange={event => changeEntity(event.currentTarget.value)}
              >
                {analysisLevel === 'formula'
                  ? formulaGroups.map(group => (
                    <option key={group.groupId} value={group.groupId}>{group.label}</option>
                  ))
                  : prioritizedEvaluators.map(item => (
                    <option key={item.evaluatorCode} value={item.evaluatorCode}>
                      {item.evaluatorName} · {item.evaluatorCode}
                    </option>
                  ))}
              </FilterSelect>
            </FilterField>
            <FilterField label="Базовый запуск">
              <FilterSelect
                aria-label="Базовый запуск"
                value={baselineRunId ?? ''}
                disabled={comparisonMode !== 'compare'}
                onChange={event => {
                  setBaselineRunId(event.currentTarget.value);
                  replaceParameters({ baselineId: event.currentTarget.value });
                }}
              >
                <option value="">Нет базового запуска</option>
                {availableBaselines.map(run => (
                  <option key={run.runId} value={run.runId}>{formatRun(run)}</option>
                ))}
              </FilterSelect>
            </FilterField>
            <FilterField label="Режим">
              <ToggleGroup
                options={MODE_OPTIONS}
                activeOption={comparisonMode}
                onChange={changeMode}
                size="sm"
                persistState={false}
                ariaLabel="Режим анализа"
              />
            </FilterField>
          </div>

          <div className={styles.integrityNote}>
            <Info aria-hidden="true" />
            <span>
              Сравнение выполняется только по серверным снимкам; сегменты и версии не объединяются на клиенте.
            </span>
            {comparisonMode === 'compare' && baselineRun && (
              <strong>Базовый запуск: {formatDateTime(runOccurredAt(baselineRun))}</strong>
            )}
          </div>

          <dl className={styles.kpiStrip} aria-label="Масштаб выбранного запуска">
            <div><dt>Строки</dt><dd>{formatInteger(selectedRun?.totalRows)}</dd></div>
            <div><dt>Проверки</dt><dd>{formatInteger(currentSummary.data?.totalEvaluators)}</dd></div>
            <div><dt>Результаты</dt><dd>{formatInteger(expectedResults)}</dd></div>
            <div data-tone={trust.tone}>
              <dt>Оценка</dt>
              <dd>{formatNumber(numeric?.displayScore ?? explanation?.totalScore, 2)}</dd>
            </div>
          </dl>
        </section>

        {!projectId && projects.isPending && (
          <div className={styles.pageState}><PushSpinner label="Загружаем проекты…" /></div>
        )}
        {!projectId && projects.isError && (
          <PushFeedbackBanner intent="error" className={styles.pageState}>
            <PushFeedbackBody>Не удалось загрузить список проектов.</PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        {projectId && history.isPending && (
          <div className={styles.pageState}><PushSpinner label="Загружаем историю аудитов…" /></div>
        )}
        {projectId && history.isSuccess && runs.length === 0 && (
          <PushFeedbackBanner intent="info" className={styles.pageState}>
            <PushFeedbackBody>В проекте нет завершённых или упавших запусков для анализа.</PushFeedbackBody>
          </PushFeedbackBanner>
        )}
        {selectedRunId && (currentSummary.isPending || currentExplanation.isPending) && (
          <div className={styles.pageState}><PushSpinner label="Восстанавливаем знаменатели запуска…" /></div>
        )}
        {selectedRunId && (currentSummary.isError || currentExplanation.isError) && (
          <PushFeedbackBanner intent="error" className={styles.pageState}>
            <PushFeedbackBody>
              Не удалось загрузить формулу или evaluator summary. Пустое состояние не считается успешным.
              <PushButton appearance="transparent" onClick={refresh}>Повторить</PushButton>
            </PushFeedbackBody>
          </PushFeedbackBanner>
        )}

        {selectedRunId && currentSummary.data && explanation && (
          <div className={styles.board}>
            <aside className={styles.mobileTrust} aria-label="Краткий вердикт доверия">
              <TrustSurface
                trust={trust}
                score={numeric?.displayScore ?? explanation.totalScore}
              />
            </aside>
            <main className={styles.primaryColumn}>
              <section className={`${styles.surface} ${styles.formulaFlowSurface}`}>
                  <SurfaceHeading
                    title="Путь знаменателя — формула"
                    description="Ошибка, отсутствие результата и отсутствие расчёта остаются отдельными состояниями; они не превращаются в нулевую оценку."
                  />
                {numeric ? (
                  <div className={styles.formulaFlow}>
                    <div className={styles.flowMainLine}>
                      <FlowNode
                        label="Ожидаемый вес"
                        value={formatPercent(numeric.expectedWeight)}
                        delta={comparisonMode === 'compare'
                          ? formatDelta(numeric.expectedWeight, baselineNumeric?.expectedWeight, 100)
                          : null}
                      />
                      <FlowArrow />
                      <FlowNode
                        label="Применимый вес"
                        value={formatPercent(numeric.applicableWeight)}
                        tone="informative"
                        delta={comparisonMode === 'compare'
                          ? formatDelta(numeric.applicableWeight, baselineNumeric?.applicableWeight, 100)
                          : null}
                      />
                      <FlowArrow />
                      <FlowNode
                        label="Завершённый вес"
                        value={formatPercent(numeric.completedWeight)}
                        tone={numeric.scoreState === 'COMPLETE' ? 'success' : 'warning'}
                        delta={comparisonMode === 'compare'
                          ? formatDelta(numeric.completedWeight, baselineNumeric?.completedWeight, 100)
                          : null}
                      />
                      <FlowArrow />
                      <FlowNode
                        label="Строки с оценкой"
                        value={`${formatInteger(numeric.scoredRowCount)} / ${formatInteger(numeric.totalRowCount)}`}
                        note="строк"
                        delta={comparisonMode === 'compare'
                          ? formatDelta(numeric.scoredRowCount, baselineNumeric?.scoredRowCount)
                          : null}
                      />
                      <FlowArrow />
                      <FlowNode
                        label="Доля ошибок"
                        value={formatPercent(numeric.failedWeight)}
                        tone={numeric.failedWeight > 0 ? 'danger' : 'success'}
                        delta={comparisonMode === 'compare'
                          ? formatDelta(numeric.failedWeight, baselineNumeric?.failedWeight, 100)
                          : null}
                      />
                    </div>
                    <div className={styles.flowBranch}>
                      <span aria-hidden="true" />
                      <FlowNode
                        label="Исключено из знаменателя"
                        value={formatPercent(numeric.notApplicableWeight)}
                        note="исключено"
                        delta={comparisonMode === 'compare'
                          ? formatDelta(numeric.notApplicableWeight, baselineNumeric?.notApplicableWeight, 100)
                          : null}
                      />
                    </div>
                  </div>
                ) : (
                  <div className={styles.inlineEmpty}>У запуска нет разбивки числовой оценки.</div>
                )}
              </section>

              <div className={styles.upperGrid}>
                <section className={`${styles.surface} ${styles.formulaGroupsSurface}`}>
                  <SurfaceHeading
                    title="Группы формулы"
                    description="Вес читается слева направо: настроен → применим → завершён → потерян."
                  />
                  <div className={styles.tableScroll}>
                    <table className={styles.formulaTable}>
                      <thead>
                        <tr>
                          <th scope="col">Группа</th>
                          <th scope="col">Настроено</th>
                          <th scope="col">Эффективный вес</th>
                          <th scope="col">Применимый вес</th>
                          <th scope="col">Завершено</th>
                          <th scope="col">Ошибка</th>
                          <th scope="col">Не применимо</th>
                          <th scope="col">Строки</th>
                          <th scope="col">Состояние</th>
                        </tr>
                      </thead>
                      <tbody>
                        {formulaGroups.map(group => (
                          <tr
                            key={group.groupId}
                            data-selected={group.groupId === selectedFormulaGroupId || undefined}
                            onClick={() => {
                              setSelectedFormulaGroupId(group.groupId);
                              replaceParameters({ group: group.groupId });
                            }}
                          >
                            <th scope="row">
                              <PushSemanticButton
                                type="button"
                                onClick={() => {
                                  setAnalysisLevel('formula');
                                  setSelectedFormulaGroupId(group.groupId);
                                  replaceParameters({ level: 'formula', group: group.groupId });
                                }}
                              >
                                <span>{group.label}</span>
                                <code>{group.groupId}</code>
                              </PushSemanticButton>
                            </th>
                            <td>{formatNumber(group.configuredWeightPercent, 2)}%</td>
                            <td>{formatPercent(group.effectiveWeight)}</td>
                            <td>{formatPercent(group.applicableWeight)}</td>
                            <td>
                              <div className={styles.weightCell}>
                                <span style={{ width: `${Math.min(100, pushCoveragePercent(group.completedWeight) ?? 0)}%` }} />
                                <strong>{formatPercent(group.completedWeight)}</strong>
                              </div>
                            </td>
                            <td data-loss={group.failedWeight > 0 || undefined}>{formatPercent(group.failedWeight)}</td>
                            <td>{formatPercent(group.notApplicableWeight)}</td>
                            <td>{formatInteger(group.scoredRowCount)}</td>
                            <td>
                              <PushStatusBadge tone={groupStateTone(group.state)}>
                                {groupStateLabel(group.state)}
                              </PushStatusBadge>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                  <div className={styles.formulaCards}>
                    {formulaGroups.map(group => (
                      <PushSemanticButton
                        key={group.groupId}
                        type="button"
                        data-selected={group.groupId === selectedFormulaGroupId || undefined}
                        onClick={() => {
                          setAnalysisLevel('formula');
                          setSelectedFormulaGroupId(group.groupId);
                          replaceParameters({ level: 'formula', group: group.groupId });
                        }}
                      >
                        <span><strong>{group.label}</strong><code>{group.groupId}</code></span>
                        <span>Завершено <strong>{formatPercent(group.completedWeight)}</strong></span>
                        <span>Потеря <strong>{formatPercent(group.failedWeight)}</strong></span>
                        <PushStatusBadge tone={groupStateTone(group.state)}>
                          {groupStateLabel(group.state)}
                        </PushStatusBadge>
                      </PushSemanticButton>
                    ))}
                  </div>
                  {numeric && (
                    <dl className={styles.formulaFacts}>
                      <div>
                        <dt>Версия расчёта</dt>
                        <dd><code>{numeric.engineVersion}</code></dd>
                      </div>
                      <div>
                        <dt>Минимальный охват</dt>
                        <dd>{formatPercent(numeric.minimumCoverage)}</dd>
                      </div>
                      <div>
                        <dt>Политика пропусков</dt>
                        <dd>{numeric.missingResultPolicy === 'EXCLUDE_WITH_COVERAGE'
                          ? 'Исключить и показать coverage'
                          : 'Нет score при неполноте'}</dd>
                      </div>
                      <div>
                        <dt>Контрольная сумма формулы</dt>
                        <dd><code title={numeric.formulaDigest}>{numeric.formulaDigest}</code></dd>
                      </div>
                    </dl>
                  )}
                  {selectedFormulaGroup && comparisonMode === 'compare' && (
                    <div className={styles.selectionFootnote}>
                      {selectedFormulaGroup.label}: изменение завершённого веса{' '}
                      <strong>{formatDelta(
                        selectedFormulaGroup.completedWeight,
                        baselineFormulaGroup?.completedWeight,
                        100,
                      ) ?? 'нет сопоставимой группы'}</strong>
                    </div>
                  )}
                </section>

                <div className={styles.coverageStack}>
                  <section className={`${styles.surface} ${styles.coverageSurface}`}>
                    <SurfaceHeading
                      title="Охват проверок"
                      description={selectedEvaluator
                        ? `${selectedEvaluator.evaluatorName} · ${selectedEvaluator.evaluatorCode}`
                        : 'Выберите проверку'}
                    />
                    {selectedEvaluator ? (
                      <>
                        <div className={styles.coverageFlow}>
                          <FlowNode
                            label="Ожидаемые строки"
                            value={formatInteger(selectedEvaluator.expectedRows)}
                            delta={comparisonMode === 'compare'
                              ? formatDelta(selectedEvaluator.expectedRows, baselineEvaluator?.expectedRows)
                              : null}
                          />
                          <FlowArrow />
                          <FlowNode
                            label="Наблюдаемые строки"
                            value={formatInteger(selectedEvaluator.observedRows)}
                            tone="informative"
                            delta={comparisonMode === 'compare'
                              ? formatDelta(selectedEvaluator.observedRows, baselineEvaluator?.observedRows)
                              : null}
                          />
                          <FlowArrow />
                          <FlowNode
                            label="Строки с оценкой"
                            value={formatInteger(selectedEvaluator.scoredRows)}
                            tone={selectedEvaluator.coveragePercent >= 100 ? 'success' : 'warning'}
                            delta={comparisonMode === 'compare'
                              ? formatDelta(selectedEvaluator.scoredRows, baselineEvaluator?.scoredRows)
                              : null}
                          />
                        </div>
                        <dl className={styles.coverageBranches}>
                          <div><dt>Не применимо</dt><dd>{formatInteger(selectedEvaluator.notApplicableRows)}</dd></div>
                          <div data-tone={selectedEvaluator.failedRows > 0 ? 'danger' : 'neutral'}><dt>Ошибки</dt><dd>{formatInteger(selectedEvaluator.failedRows)}</dd></div>
                          <div data-tone={selectedEvaluator.missingRows > 0 ? 'warning' : 'neutral'}><dt>Нет результата</dt><dd>{formatInteger(selectedEvaluator.missingRows)}</dd></div>
                        </dl>
                      </>
                    ) : <div className={styles.inlineEmpty}>Нет результатов проверок.</div>}
                  </section>

                  <section className={`${styles.surface} ${styles.completenessSurface}`}>
                    <div>
                      <span>Полнота выполнения</span>
                      <strong>
                        {formatInteger(selectedRun?.completedChecks)} / {formatInteger(selectedRun?.totalChecks)}
                      </strong>
                    </div>
                    <meter
                      min="0"
                      max="100"
                      value={selectedRun?.totalChecks
                        ? (selectedRun.completedChecks / selectedRun.totalChecks) * 100
                        : 0}
                    >
                      {selectedRun?.totalChecks
                        ? (selectedRun.completedChecks / selectedRun.totalChecks) * 100
                        : 0}%
                    </meter>
                    <strong>
                      {selectedRun?.totalChecks
                        ? formatPercent(selectedRun.completedChecks / selectedRun.totalChecks)
                        : '—'}
                    </strong>
                    <PushStatusBadge tone={evaluatorSummaryStatusTone(selectedEvaluator)}>
                      {evaluatorSummaryStatusLabel(selectedEvaluator)}
                    </PushStatusBadge>
                  </section>
                </div>
              </div>

              <section className={`${styles.surface} ${styles.matrixSurface}`}>
                <SurfaceHeading
                  title="Карта пропусков"
                  description={`${matrixEvaluators.length} проверок × строки ${matrixRangeStart}–${matrixRangeEnd} из ${formatInteger(matrixTotalItems)}. Выбранная проверка всегда остаётся в матрице.`}
                  actions={(
                    <ToggleGroup
                      options={MATRIX_OPTIONS}
                      activeOption={matrixView}
                      onChange={value => setMatrixView(value === 'table' ? 'table' : 'heatmap')}
                      size="sm"
                      persistState={false}
                      ariaLabel="Представление результатов"
                    />
                  )}
                />
                <div className={styles.matrixLegend} aria-label="Легенда heatmap">
                  {([
                    ['COMPLETED', 'Завершено'],
                    ['ABSTAINED', 'Воздержалась'],
                    ['SKIPPED', 'Пропущено'],
                    ['UNAVAILABLE', 'Недоступно'],
                    ['FAILED', 'Ошибка'],
                    ['NOT_CALCULATED', 'Не рассчитано'],
                  ] as const).map(([status, label]) => (
                    <span key={status}><i data-status={status} />{label}</span>
                  ))}
                </div>
                <div className={styles.matrixPagination} aria-label="Страницы строк heatmap">
                  <span>
                    Загружена страница <strong>{matrixPage + 1}</strong> из{' '}
                    <strong>{matrixTotalPages}</strong>
                  </span>
                  <div>
                    <PushButton
                      appearance="transparent"
                      icon={<ChevronLeft />}
                      aria-label="Предыдущая страница строк"
                      title="Предыдущая страница строк"
                      disabled={matrixPage === 0 || matrixQueries.some(query => query.isFetching)}
                      onClick={() => setMatrixPage(page => Math.max(0, page - 1))}
                    />
                    <PushButton
                      appearance="transparent"
                      icon={<ChevronRight />}
                      aria-label="Следующая страница строк"
                      title="Следующая страница строк"
                      disabled={matrixPage + 1 >= matrixTotalPages || matrixQueries.some(query => query.isFetching)}
                      onClick={() => setMatrixPage(page => Math.min(matrixTotalPages - 1, page + 1))}
                    />
                  </div>
                </div>
                {matrixErrorRows.length > 0 && (
                  <PushFeedbackBanner
                    intent={allMatrixRowsFailed ? 'error' : 'warning'}
                    className={styles.inlineFeedback}
                  >
                    <PushFeedbackBody>
                      {allMatrixRowsFailed
                        ? 'Не удалось загрузить строки heatmap. Пустая матрица не означает отсутствие отклонений.'
                        : `Часть heatmap недоступна: ${matrixErrorRows.map(entry => entry.evaluator.evaluatorName).join(', ')}.`}
                      <PushButton
                        appearance="transparent"
                        onClick={() => void Promise.all(matrixQueries
                          .filter(query => query.isError || query.isRefetchError)
                          .map(query => query.refetch()))}
                      >
                        Повторить
                      </PushButton>
                    </PushFeedbackBody>
                  </PushFeedbackBanner>
                )}

                {allMatrixRowsFailed ? null : matrixQueries.some(query => query.isPending) && matrixRowNumbers.length === 0 ? (
                  <div className={styles.matrixLoading}><PushSpinner label="Собираем матрицу результатов…" /></div>
                ) : matrixView === 'heatmap' ? (
                  <div className={styles.heatmapScroll}>
                    <div
                      className={styles.heatmap}
                      style={{ '--matrix-columns': matrixRowNumbers.length } as React.CSSProperties}
                    >
                      <div className={styles.heatmapCorner}>Проверка \ строка</div>
                      <div className={styles.rowNumberStrip}>
                        {matrixRowNumbers.map(rowNumber => <span key={rowNumber}>{rowNumber}</span>)}
                      </div>
                      {matrixRows.map(({ evaluator, rows: evaluatorRows, loading, error }) => (
                        <React.Fragment key={evaluator.evaluatorCode}>
                          <PushSemanticButton
                            type="button"
                            className={styles.evaluatorLabel}
                            data-selected={evaluator.evaluatorCode === selectedEvaluatorCode || undefined}
                            onClick={() => {
                              setSelectedEvaluatorCode(evaluator.evaluatorCode);
                              setSelectedCell(null);
                              replaceParameters({ evaluator: evaluator.evaluatorCode });
                            }}
                            title={`${evaluator.evaluatorName} · ${evaluator.evaluatorCode}`}
                          >
                            <span>{evaluator.evaluatorName}</span>
                            <code>{evaluator.evaluatorCode}</code>
                          </PushSemanticButton>
                          <div className={styles.heatmapRow}>
                            {matrixRowNumbers.map((rowNumber) => {
                              const row = evaluatorRows.find(item => item.rowNumber === rowNumber);
                              if (!row) {
                                return (
                                  <span
                                    key={rowNumber}
                                    className={styles.matrixCellMissing}
                                    title={loading
                                      ? 'Загрузка результата'
                                      : error
                                        ? 'Результат не загружен'
                                        : 'Строка отсутствует в ответе API'}
                                  />
                                );
                              }
                              const selected = selectedCell?.evaluatorCode === evaluator.evaluatorCode
                                && selectedCell.rowId === row.rowId;
                              return (
                                <PushSemanticButton
                                  key={row.rowId}
                                  type="button"
                                  className={styles.matrixCell}
                                  data-status={row.status}
                                  aria-pressed={selected}
                                  aria-label={`${evaluator.evaluatorName}, строка ${row.rowNumber}: ${statusLabel(row.status)}${finite(row.score) ? `, score ${formatNumber(row.score)}` : ''}`}
                                  title={`Строка ${row.rowNumber} · ${statusLabel(row.status)}${row.reason ? ` · ${row.reason}` : ''}`}
                                  onClick={() => selectCell(evaluator, row)}
                                />
                              );
                            })}
                          </div>
                        </React.Fragment>
                      ))}
                    </div>
                  </div>
                ) : (
                  <div className={styles.matrixTableScroll}>
                    <table className={styles.matrixTable}>
                      <thead><tr><th>{PUSH_QUALITY_COLUMN_LABELS.evaluatorName}</th><th>Охват</th><th>С оценкой</th><th>Не применимо</th><th>Ошибки</th><th>Нет результата</th><th>Статус</th></tr></thead>
                      <tbody>
                        {matrixEvaluators.map(item => (
                          <tr key={item.evaluatorCode} data-selected={item.evaluatorCode === selectedEvaluatorCode || undefined}>
                            <th scope="row">
                              <PushSemanticButton type="button" onClick={() => {
                                setSelectedEvaluatorCode(item.evaluatorCode);
                                setSelectedCell(null);
                                replaceParameters({ evaluator: item.evaluatorCode });
                              }}>
                                <span>{item.evaluatorName}</span><code>{item.evaluatorCode}</code>
                              </PushSemanticButton>
                            </th>
                            <td>{formatNumber(item.coveragePercent)}%</td>
                            <td>{formatInteger(item.scoredRows)} / {formatInteger(item.expectedRows)}</td>
                            <td>{formatInteger(item.notApplicableRows)}</td>
                            <td>{formatInteger(item.failedRows)}</td>
                            <td>{formatInteger(item.missingRows)}</td>
                            <td>
                              <TableStatusBadge
                                tone={evaluatorSummaryStatusTone(item)}
                                data-status={item.status}
                                title={evaluatorSummaryStatusLabel(item)}
                              >
                                {evaluatorSummaryStatusLabel(item)}
                              </TableStatusBadge>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </section>

              <div className={styles.evidenceGrid}>
                <section
                  id="coverage-affected-rows"
                  className={`${styles.surface} ${styles.affectedSurface}`}
                >
                  <SurfaceHeading
                    title="Затронутые строки"
                    description={selectedEvaluator
                      ? `${selectedEvaluator.evaluatorName}: отклонения и результаты ниже 100`
                      : 'Выберите проверку'}
                  />
                  {selectedRows.isError && selectedRowItems.length === 0 ? (
                    <PushFeedbackBanner intent="error" className={styles.inlineFeedback}>
                      <PushFeedbackBody>
                        Не удалось загрузить строки выбранной проверки. Это не означает отсутствие отклонений.
                        <PushButton
                          appearance="transparent"
                          onClick={() => void selectedRows.refetch()}
                        >
                          Повторить
                        </PushButton>
                      </PushFeedbackBody>
                    </PushFeedbackBanner>
                  ) : selectedRows.isPending ? (
                    <div className={styles.inlineEmpty}><PushSpinner label="Загружаем строки…" /></div>
                  ) : affectedRows.length === 0 ? (
                    <div className={styles.inlineEmpty}>У выбранной проверки нет отклонений.</div>
                  ) : (
                    <div className={styles.affectedList}>
                      {affectedRows.map(row => (
                        <PushSemanticButton
                          key={row.rowId}
                          type="button"
                          data-selected={row.rowId === selectedCell?.rowId || undefined}
                          onClick={() => selectedEvaluator && selectCell(selectedEvaluator, row)}
                        >
                          <strong>#{row.rowNumber}</strong>
                          <PushStatusBadge tone={statusTone(row.status)}>{statusLabel(row.status)}</PushStatusBadge>
                          <span>{row.reason ?? (finite(row.score) ? `Оценка ${formatNumber(row.score)}` : 'Код причины не указан')}</span>
                          <code>{row.rowId.slice(0, 8)}</code>
                        </PushSemanticButton>
                      ))}
                    </div>
                  )}
                  {selectedRows.data && (
                    <div className={styles.affectedPagination}>
                      <span>
                        Загружено {formatInteger(selectedRowItems.length)} из{' '}
                        {formatInteger(selectedRowsTotal)} строк; отклонений — {formatInteger(affectedRows.length)}.
                      </span>
                      {selectedRows.hasNextPage && (
                        <PushButton
                          appearance="transparent"
                          disabled={selectedRows.isFetchingNextPage}
                          onClick={() => void selectedRows.fetchNextPage()}
                        >
                          {selectedRows.isFetchingNextPage ? 'Загружаем…' : 'Загрузить ещё'}
                        </PushButton>
                      )}
                    </div>
                  )}
                  {selectedRows.isFetchNextPageError && (
                    <PushFeedbackBanner intent="warning" className={styles.inlineFeedback}>
                      <PushFeedbackBody>
                        Следующая страница не загрузилась; показанные строки остаются неполной выборкой.
                        <PushButton
                          appearance="transparent"
                          onClick={() => void selectedRows.fetchNextPage()}
                        >
                          Повторить
                        </PushButton>
                      </PushFeedbackBody>
                    </PushFeedbackBanner>
                  )}
                </section>

                <section className={`${styles.surface} ${styles.evidenceSurface}`}>
                  <SurfaceHeading
                    title="Структурированные доказательства"
                    description="Деталь запрашивается только для выбранной строки."
                    actions={rowEvidenceHref ? (
                      <PushButton
                        appearance="transparent"
                        icon={<ExternalLink />}
                        onClick={() => navigate(rowEvidenceHref)}
                      >
                        Открыть аудит
                      </PushButton>
                    ) : undefined}
                  />
                  {rowDetail.isPending ? (
                    <div className={styles.inlineEmpty}><PushSpinner label="Загружаем доказательства…" /></div>
                  ) : rowDetail.isError ? (
                    <div className={styles.inlineEmpty} role="alert">Не удалось загрузить деталь строки.</div>
                  ) : structuredEvidence ? (
                    <pre className={styles.evidenceCode}>{JSON.stringify(structuredEvidence, null, 2)}</pre>
                  ) : (
                    <div className={styles.inlineEmpty}>Выберите ячейку heatmap.</div>
                  )}
                </section>
              </div>
            </main>

            <aside className={styles.rightRail} aria-label="Сигналы доверия">
              <TrustSurface
                trust={trust}
                score={numeric?.displayScore ?? explanation.totalScore}
              />

              <section className={`${styles.surface} ${styles.lossSurface}`}>
                <SurfaceHeading
                  title="Потеря знаменателя"
                  description="Агрегировано по всем проверкам выбранного запуска."
                />
                <div className={styles.lossList}>
                  {lossReasons.map(reason => (
                    <div key={reason.id} data-active={reason.count > 0 || undefined}>
                      <div>
                        <strong>{reason.label}</strong>
                        <span>{formatInteger(reason.count)} / {formatInteger(reason.denominator)}</span>
                      </div>
                      <code>{reason.reasonCode}</code>
                      <p>{reason.explanation}</p>
                    </div>
                  ))}
                </div>
              </section>

              <section className={`${styles.surface} ${styles.contextSurface}`}>
                <SurfaceHeading title="Контекст выбора" />
                <dl>
                  <div><dt>Источник</dt><dd>{selectedCell ? 'Проверка × строка' : 'Формула'}</dd></div>
                  <div><dt>Группа формулы</dt><dd>{selectedFormulaGroup?.label ?? '—'}</dd></div>
                  <div><dt>Проверка</dt><dd><code>{selectedEvaluatorCode ?? '—'}</code></dd></div>
                  <div><dt>Строка</dt><dd>{selectedCell ? `#${selectedCell.rowNumber}` : '—'}</dd></div>
                  <div><dt>Состояние</dt><dd>{selectedCell ? statusLabel(selectedCell.status) : '—'}</dd></div>
                  <div><dt>Причина</dt><dd><code>{selectedCell?.reason ?? '—'}</code></dd></div>
                </dl>
              </section>
            </aside>
          </div>
        )}

        <footer className={styles.methodNote}>
          <Info aria-hidden="true" />
          <span>
            Оценка 100 при охвате 50% всё ещё может быть неполной. Статус «не применимо» исключается из знаменателя;
            ошибка, отсутствие результата и отсутствие расчёта — состояния, а не нули.
          </span>
          <time dateTime={new Date().toISOString()}>
            Данные экрана обновляются только по явному действию или смене запуска.
          </time>
        </footer>
      </div>
    </PushQualitySectionShell>
  );
};

export default PushCoverageDebuggerWorkspace;
