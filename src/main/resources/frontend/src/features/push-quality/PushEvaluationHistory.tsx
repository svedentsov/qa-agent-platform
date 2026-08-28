import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  Download,
  ExternalLink,
  History,
  LogIn,
  LogOut,
  RefreshCw,
  Trash2,
} from 'lucide-react';
import { useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  DataTableToolbar,
  FilterButton,
  FilterControlsPanel,
  FilterField,
  FilterSelect,
  SearchInput,
  TableSortControl,
  TableToolbarButton,
} from '../../components/table-toolbar';
import tooltipStyles from '../../components/shared/tooltip.module.css';
import { Tooltip } from '../../components/Tooltip';
import {
  CHECKBOX_COLUMN_WIDTH,
  DataTable,
  DateCell,
  MiniProgress,
  TABLE_SCORE_COLUMN_PRESET,
  TABLE_STATUS_COLUMN_PRESET,
  TableStatusBadge,
  type TableStatusTone,
  TableColumnSettings,
  TableCellDetailsTooltip,
  TablePagination,
  TokensCell,
  useTableSelection,
  useTableSettings,
} from '../../components/table';
import type { ContextMenuItem } from '../../components/menu';
import {
  formatCompactTableNumber,
  formatCompactTableUsd,
  formatDateTimeFull,
} from '../../utils/formatters';
import { confirmAction } from '@/components/confirmation/confirmAction';
import type {
  ColumnDef,
  SortState,
} from '../../components/table';
import {
  deletePushEvaluation,
  downloadPushSourceCsv,
  getPushEvaluationStatus,
  getTokenCosts,
  listPushEvaluationHistory,
  listPushEvaluationHistoryAcrossProjects,
  rescorePushEvaluation,
} from './api';
import type {
  PushEvaluationHistoryItem,
  PushProjectOption,
} from './types';
import {
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import { savePushDownload } from './pushQualityDownloads';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushScoreBadge } from './PushScoreBadge';
import {
  formatPushClockDuration,
  formatPushDuration,
  formatPushScoreBadge,
} from './pushQualityFormatting';
import {
  invalidatePushQualityMutation,
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';

const DEFAULT_PAGE_SIZE = PUSH_QUALITY_PAGE_LIMITS.history.uiDefault;
const createDefaultHistorySortState = (): SortState => ({
  field: 'createdAt',
  desc: true,
});
const PAGE_SIZE_OPTIONS = [...PUSH_QUALITY_PAGE_LIMITS.history.options];
const HISTORY_TABLE_ID = 'push-quality-history';
const HISTORY_COLUMN_ORDER_REVISION = 10;
const HISTORY_COLUMN_VISIBILITY_REVISION = 1;
const HISTORY_DATE_TIME_COLUMN_WIDTH = '136px';
const HISTORY_TIME_COLUMN_WIDTH = '72px';
const HISTORY_TOKEN_COLUMN_WIDTH = '72px';
const HISTORY_COST_COLUMN_WIDTH = '64px';
const HISTORY_ACTIVE_RUN_REFRESH_MILLIS = 5_000;
const sourceFileType = (filename: string | null | undefined): 'CSV' | 'XLSX' => (
  filename?.trim().toLowerCase().endsWith('.xlsx') ? 'XLSX' : 'CSV'
);
const HISTORY_TOKENS_PER_SECOND_FORMATTER = new Intl.NumberFormat('ru-RU', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 1,
});
const HISTORY_SECONDS_FORMATTER = new Intl.NumberFormat('ru-RU', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 1,
});
const HISTORY_CHECKS_PER_SECOND_FORMATTER = new Intl.NumberFormat('ru-RU', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 2,
});
const RESCORE_ELIGIBLE_STATUSES = new Set([
  'FAILED',
  'COMPLETED',
  'CANCELLED',
]);
const createIdempotencyKey = (): string => (
  typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `push-rescore-${Date.now()}-${Math.random().toString(16).slice(2)}`
);

const canRescore = (item: PushEvaluationHistoryItem): boolean => (
  item.sourceState === 'AVAILABLE'
  && RESCORE_ELIGIBLE_STATUSES.has(item.status)
);

const formatHistoryDirectionalDuration = (
  durationMillis: number | null,
): string => {
  if (durationMillis == null) return '—';
  return durationMillis === 0
    ? '0 мс'
    : formatPushDuration(durationMillis);
};

const formatHistoryTokensPerSecond = (
  tokensPerSecond: number | null,
): string => (
  tokensPerSecond == null
    ? '—'
    : `${Math.abs(tokensPerSecond) >= 1_000
      ? formatCompactTableNumber(tokensPerSecond)
      : HISTORY_TOKENS_PER_SECOND_FORMATTER.format(tokensPerSecond)} ток/с`
);

const historyAverageCheckDurationMillis = (
  item: PushEvaluationHistoryItem,
): number | null => {
  if (item.completedChecks <= 0) return null;
  return Math.round(Math.max(0, item.durationMillis) / item.completedChecks);
};

const historyCheckProgressPercent = (
  item: PushEvaluationHistoryItem,
): number => {
  const fraction = item.totalChecks > 0
    ? item.completedChecks / item.totalChecks
    : item.progress;
  return Math.min(100, Math.max(0, fraction * 100));
};

const HISTORY_ESTIMATE_SAMPLE_LIMIT = 20;
const HISTORY_ESTIMATE_STALE_AFTER_MILLIS = 2 * 60_000;

type HistoryExecutionBaseline = {
  averageCheckDurationMillis: number;
  sampleCheckCount: number;
  sampleRunCount: number;
};

type HistoryExecutionEstimate =
  | {
    state: 'available';
    baseline: HistoryExecutionBaseline;
    estimatedCompletionAtMillis: number;
    estimatedRemainingMillis: number;
    estimatedTotalMillis: number;
    stalledForMillis: number | null;
  }
  | {
    state: 'overdue';
    baseline: HistoryExecutionBaseline;
    estimatedCompletionAtMillis: number;
    estimatedOverrunMillis: number;
    estimatedTotalMillis: number;
    stalledForMillis: number | null;
  }
  | {
    state: 'waiting';
  };

const historyExecutionBaseline = (
  items: readonly PushEvaluationHistoryItem[],
  target: PushEvaluationHistoryItem,
): HistoryExecutionBaseline | null => {
  const targetStartedAtMillis = target.startedAt
    ? Date.parse(target.startedAt)
    : Number.NaN;
  const samples = items
    .filter((candidate) => {
      if (
        candidate.runId === target.runId
        || candidate.status !== 'COMPLETED'
        || candidate.completedChecks <= 0
        || candidate.durationMillis <= 0
      ) return false;
      if (
        target.projectId
        && candidate.projectId
        && target.projectId !== candidate.projectId
      ) return false;
      if (!Number.isFinite(targetStartedAtMillis)) return true;
      const candidateCompletedAtMillis = Date.parse(
        candidate.completedAt ?? candidate.updatedAt,
      );
      return Number.isFinite(candidateCompletedAtMillis)
        && candidateCompletedAtMillis <= targetStartedAtMillis;
    })
    .sort((left, right) => Date.parse(right.completedAt ?? right.updatedAt)
      - Date.parse(left.completedAt ?? left.updatedAt))
    .slice(0, HISTORY_ESTIMATE_SAMPLE_LIMIT);
  const sampleCheckCount = samples.reduce(
    (total, sample) => total + sample.completedChecks,
    0,
  );
  const sampleDurationMillis = samples.reduce(
    (total, sample) => total + sample.durationMillis,
    0,
  );
  if (sampleCheckCount <= 0 || sampleDurationMillis <= 0) return null;
  return {
    averageCheckDurationMillis: sampleDurationMillis / sampleCheckCount,
    sampleCheckCount,
    sampleRunCount: samples.length,
  };
};

const historyExecutionEstimate = (
  item: PushEvaluationHistoryItem,
  historyItems: readonly PushEvaluationHistoryItem[],
): HistoryExecutionEstimate | null => {
  if (item.status !== 'EVALUATING') {
    return null;
  }

  if (!item.startedAt || item.totalChecks <= 0) return { state: 'waiting' };
  const startedAtMillis = Date.parse(item.startedAt);
  const updatedAtMillis = Date.parse(item.updatedAt);
  if (!Number.isFinite(startedAtMillis)) {
    return { state: 'waiting' };
  }

  const baseline = historyExecutionBaseline(historyItems, item);
  if (!baseline) return { state: 'waiting' };
  const observedAtMillis = startedAtMillis + item.durationMillis;
  const stalledForMillis = Number.isFinite(updatedAtMillis)
    ? Math.max(
      0,
      observedAtMillis - Math.min(
        observedAtMillis,
        Math.max(startedAtMillis, updatedAtMillis),
      ),
    )
    : 0;
  const estimatedTotalMillis = Math.round(
    baseline.averageCheckDurationMillis * item.totalChecks,
  );
  if (!Number.isFinite(estimatedTotalMillis) || estimatedTotalMillis < 0) {
    return { state: 'waiting' };
  }

  const estimatedCompletionAtMillis = startedAtMillis + estimatedTotalMillis;
  const sharedEstimate = {
    baseline,
    estimatedCompletionAtMillis,
    estimatedTotalMillis,
    stalledForMillis: stalledForMillis > HISTORY_ESTIMATE_STALE_AFTER_MILLIS
      ? stalledForMillis
      : null,
  };
  if (observedAtMillis > estimatedCompletionAtMillis) {
    return {
      state: 'overdue',
      ...sharedEstimate,
      estimatedOverrunMillis: observedAtMillis - estimatedCompletionAtMillis,
    };
  }
  return {
    state: 'available',
    ...sharedEstimate,
    estimatedRemainingMillis: estimatedCompletionAtMillis - observedAtMillis,
  };
};

const formatHistoryChecksPerSecond = (
  baseline: HistoryExecutionBaseline,
): string => HISTORY_CHECKS_PER_SECOND_FORMATTER.format(
  1_000 / baseline.averageCheckDurationMillis,
);

const formatHistoryAverageCheckDuration = (durationMillis: number): string => {
  if (durationMillis < 1_000) {
    return `${durationMillis.toLocaleString('ru-RU')} мс`;
  }
  if (durationMillis < 60_000) {
    return `${HISTORY_SECONDS_FORMATTER.format(
      durationMillis / 1_000,
    )} сек`;
  }
  return formatPushClockDuration(durationMillis);
};

type HistoryHintDetail = {
  label: string;
  value: React.ReactNode;
};

type HistoryHintTooltipProps = {
  title: string;
  description?: string;
  details?: HistoryHintDetail[];
  children: React.ReactNode;
};

const HistoryHintTooltip: React.FC<HistoryHintTooltipProps> = ({
  children,
  description,
  details = [],
  title,
}) => (
  <Tooltip
    content={(
      <div className={tooltipStyles.tooltipSection}>
        <span className={tooltipStyles.tooltipTitle}>{title}</span>
        {description && <span>{description}</span>}
        {details.map(detail => (
          <div className={tooltipStyles.tooltipRow} key={detail.label}>
            <span className={tooltipStyles.tooltipLabel}>{detail.label}</span>
            <span className={tooltipStyles.tooltipValue}>{detail.value}</span>
          </div>
        ))}
      </div>
    )}
  >
    {children}
  </Tooltip>
);

const historyHeaderTooltip = (description: string) => (
  column: ColumnDef<PushEvaluationHistoryItem>,
) => (
  <HistoryHintTooltip title={column.label} description={description}>
    <span>{column.label}</span>
  </HistoryHintTooltip>
);

type LlmFlowDirection = 'input' | 'output';

const historyFlowHeaderTooltip = (
  direction: LlmFlowDirection,
  description: string,
) => (
  column: ColumnDef<PushEvaluationHistoryItem>,
) => {
  const DirectionIcon = direction === 'input'
    ? LogIn
    : LogOut;
  const isTokenFlowColumn = column.key === 'inputTokens'
    || column.key === 'outputTokens';
  const isCompactFlowColumn = isTokenFlowColumn
    || column.key === 'inputCostUsd'
    || column.key === 'outputCostUsd';
  const [metric, qualifier = direction === 'input' ? 'вход' : 'выход'] = column.label
    .split(' · ');

  return (
    <HistoryHintTooltip title={column.label} description={description}>
      <span className={`${styles.historyFlowHeader} ${
        isCompactFlowColumn ? styles.historyCompactFlowHeader : ''
      }`}
      data-flow-header-density={isCompactFlowColumn ? 'compact' : undefined}
      data-token-flow-header={isTokenFlowColumn ? 'compact' : undefined}>
        <span>{metric}</span>
        <span
          aria-hidden="true"
          className={styles.historyFlowIcon}
          data-table-header-icon="true"
          data-llm-direction={direction}
        >
          <DirectionIcon />
        </span>
        <span className={styles.visuallyHidden}>{` · ${qualifier}`}</span>
      </span>
    </HistoryHintTooltip>
  );
};

const HISTORY_DEFAULT_COLUMNS: ColumnDef<PushEvaluationHistoryItem>[] = [
  {
    key: 'sourceSha256',
    label: 'Файл',
    width: 'minmax(230px, 1fr)',
    sortable: true,
    visible: true,
    order: 0,
  },
  {
    key: 'projectName',
    label: 'Проект',
    width: 'minmax(128px, 0.75fr)',
    sortable: true,
    visible: false,
    order: 1,
    renderHeader: historyHeaderTooltip(
      'Проект, в котором был загружен и обработан файл.',
    ),
  },
  {
    key: 'sourceFileType',
    label: 'Тип',
    width: '64px',
    sortable: false,
    visible: false,
    order: 2,
    renderHeader: historyHeaderTooltip('Формат загруженного исходного файла.'),
  },
  {
    key: 'runType',
    label: 'Проверка',
    width: '80px',
    sortable: true,
    visible: true,
    order: 3,
    renderHeader: historyHeaderTooltip(
      'Сценарий и глубина проверки, применённые к файлу.',
    ),
  },
  {
    key: 'runId',
    label: 'ID запуска',
    width: '80px',
    sortable: true,
    visible: false,
    order: 19,
  },
  {
    key: 'createdAt',
    label: 'Создано',
    width: HISTORY_DATE_TIME_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 17,
  },
  {
    key: 'updatedAt',
    label: 'Обновлено',
    width: HISTORY_DATE_TIME_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 18,
  },
  {
    key: 'status',
    label: 'Статус',
    ...TABLE_STATUS_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 4,
    renderHeader: historyHeaderTooltip('Текущий этап выполнения аудита.'),
  },
  {
    key: 'verdict',
    label: 'Итог',
    width: '80px',
    sortable: true,
    visible: true,
    order: 5,
    renderHeader: historyHeaderTooltip(
      'Итоговое решение по результатам проверки.',
    ),
  },
  {
    key: 'totalRows',
    label: 'Строк',
    width: '44px',
    stretch: false,
    sortable: true,
    visible: true,
    order: 7,
  },
  {
    key: 'inputTokens',
    label: 'Токены · вход',
    width: HISTORY_TOKEN_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 12,
    renderHeader: historyFlowHeaderTooltip(
      'input',
      'В LLM — токены запроса и контекста, переданные модели.',
    ),
  },
  {
    key: 'outputTokens',
    label: 'Токены · выход',
    width: HISTORY_TOKEN_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 13,
    renderHeader: historyFlowHeaderTooltip(
      'output',
      'Из LLM — токены ответа, сгенерированные моделью.',
    ),
  },
  {
    key: 'totalTokens',
    label: 'Токены',
    width: HISTORY_TOKEN_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 11,
    renderHeader: historyHeaderTooltip(
      'Сумма входных и выходных токенов за весь аудит.',
    ),
  },
  {
    key: 'completedChecks',
    label: 'Проверок',
    width: '80px',
    sortable: true,
    visible: true,
    order: 8,
    renderHeader: historyHeaderTooltip(
      'Количество выполненных проверок относительно всех проверок файла: строки × проверки.',
    ),
  },
  {
    key: 'llmAverageLatencyMillis',
    label: 'Время Δ',
    width: HISTORY_TIME_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 10,
    renderHeader: historyHeaderTooltip(
      'Среднее время на одну выполненную проверку: общее время аудита, разделённое на количество завершённых проверок.',
    ),
  },
  {
    key: 'inputCostUsd',
    label: 'Цена · вход',
    width: HISTORY_COST_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 15,
    renderHeader: historyFlowHeaderTooltip(
      'input',
      'В LLM — расчётная цена токенов запроса и контекста.',
    ),
  },
  {
    key: 'outputCostUsd',
    label: 'Цена · выход',
    width: HISTORY_COST_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 16,
    renderHeader: historyFlowHeaderTooltip(
      'output',
      'Из LLM — расчётная цена токенов ответа.',
    ),
  },
  {
    key: 'totalCostUsd',
    label: 'Цена',
    width: HISTORY_COST_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 14,
    renderHeader: historyHeaderTooltip(
      'Расчётная стоимость входных и выходных токенов в долларах США.',
    ),
  },
  {
    key: 'durationMillis',
    label: 'Время',
    width: HISTORY_TIME_COLUMN_WIDTH,
    sortable: true,
    visible: true,
    order: 9,
    renderHeader: historyHeaderTooltip(
      'Общее время выполнения аудита от запуска до завершения.',
    ),
  },
  {
    key: 'totalScore',
    label: 'Оценка',
    ...TABLE_SCORE_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 6,
  },
];

const HISTORY_CHECKBOX_COLUMN: ColumnDef<PushEvaluationHistoryItem> = {
  key: 'checkbox',
  label: '',
  width: CHECKBOX_COLUMN_WIDTH,
  sortable: false,
  visible: true,
  order: -1,
};

const HISTORY_ALL_PROJECTS_COLUMNS: ColumnDef<PushEvaluationHistoryItem>[] =
  HISTORY_DEFAULT_COLUMNS.map(column => (
    column.key === 'projectName'
      ? { ...column, visible: true }
      : column
  ));

const statusLabel = (status: string): string => ({
  UPLOADED: 'Ожидает',
  VALIDATING: 'Проверка структуры',
  EVALUATING: 'Проверка',
  DETERMINISTIC_RUNNING: 'Детерминированные правила',
  SEMANTIC_RUNNING: 'Смысловая проверка',
  AGGREGATING: 'Подведение итогов',
  COMPLETED: 'Завершено',
  PARTIAL: 'Завершено частично',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменено',
}[status] ?? pushMachineValueLabel(status));

const HISTORY_STATUS_TONES: Record<string, TableStatusTone> = {
  UPLOADED: 'neutral',
  VALIDATING: 'info',
  EVALUATING: 'info',
  DETERMINISTIC_RUNNING: 'info',
  SEMANTIC_RUNNING: 'accent',
  AGGREGATING: 'warning',
  COMPLETED: 'success',
  PARTIAL: 'warning',
  FAILED: 'danger',
  CANCELLED: 'danger',
};

const historyStatusTone = (status: string): TableStatusTone => (
  HISTORY_STATUS_TONES[status] ?? 'neutral'
);

const formatHistoryScore = (score: number): string => formatPushScoreBadge(score);

const historyRunTypeLabel = (runType: string): string => ({
  INITIAL: 'Первичная',
  FULL_RESCORE: 'Пересчёт',
  ROW_CORRECTION: 'Коррекция',
}[runType] ?? 'Другое');

const historyVerdictLabel = (verdict: string | null): string => ({
  PASS: 'Готово',
  REVIEW: 'Проверить',
  WARN: 'Замечания',
  BLOCK: 'Блокировка',
}[verdict ?? ''] ?? (verdict ? 'Другое' : 'Ожидание'));

const verdictLabel = (verdict: string | null): string => ({
  PASS: 'Можно отправлять',
  REVIEW: 'Нужна проверка',
  WARN: 'Есть замечания',
  BLOCK: 'Отправка заблокирована',
}[verdict ?? ''] ?? (verdict ?? 'Ещё нет итога'));

const historyTitle = (item: PushEvaluationHistoryItem): string => (
  item.sourceFilename?.trim() || `${item.sourceSha256.slice(0, 12)}…`
);

const historyRunHref = (
  item: PushEvaluationHistoryItem,
  fallbackProjectId: string,
): string => {
  const targetProjectId = item.projectId ?? fallbackProjectId;
  const parameters = new URLSearchParams();
  if (targetProjectId) parameters.set('projectId', targetProjectId);
  const query = parameters.toString();
  return `/ai-agent-testing/push-quality/${encodeURIComponent(item.runId)}${
    query ? `?${query}` : ''
  }`;
};

const historyScoreHref = (
  item: PushEvaluationHistoryItem,
  fallbackProjectId: string,
): string => `${historyRunHref(item, fallbackProjectId)}#push-quality-section-score`;

const shortRunId = (runId: string): string => (
  runId.length > 13
    ? `${runId.slice(0, 8)}…${runId.slice(-4)}`
    : runId
);

type Props = {
  projectId: string;
  allProjects?: boolean;
  projects?: readonly PushProjectOption[];
  projectsLoading?: boolean;
  onOpen: (runId: string, projectId?: string) => void;
  onOpenScore: (runId: string, projectId?: string) => void;
};

export const PushEvaluationHistory: React.FC<Props> = ({
  projectId,
  allProjects = false,
  projects = [],
  projectsLoading = false,
  onOpen,
  onOpenScore,
}) => {
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState<number>(DEFAULT_PAGE_SIZE);
  const [searchQuery, setSearchQuery] = useState('');
  const [showFilters, setShowFilters] = useState(false);
  const [statusFilter, setStatusFilter] = useState<string | null>(null);
  const [verdictFilter, setVerdictFilter] = useState<string | null>(null);
  const [downloadRunId, setDownloadRunId] = useState<string | null>(null);
  const [downloadError, setDownloadError] = useState<string | null>(null);
  const [deleteRunId, setDeleteRunId] = useState<string | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [bulkDeletePending, setBulkDeletePending] = useState(false);
  const [bulkDeleteError, setBulkDeleteError] = useState<string | null>(null);
  const [rescoreRunId, setRescoreRunId] = useState<string | null>(null);
  const [rescoreError, setRescoreError] = useState<string | null>(null);
  const rescoreIdempotencyKeys = useRef(new Map<string, string>());
  const [sortState, setSortState] = useState<SortState>(
    createDefaultHistorySortState,
  );
  const {
    columns: configurableColumns,
    isLoaded: areColumnSettingsLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<PushEvaluationHistoryItem>(
    allProjects ? `${HISTORY_TABLE_ID}-all-projects` : HISTORY_TABLE_ID,
    allProjects ? HISTORY_ALL_PROJECTS_COLUMNS : HISTORY_DEFAULT_COLUMNS,
    {
      columnOrderRevision: HISTORY_COLUMN_ORDER_REVISION,
      columnVisibilityRevision: HISTORY_COLUMN_VISIBILITY_REVISION,
    },
  );
  const queryClient = useQueryClient();
  useEffect(() => {
    setPage(0);
    setSearchQuery('');
    setStatusFilter(null);
    setVerdictFilter(null);
    setDeleteError(null);
    setBulkDeleteError(null);
    setRescoreError(null);
    setSortState(createDefaultHistorySortState());
  }, [allProjects, projectId]);

  const projectSignature = useMemo(
    () => [...projects]
      .sort((left, right) => left.id.localeCompare(right.id))
      .map(project => `${project.id}:${project.name}`)
      .join('|'),
    [projects],
  );
  const currentProjectName = useMemo(
    () => projects.find(project => project.id === projectId)?.name,
    [projectId, projects],
  );
  const historyEnabled = allProjects
    ? !projectsLoading
    : Boolean(projectId);

  const historyQuery = useQuery({
    queryKey: allProjects
      ? pushQualityKeys.systemHistory(projectSignature, page, pageSize)
      : pushQualityKeys.history(projectId, page, pageSize),
    queryFn: () => allProjects
      ? listPushEvaluationHistoryAcrossProjects(projects, page, pageSize)
      : listPushEvaluationHistory(projectId, page, pageSize),
    enabled: historyEnabled,
    ...pushIdentityQuery,
  });
  const tokenCostsQuery = useQuery({
    queryKey: ['token-costs'],
    queryFn: getTokenCosts,
    enabled: historyEnabled,
    staleTime: 5 * 60 * 1000,
  });
  const history = historyQuery.data;
  const activeHistoryItems = useMemo(
    () => (history?.items ?? []).filter(item => item.status === 'EVALUATING'),
    [history?.items],
  );
  const activeHistoryRunQueries = useQueries({
    queries: activeHistoryItems.map(item => ({
      queryKey: pushQualityKeys.run(item.runId),
      queryFn: () => getPushEvaluationStatus(item.runId),
      refetchInterval: HISTORY_ACTIVE_RUN_REFRESH_MILLIS,
      ...pushIdentityQuery,
    })),
  });
  const activeHistoryRunsById = useMemo(() => new Map(
    activeHistoryItems.flatMap((item, index) => {
      const run = activeHistoryRunQueries[index]?.data;
      return run ? [[item.runId, run] as const] : [];
    }),
  ), [activeHistoryItems, activeHistoryRunQueries]);
  const activeFilters = Number(Boolean(statusFilter))
    + Number(Boolean(verdictFilter));
  const filteredItems = useMemo(() => {
    const query = searchQuery.trim().toLocaleLowerCase('ru-RU');
    return (history?.items ?? []).map(item => (
      item.projectName || !currentProjectName
        ? item
        : { ...item, projectName: currentProjectName }
    )).filter((item) => {
      if (statusFilter && item.status !== statusFilter) return false;
      if (verdictFilter && item.verdict !== verdictFilter) return false;
      if (!query) return true;
      return [
        item.runId,
        item.sourceSha256,
        sourceFileType(item.sourceFilename),
        statusLabel(item.status),
        activeHistoryRunsById.get(item.runId)?.job?.status === 'PAUSED'
          ? 'На паузе'
          : '',
        historyVerdictLabel(item.verdict),
        verdictLabel(item.verdict),
        historyRunTypeLabel(item.runType),
        pushMachineValueLabel(item.runType),
        item.sourceFilename ?? '',
        item.projectName ?? '',
      ].some((value) => value.toLocaleLowerCase('ru-RU').includes(query));
    });
  }, [
    currentProjectName,
    activeHistoryRunsById,
    history?.items,
    searchQuery,
    statusFilter,
    verdictFilter,
  ]);
  const filteredItemIds = useMemo(
    () => filteredItems.map(item => item.runId),
    [filteredItems],
  );
  const {
    selectedIds,
    isAllSelected,
    isIndeterminate,
    selectAll,
    selectRow,
    setSelectedIds,
  } = useTableSelection(filteredItemIds);
  const selectedCurrentPageRowCount = useMemo(
    () => filteredItemIds.filter(id => selectedIds.has(id)).length,
    [filteredItemIds, selectedIds],
  );
  const selectCurrentHistoryPage = useCallback(() => {
    setSelectedIds(current => {
      const next = new Set(current);
      filteredItemIds.forEach(id => next.add(id));
      return next;
    });
  }, [filteredItemIds, setSelectedIds]);
  const selectAllLoadedHistoryRows = useCallback(() => {
    setSelectedIds(new Set((history?.items ?? []).map(item => item.runId)));
  }, [history?.items, setSelectedIds]);
  const clearHistorySelection = useCallback(() => {
    setSelectedIds(new Set());
  }, [setSelectedIds]);
  const allHistoryRowsLoaded = Boolean(
    history && history.items.length >= history.totalItems,
  );
  const selectedHistoryItems = useMemo(
    () => (history?.items ?? []).filter(item => selectedIds.has(item.runId)),
    [history?.items, selectedIds],
  );
  const filtersActive = activeFilters > 0 || Boolean(searchQuery.trim());
  const visibleConfigurableColumns = useMemo(
    () => configurableColumns.filter(column => column.visible).length,
    [configurableColumns],
  );
  const tableColumns = useMemo<ColumnDef<PushEvaluationHistoryItem>[]>(() => [
    HISTORY_CHECKBOX_COLUMN,
    ...configurableColumns.map((column) => {
      switch (column.key) {
        case 'sourceSha256':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              const href = historyRunHref(item, projectId);
              return (
              <a
                className={[
                  styles.tableCellButton,
                  styles.historyCellText,
                  styles.historyFileLink,
                ].join(' ')}
                href={href}
                title={item.sourceFilename?.trim() || `SHA-256: ${item.sourceSha256}`}
                onClick={(event) => {
                  event.stopPropagation();
                  if (
                    event.ctrlKey
                    || event.metaKey
                    || event.shiftKey
                    || event.altKey
                  ) return;
                  event.preventDefault();
                  onOpen(item.runId, item.projectId ?? projectId);
                }}
                onAuxClick={event => event.stopPropagation()}
              >
                {historyTitle(item)}
              </a>
              );
            },
          };
        case 'sourceFileType':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              const format = sourceFileType(item.sourceFilename);
              return (
                <HistoryHintTooltip
                  title="Тип"
                  details={[{ label: 'Формат:', value: format }]}
                >
                  <span className={styles.historyCellText}>
                    {format.toLowerCase()}
                  </span>
                </HistoryHintTooltip>
              );
            },
          };
        case 'projectName':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => (
              <span
                className={styles.historyCellText}
                title={item.projectName ?? 'Проект не определён'}
              >
                {item.projectName ?? '—'}
              </span>
            ),
          };
        case 'runType':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              const label = historyRunTypeLabel(item.runType);
              const description = pushMachineValueLabel(item.runType);
              return (
                <HistoryHintTooltip
                  title="Проверка"
                  details={[
                    { label: 'Описание:', value: description },
                    { label: 'Код:', value: item.runType },
                  ]}
                >
                  <span className={styles.historyCellText}>{label}</span>
                </HistoryHintTooltip>
              );
            },
          };
        case 'runId':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => (
              <span
                className={styles.historyCellText}
                title={item.runId}
              >
                {shortRunId(item.runId)}
              </span>
            ),
          };
        case 'createdAt':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => (
              <DateCell date={item.createdAt} includeTime />
            ),
          };
        case 'status':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              const label = statusLabel(item.status);
              if (item.status === 'EVALUATING') {
                const progressPercent = historyCheckProgressPercent(item);
                const liveJob = activeHistoryRunsById.get(item.runId)?.job;
                const isPaused = liveJob?.status === 'PAUSED';
                const isPausing = liveJob?.status === 'CLAIMED'
                  && liveJob.pauseRequestedAt != null;
                const visibleStatus = isPaused
                  ? 'На паузе'
                  : isPausing ? 'Пауза…' : null;
                const fullStatus = isPaused
                  ? 'На паузе'
                  : isPausing ? 'Приостанавливается' : null;
                const roundedProgress = Math.round(progressPercent);
                return (
                  <MiniProgress
                    ariaLabel={fullStatus
                      ? `${fullStatus}: ${roundedProgress}%`
                      : `Проверка: ${roundedProgress}%`}
                    className={styles.historyStatusProgress}
                    value={progressPercent}
                    status={fullStatus ? 'paused' : 'processing'}
                    showValue
                    showStatusText={visibleStatus != null}
                    statusText={visibleStatus ?? `Проверка: ${roundedProgress}%`}
                    tooltipContent={(
                      <>
                        {fullStatus && <span>Состояние: {fullStatus}</span>}
                        <span>
                          Строки: {item.processedRows.toLocaleString('ru-RU')}
                          {' '}из {item.totalRows.toLocaleString('ru-RU')}
                        </span>
                        <span>
                          Проверки: {item.completedChecks.toLocaleString('ru-RU')}
                          {' '}из {item.totalChecks.toLocaleString('ru-RU')}
                        </span>
                      </>
                    )}
                  />
                );
              }
              return (
                <HistoryHintTooltip
                  title="Статус"
                  details={[
                    { label: 'Значение:', value: label },
                    { label: 'Код:', value: item.status },
                  ]}
                >
                  <TableStatusBadge
                    tone={historyStatusTone(item.status)}
                    data-status={item.status}
                  >
                    {label}
                  </TableStatusBadge>
                </HistoryHintTooltip>
              );
            },
          };
        case 'verdict':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              const label = historyVerdictLabel(item.verdict);
              const description = verdictLabel(item.verdict);
              return (
                <HistoryHintTooltip
                  title="Итог"
                  details={[
                    { label: 'Описание:', value: description },
                    { label: 'Код:', value: item.verdict ?? '—' },
                  ]}
                >
                  <span className={styles.historyCellText}>{label}</span>
                </HistoryHintTooltip>
              );
            },
          };
        case 'totalRows':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => (
              <Tooltip
                content={(
                  <div className={tooltipStyles.tooltipSection}>
                    <span className={tooltipStyles.tooltipTitle}>
                      Строки файла
                    </span>
                    <div className={tooltipStyles.tooltipRow}>
                      <span className={tooltipStyles.tooltipLabel}>Проверено:</span>
                      <span className={tooltipStyles.tooltipValue}>
                        {item.processedRows.toLocaleString('ru-RU')}
                      </span>
                    </div>
                    <div className={tooltipStyles.tooltipRow}>
                      <span className={tooltipStyles.tooltipLabel}>Всего:</span>
                      <span className={tooltipStyles.tooltipValue}>
                        {item.totalRows.toLocaleString('ru-RU')}
                      </span>
                    </div>
                  </div>
                )}
              >
                <span className={styles.historyNumeric}>
                  {item.totalRows.toLocaleString('ru-RU')}
                </span>
              </Tooltip>
            ),
          };
        case 'totalScore':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              if (item.totalScore == null) {
                return <PushScoreBadge value={null} />;
              }
              const score = formatHistoryScore(item.totalScore);
              return (
                <PushQualityNavigationLink
                  className={styles.historyScoreLink}
                  href={historyScoreHref(item, projectId)}
                  aria-label={`Открыть расчёт оценки ${score}`}
                  title="Посмотреть, как рассчитана оценка"
                  onClick={event => event.stopPropagation()}
                  onNavigate={() => onOpenScore(
                    item.runId,
                    item.projectId ?? projectId,
                  )}
                >
                  <PushScoreBadge value={item.totalScore} />
                </PushQualityNavigationLink>
              );
            },
          };
        case 'inputTokens':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => (
              <HistoryHintTooltip
                title="Токены · вход"
                description="В LLM — запрос и контекст."
                details={[{
                  label: 'Количество:',
                  value: formatCompactTableNumber(item.inputTokens),
                }]}
              >
                <span
                  className={styles.historyNumeric}
                  data-table-cell-tooltip-owner="true"
                >
                  {formatCompactTableNumber(item.inputTokens)}
                </span>
              </HistoryHintTooltip>
            ),
          };
        case 'outputTokens':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => (
              <HistoryHintTooltip
                title="Токены · выход"
                description="Из LLM — сгенерированный ответ."
                details={[{
                  label: 'Количество:',
                  value: formatCompactTableNumber(item.outputTokens),
                }]}
              >
                <span
                  className={styles.historyNumeric}
                  data-table-cell-tooltip-owner="true"
                >
                  {formatCompactTableNumber(item.outputTokens)}
                </span>
              </HistoryHintTooltip>
            ),
          };
        case 'totalTokens': {
          const inputCostPer1k = tokenCostsQuery.data?.inputCostPer1k ?? 0.001;
          const outputCostPer1k = tokenCostsQuery.data?.outputCostPer1k ?? 0.003;
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              const inputCost = (item.inputTokens / 1000) * inputCostPer1k;
              const outputCost = (item.outputTokens / 1000) * outputCostPer1k;
              return (
                <TokensCell
                  totalTokens={item.totalTokens}
                  inputTokens={item.inputTokens}
                  outputTokens={item.outputTokens}
                  totalCostUsd={inputCost + outputCost}
                  inputCost={inputCost}
                  outputCost={outputCost}
                  compactDetails
                />
              );
            },
          };
        }
        case 'completedChecks':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => (
              <HistoryHintTooltip
                title="Проверки"
                details={[
                  {
                    label: 'Выполнено:',
                    value: item.completedChecks.toLocaleString('ru-RU'),
                  },
                  {
                    label: 'Всего:',
                    value: item.totalChecks.toLocaleString('ru-RU'),
                  },
                ]}
              >
                <span className={styles.historyNumeric}>
                  {item.completedChecks.toLocaleString('ru-RU')}
                </span>
              </HistoryHintTooltip>
            ),
          };
        case 'llmAverageLatencyMillis':
          return {
            ...column,
            sortValue: (item: PushEvaluationHistoryItem) => (
              historyAverageCheckDurationMillis(item)
              ?? Number.POSITIVE_INFINITY
            ),
            render: (item: PushEvaluationHistoryItem) => {
              const averageCheckDurationMillis = (
                historyAverageCheckDurationMillis(item)
              );
              if (averageCheckDurationMillis == null) {
                return <span className={styles.historyNumeric}>—</span>;
              }
              const averageCheckDuration = formatHistoryAverageCheckDuration(
                averageCheckDurationMillis,
              );
              if (item.llmCallCount === 0) {
                return (
                  <span className={styles.historyNumeric}>
                    {averageCheckDuration}
                  </span>
                );
              }
              const lifecycleTimingAvailable = (
                item.llmLifecycleTimingCallCount > 0
              );
              const directionalTimingAvailable = item.llmTimingCallCount > 0;
              return (
                <TableCellDetailsTooltip
                  className={styles.historyNumeric}
                  content={(
                    <div className={tooltipStyles.tooltipBody}>
                      <div className={tooltipStyles.tooltipSection}>
                        <span className={tooltipStyles.tooltipTitle}>
                          Обработка запроса и ответа
                        </span>
                        <div className={tooltipStyles.tooltipRow}>
                          <span className={tooltipStyles.tooltipLabel}>
                            В среднем на одну проверку:
                          </span>
                          <span className={tooltipStyles.tooltipValue}>
                            {averageCheckDuration}
                          </span>
                        </div>
                        <div className={tooltipStyles.tooltipRow}>
                          <span className={tooltipStyles.tooltipLabel}>
                            Модель уже готова:
                          </span>
                          <span className={tooltipStyles.tooltipValue}>
                            {`${formatHistoryDirectionalDuration(
                              item.llmAverageWarmInputMillis,
                            )} на запрос · ${formatHistoryTokensPerSecond(
                              item.llmWarmInputTokensPerSecond,
                            )}`}
                          </span>
                        </div>
                        <div className={tooltipStyles.tooltipRow}>
                          <span className={tooltipStyles.tooltipLabel}>
                            С учётом запуска модели:
                          </span>
                          <span className={tooltipStyles.tooltipValue}>
                            {`${formatHistoryDirectionalDuration(
                              item.llmAverageEffectiveInputMillis,
                            )} на запрос · ${formatHistoryTokensPerSecond(
                              item.llmEffectiveInputTokensPerSecond,
                            )}`}
                          </span>
                        </div>
                        {!lifecycleTimingAvailable && (
                          <span>
                            В этом старом запуске время обработки входящих
                            запросов не измерялось.
                          </span>
                        )}
                        <div className={tooltipStyles.tooltipRow}>
                          <span className={tooltipStyles.tooltipLabel}>
                            Создание ответа:
                          </span>
                          <span className={tooltipStyles.tooltipValue}>
                            {`${formatHistoryDirectionalDuration(
                              item.llmAverageOutputProcessingMillis,
                            )} · ${formatHistoryTokensPerSecond(
                              item.llmAverageOutputTokensPerSecond,
                            )}`}
                          </span>
                        </div>
                        {!directionalTimingAvailable && (
                          <span>
                            В этом запуске время создания ответа не измерялось.
                          </span>
                        )}
                        <div className={tooltipStyles.tooltipRow}>
                          <span className={tooltipStyles.tooltipLabel}>
                            Подготовка модели в среднем:
                          </span>
                          <span className={tooltipStyles.tooltipValue}>
                            {formatHistoryDirectionalDuration(
                              item.llmAverageProviderLoadMillis,
                            )}
                          </span>
                        </div>
                        <div className={tooltipStyles.tooltipRow}>
                          <span className={tooltipStyles.tooltipLabel}>
                            Самый долгий запуск модели:
                          </span>
                          <span className={tooltipStyles.tooltipValue}>
                            {formatHistoryDirectionalDuration(
                              item.llmMaximumProviderLoadMillis,
                            )}
                          </span>
                        </div>
                      </div>
                      <div className={tooltipStyles.tooltipDivider} />
                      <div className={tooltipStyles.tooltipSection}>
                        <span className={tooltipStyles.tooltipTitle}>
                          Телеметрия
                        </span>
                        <div className={tooltipStyles.tooltipRow}>
                          <span className={tooltipStyles.tooltipLabel}>
                            Полных замеров:
                          </span>
                          <span className={tooltipStyles.tooltipValue}>
                            {`${item.llmLifecycleTimingCallCount.toLocaleString(
                              'ru-RU',
                            )} из ${item.llmCallCount.toLocaleString('ru-RU')}`}
                          </span>
                        </div>
                      </div>
                    </div>
                  )}
                >
                  {averageCheckDuration}
                </TableCellDetailsTooltip>
              );
            },
          };
        case 'inputCostUsd': {
          const inputCostPer1k = tokenCostsQuery.data?.inputCostPer1k ?? 0.001;
          return {
            ...column,
            sortValue: (item: PushEvaluationHistoryItem) => (
              (item.inputTokens / 1000) * inputCostPer1k
            ),
            render: (item: PushEvaluationHistoryItem) => {
              const inputCost = (item.inputTokens / 1000) * inputCostPer1k;
              return (
                <HistoryHintTooltip
                  title="Цена · вход"
                  description="В LLM — запрос и контекст."
                  details={[
                    {
                      label: 'Токенов:',
                      value: formatCompactTableNumber(item.inputTokens),
                    },
                    {
                      label: 'Тариф / 1K:',
                      value: formatCompactTableUsd(inputCostPer1k),
                    },
                  ]}
                >
                  <span
                    className={styles.historyNumeric}
                    data-table-cell-tooltip-owner="true"
                  >
                    {formatCompactTableUsd(inputCost)}
                  </span>
                </HistoryHintTooltip>
              );
            },
          };
        }
        case 'outputCostUsd': {
          const outputCostPer1k = tokenCostsQuery.data?.outputCostPer1k ?? 0.003;
          return {
            ...column,
            sortValue: (item: PushEvaluationHistoryItem) => (
              (item.outputTokens / 1000) * outputCostPer1k
            ),
            render: (item: PushEvaluationHistoryItem) => {
              const outputCost = (item.outputTokens / 1000) * outputCostPer1k;
              return (
                <HistoryHintTooltip
                  title="Цена · выход"
                  description="Из LLM — сгенерированный ответ."
                  details={[
                    {
                      label: 'Токенов:',
                      value: formatCompactTableNumber(item.outputTokens),
                    },
                    {
                      label: 'Тариф / 1K:',
                      value: formatCompactTableUsd(outputCostPer1k),
                    },
                  ]}
                >
                  <span
                    className={styles.historyNumeric}
                    data-table-cell-tooltip-owner="true"
                  >
                    {formatCompactTableUsd(outputCost)}
                  </span>
                </HistoryHintTooltip>
              );
            },
          };
        }
        case 'totalCostUsd': {
          const inputCostPer1k = tokenCostsQuery.data?.inputCostPer1k ?? 0.001;
          const outputCostPer1k = tokenCostsQuery.data?.outputCostPer1k ?? 0.003;
          return {
            ...column,
            sortValue: (item: PushEvaluationHistoryItem) => (
              (item.inputTokens / 1000) * inputCostPer1k
              + (item.outputTokens / 1000) * outputCostPer1k
            ),
            render: (item: PushEvaluationHistoryItem) => {
              const inputCost = (item.inputTokens / 1000) * inputCostPer1k;
              const outputCost = (item.outputTokens / 1000) * outputCostPer1k;
              const totalCost = inputCost + outputCost;
              return (
                <HistoryHintTooltip
                  title="Расчётная стоимость"
                  details={[
                    { label: 'Вход:', value: formatCompactTableUsd(inputCost) },
                    { label: 'Выход:', value: formatCompactTableUsd(outputCost) },
                    { label: 'Итого:', value: formatCompactTableUsd(totalCost) },
                  ]}
                >
                  <span className={styles.historyNumeric}>
                    {formatCompactTableUsd(totalCost)}
                  </span>
                </HistoryHintTooltip>
              );
            },
          };
        }
        case 'durationMillis':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              if (item.startedAt == null) return (
                <span
                  className={styles.historyCellText}
                  title="Аудит ещё не запущен"
                >
                  —
                </span>
              );

              const totalSeconds = Math.max(
                0,
                Math.round(item.durationMillis / 1_000),
              );
              const hours = Math.floor(totalSeconds / 3_600);
              const minutes = Math.floor((totalSeconds % 3_600) / 60);
              const seconds = totalSeconds % 60;
              const executionEstimate = historyExecutionEstimate(
                item,
                history?.items ?? [],
              );
              const isEvaluating = item.status === 'EVALUATING';

              return (
                <Tooltip
                  content={(
                    <div className={tooltipStyles.tooltipSection}>
                      <span className={tooltipStyles.tooltipTitle}>
                        Время выполнения
                      </span>
                      {hours > 0 && (
                        <div className={tooltipStyles.tooltipRow}>
                          <span className={tooltipStyles.tooltipLabel}>Часы:</span>
                          <span className={tooltipStyles.tooltipValue}>{hours}</span>
                        </div>
                      )}
                      <div className={tooltipStyles.tooltipRow}>
                        <span className={tooltipStyles.tooltipLabel}>Минуты:</span>
                        <span className={tooltipStyles.tooltipValue}>{minutes}</span>
                      </div>
                      <div className={tooltipStyles.tooltipRow}>
                        <span className={tooltipStyles.tooltipLabel}>Секунды:</span>
                        <span className={tooltipStyles.tooltipValue}>{seconds}</span>
                      </div>
                      <div className={tooltipStyles.tooltipDivider} />
                      <div className={tooltipStyles.tooltipRow}>
                        <span className={tooltipStyles.tooltipLabel}>Всего:</span>
                        <span className={tooltipStyles.tooltipValue}>
                          {item.durationMillis.toLocaleString('ru-RU')} мс
                        </span>
                      </div>
                      {isEvaluating && (
                        <>
                          <div className={tooltipStyles.tooltipDivider} />
                          {executionEstimate?.state === 'available'
                          || executionEstimate?.state === 'overdue' ? (
                            <>
                              <span className={tooltipStyles.tooltipLabel}>
                                Прогноз по средней скорости предыдущих завершённых
                                {' '}аудитов.
                              </span>
                              <div className={tooltipStyles.tooltipRow}>
                                <span className={tooltipStyles.tooltipLabel}>
                                  Выборка:
                                </span>
                                <span className={tooltipStyles.tooltipValue}>
                                  {executionEstimate.baseline.sampleRunCount}
                                  {' ауд. · '}
                                  {executionEstimate.baseline.sampleCheckCount
                                    .toLocaleString('ru-RU')}
                                  {' проверок'}
                                </span>
                              </div>
                              <div className={tooltipStyles.tooltipRow}>
                                <span className={tooltipStyles.tooltipLabel}>
                                  Средняя скорость:
                                </span>
                                <span className={tooltipStyles.tooltipValue}>
                                  {formatHistoryChecksPerSecond(
                                    executionEstimate.baseline,
                                  )}
                                  {' проверок/с'}
                                </span>
                              </div>
                              <div className={tooltipStyles.tooltipRow}>
                                <span className={tooltipStyles.tooltipLabel}>
                                  Ожидаемая длительность:
                                </span>
                                <span className={tooltipStyles.tooltipValue}>
                                  ≈ {formatPushClockDuration(
                                    executionEstimate.estimatedTotalMillis,
                                  )}
                                </span>
                              </div>
                              <div className={tooltipStyles.tooltipRow}>
                                <span className={tooltipStyles.tooltipLabel}>
                                  Расчётное завершение:
                                </span>
                                <span className={tooltipStyles.tooltipValue}>
                                  ≈ {formatDateTimeFull(
                                    new Date(
                                      executionEstimate.estimatedCompletionAtMillis,
                                    ).toISOString(),
                                  )}
                                </span>
                              </div>
                              {executionEstimate.state === 'available' ? (
                                <div className={tooltipStyles.tooltipRow}>
                                  <span className={tooltipStyles.tooltipLabel}>
                                    До завершения:
                                  </span>
                                  <span className={tooltipStyles.tooltipValue}>
                                    ≈ {formatPushClockDuration(
                                      executionEstimate.estimatedRemainingMillis,
                                    )}
                                  </span>
                                </div>
                              ) : (
                                <div className={tooltipStyles.tooltipRow}>
                                  <span className={tooltipStyles.tooltipLabel}>
                                    Прогноз превышен:
                                  </span>
                                  <span className={tooltipStyles.tooltipValue}>
                                    {formatPushClockDuration(
                                      executionEstimate.estimatedOverrunMillis,
                                    )}
                                  </span>
                                </div>
                              )}
                              {executionEstimate.stalledForMillis != null && (
                                <div className={tooltipStyles.tooltipRow}>
                                  <span className={tooltipStyles.tooltipLabel}>
                                    Без прогресса:
                                  </span>
                                  <span className={tooltipStyles.tooltipValue}>
                                    {formatPushClockDuration(
                                      executionEstimate.stalledForMillis,
                                    )}
                                  </span>
                                </div>
                              )}
                            </>
                          ) : (
                            <span className={tooltipStyles.tooltipLabel}>
                              Недостаточно завершённых аудитов для прогноза.
                            </span>
                          )}
                        </>
                      )}
                    </div>
                  )}
                >
                  <span className={styles.historyNumeric}>
                    {formatPushClockDuration(item.durationMillis)}
                  </span>
                </Tooltip>
              );
            },
          };
        case 'updatedAt':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => (
              <DateCell date={item.updatedAt} includeTime />
            ),
          };
        default:
          return column;
      }
    }),
  ], [
    configurableColumns,
    activeHistoryRunsById,
    onOpen,
    onOpenScore,
    projectId,
    history?.items,
    tokenCostsQuery.data?.inputCostPer1k,
    tokenCostsQuery.data?.outputCostPer1k,
  ]);
  const handleSort = useCallback((field: string) => {
    setSortState(current => (
      current.field === field
        ? { field, desc: !current.desc }
        : { field, desc: true }
    ));
  }, []);
  const handleDownload = useCallback(async (
    item: PushEvaluationHistoryItem,
  ) => {
    if (
      item.sourceState !== 'AVAILABLE'
      || downloadRunId
      || bulkDeletePending
    ) return;
    setDownloadRunId(item.runId);
    setDownloadError(null);
    try {
      const download = await downloadPushSourceCsv(item.runId);
      savePushDownload(download.blob, download.filename);
    } catch (error) {
      setDownloadError(pushErrorText(
        error,
        'Не удалось скачать исходный CSV.',
      ));
    } finally {
      setDownloadRunId(null);
    }
  }, [bulkDeletePending, downloadRunId]);
  const handleDelete = useCallback(async (
    item: PushEvaluationHistoryItem,
  ) => {
    if (deleteRunId || bulkDeletePending) return;
    const confirmed = await confirmAction({
      title: 'Удалить загруженный файл?',
      message: 'Запись аудита, исходный CSV и результаты обработки '
        + 'станут недоступны. Это действие нельзя отменить.',
      confirmLabel: 'Удалить',
      tone: 'danger',
    });
    if (!confirmed) return;

    setDeleteRunId(item.runId);
    setDeleteError(null);
    try {
      await deletePushEvaluation(item.runId);
      if ((history?.items.length ?? 0) === 1 && page > 0) {
        setPage(current => Math.max(0, current - 1));
      }
      await invalidatePushQualityMutation(queryClient, {
        type: 'HISTORY_CHANGED',
        projectId: item.projectId ?? projectId,
      });
    } catch (error) {
      setDeleteError(pushErrorText(
        error,
        'Не удалось удалить запись аудита.',
      ));
    } finally {
      setDeleteRunId(null);
    }
  }, [
    bulkDeletePending,
    deleteRunId,
    history?.items.length,
    page,
    projectId,
    queryClient,
  ]);
  const handleBulkDelete = useCallback(async (
    requestedItems?: PushEvaluationHistoryItem[],
  ) => {
    const items = [...(requestedItems ?? selectedHistoryItems)];
    if (
      items.length === 0
      || deleteRunId
      || rescoreRunId
      || bulkDeletePending
    ) return;

    const confirmed = await confirmAction({
      title: `Удалить ${items.length} ${items.length === 1 ? 'запись' : 'записи'}?`,
      message: 'Записи аудитов, исходные файлы и результаты обработки '
        + 'станут недоступны. Это действие нельзя отменить.',
      confirmLabel: `Удалить ${items.length}`,
      tone: 'danger',
    });
    if (!confirmed) return;

    setBulkDeletePending(true);
    setBulkDeleteError(null);
    setDeleteError(null);

    const outcomes = await Promise.allSettled(
      items.map(item => deletePushEvaluation(item.runId)),
    );
    const deletedItems = items.filter((_, index) => (
      outcomes[index]?.status === 'fulfilled'
    ));
    const failedItems = items.filter((_, index) => (
      outcomes[index]?.status === 'rejected'
    ));

    setSelectedIds(current => {
      const next = new Set(current);
      deletedItems.forEach(item => next.delete(item.runId));
      return next;
    });

    if (deletedItems.length > 0) {
      const remainingItems = Math.max(
        0,
        (history?.totalItems ?? items.length) - deletedItems.length,
      );
      const lastAvailablePage = Math.max(
        0,
        Math.ceil(remainingItems / pageSize) - 1,
      );
      setPage(current => Math.min(current, lastAvailablePage));

      const projectIds = new Set(
        deletedItems
          .map(item => item.projectId ?? projectId)
          .filter(Boolean),
      );
      await Promise.all([...projectIds].map(changedProjectId => (
        invalidatePushQualityMutation(queryClient, {
          type: 'HISTORY_CHANGED',
          projectId: changedProjectId,
        })
      )));
    }

    if (failedItems.length > 0) {
      const deletedCount = deletedItems.length;
      setBulkDeleteError(
        deletedCount > 0
          ? `Удалено ${deletedCount} из ${items.length}. `
            + 'Часть записей удалить не удалось.'
          : 'Не удалось удалить выбранные записи.',
      );
    }

    setBulkDeletePending(false);
  }, [
    bulkDeletePending,
    deleteRunId,
    history?.totalItems,
    pageSize,
    projectId,
    queryClient,
    rescoreRunId,
    selectedHistoryItems,
    setSelectedIds,
  ]);
  const handleRescore = useCallback(async (
    item: PushEvaluationHistoryItem,
  ) => {
    if (
      rescoreRunId
      || deleteRunId
      || bulkDeletePending
      || !canRescore(item)
    ) return;
    const confirmed = await confirmAction({
      title: 'Повторить весь аудит?',
      message: 'Будет создан новый запуск аудита со снимком конфигурации исходного запуска. '
        + 'Исходный запуск и его результаты останутся без изменений. Чтобы применить текущий '
        + 'конфигурируемый план, загрузите CSV как новый аудит.',
      confirmLabel: 'Повторить аудит',
      tone: 'warning',
    });
    if (!confirmed) return;

    let idempotencyKey = rescoreIdempotencyKeys.current.get(item.runId);
    if (!idempotencyKey) {
      idempotencyKey = createIdempotencyKey();
      rescoreIdempotencyKeys.current.set(item.runId, idempotencyKey);
    }
    setRescoreRunId(item.runId);
    setRescoreError(null);
    try {
      const response = await rescorePushEvaluation(item.runId, idempotencyKey);
      rescoreIdempotencyKeys.current.delete(item.runId);
      queryClient.setQueryData(
        pushQualityKeys.run(response.runId),
        response,
      );
      await invalidatePushQualityMutation(queryClient, {
        type: 'RUN_SNAPSHOT_APPLIED',
        projectId: response.projectId,
        runId: response.runId,
      });
      onOpen(response.runId, response.projectId);
    } catch (error) {
      setRescoreError(pushErrorText(
        error,
        'Не удалось запустить повторный аудит.',
      ));
    } finally {
      setRescoreRunId(null);
    }
  }, [
    bulkDeletePending,
    deleteRunId,
    onOpen,
    projectId,
    queryClient,
    rescoreRunId,
  ]);
  const getHistoryActionItems = useCallback((
    item: PushEvaluationHistoryItem,
    actionItems: PushEvaluationHistoryItem[],
  ): ContextMenuItem[] => [
    {
      key: 'download',
      label: 'Скачать исходный CSV',
      icon: downloadRunId === item.runId
        ? <PushSpinner size="tiny" />
        : <Download />,
      onClick: () => void handleDownload(item),
      disabled: item.sourceState !== 'AVAILABLE'
        || downloadRunId !== null
        || deleteRunId !== null
        || bulkDeletePending,
    },
    {
      key: 'audit',
      label: 'Аудит',
      icon: <ExternalLink />,
      onClick: () => onOpen(item.runId, item.projectId ?? projectId),
      disabled: deleteRunId !== null
        || rescoreRunId !== null
        || bulkDeletePending,
    },
    ...(item.startedAt != null ? [{
      key: 'rescore',
      label: 'Повторный аудит',
      icon: rescoreRunId === item.runId
        ? <PushSpinner size="tiny" />
        : <RefreshCw />,
      onClick: () => void handleRescore(item),
      disabled: !canRescore(item)
        || deleteRunId !== null
        || rescoreRunId !== null
        || bulkDeletePending,
    }] : []),
    {
      key: 'divider',
      label: '-',
      type: 'divider',
    },
    {
      key: 'delete',
      label: actionItems.length > 1
        ? `Удалить (${actionItems.length})`
        : 'Удалить',
      icon: <Trash2 />,
      onClick: () => {
        if (actionItems.length > 1) {
          void handleBulkDelete(actionItems);
          return;
        }
        void handleDelete(item);
      },
      variant: 'danger',
      disabled: deleteRunId !== null
        || rescoreRunId !== null
        || bulkDeletePending,
    },
  ], [
    deleteRunId,
    downloadRunId,
    bulkDeletePending,
    handleBulkDelete,
    handleDelete,
    handleDownload,
    handleRescore,
    onOpen,
    projectId,
    rescoreRunId,
  ]);

  return (
    <section
      className={styles.historyWorkspace}
      aria-labelledby="push-history-title"
    >
      <h2 id="push-history-title" className={styles.visuallyHidden}>
        Ранее проверенные файлы
      </h2>

      <DataTableToolbar
        visible
        className={styles.historyToolbar}
        layout="table"
        left={(
          <>
            <SearchInput
              aria-label="Поиск по аудитам на текущей странице"
              placeholder="Поиск на текущей странице..."
              value={searchQuery}
              onChange={(value) => {
                setPage(0);
                setSearchQuery(value);
              }}
            />
            <FilterButton
              tooltip={activeFilters > 0
                ? `Фильтры текущей страницы: ${activeFilters}`
                : 'Фильтры текущей страницы'}
              active={showFilters || activeFilters > 0}
              count={activeFilters}
              aria-expanded={showFilters}
              onClearFilters={() => {
                setPage(0);
                setStatusFilter(null);
                setVerdictFilter(null);
              }}
              onClick={() => setShowFilters(previous => !previous)}
            />
          </>
        )}
        sorting={(
          <TableSortControl
            columns={configurableColumns}
            sortState={sortState}
            onSort={handleSort}
          />
        )}
        right={(
          <>
            {selectedHistoryItems.length > 0 && (
              <TableToolbarButton
                type="button"
                icon={bulkDeletePending
                  ? <PushSpinner size="tiny" />
                  : <Trash2 />}
                iconOnly={false}
                variant="danger"
                tooltip="Удалить выбранные аудиты"
                aria-label={`Удалить выбранные записи: ${
                  selectedHistoryItems.length
                }`}
                disabled={bulkDeletePending
                  || deleteRunId !== null
                  || rescoreRunId !== null}
                onClick={() => void handleBulkDelete()}
              >
                {bulkDeletePending
                  ? 'Удаление…'
                  : `Удалить (${selectedHistoryItems.length})`}
              </TableToolbarButton>
            )}
            <TableToolbarButton
              type="button"
              icon={historyQuery.isFetching
                ? <PushSpinner size="tiny" />
                : <RefreshCw />}
              tooltip="Обновить"
              aria-label="Обновить"
              disabled={!historyEnabled || historyQuery.isFetching}
              onClick={() => historyQuery.refetch()}
            />
            {history && history.items.length > 0
              && areColumnSettingsLoaded && (
              <TableColumnSettings
                columns={configurableColumns}
                onToggleVisibility={toggleColumnVisibility}
                onMoveColumn={moveColumn}
                onReset={resetSettings}
                trigger={(
                  <TableToolbarButton
                    type="button"
                    iconOnly={false}
                    tooltip="Настройка колонок"
                    aria-label={
                      `Настройка колонок: ${
                        visibleConfigurableColumns
                      } из ${configurableColumns.length}`
                    }
                  >
                    Колонки {visibleConfigurableColumns}/
                    {configurableColumns.length}
                  </TableToolbarButton>
                )}
              />
            )}
          </>
        )}
      />

      {showFilters && (
        <FilterControlsPanel
          role="region"
          aria-label="Фильтры истории аудитов"
        >
          <FilterField label="Статус">
            <FilterSelect
              aria-label="Статус аудита"
              value={statusFilter ?? ''}
              onChange={(event) => {
                setPage(0);
                setStatusFilter(event.target.value || null);
              }}
            >
              <option value="">Все статусы</option>
              <option value="UPLOADED">Ожидает</option>
              <option value="COMPLETED">Завершено</option>
              <option value="PARTIAL">Частично</option>
              <option value="FAILED">Ошибка</option>
              <option value="CANCELLED">Отменено</option>
            </FilterSelect>
          </FilterField>

          <FilterField label="Итог">
            <FilterSelect
              aria-label="Итог аудита"
              value={verdictFilter ?? ''}
              onChange={(event) => {
                setPage(0);
                setVerdictFilter(event.target.value || null);
              }}
            >
              <option value="">Все итоги</option>
              <option value="PASS">Можно отправлять</option>
              <option value="REVIEW">Нужна проверка</option>
              <option value="WARN">Есть замечания</option>
              <option value="BLOCK">Заблокировано</option>
            </FilterSelect>
          </FilterField>
        </FilterControlsPanel>
      )}

      {!projectId && !allProjects && (
        <div className={styles.historyEmpty} data-history-state>
          <History />
          <span>Выберите проект, чтобы увидеть его проверки.</span>
        </div>
      )}
      {allProjects && projectsLoading && (
        <div className={styles.historyEmpty} data-history-state>
          <PushSpinner label="Загружаем проекты…" />
        </div>
      )}
      {historyEnabled && historyQuery.isLoading && (
        <div className={styles.historyEmpty} data-history-state>
          <PushSpinner label={allProjects
            ? 'Собираем проверки по всем проектам…'
            : 'Загружаем историю проверок…'} />
        </div>
      )}
      {allProjects && history?.failedProjectIds
        && history.failedProjectIds.length > 0 && (
        <div className={styles.historyMessage} aria-live="polite">
          <PushFeedbackBanner intent="warning">
            <PushFeedbackBody>
              Не удалось получить данные по {history.failedProjectIds.length}
              {' '}из {projects.length} проектов. Остальные файлы показаны.
              {' '}
              <PushButton
                appearance="transparent"
                size="small"
                disabled={historyQuery.isFetching}
                onClick={() => void historyQuery.refetch()}
              >
                Повторить загрузку
              </PushButton>
            </PushFeedbackBody>
          </PushFeedbackBanner>
        </div>
      )}
      {history?.degradedSources && history.degradedSources.length > 0 && (
        <div className={styles.historyMessage} aria-live="polite">
          <PushFeedbackBanner intent="warning">
            <PushFeedbackBody>
              История загружена не полностью: записи аудитов нового формата
              временно недоступны.
              {' '}
              <PushButton
                appearance="transparent"
                size="small"
                disabled={historyQuery.isFetching}
                onClick={() => void historyQuery.refetch()}
              >
                Повторить загрузку
              </PushButton>
            </PushFeedbackBody>
          </PushFeedbackBanner>
        </div>
      )}
      {historyQuery.isError && (
        <>
          <div className={styles.historyMessage}>
            <PushFeedbackBanner intent="error">
              <PushFeedbackBody>
                Не удалось загрузить историю проверок.
                {' '}
                <PushButton
                  appearance="transparent"
                  size="small"
                  disabled={historyQuery.isFetching}
                  onClick={() => void historyQuery.refetch()}
                >
                  Повторить загрузку
                </PushButton>
              </PushFeedbackBody>
            </PushFeedbackBanner>
          </div>
          {!history && (
            <TablePagination
              className={styles.historyPagination}
              currentPage={page + 1}
              totalPages={1}
              pageSize={pageSize}
              pageSizeOptions={PAGE_SIZE_OPTIONS}
              showAllRowsOption={false}
              selectedRowCount={0}
              totalRowCount={0}
              onPageChange={(nextPage) => setPage(nextPage - 1)}
              onPageSizeChange={(nextPageSize) => {
                setPageSize(nextPageSize);
                setPage(0);
              }}
            />
          )}
        </>
      )}
      {downloadError && (
        <div className={styles.historyMessage}>
          <PushFeedbackBanner intent="error">
            <PushFeedbackBody>{downloadError}</PushFeedbackBody>
          </PushFeedbackBanner>
        </div>
      )}
      {deleteError && (
        <div className={styles.historyMessage}>
          <PushFeedbackBanner intent="error">
            <PushFeedbackBody>{deleteError}</PushFeedbackBody>
          </PushFeedbackBanner>
        </div>
      )}
      {bulkDeleteError && (
        <div className={styles.historyMessage}>
          <PushFeedbackBanner intent="error">
            <PushFeedbackBody>{bulkDeleteError}</PushFeedbackBody>
          </PushFeedbackBanner>
        </div>
      )}
      {rescoreError && (
        <div className={styles.historyMessage}>
          <PushFeedbackBanner intent="error">
            <PushFeedbackBody>{rescoreError}</PushFeedbackBody>
          </PushFeedbackBanner>
        </div>
      )}
      {history && history.items.length === 0 && (
        <div className={styles.historyEmpty} data-history-state>
          <History />
          <strong>Проверок пока нет</strong>
          <span>{allProjects
            ? 'В доступных проектах пока нет загруженных файлов.'
            : 'Первая завершённая проверка появится здесь автоматически.'}</span>
        </div>
      )}
      {history && history.items.length > 0 && (
        <>
          {areColumnSettingsLoaded && (
            <DataTable<PushEvaluationHistoryItem>
              data={filteredItems}
              columns={tableColumns}
              getItemId={item => item.runId}
              ariaLabel={allProjects
                ? 'История проверок push-контента по всем проектам'
                : 'История проверок push-контента'}
              selectedIds={selectedIds}
              onSelectRow={selectRow}
              onSelectAll={selectAll}
              onSelectIds={setSelectedIds}
              isAllSelected={isAllSelected}
              isIndeterminate={isIndeterminate}
              getAdditionalContextMenuItems={getHistoryActionItems}
              sortState={sortState}
              onSort={handleSort}
              onMoveColumn={moveColumn}
              pagination={false}
              emptyMessage={filtersActive
                ? 'На текущей странице по заданным параметрам ничего не найдено.'
                : 'Проверки не найдены.'}
              className={`data-table-frame ${styles.historyTableFrame}`}
            />
          )}
          <TablePagination
            className={styles.historyPagination}
            currentPage={history.page + 1}
            totalPages={Math.max(history.totalPages, 1)}
            pageSize={pageSize}
            pageSizeOptions={PAGE_SIZE_OPTIONS}
            showAllRowsOption
            selectedRowCount={selectedIds.size}
            selectedCurrentPageRowCount={selectedCurrentPageRowCount}
            currentPageRowCount={filteredItemIds.length}
            totalRowCount={history.totalItems}
            onPageChange={(nextPage) => setPage(nextPage - 1)}
            onPageSizeChange={(nextPageSize) => {
              setPageSize(nextPageSize);
              setPage(0);
            }}
            onSelectCurrentPage={selectCurrentHistoryPage}
            onSelectAllRows={allHistoryRowsLoaded
              ? selectAllLoadedHistoryRows
              : undefined}
            onClearSelection={clearHistorySelection}
          />
        </>
      )}
    </section>
  );
};
