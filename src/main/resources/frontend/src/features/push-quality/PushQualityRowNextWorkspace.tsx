import {
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import { useQuery } from '@tanstack/react-query';
import { Columns3 } from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { Button } from '../../components/elements';
import {
  type ColumnDef,
  DataTable,
  type SortState,
  TableColumnSettings,
  useTableSettings,
} from '../../components/table';
import {
  DataTableToolbar,
  TableToolbarButton,
} from '../../components/table-toolbar';
import { Tabs } from '../../components/Tabs';
import { useRouter } from '../../hooks/useRouter';
import {
  getPushEvaluationStatus,
  getPushRowDetail,
} from './api';
import { listGlobalPushEvaluators } from './pushGlobalEvaluatorApi';
import { pushMachineValueLabel } from './pushQualityLabels';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import {
  countV2EvaluatorCategories,
  formatV2Date,
  matchV2EvaluatorStages,
  parseV2EvaluatorResultsWithDiagnostics,
  sortV2EvaluatorResults,
  V2_EVALUATOR_CATEGORY_LABELS,
  v2EvaluatorCategory,
  v2EvaluatorKey,
  v2EvaluatorNeedsAttention,
  v2EvaluatorOutcomeLabel,
  v2EvaluatorScore,
  v2EvaluatorStatusLabel,
  v2EvaluatorSummary,
  v2VerdictPresentation,
  type V2EvaluatorCategory,
  type V2EvaluatorResult,
} from './pushQualityRowV2Presentation';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import styles from './PushQualityRowNextPage.module.css';

type Props = {
  runId: string;
  rowId: string;
  rowEvaluationId?: string;
};

type MatrixFilter = 'all' | 'attention' | V2EvaluatorCategory;

const NEXT_SURFACE_CONTRACT = `
THESIS: Evidence Matrix connects one push message, 51 evaluator results, and the final verdict; it refuses the classic long undifferentiated result stream.
OWN-WORLD: Existing Fluent legacy shell, white and quiet-gray surfaces, graphite text, 8px density, hairline data rows, semantic red/amber/green only for status.
STORY: A tester reads the source, searches and filters grouped evidence, selects a check, and verifies the exact basis without losing the verdict.
FIRST VIEWPORT: Two-column workspace with independently scrolling matrix, pinned bottom evidence, and a right decision rail containing the quality score and source message.
FORM: Evidence Matrix, ranked sixth and assigned by seed 9f76820e; signature interaction is synchronized row selection and evidence inspection.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

const FILTERS: Array<{ id: MatrixFilter; label: string }> = [
  { id: 'all', label: 'Все' },
  { id: 'attention', label: 'Требуют внимания' },
  { id: 'scored', label: 'С оценкой' },
  { id: 'violation', label: 'Нарушения' },
  { id: 'review', label: 'Ручная проверка' },
  { id: 'abstain', label: 'Без решения' },
  { id: 'compliant', label: 'Соответствуют' },
];

const errorText = (error: unknown): string => (
  error instanceof Error && error.message
    ? error.message
    : 'Не удалось загрузить данные строки аудита.'
);

const matchesFilter = (
  result: V2EvaluatorResult,
  filter: MatrixFilter,
): boolean => {
  if (filter === 'all') return true;
  if (filter === 'attention') return matrixNeedsAttention(result);
  return v2EvaluatorCategory(result) === filter;
};

const matrixNeedsAttention = (result: V2EvaluatorResult): boolean => (
  v2EvaluatorNeedsAttention(result)
  || result.resultSchemaVersion === 'push-evaluator-result-envelope-v2'
    && result.status === 'COMPLETED'
    && result.effectiveFormulaWeight !== null
    && result.weightedFormulaContribution !== null
    && result.weightedFormulaContribution + Number.EPSILON
      < result.effectiveFormulaWeight
);

const percentText = (value: number | null): string => (
  value === null
    ? '—'
    : `${(value * 100).toLocaleString('ru-RU', { maximumFractionDigits: 2 })}%`
);

const platformLabel = (value: string): string => ({
  ANDROID: 'Android',
  IOS: 'iOS',
}[value.toUpperCase()] ?? pushMachineValueLabel(value));

const filterCount = (
  filter: MatrixFilter,
  counts: ReturnType<typeof countV2EvaluatorCategories>,
): number => {
  if (filter === 'all') return counts.total;
  if (filter === 'attention') return counts.attention;
  return counts[filter];
};

const EVIDENCE_PANE_DEFAULT_HEIGHT = 248;
const EVIDENCE_PANE_MIN_HEIGHT = 176;
const MATRIX_PANE_MIN_HEIGHT = 280;
const EVIDENCE_RESIZE_HANDLE_HEIGHT = 10;
const EVIDENCE_PANE_KEYBOARD_STEP = 24;
const EVIDENCE_PANE_INITIAL_MAX_HEIGHT = 640;
const EVIDENCE_PANE_STORAGE_KEY = 'push-quality-row-evidence-height-v1';
const DECISION_RAIL_DEFAULT_WIDTH = 304;
const DECISION_RAIL_MIN_WIDTH = 260;
const MATRIX_MAIN_MIN_WIDTH = 520;
const DECISION_RAIL_RESIZE_HANDLE_WIDTH = 10;
const DECISION_RAIL_KEYBOARD_STEP = 24;
const DECISION_RAIL_INITIAL_MAX_WIDTH = 520;
const DECISION_RAIL_STORAGE_KEY = 'push-quality-row-decision-rail-width-v1';

const clampEvidencePaneHeight = (height: number, maximumHeight: number): number => (
  Math.min(
    Math.max(EVIDENCE_PANE_MIN_HEIGHT, maximumHeight),
    Math.max(EVIDENCE_PANE_MIN_HEIGHT, Math.round(height)),
  )
);

const storedEvidencePaneHeight = (): number => {
  if (typeof window === 'undefined') return EVIDENCE_PANE_DEFAULT_HEIGHT;
  const stored = Number.parseInt(
    window.localStorage.getItem(EVIDENCE_PANE_STORAGE_KEY) ?? '',
    10,
  );
  return Number.isFinite(stored) && stored >= EVIDENCE_PANE_MIN_HEIGHT
    ? stored
    : EVIDENCE_PANE_DEFAULT_HEIGHT;
};

const clampDecisionRailWidth = (width: number, maximumWidth: number): number => (
  Math.min(
    Math.max(DECISION_RAIL_MIN_WIDTH, maximumWidth),
    Math.max(DECISION_RAIL_MIN_WIDTH, Math.round(width)),
  )
);

const storedDecisionRailWidth = (): number => {
  if (typeof window === 'undefined') return DECISION_RAIL_DEFAULT_WIDTH;
  const stored = Number.parseInt(
    window.localStorage.getItem(DECISION_RAIL_STORAGE_KEY) ?? '',
    10,
  );
  return Number.isFinite(stored) && stored >= DECISION_RAIL_MIN_WIDTH
    ? stored
    : DECISION_RAIL_DEFAULT_WIDTH;
};

export const PushQualityRowNextWorkspace: React.FC<Props> = ({
  runId,
  rowId,
  rowEvaluationId,
}) => {
  const { navigate } = useRouter();
  const [filter, setFilter] = useState<MatrixFilter>('attention');
  const [groupingEnabled, setGroupingEnabled] = useState(true);
  const [matrixSort, setMatrixSort] = useState<SortState>({
    field: '',
    desc: false,
  });
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const [evidencePaneHeight, setEvidencePaneHeight] = useState(storedEvidencePaneHeight);
  const [evidencePaneMaximumHeight, setEvidencePaneMaximumHeight] = useState(
    EVIDENCE_PANE_INITIAL_MAX_HEIGHT,
  );
  const displayedEvidencePaneHeight = clampEvidencePaneHeight(
    evidencePaneHeight,
    evidencePaneMaximumHeight,
  );
  const [decisionRailWidth, setDecisionRailWidth] = useState(storedDecisionRailWidth);
  const [decisionRailMaximumWidth, setDecisionRailMaximumWidth] = useState(
    DECISION_RAIL_INITIAL_MAX_WIDTH,
  );
  const displayedDecisionRailWidth = clampDecisionRailWidth(
    decisionRailWidth,
    decisionRailMaximumWidth,
  );
  const matrixLayoutRef = useRef<HTMLDivElement>(null);
  const mainPaneRef = useRef<HTMLElement>(null);
  const evidenceResizeSessionRef = useRef<{
    pointerId: number;
    startY: number;
    startHeight: number;
    maximumHeight: number;
  } | null>(null);
  const decisionRailResizeSessionRef = useRef<{
    pointerId: number;
    startX: number;
    startWidth: number;
    maximumWidth: number;
  } | null>(null);

  useEffect(() => {
    const existing = [...document.body.childNodes].find(
      node => node.nodeType === Node.COMMENT_NODE
        && node.nodeValue?.includes('seed 9f76820e'),
    );
    if (existing) return undefined;
    const contract = document.createComment(`\n${NEXT_SURFACE_CONTRACT}\n`);
    document.body.insertBefore(contract, document.body.firstChild);
    return () => contract.remove();
  }, []);

  const detailQuery = useQuery({
    queryKey: pushQualityKeys.row(runId, rowId, rowEvaluationId),
    queryFn: () => getPushRowDetail(runId, rowId, rowEvaluationId),
    retry: false,
    refetchInterval: (query) => {
      if (query.state.status !== 'success') return false;
      const status = query.state.data?.evaluationStatus;
      return status && ['COMPLETED', 'FAILED', 'CANCELLED'].includes(status)
        ? false
        : 2000;
    },
    ...pushIdentityQuery,
  });
  const detail = detailQuery.data;

  const measureEvidencePaneMaximumHeight = useCallback(() => {
    const measuredHeight = mainPaneRef.current?.getBoundingClientRect().height ?? 0;
    return measuredHeight > 0
      ? Math.max(
          EVIDENCE_PANE_MIN_HEIGHT,
          Math.floor(
            measuredHeight - MATRIX_PANE_MIN_HEIGHT - EVIDENCE_RESIZE_HANDLE_HEIGHT,
          ),
        )
      : evidencePaneMaximumHeight;
  }, [evidencePaneMaximumHeight]);

  useEffect(() => {
    const pane = mainPaneRef.current;
    if (!pane) return undefined;

    const updateBounds = () => {
      const measuredHeight = pane.getBoundingClientRect().height;
      if (measuredHeight <= 0) return;
      const maximumHeight = Math.max(
        EVIDENCE_PANE_MIN_HEIGHT,
        Math.floor(
          measuredHeight - MATRIX_PANE_MIN_HEIGHT - EVIDENCE_RESIZE_HANDLE_HEIGHT,
        ),
      );
      setEvidencePaneMaximumHeight(maximumHeight);
    };

    updateBounds();
    const resizeObserver = typeof ResizeObserver === 'function'
      ? new ResizeObserver(updateBounds)
      : null;
    resizeObserver?.observe(pane);
    window.addEventListener('resize', updateBounds);

    return () => {
      resizeObserver?.disconnect();
      window.removeEventListener('resize', updateBounds);
    };
  }, [detail]);

  const measureDecisionRailMaximumWidth = useCallback(() => {
    const measuredWidth = matrixLayoutRef.current?.getBoundingClientRect().width ?? 0;
    return measuredWidth > 0
      ? Math.max(
          DECISION_RAIL_MIN_WIDTH,
          Math.floor(
            measuredWidth - MATRIX_MAIN_MIN_WIDTH - DECISION_RAIL_RESIZE_HANDLE_WIDTH,
          ),
        )
      : decisionRailMaximumWidth;
  }, [decisionRailMaximumWidth]);

  useEffect(() => {
    const layout = matrixLayoutRef.current;
    if (!layout) return undefined;

    const updateBounds = () => {
      const measuredWidth = layout.getBoundingClientRect().width;
      if (measuredWidth <= 0) return;
      setDecisionRailMaximumWidth(Math.max(
        DECISION_RAIL_MIN_WIDTH,
        Math.floor(
          measuredWidth - MATRIX_MAIN_MIN_WIDTH - DECISION_RAIL_RESIZE_HANDLE_WIDTH,
        ),
      ));
    };

    updateBounds();
    const resizeObserver = typeof ResizeObserver === 'function'
      ? new ResizeObserver(updateBounds)
      : null;
    resizeObserver?.observe(layout);
    window.addEventListener('resize', updateBounds);

    return () => {
      resizeObserver?.disconnect();
      window.removeEventListener('resize', updateBounds);
    };
  }, [detail]);

  useEffect(() => {
    window.localStorage.setItem(
      EVIDENCE_PANE_STORAGE_KEY,
      String(evidencePaneHeight),
    );
  }, [evidencePaneHeight]);

  useEffect(() => {
    window.localStorage.setItem(
      DECISION_RAIL_STORAGE_KEY,
      String(decisionRailWidth),
    );
  }, [decisionRailWidth]);

  useEffect(() => () => {
    document.documentElement.classList.remove('push-row-evidence-resizing');
    document.documentElement.classList.remove('push-row-decision-rail-resizing');
  }, []);
  const runStatusQuery = useQuery({
    queryKey: pushQualityKeys.run(detail?.runId),
    queryFn: () => getPushEvaluationStatus(detail?.runId ?? ''),
    enabled: Boolean(detail),
    retry: false,
    ...pushIdentityQuery,
  });
  const evaluatorCatalogQuery = useQuery({
    queryKey: ['push-evaluator-template-catalog'],
    queryFn: listGlobalPushEvaluators,
    enabled: Boolean(detail),
    retry: false,
    ...pushIdentityQuery,
  });

  const parsed = useMemo(
    () => parseV2EvaluatorResultsWithDiagnostics(detail?.displayMetrics),
    [detail?.displayMetrics],
  );
  const results = useMemo(
    () => sortV2EvaluatorResults(parsed.results),
    [parsed.results],
  );
  const evaluatorLabels = useMemo(() => new Map(
    (evaluatorCatalogQuery.data?.evaluators ?? []).map(evaluator => [
      evaluator.evaluatorCode,
      evaluator.label,
    ]),
  ), [evaluatorCatalogQuery.data?.evaluators]);
  const counts = useMemo(() => ({
    ...countV2EvaluatorCategories(results),
    attention: results.filter(matrixNeedsAttention).length,
  }), [results]);
  const visibleResults = useMemo(() => {
    return results.filter(result => matchesFilter(result, filter));
  }, [filter, results]);
  const matrixTableData = useMemo(
    () => groupingEnabled
      ? [...visibleResults].sort((left, right) => (
        (left.familyCode || 'OTHER').localeCompare(
          right.familyCode || 'OTHER',
          'en',
        )
      ))
      : visibleResults,
    [groupingEnabled, visibleResults],
  );
  const matrixFilterTabs = useMemo(
    () => FILTERS.map(item => ({
      id: item.id,
      label: item.label,
      count: filterCount(item.id, counts),
    })),
    [counts],
  );
  const stageCountByEvaluatorKey = useMemo(() => new Map(
    results.map(result => [
      v2EvaluatorKey(result),
      matchV2EvaluatorStages(result, detail?.semanticStages ?? []).length,
    ]),
  ), [detail?.semanticStages, results]);

  useEffect(() => {
    if (selectedKey && results.some(result => v2EvaluatorKey(result) === selectedKey)) {
      return;
    }
    const initial = results.find(matrixNeedsAttention) ?? results[0];
    setSelectedKey(initial ? v2EvaluatorKey(initial) : null);
  }, [results, selectedKey]);

  const selectedResult = results.find(
    result => v2EvaluatorKey(result) === selectedKey,
  ) ?? null;
  const selectedStages = selectedResult && detail
    ? matchV2EvaluatorStages(selectedResult, detail.semanticStages)
    : [];
  const verdict = detail ? v2VerdictPresentation(detail) : null;

  const selectEvidence = useCallback((key: string) => {
    setSelectedKey(key);
  }, []);

  const resetEvidencePaneHeight = useCallback(() => {
    const maximumHeight = measureEvidencePaneMaximumHeight();
    setEvidencePaneMaximumHeight(maximumHeight);
    setEvidencePaneHeight(clampEvidencePaneHeight(
      EVIDENCE_PANE_DEFAULT_HEIGHT,
      maximumHeight,
    ));
  }, [measureEvidencePaneMaximumHeight]);

  const finishEvidenceResize = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
    cancelled: boolean,
  ) => {
    const session = evidenceResizeSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    evidenceResizeSessionRef.current = null;
    if (event.currentTarget.hasPointerCapture?.(event.pointerId)) {
      event.currentTarget.releasePointerCapture?.(event.pointerId);
    }
    if (cancelled) setEvidencePaneHeight(session.startHeight);
    document.documentElement.classList.remove('push-row-evidence-resizing');
  }, []);

  const handleEvidenceResizePointerDown = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
  ) => {
    if (event.button !== 0 && event.button !== undefined) return;
    if (event.detail >= 2) {
      event.preventDefault();
      resetEvidencePaneHeight();
      return;
    }

    event.preventDefault();
    const maximumHeight = measureEvidencePaneMaximumHeight();
    const startHeight = clampEvidencePaneHeight(
      displayedEvidencePaneHeight,
      maximumHeight,
    );
    evidenceResizeSessionRef.current = {
      pointerId: event.pointerId,
      startY: event.clientY,
      startHeight,
      maximumHeight,
    };
    setEvidencePaneMaximumHeight(maximumHeight);
    setEvidencePaneHeight(startHeight);
    document.documentElement.classList.add('push-row-evidence-resizing');
    event.currentTarget.setPointerCapture?.(event.pointerId);
  }, [
    displayedEvidencePaneHeight,
    measureEvidencePaneMaximumHeight,
    resetEvidencePaneHeight,
  ]);

  const handleEvidenceResizePointerMove = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
  ) => {
    const session = evidenceResizeSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    if (event.buttons === 0) {
      finishEvidenceResize(event, false);
      return;
    }
    const nextHeight = clampEvidencePaneHeight(
      session.startHeight + session.startY - event.clientY,
      session.maximumHeight,
    );
    setEvidencePaneHeight(nextHeight);
  }, [finishEvidenceResize]);

  const handleEvidenceResizeKeyDown = useCallback((
    event: React.KeyboardEvent<HTMLDivElement>,
  ) => {
    if (!['ArrowUp', 'ArrowDown', 'Home', 'End'].includes(event.key)) return;
    event.preventDefault();
    const maximumHeight = measureEvidencePaneMaximumHeight();
    setEvidencePaneMaximumHeight(maximumHeight);
    setEvidencePaneHeight(current => {
      const displayedCurrent = clampEvidencePaneHeight(current, maximumHeight);
      if (event.key === 'Home') return EVIDENCE_PANE_MIN_HEIGHT;
      if (event.key === 'End') return maximumHeight;
      const delta = event.key === 'ArrowUp'
        ? EVIDENCE_PANE_KEYBOARD_STEP
        : -EVIDENCE_PANE_KEYBOARD_STEP;
      return clampEvidencePaneHeight(displayedCurrent + delta, maximumHeight);
    });
  }, [measureEvidencePaneMaximumHeight]);

  const resetDecisionRailWidth = useCallback(() => {
    const maximumWidth = measureDecisionRailMaximumWidth();
    setDecisionRailMaximumWidth(maximumWidth);
    setDecisionRailWidth(clampDecisionRailWidth(
      DECISION_RAIL_DEFAULT_WIDTH,
      maximumWidth,
    ));
  }, [measureDecisionRailMaximumWidth]);

  const finishDecisionRailResize = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
    cancelled: boolean,
  ) => {
    const session = decisionRailResizeSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    decisionRailResizeSessionRef.current = null;
    if (event.currentTarget.hasPointerCapture?.(event.pointerId)) {
      event.currentTarget.releasePointerCapture?.(event.pointerId);
    }
    if (cancelled) setDecisionRailWidth(session.startWidth);
    document.documentElement.classList.remove('push-row-decision-rail-resizing');
  }, []);

  const handleDecisionRailResizePointerDown = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
  ) => {
    if (event.button !== 0 && event.button !== undefined) return;
    if (event.detail >= 2) {
      event.preventDefault();
      resetDecisionRailWidth();
      return;
    }

    event.preventDefault();
    const maximumWidth = measureDecisionRailMaximumWidth();
    const startWidth = clampDecisionRailWidth(
      displayedDecisionRailWidth,
      maximumWidth,
    );
    decisionRailResizeSessionRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      startWidth,
      maximumWidth,
    };
    setDecisionRailMaximumWidth(maximumWidth);
    setDecisionRailWidth(startWidth);
    document.documentElement.classList.add('push-row-decision-rail-resizing');
    event.currentTarget.setPointerCapture?.(event.pointerId);
  }, [
    displayedDecisionRailWidth,
    measureDecisionRailMaximumWidth,
    resetDecisionRailWidth,
  ]);

  const handleDecisionRailResizePointerMove = useCallback((
    event: React.PointerEvent<HTMLDivElement>,
  ) => {
    const session = decisionRailResizeSessionRef.current;
    if (!session || session.pointerId !== event.pointerId) return;
    if (event.buttons === 0) {
      finishDecisionRailResize(event, false);
      return;
    }
    setDecisionRailWidth(clampDecisionRailWidth(
      session.startWidth + session.startX - event.clientX,
      session.maximumWidth,
    ));
  }, [finishDecisionRailResize]);

  const handleDecisionRailResizeKeyDown = useCallback((
    event: React.KeyboardEvent<HTMLDivElement>,
  ) => {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
    event.preventDefault();
    const maximumWidth = measureDecisionRailMaximumWidth();
    setDecisionRailMaximumWidth(maximumWidth);
    setDecisionRailWidth(current => {
      const displayedCurrent = clampDecisionRailWidth(current, maximumWidth);
      if (event.key === 'Home') return DECISION_RAIL_MIN_WIDTH;
      if (event.key === 'End') return maximumWidth;
      const delta = event.key === 'ArrowLeft'
        ? DECISION_RAIL_KEYBOARD_STEP
        : -DECISION_RAIL_KEYBOARD_STEP;
      return clampDecisionRailWidth(displayedCurrent + delta, maximumWidth);
    });
  }, [measureDecisionRailMaximumWidth]);

  const sortMatrix = useCallback((field: string) => {
    setMatrixSort(current => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  }, []);

  const selectedResultIds = useMemo(
    () => selectedKey ? new Set([selectedKey]) : undefined,
    [selectedKey],
  );
  const matrixColumns = useMemo<ColumnDef<V2EvaluatorResult>[]>(() => [
    {
      key: 'evaluatorLabel',
      label: 'Название проверки',
      width: 'minmax(220px, 1fr)',
      sortable: true,
      visible: true,
      order: 0,
      cellTooltip: false,
      sortValue: result => evaluatorLabels.get(result.evaluatorCode)
        ?? result.evaluatorCode,
      render: (result) => {
        const key = v2EvaluatorKey(result);
        const evaluatorLabel = evaluatorLabels.get(result.evaluatorCode)
          ?? 'Название не задано';
        return (
          <button
            type="button"
            className={styles.resultTrigger}
            aria-label={`${evaluatorLabel}: ${result.evaluatorCode}`}
            aria-pressed={key === selectedKey}
            onClick={() => selectEvidence(key)}
          >
            <strong>{evaluatorLabel}</strong>
          </button>
        );
      },
    },
    {
      key: 'evaluatorCode',
      label: 'Код',
      width: '210px',
      sortable: true,
      visible: true,
      order: 1,
      cellTooltip: false,
      sortValue: result => result.evaluatorCode,
      render: result => (
        <span className={styles.codeCell}>
          <span>{result.evaluatorCode}</span>
          <small>v{result.evaluatorVersion}</small>
        </span>
      ),
    },
    {
      key: 'familyCode',
      label: 'Группа',
      width: '140px',
      sortable: true,
      visible: true,
      order: 2,
      sortValue: result => pushMachineValueLabel(result.familyCode),
      render: result => (
        <span className={styles.groupCell} title={result.familyCode}>
          {pushMachineValueLabel(result.familyCode)}
        </span>
      ),
    },
    {
      key: 'status',
      label: 'Статус',
      width: '150px',
      sortable: true,
      visible: true,
      order: 3,
      cellTooltip: false,
      sortValue: v2EvaluatorStatusLabel,
      render: result => (
        <span
          className={styles.statusCell}
          data-category={v2EvaluatorCategory(result)}
          data-attention={matrixNeedsAttention(result) || undefined}
        >
          <i aria-hidden="true" />
          {v2EvaluatorStatusLabel(result)}
        </span>
      ),
    },
    {
      key: 'score',
      label: 'Балл',
      width: '84px',
      sortable: true,
      visible: true,
      order: 4,
      sortValue: result => result.score,
      render: result => (
        <span className={styles.scoreCell}>{v2EvaluatorScore(result)}</span>
      ),
    },
    {
      key: 'summary',
      label: 'Итог',
      width: 'minmax(280px, 1.35fr)',
      sortable: true,
      visible: true,
      order: 5,
      cellTooltip: false,
      sortValue: v2EvaluatorSummary,
      render: (result) => {
        const summary = v2EvaluatorSummary(result);
        return (
          <span className={styles.summaryCell} title={summary}>
            {summary}
          </span>
        );
      },
    },
    {
      key: 'effectiveFormulaWeight',
      label: 'Вес в формуле',
      width: '128px',
      sortable: true,
      visible: true,
      order: 6,
      sortValue: result => result.effectiveFormulaWeight,
      render: result => (
        <span className={styles.weightCell}>
          {percentText(result.effectiveFormulaWeight)}
        </span>
      ),
    },
    {
      key: 'llmCalls',
      label: 'Запусков LLM',
      width: '104px',
      sortable: true,
      visible: true,
      order: 7,
      sortValue: result => stageCountByEvaluatorKey.get(v2EvaluatorKey(result)) ?? 0,
      render: (result) => {
        const key = v2EvaluatorKey(result);
        return (
          <span className={styles.callsCell}>
            {stageCountByEvaluatorKey.get(key) ?? 0}
          </span>
        );
      },
    },
  ], [
    evaluatorLabels,
    selectEvidence,
    selectedKey,
    stageCountByEvaluatorKey,
  ]);
  const {
    columns: storedMatrixColumns,
    isLoaded: areMatrixColumnSettingsLoaded,
    moveColumn: moveMatrixColumn,
    resetSettings: resetMatrixColumns,
    toggleColumnVisibility: toggleMatrixColumnVisibility,
  } = useTableSettings<V2EvaluatorResult>(
    'push-quality-row-evidence-matrix-v2',
    matrixColumns,
  );
  const displayedMatrixColumns = useMemo(
    () => matrixColumns.map((column) => {
      const storedColumn = storedMatrixColumns.find(item => item.key === column.key);
      return storedColumn
        ? {
            ...column,
            visible: storedColumn.visible,
            order: storedColumn.order,
          }
        : column;
    }),
    [matrixColumns, storedMatrixColumns],
  );
  const visibleMatrixColumnsCount = useMemo(
    () => displayedMatrixColumns.filter(column => column.visible).length,
    [displayedMatrixColumns],
  );

  const classicHref = `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
    + `/rows/${encodeURIComponent(rowId)}`
    + (rowEvaluationId
      ? `/evaluations/${encodeURIComponent(rowEvaluationId)}`
      : '');
  const runHref = `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
    + (runStatusQuery.data?.projectId
      ? `?projectId=${encodeURIComponent(runStatusQuery.data.projectId)}`
      : '')
    + '#push-quality-section-score';

  return (
    <PushQualitySectionShell
      activeSection="audits"
      layout="detail-first"
      title={detail
        ? `Строка #${detail.rowNumber} · ${detail.maskedUserId}`
        : 'Матрица доказательств'}
      projectId={runStatusQuery.data?.projectId ?? ''}
      breadcrumbFileName={runStatusQuery.data?.sourceFilename ?? null}
      breadcrumbFileHref={
        `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}?view=overview`
        + (runStatusQuery.data?.projectId
          ? `&projectId=${encodeURIComponent(runStatusQuery.data.projectId)}`
          : '')
      }
      onProjectChange={(projectId) => navigate(
        `/ai-agent-testing/push-quality/audits${projectId
          ? `?projectId=${encodeURIComponent(projectId)}`
          : ''}`,
      )}
      actions={(
        <div className={styles.shellActions}>
          <a className={styles.headerLink} href={classicHref}>Текущая версия</a>
          <a className={styles.headerLink} href={runHref}>К оценке файла</a>
        </div>
      )}
      hideSectionNavigation
    >
      <div className={styles.page} data-push-quality-row-next-page>
        <div className={styles.body}>
          {detailQuery.isLoading && !detailQuery.isError && (
            <div className={styles.loading}>
              <Spinner size="large" label="Загружаем матрицу доказательств" />
            </div>
          )}
          {detailQuery.isError && (
            <MessageBar intent="error">
              <MessageBarBody>
                <div className={styles.errorState}>
                  <span>{errorText(detailQuery.error)}</span>
                  <Button appearance="secondary" onClick={() => void detailQuery.refetch()}>
                    Повторить загрузку
                  </Button>
                </div>
              </MessageBarBody>
            </MessageBar>
          )}

          {detail && verdict && (
            <>
              <div
                ref={matrixLayoutRef}
                className={styles.matrixLayout}
                id="push-row-next-matrix"
                style={{
                  '--push-row-decision-rail-width': `${displayedDecisionRailWidth}px`,
                } as React.CSSProperties}
              >
                <main
                  ref={mainPaneRef}
                  className={styles.mainPane}
                  style={{
                    '--push-row-evidence-height': `${displayedEvidencePaneHeight}px`,
                  } as React.CSSProperties}
                >
                  <section className={styles.matrixPane} aria-labelledby="push-row-next-matrix-title">
                    <header className={styles.matrixHeading}>
                      <h2 id="push-row-next-matrix-title">Матрица доказательств</h2>
                      <span>{visibleResults.length} из {counts.total}</span>
                    </header>

                    <DataTableToolbar
                      visible
                      className={styles.matrixToolbar}
                      marginBottom={0}
                      left={(
                        <div className={styles.matrixFilterStrip}>
                          <Tabs
                            className={styles.matrixFilterTabs}
                            ariaLabel="Фильтр результатов матрицы"
                            tabs={matrixFilterTabs}
                            activeTab={filter}
                            onChange={tabId => setFilter(tabId as MatrixFilter)}
                          />
                        </div>
                      )}
                      right={areMatrixColumnSettingsLoaded ? (
                        <TableColumnSettings
                          columns={displayedMatrixColumns}
                          onToggleVisibility={toggleMatrixColumnVisibility}
                          onMoveColumn={moveMatrixColumn}
                          onReset={resetMatrixColumns}
                          trigger={(
                            <TableToolbarButton
                              type="button"
                              icon={<Columns3 size={16} aria-hidden="true" />}
                              iconOnly
                              tooltip="Настройка колонок"
                              aria-label={`Настройка колонок: ${
                                visibleMatrixColumnsCount
                              } из ${displayedMatrixColumns.length}`}
                            />
                          )}
                        />
                      ) : undefined}
                      grouping={{
                        enabled: groupingEnabled,
                        onChange: setGroupingEnabled,
                        iconOnly: true,
                      }}
                    />

                    <DataTable<V2EvaluatorResult>
                      ariaLabel="Матрица доказательств"
                      className={styles.matrixDataTable}
                      compact
                      columns={displayedMatrixColumns}
                      data={matrixTableData}
                      detailingIds={selectedResultIds}
                      emptyMessage="Нет результатов для выбранного фильтра"
                      getItemId={v2EvaluatorKey}
                      grouping={{
                        enabled: groupingEnabled,
                        getGroupKey: result => result.familyCode || 'OTHER',
                        renderGroupHeader: (family, familyResults) => (
                          <span className={styles.familyHeader}>
                            <span>{pushMachineValueLabel(family)}</span>
                            <strong>{familyResults.length}</strong>
                          </span>
                        ),
                      }}
                      onMoveColumn={moveMatrixColumn}
                      onRowClick={result => selectEvidence(v2EvaluatorKey(result))}
                      onSort={sortMatrix}
                      pagination={false}
                      sortState={matrixSort}
                    />
                  </section>

                  <div
                    className={styles.evidenceResizeHandle}
                    role="separator"
                    aria-label="Изменить высоту области доказательства"
                    aria-orientation="horizontal"
                    aria-valuemin={EVIDENCE_PANE_MIN_HEIGHT}
                    aria-valuemax={evidencePaneMaximumHeight}
                    aria-valuenow={displayedEvidencePaneHeight}
                    aria-valuetext={`${displayedEvidencePaneHeight} пикселей`}
                    tabIndex={0}
                    title="Перетащите для изменения высоты. Стрелки — изменить, Home — минимальная высота, End — максимальная, двойной клик — сбросить"
                    onPointerDown={handleEvidenceResizePointerDown}
                    onPointerMove={handleEvidenceResizePointerMove}
                    onPointerUp={event => finishEvidenceResize(event, false)}
                    onPointerCancel={event => finishEvidenceResize(event, true)}
                    onKeyDown={handleEvidenceResizeKeyDown}
                    onDoubleClick={resetEvidencePaneHeight}
                  />

                  <section
                    className={styles.evidencePanel}
                    id="push-row-next-evidence"
                    aria-labelledby="push-row-next-evidence-title"
                  >
                    <div className={styles.paneHeading}>
                      <h2 id="push-row-next-evidence-title">Доказательство</h2>
                      <span>{selectedResult ? V2_EVALUATOR_CATEGORY_LABELS[v2EvaluatorCategory(selectedResult)] : 'Не выбрано'}</span>
                    </div>
                    {selectedResult ? (
                      <div className={styles.evidenceContent}>
                        <div className={styles.evidenceTitle}>
                          <strong>{selectedResult.evaluatorCode}</strong>
                          <span>{v2EvaluatorOutcomeLabel(selectedResult)}</span>
                        </div>
                        <p>{v2EvaluatorSummary(selectedResult)}</p>
                        {selectedResult.evidence.length > 0 && (
                          <div className={styles.quotes}>
                            {selectedResult.evidence.map((evidence, index) => (
                              <blockquote key={`${evidence.field}-${evidence.occurrence}-${index}`}>
                                <span>{pushMachineValueLabel(evidence.field)}</span>
                                <p>{evidence.quote}</p>
                              </blockquote>
                            ))}
                          </div>
                        )}
                        <dl className={styles.evidenceFacts}>
                          <div><dt>Статус</dt><dd>{v2EvaluatorStatusLabel(selectedResult)}</dd></div>
                          <div><dt>Балл</dt><dd>{v2EvaluatorScore(selectedResult)}</dd></div>
                          {selectedResult.resultSchemaVersion === 'push-evaluator-result-envelope-v2' && (
                            <>
                              <div><dt>Вес в формуле</dt><dd>{percentText(selectedResult.effectiveFormulaWeight)}</dd></div>
                              <div><dt>Вклад в итог</dt><dd>{percentText(selectedResult.weightedFormulaContribution)}</dd></div>
                            </>
                          )}
                          <div><dt>Запусков LLM</dt><dd>{selectedStages.length}</dd></div>
                        </dl>
                      </div>
                    ) : (
                      <p className={styles.emptyCopy}>Выберите проверку в матрице.</p>
                    )}
                  </section>
                </main>

                <div
                  className={styles.decisionRailResizeHandle}
                  role="separator"
                  aria-label="Изменить ширину правой области"
                  aria-orientation="vertical"
                  aria-valuemin={DECISION_RAIL_MIN_WIDTH}
                  aria-valuemax={decisionRailMaximumWidth}
                  aria-valuenow={displayedDecisionRailWidth}
                  aria-valuetext={`${displayedDecisionRailWidth} пикселей`}
                  tabIndex={0}
                  title="Перетащите для изменения ширины. Стрелки — изменить, Home — минимальная ширина, End — максимальная, двойной клик — сбросить"
                  onPointerDown={handleDecisionRailResizePointerDown}
                  onPointerMove={handleDecisionRailResizePointerMove}
                  onPointerUp={event => finishDecisionRailResize(event, false)}
                  onPointerCancel={event => finishDecisionRailResize(event, true)}
                  onKeyDown={handleDecisionRailResizeKeyDown}
                  onDoubleClick={resetDecisionRailWidth}
                />

                <aside
                  className={styles.decisionRail}
                  aria-label="Итог и сообщение"
                >
                  <section className={styles.verdictPanel} data-tone={verdict.tone}>
                    <div className={styles.verdictScore}>
                      <span>Балл качества</span>
                      <strong>{detail.qualityScore ?? '—'}<small>/100</small></strong>
                    </div>
                    <h2>{verdict.title}</h2>
                    <p>{verdict.summary}</p>
                    <strong className={styles.nextStep}>{verdict.nextStep}</strong>
                  </section>

                  <section
                    className={styles.sourcePane}
                    id="push-row-next-source"
                    aria-labelledby="push-row-next-source-title"
                  >
                    <div className={styles.paneHeading}>
                      <h2 id="push-row-next-source-title">Сообщение</h2>
                      <span>Строка {detail.rowNumber}</span>
                    </div>
                    {detail.content ? (
                      <div className={styles.messageContent}>
                        <strong>{detail.content.title || 'Без заголовка'}</strong>
                        <p>{detail.content.description || 'Без описания'}</p>
                      </div>
                    ) : (
                      <p className={styles.emptyCopy}>Содержимое недоступно.</p>
                    )}
                    <dl className={styles.sourceFacts}>
                      <div><dt>Пользователь</dt><dd>{detail.maskedUserId}</dd></div>
                      <div><dt>Платформа</dt><dd>{platformLabel(detail.platform)}</dd></div>
                      <div><dt>Версия строки</dt><dd>{detail.rowVersion}</dd></div>
                      <div><dt>Проверено</dt><dd>{formatV2Date(detail.lineage.evaluatedAt)}</dd></div>
                    </dl>
                    <div className={styles.sourceSummary}>
                      <span>Покрытие</span>
                      <strong>{counts.total}</strong>
                      <small>результатов evaluators</small>
                    </div>
                  </section>

                </aside>
              </div>

            </>
          )}
        </div>
      </div>
    </PushQualitySectionShell>
  );
};
