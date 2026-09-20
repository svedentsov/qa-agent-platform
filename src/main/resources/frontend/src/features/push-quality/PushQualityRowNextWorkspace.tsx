import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { confirmAction } from '../../components/confirmation';
import { Button } from '../../components/elements';
import tooltipStyles from '../../components/shared/tooltip.module.css';
import {
  type ColumnDef,
  TABLE_RUN_COUNT_COLUMN_PRESET,
  TABLE_SCORE_COLUMN_PRESET,
  TABLE_STATUS_COLUMN_PRESET,
  TABLE_WEIGHT_COLUMN_PRESET,
  TableNonLlmIndicator,
  TableStatusBadge,
  type SortState,
  useTableSettings,
} from '../../components/table';
import { useRouter } from '../../hooks/useRouter';
import { cspClassName } from '../../security/cspDynamicStyles';
import { useUserStore } from '../../state/useUserStore';
import { formatCompactTableNumber } from '../../utils/formatters';
import {
  canUseAdminControlPlane,
  PERMISSIONS,
} from '../iam/permissions/permissionSelectors';
import {
  getPushEvaluationStatus,
  getPushEvaluatorRows,
  getPushRowDetail,
  getPushSemanticExchange,
} from './api';
import {
  listGlobalPushEvaluators,
} from './pushGlobalEvaluatorApi';
import { getPushEvaluatorProfileV1Publication } from './pushEvaluatorProfileV1Api';
import { PushScoreBadge } from './PushScoreBadge';
import { PushLlmExchangeViewer } from './PushLlmExchangeViewer';
import { formatPushClockDuration } from './pushQualityFormatting';
import {
  PUSH_QUALITY_COLUMN_LABELS,
} from './pushQualityLabels';
import {
  PUSH_QUALITY_CONTENT_COLUMN_PRESETS,
  PUSH_QUALITY_INPUT_COLUMN_WIDTHS,
} from './pushQualityInputColumnPresentation';
import { PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS } from './pushQualityEvaluatorColumnPresentation';
import {
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import {
  buildPushQualityEvaluatorAnalysisRoute,
  buildPushQualityRowNextRoute,
} from './pushQualityRowNextRoute';
import {
  formatV2Metric,
  matchV2EvaluatorStages,
  parseV2EvaluatorResultsWithDiagnostics,
  sortV2EvaluatorResults,
  v2EvaluatorKey,
  v2EvaluatorStatusLabel,
  v2EvaluatorSummary,
  v2VerdictPresentation,
  type V2EvaluatorResult,
} from './pushQualityRowV2Presentation';
import { PushEvaluatorDetailsDrawer } from './PushEvaluatorDetailsDrawer';
import { PushQualityRowEvidenceMatrix } from './PushQualityRowEvidenceMatrix';
import { PushQualityRowEvidenceRail } from './PushQualityRowEvidenceRail';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import type {
  PushEvaluatorRow,
  PushEvaluatorRowsPage,
  PushSemanticStageDetail,
} from './types';
import {
  evaluatorMatrixScoreValue,
  evaluatorRowDetailHref,
  evaluatorRowReason,
  evaluatorRowStatusLabel,
  evaluatorRowStatusTone,
  matrixNeedsAttention,
  matrixStatusTone,
  percentText,
  selectEvaluatorRowFilterTabs,
  selectEvaluatorRows,
  selectMatrixCounts,
  selectMatrixFilterTabs,
  selectMatrixResults,
  selectPage,
  selectStageCountByEvaluatorKey,
  sortEvaluatorRows,
  sortMatrixResults,
  type EvaluatorRowFilter,
  type MatrixFilter,
} from './pushQualityRowNextModel';
import {
  type PushRowExecutionTarget,
  usePushRowExecutionActions,
} from './usePushRowExecutionActions';
import styles from './PushQualityRowNextPage.module.css';

type Props = {
  runId: string;
  rowId: string;
  rowEvaluationId?: string;
};

type RowNextDisplayPreferences = {
  matrixFilter: MatrixFilter;
  matrixSearch: string;
  matrixSort: SortState;
  evaluatorRowFilter: EvaluatorRowFilter;
  evaluatorRowSearch: string;
  evaluatorRowSort: SortState;
  evaluatorRowsPageSize: number;
  matrixPageSize: number;
};

const NEXT_SURFACE_CONTRACT = `
THESIS: Evidence Matrix connects one push message, 51 evaluator results, and the final verdict; it refuses the classic long undifferentiated result stream.
OWN-WORLD: Existing platform shell, white and quiet-gray surfaces, graphite text, 8px density, hairline data rows, semantic red/amber/green only for status.
STORY: A tester reads the source, searches and filters grouped evidence, selects a check, and verifies the exact basis without losing the verdict.
FIRST VIEWPORT: Two-column workspace with independently scrolling matrix, pinned bottom evidence, and a right decision rail containing the quality score and source message.
FORM: Evidence Matrix, ranked sixth and assigned by seed 9f76820e; signature interaction is synchronized row selection and evidence inspection.
FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md
`.trim();

const ROW_NEXT_DEFAULT_PAGE_SIZE = 20;
const EVALUATOR_ROWS_FETCH_SIZE = 200;
const EVALUATOR_ROWS_TABLE_TITLE = 'Все проверяемые строки';
const ROW_EVALUATOR_RESULTS_TABLE_TITLE = 'Все проверки для строки';

const copyBreadcrumbText = (
  value: string,
  successMessage: string,
  errorMessage: string,
): void => {
  if (!navigator.clipboard?.writeText) {
    toast.error(errorMessage);
    return;
  }
  void navigator.clipboard.writeText(value).then(
    () => toast.success(successMessage),
    () => toast.error(errorMessage),
  );
};

const PushMessageBreadcrumbTooltip: React.FC<{
  content: NonNullable<PushEvaluatorRow['content']>;
}> = ({ content }) => {
  const value = (text: string | null): string => text?.trim() || 'Не указано';
  return (
    <div data-push-message-breadcrumb-tooltip="true">
      <div className={tooltipStyles.tooltipSection}>
        <span className={tooltipStyles.tooltipTitle}>Пуш-сообщение</span>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Заголовок пуша:</span>
          <span className={`${tooltipStyles.tooltipValue} ${styles.breadcrumbTooltipValue}`}>
            {value(content.title)}
          </span>
        </div>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Текст пуша:</span>
          <span className={`${tooltipStyles.tooltipValue} ${styles.breadcrumbTooltipValue}`}>
            {value(content.description)}
          </span>
        </div>
      </div>
      <div className={tooltipStyles.tooltipDivider} />
      <div className={tooltipStyles.tooltipSection}>
        <span className={tooltipStyles.tooltipTitle}>Инсайт</span>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Название инсайта:</span>
          <span className={`${tooltipStyles.tooltipValue} ${styles.breadcrumbTooltipValue}`}>
            {value(content.insightTitle)}
          </span>
        </div>
        <div className={tooltipStyles.tooltipRow}>
          <span className={tooltipStyles.tooltipLabel}>Описание инсайта:</span>
          <span className={`${tooltipStyles.tooltipValue} ${styles.breadcrumbTooltipValue}`}>
            {value(content.insightDescription)}
          </span>
        </div>
      </div>
    </div>
  );
};

const DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES: RowNextDisplayPreferences = {
  matrixFilter: 'all',
  matrixSearch: '',
  matrixSort: { field: 'evaluatorLabel', desc: false },
  evaluatorRowFilter: 'all',
  evaluatorRowSearch: '',
  evaluatorRowSort: { field: 'rowNumber', desc: false },
  evaluatorRowsPageSize: ROW_NEXT_DEFAULT_PAGE_SIZE,
  matrixPageSize: ROW_NEXT_DEFAULT_PAGE_SIZE,
};

const getAllPushEvaluatorRows = async (
  runId: string,
  evaluatorCode: string,
): Promise<PushEvaluatorRowsPage> => {
  const firstPage = await getPushEvaluatorRows(
    runId,
    evaluatorCode,
    0,
    EVALUATOR_ROWS_FETCH_SIZE,
  );
  const remainingPages = await Promise.all(
    Array.from(
      { length: Math.max(firstPage.totalPages - 1, 0) },
      (_, index) => getPushEvaluatorRows(
        runId,
        evaluatorCode,
        index + 1,
        EVALUATOR_ROWS_FETCH_SIZE,
      ),
    ),
  );
  const items = [firstPage, ...remainingPages].flatMap(page => page.items);
  return {
    ...firstPage,
    page: 0,
    size: items.length,
    totalItems: items.length,
    totalPages: items.length > 0 ? 1 : 0,
    items,
  };
};

const errorText = (error: unknown): string => (
  error instanceof Error && error.message
    ? error.message
    : 'Не удалось загрузить данные строки аудита.'
);

const EVIDENCE_PANE_DEFAULT_HEIGHT = 248;
const EVIDENCE_PANE_MIN_HEIGHT = 176;
const MATRIX_PANE_MIN_HEIGHT = 280;
const EVIDENCE_RESIZE_HANDLE_HEIGHT = 10;
const EVIDENCE_PANE_KEYBOARD_STEP = 24;
const EVIDENCE_PANE_INITIAL_MAX_HEIGHT = 640;
const EVIDENCE_PANE_STORAGE_KEY = 'push-quality-row-evidence-height-v1';
const DECISION_RAIL_MIN_WIDTH = 260;
const DECISION_RAIL_DEFAULT_WIDTH = DECISION_RAIL_MIN_WIDTH;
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
  const { navigate, search } = useRouter();
  const queryClient = useQueryClient();
  const user = useUserStore(state => state.user);
  const canManageGlobalCatalog = canUseAdminControlPlane(
    user,
    PERMISSIONS.PUSH_QUALITY_PROMPT_EDIT,
  );
  const requestedEvaluatorCode = useMemo(() => (
    new URLSearchParams(search).get('evaluatorCode')?.trim() || null
  ), [search]);
  const requestedProjectId = useMemo(() => (
    new URLSearchParams(search).get('projectId')?.trim() || null
  ), [search]);
  const appliedEvaluatorRouteRef = useRef<string | null>(null);
  const evaluatorMode = requestedEvaluatorCode !== null;
  const [evaluatorRowsPage, setEvaluatorRowsPage] = useState(0);
  const [evaluatorRowsPageSize, setEvaluatorRowsPageSize] = useState(
    DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.evaluatorRowsPageSize,
  );
  const [selectedEvaluatorRowId, setSelectedEvaluatorRowId] = useState(rowId);
  const [evaluatorRowSearch, setEvaluatorRowSearch] = useState(
    DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.evaluatorRowSearch,
  );
  const [evaluatorRowFilter, setEvaluatorRowFilter] = useState<EvaluatorRowFilter>(
    DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.evaluatorRowFilter,
  );
  const [evaluatorRowSort, setEvaluatorRowSort] = useState<SortState>(
    DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.evaluatorRowSort,
  );
  const [matrixSearch, setMatrixSearch] = useState(
    DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.matrixSearch,
  );
  const [filter, setFilter] = useState<MatrixFilter>(
    DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.matrixFilter,
  );
  const [matrixSort, setMatrixSort] = useState<SortState>(
    DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.matrixSort,
  );
  const [matrixPage, setMatrixPage] = useState(0);
  const [matrixPageSize, setMatrixPageSize] = useState(
    DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.matrixPageSize,
  );
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const [evaluatorDetailsOpen, setEvaluatorDetailsOpen] = useState(false);
  const [evaluatorDetailsDirty, setEvaluatorDetailsDirty] = useState(false);
  const evaluatorDetailsConfirmationRef = useRef<Promise<boolean> | null>(null);
  const evaluatorDetailsTriggerRef = useRef<'breadcrumb' | 'request'>('breadcrumb');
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
  const [decisionRailOverflow, setDecisionRailOverflow] = useState({
    hasOverflow: false,
    atEnd: true,
  });
  const displayedDecisionRailWidth = clampDecisionRailWidth(
    decisionRailWidth,
    decisionRailMaximumWidth,
  );
  const displayContextKey = [
    runId,
    rowId,
    rowEvaluationId ?? '',
    requestedEvaluatorCode ?? '',
  ].join(':');
  const previousDisplayContextKeyRef = useRef(displayContextKey);
  const matrixLayoutRef = useRef<HTMLDivElement>(null);
  const matrixPaneRef = useRef<HTMLElement>(null);
  const decisionRailRef = useRef<HTMLElement>(null);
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
  const updateDecisionRailOverflow = useCallback(() => {
    const rail = decisionRailRef.current;
    if (!rail) return;
    const hasOverflow = rail.scrollHeight > rail.clientHeight + 1;
    const atEnd = !hasOverflow
      || rail.scrollHeight - rail.clientHeight - rail.scrollTop <= 1;
    setDecisionRailOverflow(current => (
      current.hasOverflow === hasOverflow && current.atEnd === atEnd
        ? current
        : { hasOverflow, atEnd }
    ));
  }, []);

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

  const evaluatorRowsQuery = useQuery({
    queryKey: [
      ...pushQualityKeys.evaluatorRowsRoot(runId),
      requestedEvaluatorCode ?? 'not-selected',
      'row-next-complete',
      EVALUATOR_ROWS_FETCH_SIZE,
    ],
    queryFn: () => getAllPushEvaluatorRows(runId, requestedEvaluatorCode!),
    enabled: evaluatorMode,
    retry: false,
    ...pushIdentityQuery,
    placeholderData: previous => previous,
    staleTime: 60_000,
  });
  const evaluatorAllItems = useMemo(
    () => evaluatorRowsQuery.data?.items ?? [],
    [evaluatorRowsQuery.data?.items],
  );
  const visibleEvaluatorRows = useMemo(
    () => selectEvaluatorRows(
      evaluatorAllItems,
      evaluatorRowFilter,
      evaluatorRowSearch,
    ),
    [evaluatorAllItems, evaluatorRowFilter, evaluatorRowSearch],
  );
  const orderedEvaluatorRows = useMemo(
    () => sortEvaluatorRows(visibleEvaluatorRows, evaluatorRowSort),
    [evaluatorRowSort, visibleEvaluatorRows],
  );
  const evaluatorRowsTotalPages = useMemo(
    () => Math.max(
      Math.ceil(orderedEvaluatorRows.length / evaluatorRowsPageSize),
      1,
    ),
    [evaluatorRowsPageSize, orderedEvaluatorRows.length],
  );
  const paginatedEvaluatorRows = useMemo(
    () => selectPage(orderedEvaluatorRows, evaluatorRowsPage, evaluatorRowsPageSize),
    [evaluatorRowsPage, evaluatorRowsPageSize, orderedEvaluatorRows],
  );
  const evaluatorRowFilterTabs = useMemo(
    () => selectEvaluatorRowFilterTabs(evaluatorAllItems),
    [evaluatorAllItems],
  );
  useEffect(() => {
    setEvaluatorRowsPage(currentPage => Math.min(
      currentPage,
      Math.max(evaluatorRowsTotalPages - 1, 0),
    ));
  }, [evaluatorRowsTotalPages]);

  useEffect(() => {
    setEvaluatorRowsPage(0);
  }, [
    evaluatorRowFilter,
    evaluatorRowSearch,
    evaluatorRowSort.desc,
    evaluatorRowSort.field,
  ]);

  useEffect(() => {
    if (!evaluatorMode) {
      setSelectedEvaluatorRowId(rowId);
      return;
    }
    if (orderedEvaluatorRows.length === 0) return;

    const selectedIndex = orderedEvaluatorRows.findIndex(
      item => item.rowId === selectedEvaluatorRowId,
    );
    if (selectedIndex >= 0) {
      const selectedPage = Math.floor(selectedIndex / evaluatorRowsPageSize);
      setEvaluatorRowsPage(currentPage => (
        currentPage === selectedPage ? currentPage : selectedPage
      ));
      return;
    }

    // The row encoded in the route remains the source of truth even when an
    // unfinished audit has not returned it in the selected evaluator list yet,
    // or when the current filter temporarily hides it.
    if (selectedEvaluatorRowId === rowId) return;

    setSelectedEvaluatorRowId(orderedEvaluatorRows[0].rowId);
    setEvaluatorRowsPage(0);
  }, [
    evaluatorMode,
    evaluatorRowsPageSize,
    orderedEvaluatorRows,
    rowId,
    selectedEvaluatorRowId,
  ]);
  const activeRowId = evaluatorMode ? selectedEvaluatorRowId : rowId;
  const activeEvaluatorRow = evaluatorMode
    ? evaluatorAllItems.find(item => item.rowId === activeRowId) ?? null
    : null;
  const selectedEvaluatorCheckNotPerformed = evaluatorMode
    && activeEvaluatorRow?.status === 'NOT_CALCULATED';
  const activeEvaluatorRowWithoutEvaluation = evaluatorMode
    && evaluatorRowsQuery.isSuccess
    && activeEvaluatorRow !== null
    && activeEvaluatorRow.rowEvaluationId === null;
  const activeRowEvaluationId = evaluatorMode && activeRowId !== rowId
    ? undefined
    : rowEvaluationId;
  const shouldLoadDetail = Boolean(activeRowId)
    && (!evaluatorMode
      || activeRowEvaluationId !== undefined
      || activeEvaluatorRow?.rowEvaluationId != null);
  const detailQuery = useQuery({
    queryKey: pushQualityKeys.row(runId, activeRowId, activeRowEvaluationId),
    queryFn: () => getPushRowDetail(runId, activeRowId, activeRowEvaluationId),
    enabled: shouldLoadDetail,
    retry: false,
    refetchInterval: (query) => {
      if (query.state.status !== 'success') return false;
      const status = query.state.data?.evaluationStatus;
      return status && ['COMPLETED', 'FAILED', 'CANCELLED'].includes(status)
        ? false
        : 2000;
    },
    ...pushIdentityQuery,
    placeholderData: previous => previous,
    staleTime: 60_000,
  });
  const detail = detailQuery.data?.rowId === activeRowId
    && (
      activeRowEvaluationId === undefined
      || detailQuery.data?.rowEvaluationId === activeRowEvaluationId
    )
    ? detailQuery.data
    : undefined;
  const {
    getExecutionActionItems,
    pendingCommand: pendingRowCommand,
  } = usePushRowExecutionActions(runId);

  const evaluatorRowExecutionTarget = useCallback((
    item: PushEvaluatorRow,
  ): PushRowExecutionTarget => ({
    rowId: item.rowId,
    rowNumber: item.rowNumber,
    rowEvaluationId: item.rowEvaluationId,
    evaluationStatus: item.status,
  }), []);

  const pointReevaluationItems = useCallback((item: PushEvaluatorRow) => {
    const restart = getExecutionActionItems([
      evaluatorRowExecutionTarget(item),
    ]).find(action => action.key === 'push-row-restart-checks');
    if (!restart) return [];
    return [{
      key: 'push-row-point-reevaluation',
      label: pendingRowCommand === 'RESTART'
        ? 'Переоцениваем строку…'
        : 'Точечно переоценить строку',
      icon: restart.icon,
      onClick: restart.onClick,
      variant: restart.variant,
      disabled: restart.disabled,
    }];
  }, [
    evaluatorRowExecutionTarget,
    getExecutionActionItems,
    pendingRowCommand,
  ]);

  useEffect(() => {
    if (!evaluatorMode || orderedEvaluatorRows.length < 2) return;
    const selectedIndex = orderedEvaluatorRows.findIndex(
      item => item.rowId === activeRowId,
    );
    if (selectedIndex < 0) return;
    [orderedEvaluatorRows[selectedIndex - 1], orderedEvaluatorRows[selectedIndex + 1]]
      .filter((item): item is PushEvaluatorRow => Boolean(item))
      .forEach((item) => {
        if (item.rowEvaluationId === null) return;
        void queryClient.prefetchQuery({
          queryKey: pushQualityKeys.row(runId, item.rowId, undefined),
          queryFn: () => getPushRowDetail(runId, item.rowId, undefined),
          staleTime: 60_000,
        });
      });
  }, [
    activeRowId,
    evaluatorMode,
    orderedEvaluatorRows,
    queryClient,
    runId,
  ]);

  const measureEvidencePaneMaximumHeight = useCallback(() => {
    const measuredHeight = matrixLayoutRef.current?.getBoundingClientRect().height ?? 0;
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
    const layout = matrixLayoutRef.current;
    if (!layout) return undefined;

    const updateBounds = () => {
      const measuredHeight = layout.getBoundingClientRect().height;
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
    resizeObserver?.observe(layout);
    window.addEventListener('resize', updateBounds);

    return () => {
      resizeObserver?.disconnect();
      window.removeEventListener('resize', updateBounds);
    };
  }, [detail]);

  useEffect(() => {
    const rail = decisionRailRef.current;
    if (!rail) return undefined;

    updateDecisionRailOverflow();
    const resizeObserver = typeof ResizeObserver === 'function'
      ? new ResizeObserver(updateDecisionRailOverflow)
      : null;
    resizeObserver?.observe(rail);
    [...rail.children].forEach(child => resizeObserver?.observe(child));
    window.addEventListener('resize', updateDecisionRailOverflow);

    return () => {
      resizeObserver?.disconnect();
      window.removeEventListener('resize', updateDecisionRailOverflow);
    };
  }, [
    detail,
    displayedDecisionRailWidth,
    displayedEvidencePaneHeight,
    updateDecisionRailOverflow,
  ]);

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

  useEffect(() => {
    const finishDecisionRailResize = (
      event: PointerEvent,
      cancelled: boolean,
    ) => {
      const session = decisionRailResizeSessionRef.current;
      if (!session || session.pointerId !== event.pointerId) return;
      decisionRailResizeSessionRef.current = null;
      if (cancelled) setDecisionRailWidth(session.startWidth);
      document.documentElement.classList.remove(
        'push-row-decision-rail-resizing',
      );
    };

    const handleDecisionRailPointerMove = (event: PointerEvent) => {
      const session = decisionRailResizeSessionRef.current;
      if (!session || session.pointerId !== event.pointerId) return;
      if (event.buttons === 0) {
        finishDecisionRailResize(event, false);
        return;
      }
      event.preventDefault();
      setDecisionRailWidth(clampDecisionRailWidth(
        session.startWidth + session.startX - event.clientX,
        session.maximumWidth,
      ));
    };

    const handleDecisionRailPointerUp = (event: PointerEvent) => {
      finishDecisionRailResize(event, false);
    };
    const handleDecisionRailPointerCancel = (event: PointerEvent) => {
      finishDecisionRailResize(event, true);
    };

    window.addEventListener('pointermove', handleDecisionRailPointerMove);
    window.addEventListener('pointerup', handleDecisionRailPointerUp);
    window.addEventListener('pointercancel', handleDecisionRailPointerCancel);

    return () => {
      window.removeEventListener('pointermove', handleDecisionRailPointerMove);
      window.removeEventListener('pointerup', handleDecisionRailPointerUp);
      window.removeEventListener('pointercancel', handleDecisionRailPointerCancel);
      document.documentElement.classList.remove('push-row-evidence-resizing');
      document.documentElement.classList.remove('push-row-decision-rail-resizing');
    };
  }, []);

  useEffect(() => {
    if (previousDisplayContextKeyRef.current === displayContextKey) return;
    previousDisplayContextKeyRef.current = displayContextKey;
    setEvaluatorRowsPage(0);
    setEvaluatorRowsPageSize(
      DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.evaluatorRowsPageSize,
    );
    setSelectedEvaluatorRowId(rowId);
    setEvaluatorRowSearch(DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.evaluatorRowSearch);
    setEvaluatorRowFilter(DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.evaluatorRowFilter);
    setEvaluatorRowSort({ ...DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.evaluatorRowSort });
    setMatrixSearch(DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.matrixSearch);
    setFilter(DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.matrixFilter);
    setMatrixSort({ ...DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.matrixSort });
    setMatrixPage(0);
    setMatrixPageSize(DEFAULT_ROW_NEXT_DISPLAY_PREFERENCES.matrixPageSize);
    setSelectedKey(null);
    setEvaluatorDetailsOpen(false);
    setEvaluatorDetailsDirty(false);
  }, [displayContextKey, rowId]);
  const runStatusQuery = useQuery({
    queryKey: pushQualityKeys.run(runId),
    queryFn: () => getPushEvaluationStatus(runId),
    enabled: Boolean(runId),
    retry: false,
    ...pushIdentityQuery,
  });
  const evaluatorCatalogQuery = useQuery({
    queryKey: ['push-evaluator-template-catalog'],
    queryFn: listGlobalPushEvaluators,
    enabled: Boolean(detail) || evaluatorMode,
    retry: false,
    ...pushIdentityQuery,
  });
  const evaluatorPublicationIdentity = useMemo(() => {
    const projectId = runStatusQuery.data?.projectId;
    const profileId = runStatusQuery.data?.evaluatorPlan?.profileId;
    const profileVersion = runStatusQuery.data?.evaluatorPlan?.profileVersion;
    if (!projectId || !profileId || profileVersion == null) return null;
    return { projectId, profileId, profileVersion };
  }, [runStatusQuery.data]);
  const evaluatorPublicationQuery = useQuery({
    queryKey: [
      'push-row-evaluator-publication',
      evaluatorPublicationIdentity?.projectId,
      evaluatorPublicationIdentity?.profileId,
      evaluatorPublicationIdentity?.profileVersion,
    ],
    queryFn: () => {
      if (!evaluatorPublicationIdentity) {
        throw new Error('Evaluator publication identity is unavailable');
      }
      return getPushEvaluatorProfileV1Publication(
        evaluatorPublicationIdentity.projectId,
        evaluatorPublicationIdentity.profileId,
        evaluatorPublicationIdentity.profileVersion,
      );
    },
    enabled: Boolean(evaluatorPublicationIdentity),
    retry: false,
    ...pushIdentityQuery,
  });

  const parsed = useMemo(
    () => parseV2EvaluatorResultsWithDiagnostics(detail?.displayMetrics),
    [detail?.displayMetrics],
  );
  const subjectRedundancy = useMemo(() => {
    const metrics = detail?.displayMetrics;
    const candidateCount = typeof metrics?.subjectCandidateCount === 'number'
      && Number.isFinite(metrics.subjectCandidateCount)
      ? Math.max(0, Math.trunc(metrics.subjectCandidateCount))
      : 0;
    const effectiveVariantCount = typeof metrics?.subjectEffectiveVariantCount
      === 'number' && Number.isFinite(metrics.subjectEffectiveVariantCount)
      ? metrics.subjectEffectiveVariantCount
      : null;
    const findingCodes = Array.isArray(metrics?.userPushFindingCodes)
      ? metrics.userPushFindingCodes.filter((value): value is string => (
        typeof value === 'string'
      ))
      : [];
    return { candidateCount, effectiveVariantCount, findingCodes };
  }, [detail?.displayMetrics]);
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
  const evaluatorDescriptions = useMemo(() => new Map(
    (evaluatorCatalogQuery.data?.evaluators ?? []).map(evaluator => [
      evaluator.evaluatorCode,
      evaluator.description,
    ]),
  ), [evaluatorCatalogQuery.data?.evaluators]);
  const evaluatorMechanismByKey = useMemo(() => new Map(
    (evaluatorPublicationQuery.data?.publication.bindings ?? []).map(binding => [
      [
        binding.evaluatorCode,
        binding.evaluatorVersionId,
        binding.evaluatorVersion,
      ].join(':'),
      binding.executionConfiguration.mechanism,
    ]),
  ), [evaluatorPublicationQuery.data?.publication.bindings]);
  const counts = useMemo(() => selectMatrixCounts(results), [results]);
  const visibleResults = useMemo(() => selectMatrixResults(
    results,
    filter,
    matrixSearch,
    evaluatorLabels,
    evaluatorDescriptions,
  ), [evaluatorDescriptions, evaluatorLabels, filter, matrixSearch, results]);
  const stageCountByEvaluatorKey = useMemo(
    () => selectStageCountByEvaluatorKey(results, detail?.semanticStages ?? []),
    [detail?.semanticStages, results],
  );
  const matrixTableData = useMemo(() => sortMatrixResults(
    visibleResults,
    matrixSort,
    evaluatorLabels,
    evaluatorDescriptions,
    stageCountByEvaluatorKey,
  ), [
    evaluatorDescriptions,
    evaluatorLabels,
    matrixSort,
    stageCountByEvaluatorKey,
    visibleResults,
  ]);
  const matrixTotalPages = useMemo(
    () => Math.max(Math.ceil(matrixTableData.length / matrixPageSize), 1),
    [matrixPageSize, matrixTableData.length],
  );
  const paginatedMatrixTableData = useMemo(
    () => selectPage(matrixTableData, matrixPage, matrixPageSize),
    [matrixPage, matrixPageSize, matrixTableData],
  );
  const matrixFilterTabs = useMemo(
    () => selectMatrixFilterTabs(counts),
    [counts],
  );

  const activateMatrixFilter = useCallback((tabId: string) => {
    setFilter(tabId as MatrixFilter);
  }, []);

  useEffect(() => {
    setMatrixPage(currentPage => Math.min(
      currentPage,
      Math.max(matrixTotalPages - 1, 0),
    ));
  }, [matrixTotalPages]);

  useEffect(() => {
    setMatrixPage(0);
  }, [
    filter,
    matrixSearch,
    matrixSort.desc,
    matrixSort.field,
  ]);

  useEffect(() => {
    const evaluatorRouteKey = requestedEvaluatorCode
      ? `${runId}:${activeRowId}:${rowEvaluationId ?? ''}:${requestedEvaluatorCode}`
      : null;
    if (
      evaluatorRouteKey
      && appliedEvaluatorRouteRef.current !== evaluatorRouteKey
      && results.length > 0
    ) {
      const requested = results.find(
        result => result.evaluatorCode === requestedEvaluatorCode,
      );
      appliedEvaluatorRouteRef.current = evaluatorRouteKey;
      if (requested) {
        setFilter('all');
        setSelectedKey(v2EvaluatorKey(requested));
        return;
      }
    } else if (!evaluatorRouteKey) {
      appliedEvaluatorRouteRef.current = null;
    }
    if (!evaluatorMode) {
      // A route without evaluatorCode is intentionally an unscoped row view.
      // Do not infer an evaluator from stage presence, ordering, or attention
      // state: that can expose a different LLM exchange than the canonical
      // Golden coordinate. The tester must select a matrix result explicitly.
      if (selectedKey !== null && results.some(
        result => v2EvaluatorKey(result) === selectedKey,
      )) return;
      if (selectedKey !== null) setSelectedKey(null);
      return;
    }
    if (selectedKey && results.some(result => v2EvaluatorKey(result) === selectedKey)) {
      return;
    }
    const initial = results.find(matrixNeedsAttention) ?? results[0];
    setSelectedKey(initial ? v2EvaluatorKey(initial) : null);
  }, [
    requestedEvaluatorCode,
    results,
    evaluatorMode,
    rowEvaluationId,
    activeRowId,
    runId,
    selectedKey,
  ]);

  const selectedResult = results.find(
    result => v2EvaluatorKey(result) === selectedKey,
  ) ?? null;
  const evaluatorDetailsCode = requestedEvaluatorCode ?? selectedResult?.evaluatorCode ?? '';
  const evaluatorDetailsEvaluator = useMemo(
    () => (evaluatorCatalogQuery.data?.evaluators ?? []).find(
      evaluator => evaluator.evaluatorCode === evaluatorDetailsCode,
    ) ?? null,
    [evaluatorCatalogQuery.data?.evaluators, evaluatorDetailsCode],
  );
  const evaluatorDetailsVersionId = selectedResult?.evaluatorCode === evaluatorDetailsCode
    ? selectedResult.evaluatorVersionId : evaluatorDetailsEvaluator?.currentVersionId ?? '';
  const closeEvaluatorDetails = useCallback(async () => {
    if (evaluatorDetailsDirty) {
      if (!evaluatorDetailsConfirmationRef.current) {
        evaluatorDetailsConfirmationRef.current = confirmAction({
          title: 'Закрыть без сохранения?',
          message: 'В проверке есть несохранённые изменения. Если закрыть панель, они будут потеряны.',
          confirmLabel: 'Закрыть без сохранения',
          cancelLabel: 'Продолжить редактирование',
          tone: 'warning',
        }).finally(() => {
          evaluatorDetailsConfirmationRef.current = null;
        });
      }
      if (!await evaluatorDetailsConfirmationRef.current) return false;
    }
    setEvaluatorDetailsDirty(false);
    setEvaluatorDetailsOpen(false);
    return true;
  }, [evaluatorDetailsDirty]);
  const toggleEvaluatorDetails = useCallback(() => {
    if (!evaluatorDetailsOpen) {
      evaluatorDetailsTriggerRef.current = 'breadcrumb';
      setEvaluatorDetailsOpen(true);
      return;
    }
    void closeEvaluatorDetails();
  }, [closeEvaluatorDetails, evaluatorDetailsOpen]);
  const openEvaluatorPromptDetails = useCallback(() => {
    evaluatorDetailsTriggerRef.current = 'request';
    setEvaluatorDetailsOpen(true);
  }, []);
  const refreshEvaluatorDetails = useCallback(() => {
    void Promise.all([
      queryClient.invalidateQueries({
        queryKey: ['push-evaluator-template-catalog'],
      }),
      queryClient.invalidateQueries({
        queryKey: ['push-quality', 'global-evaluator-catalog'],
      }),
      queryClient.invalidateQueries({
        queryKey: ['push-evaluator-template-version-inputs',
          evaluatorDetailsCode || 'not-selected'],
      }),
    ]);
  }, [evaluatorDetailsCode, queryClient]);
  const restoreEvaluatorDetailsFocus = useCallback(() => document.querySelector<HTMLElement>(
    evaluatorDetailsTriggerRef.current === 'request'
      ? '[data-push-row-llm-request-details-trigger="true"]'
      : '[data-push-quality-breadcrumb-title-meta-action="true"]',
  ), []);
  const selectedEvaluatorPublicationBinding = useMemo(() => {
    if (!selectedResult) return null;
    return evaluatorPublicationQuery.data?.publication.bindings.find(binding => (
      binding.evaluatorCode === selectedResult.evaluatorCode
      && binding.evaluatorVersionId === selectedResult.evaluatorVersionId
      && binding.evaluatorVersion === selectedResult.evaluatorVersion
    )) ?? null;
  }, [evaluatorPublicationQuery.data?.publication.bindings, selectedResult]);
  const declaredEvaluatorInputs = useMemo(() => new Set(
    selectedEvaluatorPublicationBinding?.executionConfiguration.inputs
      .map(input => input.source) ?? [],
  ), [selectedEvaluatorPublicationBinding]);
  const evaluatorInputDeclarationLoading = Boolean(selectedResult) && (
    runStatusQuery.isLoading || evaluatorPublicationQuery.isLoading
  );
  const evaluatorInputDeclarationUnavailable = Boolean(selectedResult)
    && !evaluatorInputDeclarationLoading
    && (
      runStatusQuery.isError
      || evaluatorPublicationQuery.isError
      || selectedEvaluatorPublicationBinding == null
    );
  const selectedStages = selectedResult && detail
    ? matchV2EvaluatorStages(selectedResult, detail.semanticStages)
    : [];
  const selectedStage = selectedStages.reduce<PushSemanticStageDetail | null>(
    (latest, stage) => (
      !latest || stage.attemptNumber >= latest.attemptNumber ? stage : latest
    ),
    null,
  );
  const selectedExchangeQuery = useQuery({
    queryKey: pushQualityKeys.semanticExchange(
      detail?.runId ?? runId,
      detail?.rowId ?? activeRowId,
      detail?.rowEvaluationId ?? rowEvaluationId ?? 'not-selected',
      selectedStage?.stageAttemptId ?? 'not-selected',
    ),
    queryFn: () => getPushSemanticExchange(
      detail!.runId,
      detail!.rowId,
      detail!.rowEvaluationId,
      selectedStage!.stageAttemptId,
    ),
    enabled: Boolean(detail && selectedStage),
    retry: false,
    placeholderData: undefined,
    staleTime: 60_000,
  });
  const verdict = detail ? v2VerdictPresentation(detail) : null;

  const focusMatrixResult = useCallback((key: string) => {
    const rows = Array.from(
      matrixPaneRef.current?.querySelectorAll<HTMLElement>('[data-table-row="true"]')
        ?? [],
    );
    const row = rows.find(item => item.dataset.rowId === key);
    if (!row) return;
    const focusTarget = row.querySelector<HTMLElement>(`.${styles.resultTrigger}`)
      ?? row.querySelector<HTMLElement>('[tabindex="0"]');
    focusTarget?.focus();
    row.scrollIntoView?.({ block: 'nearest' });
  }, []);

  const selectEvidenceFromRow = useCallback((result: V2EvaluatorResult) => {
    const key = v2EvaluatorKey(result);
    setSelectedKey(key);
    focusMatrixResult(key);
  }, [focusMatrixResult]);

  const selectAdjacentMatrixResult = useCallback((
    direction: -1 | 1,
    currentKey = selectedKey,
  ) => {
    if (evaluatorMode) return;
    if (matrixTableData.length === 0) return;
    const currentIndex = matrixTableData.findIndex(
      result => v2EvaluatorKey(result) === currentKey,
    );
    const nextIndex = currentIndex < 0
      ? (direction > 0 ? 0 : matrixTableData.length - 1)
      : currentIndex + direction;
    const nextResult = matrixTableData[nextIndex];
    const nextKey = nextResult ? v2EvaluatorKey(nextResult) : null;
    if (!nextKey) return;
    setMatrixPage(Math.floor(nextIndex / matrixPageSize));
    setSelectedKey(nextKey);
    window.requestAnimationFrame(() => focusMatrixResult(nextKey));
  }, [evaluatorMode, focusMatrixResult, matrixPageSize, matrixTableData, selectedKey]);

  const selectAdjacentEvaluatorRow = useCallback((direction: -1 | 1) => {
    if (!evaluatorMode) return;
    const selectedIndex = orderedEvaluatorRows.findIndex(
      item => item.rowId === activeRowId,
    );
    const nextIndex = selectedIndex + direction;
    const nextItem = orderedEvaluatorRows[nextIndex];
    if (nextItem) {
      setEvaluatorRowsPage(Math.floor(nextIndex / evaluatorRowsPageSize));
      setSelectedEvaluatorRowId(nextItem.rowId);
      window.requestAnimationFrame(() => focusMatrixResult(nextItem.rowId));
    }
  }, [
    activeRowId,
    evaluatorMode,
    evaluatorRowsPageSize,
    focusMatrixResult,
    orderedEvaluatorRows,
  ]);

  const handleMatrixKeyDown = useCallback((
    event: React.KeyboardEvent<HTMLElement>,
  ) => {
    if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;

    const target = event.target as HTMLElement;
    const currentRow = target.closest<HTMLElement>('[data-table-row="true"]');
    if (!currentRow || !matrixPaneRef.current?.contains(currentRow)) return;

    if (evaluatorMode) {
      event.preventDefault();
      event.stopPropagation();
      selectAdjacentEvaluatorRow(event.key === 'ArrowDown' ? 1 : -1);
      return;
    }

    event.preventDefault();
    event.stopPropagation();
    selectAdjacentMatrixResult(
      event.key === 'ArrowDown' ? 1 : -1,
      currentRow.dataset.rowId,
    );
  }, [
    evaluatorMode,
    selectAdjacentEvaluatorRow,
    selectAdjacentMatrixResult,
  ]);

  useEffect(() => {
    if (!evaluatorMode) return undefined;

    const handleEvaluatorPageKeyDown = (event: KeyboardEvent) => {
      if (
        event.defaultPrevented
        || (event.key !== 'ArrowUp' && event.key !== 'ArrowDown')
        || event.altKey
        || event.ctrlKey
        || event.metaKey
        || event.shiftKey
      ) {
        return;
      }

      const target = event.target;
      if (target instanceof HTMLElement && target.closest(
        'input, textarea, select, button, a, [contenteditable="true"], '
        + '[data-table-row="true"], [role="separator"], [role="tab"], [role="menuitem"]',
      )) {
        return;
      }

      event.preventDefault();
      selectAdjacentEvaluatorRow(event.key === 'ArrowDown' ? 1 : -1);
    };

    window.addEventListener('keydown', handleEvaluatorPageKeyDown, true);
    return () => window.removeEventListener('keydown', handleEvaluatorPageKeyDown, true);
  }, [evaluatorMode, selectAdjacentEvaluatorRow]);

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
    setMatrixPage(0);
    setMatrixSort(current => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  }, []);

  const sortEvaluatorRowsTable = useCallback((field: string) => {
    setEvaluatorRowsPage(0);
    setEvaluatorRowSort(current => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  }, []);

  const selectEvaluatorRowsPage = useCallback((page: number) => {
    const nextPage = Math.max(page - 1, 0);
    setEvaluatorRowsPage(nextPage);
    const firstRowOnPage = orderedEvaluatorRows[
      nextPage * evaluatorRowsPageSize
    ];
    if (firstRowOnPage) {
      setSelectedEvaluatorRowId(firstRowOnPage.rowId);
    }
  }, [evaluatorRowsPageSize, orderedEvaluatorRows]);

  const selectedResultIds = useMemo(
    () => selectedKey ? new Set([selectedKey]) : undefined,
    [selectedKey],
  );
  const matrixColumns = useMemo<ColumnDef<V2EvaluatorResult>[]>(() => [
    {
      key: 'evaluatorLabel',
      label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName,
      headerTooltip: 'Название проверки из каталога.',
      width: PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.name,
      sortable: true,
      visible: true,
      order: 0,
      stretch: false,
      sortValue: result => evaluatorLabels.get(result.evaluatorCode)
        ?? result.evaluatorCode,
      render: (result) => {
        const evaluatorLabel = evaluatorLabels.get(result.evaluatorCode)
          ?? 'Название не задано';
        const rowHref = evaluatorRowDetailHref(
          runId,
          activeRowId,
          runStatusQuery.data?.projectId ?? requestedProjectId,
        );
        return (
          <a
            className={styles.resultTrigger}
            href={buildPushQualityEvaluatorAnalysisRoute(
              rowHref,
              result.evaluatorCode,
            )}
            title={`Открыть проверку «${evaluatorLabel}»`}
          >
            <span className={styles.resultTriggerLabel}>
              {evaluatorLabel}
            </span>
          </a>
        );
      },
    },
    {
      key: 'evaluatorDescription',
      label: PUSH_QUALITY_COLUMN_LABELS.evaluatorDescription,
      headerTooltip: 'Описание того, что проверяет evaluator.',
      width: PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.description,
      sortable: true,
      visible: true,
      order: 1,
      stretch: true,
      sortValue: result => evaluatorDescriptions.get(result.evaluatorCode) ?? '',
      render: (result) => {
        const description = evaluatorDescriptions.get(result.evaluatorCode) ?? '—';
        return (
          <span className={styles.summaryCell} title={description}>
            {description}
          </span>
        );
      },
    },
    {
      key: 'status',
      label: 'Статус',
      headerTooltip: 'Состояние расчёта проверки для выбранной строки.',
      ...TABLE_STATUS_COLUMN_PRESET,
      sortable: true,
      visible: true,
      order: 3,
      sortValue: v2EvaluatorStatusLabel,
      render: result => (
        <TableStatusBadge
          tone={matrixStatusTone(result)}
          data-status={result.status}
          title={v2EvaluatorStatusLabel(result)}
        >
          {v2EvaluatorStatusLabel(result)}
        </TableStatusBadge>
      ),
    },
    {
      key: 'score',
      label: 'Оценка',
      headerTooltip: 'Оценка выбранной проверки для строки.',
      ...TABLE_SCORE_COLUMN_PRESET,
      sortable: true,
      visible: true,
      order: 4,
      sortValue: result => result.score,
      render: result => (
        <PushScoreBadge value={evaluatorMatrixScoreValue(result)} />
      ),
    },
    ...(['tokens', 'duration'] as const).map((key, index): ColumnDef<V2EvaluatorResult> => ({
      key,
      label: key === 'tokens' ? 'Токены' : 'Время',
      headerTooltip: key === 'tokens'
        ? 'Общее количество входных и выходных токенов проверки для строки.'
        : 'Продолжительность обработки выбранной проверки.',
      width: '72px',
      stretch: false,
      sortable: false,
      visible: false,
      order: 5 + index,
      align: 'right',
      render: result => {
        const stages = matchV2EvaluatorStages(result, detail?.semanticStages ?? []);
        const input = stages.reduce((sum, stage) => sum + stage.inputTokens, 0);
        const output = stages.reduce((sum, stage) => sum + stage.outputTokens, 0);
        const duration = stages.reduce((sum, stage) => sum + stage.latencyMillis, 0);
        return (
          <span className={styles.summaryCell}
            title={key === 'tokens' && stages.length > 0
              ? `Входные: ${formatCompactTableNumber(input)} · выходные: ${formatCompactTableNumber(output)}`
              : undefined}>
            {stages.length === 0 ? '—' : key === 'tokens'
              ? formatCompactTableNumber(input + output)
              : formatPushClockDuration(duration)}
          </span>
        );
      },
    })),
    {
      key: 'summary',
      label: PUSH_QUALITY_COLUMN_LABELS.scoreRationale,
      headerTooltip: 'Обоснование оценки, возвращённое проверкой.',
      width: 'minmax(220px, 1.2fr)',
      sortable: true,
      visible: true,
      order: 9,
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
      label: 'Вес',
      headerTooltip: 'Доля веса проверки в итоговом расчёте профиля.',
      ...TABLE_WEIGHT_COLUMN_PRESET,
      sortable: true,
      visible: false,
      order: 7,
      sortValue: result => result.effectiveFormulaWeight,
      render: result => (
        <span className={styles.weightCell}>
          {percentText(result.effectiveFormulaWeight)}
        </span>
      ),
    },
    {
      key: 'llmCalls',
      label: 'Запусков',
      headerTooltip: 'Количество запусков проверки, включая вызовы этапов LLM.',
      ...TABLE_RUN_COUNT_COLUMN_PRESET,
      sortable: true,
      visible: false,
      order: 8,
      sortValue: result => stageCountByEvaluatorKey.get(v2EvaluatorKey(result)) ?? 0,
      render: (result) => {
        const key = v2EvaluatorKey(result);
        if (evaluatorMechanismByKey.get(key) === 'DETERMINISTIC') {
          return <TableNonLlmIndicator />;
        }
        return (
          <span className={styles.callsCell}>
            {stageCountByEvaluatorKey.get(key) ?? 0}
          </span>
        );
      },
    },
  ], [
    detail?.semanticStages,
    evaluatorDescriptions,
    evaluatorLabels,
    evaluatorMechanismByKey,
    activeRowId,
    requestedProjectId,
    runId,
    runStatusQuery.data?.projectId,
    stageCountByEvaluatorKey,
  ]);
  const {
    columns: storedMatrixColumns,
    isLoaded: areMatrixColumnSettingsLoaded,
    moveColumn: moveMatrixColumn,
    resetSettings: resetMatrixColumns,
    toggleColumnVisibility: toggleMatrixColumnVisibility,
  } = useTableSettings<V2EvaluatorResult>(
    'push-quality-row-evidence-matrix-v3',
    matrixColumns,
    { columnOrderRevision: 5 },
  );
  const displayedMatrixColumns = useMemo(
    () => matrixColumns.map((column) => {
      const storedColumn = storedMatrixColumns.find(item => item.key === column.key);
      const storedVisible = storedColumn?.visible ?? column.visible;
      return {
        ...column,
        visible: storedVisible,
        order: storedColumn?.order ?? column.order,
      };
    }),
    [matrixColumns, storedMatrixColumns],
  );
  const visibleMatrixColumnsCount = useMemo(
    () => displayedMatrixColumns.filter(column => column.visible).length,
    [displayedMatrixColumns],
  );
  const evaluatorRowColumns = useMemo<ColumnDef<PushEvaluatorRow>[]>(() => [
    {
      key: 'rowNumber',
      label: 'Строка',
      headerTooltip: 'Номер строки в исходном файле.',
      settingsLabel: 'Номер строки',
      width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.rowNumber,
      stretch: false,
      sortable: true,
      hideSortIcon: true,
      visible: false,
      order: 0,
      sortValue: item => item.rowNumber,
      render: item => (
        <span className={styles.summaryCell}>{item.rowNumber}</span>
      ),
    },
    {
      key: 'title',
      label: PUSH_QUALITY_COLUMN_LABELS.pushTitle,
      headerTooltip: 'Заголовок push-сообщения из исходного файла.',
      ...PUSH_QUALITY_CONTENT_COLUMN_PRESETS.pushTitle,
      sortable: true,
      visible: true,
      order: 1,
      sortValue: item => item.content?.title ?? '',
      render: (item) => {
        const title = item.content?.title?.trim();
        if (!title) {
          return <span className={styles.summaryCell}>—</span>;
        }
        return (
          <a
            className={`${styles.summaryCell} ${styles.summaryCellLink}`}
            href={evaluatorRowDetailHref(
              runId,
              item.rowId,
              runStatusQuery.data?.projectId ?? requestedProjectId,
            )}
            title={`Открыть строку «${title}»`}
          >
            {title}
          </a>
        );
      },
    },
    {
      key: 'description',
      label: PUSH_QUALITY_COLUMN_LABELS.pushText,
      headerTooltip: 'Текст push-сообщения из исходного файла.',
      ...PUSH_QUALITY_CONTENT_COLUMN_PRESETS.pushText,
      sortable: true,
      visible: true,
      order: 2,
      sortValue: item => item.content?.description ?? '',
      render: item => (
        <span className={styles.summaryCell} title={item.content?.description ?? ''}>
          {item.content?.description || '—'}
        </span>
      ),
    },
    {
      key: 'status',
      label: 'Статус',
      headerTooltip: 'Состояние расчёта проверки для строки.',
      ...TABLE_STATUS_COLUMN_PRESET,
      sortable: true,
      visible: true,
      order: 3,
      sortValue: item => evaluatorRowStatusLabel(item.status),
      render: item => (
        <TableStatusBadge
          tone={evaluatorRowStatusTone(item.status)}
          data-status={item.status}
          title={evaluatorRowStatusLabel(item.status)}
        >
          {evaluatorRowStatusLabel(item.status)}
        </TableStatusBadge>
      ),
    },
    {
      key: 'score',
      label: 'Оценка',
      headerTooltip: 'Оценка выбранной проверки для строки.',
      ...TABLE_SCORE_COLUMN_PRESET,
      sortable: true,
      visible: true,
      order: 4,
      align: 'right',
      sortValue: item => item.score,
      render: item => (
        <PushScoreBadge value={item.score} />
      ),
    },
    {
      key: 'tokens',
      label: 'Токены',
      headerTooltip: 'Общее количество входных и выходных токенов проверки для строки.',
      width: '72px',
      stretch: false,
      sortable: true,
      visible: false,
      order: 5,
      align: 'right',
      sortValue: item => item.usageAvailable
        ? item.inputTokens + item.outputTokens
        : null,
      render: (item) => {
        if (!item.usageAvailable) {
          return (
            <span
              className={styles.summaryCell}
              title="Данные о токенах ещё не доступны"
            >
              —
            </span>
          );
        }
        const inputTokens = formatCompactTableNumber(item.inputTokens);
        const outputTokens = formatCompactTableNumber(item.outputTokens);
        return (
          <span
            className={styles.summaryCell}
            title={`Входные: ${inputTokens} · выходные: ${outputTokens}`}
          >
            {formatCompactTableNumber(item.inputTokens + item.outputTokens)}
          </span>
        );
      },
    },
    {
      key: 'processingDurationMillis',
      label: 'Время',
      headerTooltip: 'Продолжительность обработки строки проверкой.',
      width: '72px',
      stretch: false,
      sortable: true,
      visible: false,
      order: 6,
      align: 'right',
      sortValue: item => item.processingDurationMillis > 0
        || item.usageAvailable
        ? item.processingDurationMillis
        : null,
      render: item => (
        <span className={styles.summaryCell}>
          {item.processingDurationMillis > 0 || item.usageAvailable
            ? formatPushClockDuration(item.processingDurationMillis)
            : '—'}
        </span>
      ),
    },
    {
      key: 'effectiveFormulaWeight',
      label: 'Вес',
      headerTooltip: 'Доля веса проверки в итоговом расчёте профиля.',
      ...TABLE_WEIGHT_COLUMN_PRESET,
      visible: false,
      sortable: false,
      order: 7,
      render: item => <span className={styles.weightCell}>{percentText(item.effectiveFormulaWeight)}</span>,
    },
    {
      key: 'llmCalls',
      label: 'Запусков',
      headerTooltip: 'Количество запусков проверки, включая вызовы этапов LLM.',
      ...TABLE_RUN_COUNT_COLUMN_PRESET,
      visible: false,
      sortable: false,
      order: 8,
      render: item => <span className={styles.callsCell}>{item.llmCalls}</span>,
    },
    {
      key: 'reason',
      label: PUSH_QUALITY_COLUMN_LABELS.scoreRationale,
      headerTooltip: 'Обоснование оценки, возвращённое проверкой.',
      width: 'minmax(220px, 1fr)',
      sortable: true,
      visible: true,
      order: 9,
      sortValue: evaluatorRowReason,
      render: (item) => {
        const reason = evaluatorRowReason(item);
        return (
          <span className={styles.summaryCell} title={reason}>
            {reason || '—'}
          </span>
        );
      },
    },
  ], [requestedProjectId, runId, runStatusQuery.data?.projectId]);
  const {
    columns: displayedEvaluatorRowColumns,
    isLoaded: areEvaluatorRowColumnSettingsLoaded,
    moveColumn: moveEvaluatorRowColumn,
    resetSettings: resetEvaluatorRowColumns,
    toggleColumnVisibility: toggleEvaluatorRowColumnVisibility,
  } = useTableSettings<PushEvaluatorRow>(
    'push-quality-evaluator-message-matrix-v1',
    evaluatorRowColumns,
    { columnOrderRevision: 3, columnVisibilityRevision: 2 },
  );
  const visibleEvaluatorRowColumnsCount = useMemo(
    () => displayedEvaluatorRowColumns.filter(column => column.visible).length,
    [displayedEvaluatorRowColumns],
  );
  const selectedEvaluatorRowIds = useMemo(
    () => new Set([activeRowId]),
    [activeRowId],
  );
  const selectedEvaluatorRowIndex = orderedEvaluatorRows.findIndex(
    item => item.rowId === activeRowId,
  );
  const canSelectPreviousEvaluatorRow = selectedEvaluatorRowIndex > 0;
  const canSelectNextEvaluatorRow = selectedEvaluatorRowIndex >= 0
    && selectedEvaluatorRowIndex < orderedEvaluatorRows.length - 1;
  const selectedMatrixResultIndex = matrixTableData.findIndex(
    result => v2EvaluatorKey(result) === selectedKey,
  );
  const canSelectPreviousMatrixResult = selectedMatrixResultIndex > 0;
  const canSelectNextMatrixResult = selectedMatrixResultIndex >= 0
    && selectedMatrixResultIndex < matrixTableData.length - 1;

  const resolvedProjectId = runStatusQuery.data?.projectId ?? requestedProjectId;
  const currentVersionHref = buildPushQualityRowNextRoute({
    runId,
    rowId: activeRowId,
  })
    + (resolvedProjectId
      ? `?projectId=${encodeURIComponent(resolvedProjectId)}`
      : '');
  const runHref = `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}`
    + (resolvedProjectId
      ? `?projectId=${encodeURIComponent(resolvedProjectId)}`
      : '')
    + '#push-quality-section-score';
  const rowBreadcrumbTitle = detail || activeEvaluatorRow
    ? detail?.content?.title?.trim()
      || activeEvaluatorRow?.content?.title?.trim()
      || detail?.id?.trim()
      || activeEvaluatorRow?.id?.trim()
      || 'Без названия'
    : 'Матрица доказательств';
  const evaluatorBreadcrumbTitle = (
    evaluatorLabels.get(requestedEvaluatorCode ?? '')?.trim()
      || requestedEvaluatorCode?.trim()
      || 'Без названия'
  );
  const breadcrumbTitleMeta = detail || activeEvaluatorRow
    ? evaluatorMode ? '(проверка)' : '(строка)'
    : null;
  const breadcrumbPushContent = detail?.content ?? activeEvaluatorRow?.content ?? null;
  const breadcrumbCopyValue = evaluatorMode
    ? evaluatorBreadcrumbTitle
    : rowBreadcrumbTitle;
  const breadcrumbCopyAriaLabel = evaluatorMode
    ? `Копировать название проверки «${breadcrumbCopyValue}»`
    : `Копировать заголовок пуша «${breadcrumbCopyValue}»`;
  const breadcrumbCopySuccessMessage = evaluatorMode
    ? 'Название проверки скопировано.'
    : 'Заголовок пуша скопирован.';
  const breadcrumbCopyErrorMessage = evaluatorMode
    ? 'Не удалось скопировать название проверки.'
    : 'Не удалось скопировать заголовок пуша.';
  const resultsTableTitle = evaluatorMode
    ? EVALUATOR_ROWS_TABLE_TITLE
    : ROW_EVALUATOR_RESULTS_TABLE_TITLE;

  return (
    <PushQualitySectionShell
      activeSection="audits"
      layout="detail-first"
      title={detail || activeEvaluatorRow
        ? evaluatorMode
          ? evaluatorBreadcrumbTitle
          : rowBreadcrumbTitle
        : rowBreadcrumbTitle}
      breadcrumbTitleMeta={breadcrumbTitleMeta}
      breadcrumbTitleTooltip={!evaluatorMode && breadcrumbPushContent ? (
        <PushMessageBreadcrumbTooltip content={breadcrumbPushContent} />
      ) : undefined}
      breadcrumbTitleAction={detail || activeEvaluatorRow ? {
        ariaLabel: breadcrumbCopyAriaLabel,
        onClick: () => copyBreadcrumbText(
          breadcrumbCopyValue,
          breadcrumbCopySuccessMessage,
          breadcrumbCopyErrorMessage,
        ),
      } : undefined}
      breadcrumbTitleMetaAction={evaluatorMode ? {
        ariaLabel: `${evaluatorDetailsOpen ? 'Закрыть' : 'Открыть'} проверку «${
          evaluatorBreadcrumbTitle
        }»`,
        expanded: evaluatorDetailsOpen,
        onClick: toggleEvaluatorDetails,
      } : undefined}
      projectId={resolvedProjectId ?? ''}
      breadcrumbFileName={runStatusQuery.data?.sourceFilename ?? null}
      breadcrumbFileHref={
        `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}?view=overview`
        + (resolvedProjectId
          ? `&projectId=${encodeURIComponent(resolvedProjectId)}`
          : '')
      }
      onProjectChange={(projectId) => navigate(
        `/ai-agent-testing/push-quality/audits${projectId
          ? `?projectId=${encodeURIComponent(projectId)}`
          : ''}`,
      )}
      actions={(
        <div className={styles.shellActions}>
          <a className={styles.headerLink} href={currentVersionHref}>Текущая версия</a>
          <a className={styles.headerLink} href={runHref}>К оценке файла</a>
        </div>
      )}
    >
      <div
        className={styles.page}
        data-push-quality-row-next-page
      >
        <div className={styles.body}>
          {(
            evaluatorMode && evaluatorRowsQuery.isLoading
            || shouldLoadDetail && detailQuery.isLoading && !detailQuery.isError
          ) && (
            <div className={styles.loading}>
              <PushSpinner size="large" label="Загружаем матрицу доказательств" />
            </div>
          )}
          {evaluatorMode && evaluatorRowsQuery.isError && (
            <PushFeedbackBanner intent="error">
              <PushFeedbackBody>
                <div className={styles.errorState}>
                  <span>{errorText(evaluatorRowsQuery.error)}</span>
                  <Button
                    appearance="secondary"
                    onClick={() => void evaluatorRowsQuery.refetch()}
                  >
                    Повторить загрузку
                  </Button>
                </div>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}
          {detailQuery.isError && (
            <PushFeedbackBanner intent="error">
              <PushFeedbackBody>
                <div className={styles.errorState}>
                  <span>{errorText(detailQuery.error)}</span>
                  <Button appearance="secondary" onClick={() => void detailQuery.refetch()}>
                    Повторить загрузку
                  </Button>
                </div>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}

          {(detail && verdict || activeEvaluatorRow !== null) && (
            <>
              <div
                ref={matrixLayoutRef}
                className={cspClassName({
                  '--push-row-decision-rail-width': `${displayedDecisionRailWidth}px`,
                  '--push-row-evidence-height': `${displayedEvidencePaneHeight}px`,
                }, styles.matrixLayout)}
                id="push-row-next-matrix"
              >
                <main
                  className={styles.mainPane}
                >
                  <PushQualityRowEvidenceMatrix
                    evaluatorMode={evaluatorMode}
                    title={resultsTableTitle}
                    paneRef={matrixPaneRef}
                    onKeyDown={handleMatrixKeyDown}
                    evaluatorRows={{
                      hasData: Boolean(evaluatorRowsQuery.data),
                      isLoading: evaluatorRowsQuery.isLoading,
                      isError: evaluatorRowsQuery.isError,
                      isFetching: evaluatorRowsQuery.isFetching,
                      currentPage: evaluatorRowsPage + 1,
                      totalPages: evaluatorRowsTotalPages,
                      pageSize: evaluatorRowsPageSize,
                      filteredCount: orderedEvaluatorRows.length,
                      totalCount: evaluatorAllItems.length,
                      search: evaluatorRowSearch,
                      filter: evaluatorRowFilter,
                      filterTabs: evaluatorRowFilterTabs,
                      sort: evaluatorRowSort,
                      columns: displayedEvaluatorRowColumns,
                      columnsLoaded: areEvaluatorRowColumnSettingsLoaded,
                      visibleColumnCount: visibleEvaluatorRowColumnsCount,
                      data: paginatedEvaluatorRows,
                      selectedIds: selectedEvaluatorRowIds,
                      canSelectPrevious: canSelectPreviousEvaluatorRow,
                      canSelectNext: canSelectNextEvaluatorRow,
                      onPageChange: selectEvaluatorRowsPage,
                      onPageSizeChange: (size) => {
                        setEvaluatorRowsPageSize(size);
                        setEvaluatorRowsPage(0);
                      },
                      onSearchChange: setEvaluatorRowSearch,
                      onFilterChange: setEvaluatorRowFilter,
                      onSort: sortEvaluatorRowsTable,
                      onSelectPrevious: () => selectAdjacentEvaluatorRow(-1),
                      onSelectNext: () => selectAdjacentEvaluatorRow(1),
                      onRefresh: () => { void evaluatorRowsQuery.refetch(); },
                      onToggleColumnVisibility: toggleEvaluatorRowColumnVisibility,
                      onMoveColumn: moveEvaluatorRowColumn,
                      onResetColumns: resetEvaluatorRowColumns,
                      additionalContextMenuItems: pointReevaluationItems,
                      onRowClick: item => setSelectedEvaluatorRowId(item.rowId),
                    }}
                    matrix={{
                      currentPage: matrixPage + 1,
                      totalPages: matrixTotalPages,
                      pageSize: matrixPageSize,
                      totalCount: matrixTableData.length,
                      filteredCount: visibleResults.length,
                      search: matrixSearch,
                      filter,
                      filterTabs: matrixFilterTabs,
                      sort: matrixSort,
                      columns: displayedMatrixColumns,
                      columnsLoaded: areMatrixColumnSettingsLoaded,
                      visibleColumnCount: visibleMatrixColumnsCount,
                      isFetching: detailQuery.isFetching,
                      data: paginatedMatrixTableData,
                      selectedIds: selectedResultIds,
                      onPageChange: page => setMatrixPage(page - 1),
                      onPageSizeChange: size => {
                        setMatrixPageSize(size);
                        setMatrixPage(0);
                      },
                      onSearchChange: setMatrixSearch,
                      onFilterChange: activateMatrixFilter,
                      onSort: sortMatrix,
                      onSelectPrevious: () => selectAdjacentMatrixResult(-1),
                      onSelectNext: () => selectAdjacentMatrixResult(1),
                      onRefresh: () => { void detailQuery.refetch(); },
                      onToggleColumnVisibility: toggleMatrixColumnVisibility,
                      onMoveColumn: moveMatrixColumn,
                      onResetColumns: resetMatrixColumns,
                      onRowClick: selectEvidenceFromRow,
                    }}
                  />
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
                    aria-label="Доказательство"
                  >
                    <div className={styles.evidenceInner}>
                      {selectedResult ? (
                        <div className={styles.evidenceContent}>
                          <section className={styles.llmExchange} aria-label="Запрос и ответ языковой модели для проверки">
                            {!selectedStage ? (
                              <p className={styles.emptyCopy}>
                                Для этой проверки вызов LLM не выполнялся.
                              </p>
                            ) : selectedExchangeQuery.isLoading ? (
                              <PushSpinner size="tiny" label="Загружаем запрос и ответ модели" />
                            ) : selectedExchangeQuery.isError ? (
                              <PushFeedbackBanner intent="warning">
                                <PushFeedbackBody>
                                  <div className={styles.errorState}>
                                    <span>
                                      Не удалось загрузить сохранённые запрос и ответ модели.
                                    </span>
                                    <Button
                                      appearance="secondary"
                                      disabled={selectedExchangeQuery.isFetching}
                                      onClick={() => {
                                        void selectedExchangeQuery.refetch();
                                      }}
                                    >
                                      Повторить загрузку
                                    </Button>
                                  </div>
                                </PushFeedbackBody>
                              </PushFeedbackBanner>
                            ) : selectedExchangeQuery.data ? (
                              <PushLlmExchangeViewer
                                exchangeKey={selectedStage.stageAttemptId}
                                request={{
                                  onTitleClick: canManageGlobalCatalog && evaluatorDetailsCode ? openEvaluatorPromptDetails : undefined,
                                  titleExpanded: evaluatorDetailsOpen,
                                  value: selectedExchangeQuery.data.request?.body ?? selectedExchangeQuery.data.llmRequestText,
                                  available: selectedExchangeQuery.data.request !== null || selectedExchangeQuery.data.llmRequestText !== null,
                                  unavailableMessage: 'Запрос к языковой модели недоступен.',
                                }}
                                response={{
                                  value: selectedExchangeQuery.data.llmResponseText,
                                  available: selectedExchangeQuery.data.llmResponseText !== null,
                                  unavailableMessage: 'Точный сохранённый ответ языковой модели недоступен.',
                                }} />
                            ) : null}
                          </section>
                        </div>
                      ) : selectedEvaluatorCheckNotPerformed ? (
                        <PushFeedbackBanner
                          intent="info"
                          title="Проверка не выполнена"
                        >
                          <PushFeedbackBody>
                            Для этой строки выбранная проверка не выполнялась.
                            Запрос к языковой модели, ответ и обоснование оценки отсутствуют.
                          </PushFeedbackBody>
                        </PushFeedbackBanner>
                      ) : (
                        <p
                          className={styles.emptyCopy}
                          data-push-quality-trace-state="unresolved"
                        >
                          {evaluatorMode
                            ? 'Выберите проверку в матрице.'
                            : 'Проверка не зафиксирована в ссылке. Выберите её в матрице, чтобы открыть точное доказательство.'}
                        </p>
                      )}
                    </div>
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

                <PushQualityRowEvidenceRail
                  detail={detail}
                  verdict={verdict}
                  activeEvaluatorRow={activeEvaluatorRow}
                  activeEvaluatorRowWithoutEvaluation={Boolean(
                    activeEvaluatorRowWithoutEvaluation
                  )}
                  selectedResult={selectedResult ?? null}
                  subjectRedundancy={subjectRedundancy}
                  evaluatorInputDeclarationLoading={evaluatorInputDeclarationLoading}
                  evaluatorInputDeclarationUnavailable={evaluatorInputDeclarationUnavailable}
                  declaredEvaluatorInputs={declaredEvaluatorInputs}
                  detailLoadError={detailQuery.isError}
                  railRef={decisionRailRef}
                  overflow={decisionRailOverflow}
                  onOverflowChange={updateDecisionRailOverflow}
                />
              </div>
            </>
          )}
        </div>
      </div>
      <PushEvaluatorDetailsDrawer
        open={evaluatorDetailsOpen && Boolean(evaluatorDetailsCode)}
        projectId={resolvedProjectId ?? ''}
        evaluator={evaluatorDetailsEvaluator}
        evaluatorCode={evaluatorDetailsCode}
        evaluatorVersionId={evaluatorDetailsVersionId}
        canManageGlobalCatalog={canManageGlobalCatalog}
        loading={evaluatorCatalogQuery.isLoading}
        previous={{
          disabled: evaluatorMode
            ? !canSelectPreviousEvaluatorRow
            : !canSelectPreviousMatrixResult,
          ariaLabel: evaluatorMode
            ? 'Предыдущее сообщение'
            : 'Предыдущая проверка',
          title: evaluatorMode
            ? 'Предыдущее сообщение'
            : 'Предыдущая проверка',
          onClick: () => {
            if (evaluatorMode) {
              selectAdjacentEvaluatorRow(-1);
            } else {
              selectAdjacentMatrixResult(-1);
            }
          },
        }}
        next={{
          disabled: evaluatorMode
            ? !canSelectNextEvaluatorRow
            : !canSelectNextMatrixResult,
          ariaLabel: evaluatorMode
            ? 'Следующее сообщение'
            : 'Следующая проверка',
          title: evaluatorMode
            ? 'Следующее сообщение'
            : 'Следующая проверка',
          onClick: () => {
            if (evaluatorMode) {
              selectAdjacentEvaluatorRow(1);
            } else {
              selectAdjacentMatrixResult(1);
            }
          },
        }}
        restoreFocusTarget={restoreEvaluatorDetailsFocus}
        onClose={closeEvaluatorDetails}
        onEvaluatorChanged={refreshEvaluatorDetails}
        onDirtyChange={setEvaluatorDetailsDirty}
      />
    </PushQualitySectionShell>
  );
};
