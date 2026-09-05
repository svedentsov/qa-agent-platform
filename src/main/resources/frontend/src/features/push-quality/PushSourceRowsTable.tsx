import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  ArrowDown,
  ArrowUp,
  Columns3,
  Download,
  ExternalLink,
  RefreshCw,
} from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
} from 'react';
import {
  CHECKBOX_COLUMN_WIDTH,
  compareTableSortValues,
  type ColumnDef,
  DataTable,
  type SortState,
  type TableSortableValue,
  TABLE_SCORE_COLUMN_PRESET,
  TABLE_STATUS_COLUMN_PRESET,
  TableStatusBadge,
  type TableStatusTone,
  TableColumnSettings,
  TablePagination,
  useTableSettings,
} from '../../components/table';
import {
  DataTableToolbar,
  SearchInput,
  TableFilterVisibilityControl,
  TableOptionFilterControl,
  TableSortControl,
  TableToolbarButton,
} from '../../components/table-toolbar';
import { Tooltip } from '../../components/Tooltip';
import { DropdownMenu } from '../../components/menu/molecules';
import type { ContextMenuItem } from '../../components/menu/molecules';
import { useRouter } from '../../hooks/useRouter';
import { formatCompactTableNumber } from '../../utils/formatters';
import {
  downloadPushAnnotatedExport,
  downloadPushEvaluatorResultsExport,
  downloadPushDocumentExport,
  getPushDashboardJsonUrl,
  getPushEvaluatorResultsSummary,
  getPushEvaluatorResultsExportUrl,
  getPushEvaluationRows,
  getPushHumanSummaryUrl,
} from './api';
import {
  savePushDownload,
  startPushUrlDownload,
} from './pushQualityDownloads';
import { formatPushClockDuration } from './pushQualityFormatting';
import { PushEvaluatorResultsSummaryTable } from './PushEvaluatorResultsSummaryTable';
import { PushAllEvaluatorResultsTable } from './PushAllEvaluatorResultsTable';
import { PushEvaluatorRerunPicker } from './PushEvaluatorRerunPicker';
import { PushScoreBadge } from './PushScoreBadge';
import type {
  PushEvaluationRow,
  PushEvaluationRowsResponse,
} from './types';
import type {
  PushQualityChecksFilterState,
  PushQualityResultsFilterState,
  PushQualitySourceRowsFilterState,
  PushQualityTableFilterError,
} from './pushQualityTableFilterUrl';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { buildPushQualityRowNextRoute } from './pushQualityRowNextRoute';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import {
  PUSH_QUALITY_CONTENT_COLUMN_PRESETS,
  PUSH_QUALITY_INPUT_COLUMN_WIDTHS,
} from './pushQualityInputColumnPresentation';
import {
  currentPushQualityVisibility,
  pushQualityPollInterval,
  subscribeToPushQualityVisibility,
} from './pushQualityPolling';
import { usePushEvaluatorRerunAction } from './usePushEvaluatorRerunAction';
import styles from './PushQualityPage.module.css';

const DEFAULT_PAGE_SIZE = PUSH_QUALITY_PAGE_LIMITS.rows.uiDefault;
const PAGE_SIZE_OPTIONS = [...PUSH_QUALITY_PAGE_LIMITS.rows.options];
const SORT_PAGE_SIZE = PUSH_QUALITY_PAGE_LIMITS.rows.max;
const PAGE_SIZE_STORAGE_KEY = 'push-quality-source-rows-page-size';
const COLUMN_ORDER_REVISION = 1;
const COLUMN_VISIBILITY_REVISION = 3;

type SourceRowsFilterKey = keyof PushQualitySourceRowsFilterState;

const DEFAULT_SOURCE_ROWS_FILTER_VISIBILITY: Record<
  SourceRowsFilterKey,
  boolean
> = {
  evaluatorCode: true,
  effectiveVerdict: true,
  severity: true,
};

const isSourceRowsFilterKey = (key: string): key is SourceRowsFilterKey => (
  key === 'evaluatorCode'
  || key === 'effectiveVerdict'
  || key === 'severity'
);

const EFFECTIVE_VERDICT_FILTER_OPTIONS = [
  { value: 'PASS', label: 'Можно отправлять', countTone: 'success' },
  { value: 'REVIEW', label: 'Нужна проверка', countTone: 'warning' },
  { value: 'WARN', label: 'Есть замечания', countTone: 'warning' },
  { value: 'BLOCK', label: 'Заблокировано', countTone: 'danger' },
] as const;

const SEVERITY_FILTER_OPTIONS = [
  { value: 'INFO', label: 'Информация', countTone: 'info' },
  { value: 'LOW', label: 'Низкая', countTone: 'neutral' },
  { value: 'MEDIUM', label: 'Средняя', countTone: 'warning' },
  { value: 'HIGH', label: 'Высокая', countTone: 'danger' },
  { value: 'CRITICAL', label: 'Критическая', countTone: 'danger' },
] as const;

type Props = {
  runId: string;
  live: boolean;
  poll?: boolean;
  sourceState: string;
  expectedTotalChecks?: number;
  snapshotToken?: string;
  snapshotReady?: boolean;
  snapshotError?: boolean;
  filters?: PushQualitySourceRowsFilterState;
  onFiltersChange?: (filters: PushQualitySourceRowsFilterState) => void;
  checksFilterState: PushQualityChecksFilterState;
  onChecksFilterStateChange: (next: PushQualityChecksFilterState) => void;
  resultsFilterState: PushQualityResultsFilterState;
  onResultsFilterStateChange: (next: PushQualityResultsFilterState) => void;
  sourceFilterErrors?: readonly PushQualityTableFilterError[];
  checksFilterErrors?: readonly PushQualityTableFilterError[];
  resultsFilterErrors?: readonly PushQualityTableFilterError[];
  evaluatorResultsSectionId?: string;
  allEvaluatorResultsSectionId?: string;
};

type SourceRowTableItem = {
  id: string;
  rowNumber: string;
  recipient: string;
  insightTitle: string;
  insightDescription: string;
  title: string;
  description: string;
  processingStatus: string;
  processingStatusTone: 'COMPLETED' | 'PARTIAL' | 'NOT_CALCULATED';
  checks: string;
  tokens: string;
  tokensTitle: string;
  duration: string;
  revision: string;
  systemVerdict: string;
  effectiveVerdict: string;
  effectiveVerdictCode: string | null;
  qualityScore: number | null;
  maxSeverity: string;
  semanticState: string;
  clusterId: string;
  clusterSize: string;
  semanticNearDuplicate: string;
  reviewState: string;
  requiresHumanReview: string;
  latestRevisionStatus: string;
  updatedAt: string;
  detailHref?: string;
  filterByRecipient: () => void;
};

const sourceRowStatusTone = (
  status: SourceRowTableItem['processingStatusTone'],
): TableStatusTone => ({
  COMPLETED: 'success',
  PARTIAL: 'warning',
  NOT_CALCULATED: 'danger',
} satisfies Record<SourceRowTableItem['processingStatusTone'], TableStatusTone>)[status];

const sourceRowVerdictTone = (
  verdict: string | null | undefined,
): TableStatusTone => {
  if (verdict === 'PASS' || verdict === 'READY') return 'success';
  if (verdict === 'REVIEW') return 'info';
  if (verdict === 'WARN') return 'warning';
  if (verdict === 'BLOCK' || verdict === 'FAIL') return 'danger';
  return 'neutral';
};

const textCell = (
  value: string,
  href?: string,
  ariaLabel?: string,
  title = value,
) => {
  const className = `${styles.sourceCellText} ${
    href ? styles.sourceRowCellLink : ''
  }`;

  return href ? (
    <a
      className={className}
      href={href}
      title={title}
      aria-label={ariaLabel}
    >
      {value}
    </a>
  ) : (
    <span className={className} title={title}>
      {value}
    </span>
  );
};

const SOURCE_ROW_COLUMN_DEFINITIONS: ColumnDef<SourceRowTableItem>[] = [
  {
    key: 'checkbox',
    label: '',
    width: CHECKBOX_COLUMN_WIDTH,
    sortable: false,
    visible: true,
    hideable: false,
    order: 0,
  },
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
    sortValue: item => Number(item.rowNumber),
    render: (item) => textCell(item.rowNumber),
  },
  {
    key: 'title',
    label: PUSH_QUALITY_COLUMN_LABELS.pushTitle,
    headerTooltip: 'Заголовок push-сообщения из исходного файла.',
    ...PUSH_QUALITY_CONTENT_COLUMN_PRESETS.pushTitle,
    sortable: true,
    visible: true,
    order: 1,
    render: (item) => textCell(item.title, item.detailHref),
  },
  {
    key: 'description',
    label: PUSH_QUALITY_COLUMN_LABELS.pushText,
    headerTooltip: 'Текст push-сообщения из исходного файла.',
    ...PUSH_QUALITY_CONTENT_COLUMN_PRESETS.pushText,
    sortable: true,
    visible: true,
    order: 2,
    render: (item) => textCell(item.description),
  },
  {
    key: 'insightTitle',
    label: PUSH_QUALITY_COLUMN_LABELS.insightTitle,
    headerTooltip: 'Заголовок инсайта, загруженный вместе со строкой.',
    ...PUSH_QUALITY_CONTENT_COLUMN_PRESETS.insightTitle,
    sortable: true,
    visible: false,
    order: 3,
    render: (item) => textCell(item.insightTitle),
  },
  {
    key: 'insightDescription',
    label: PUSH_QUALITY_COLUMN_LABELS.insightDescription,
    headerTooltip: 'Описание инсайта, загруженное вместе со строкой.',
    ...PUSH_QUALITY_CONTENT_COLUMN_PRESETS.insightDescription,
    sortable: true,
    visible: false,
    order: 4,
    render: (item) => textCell(item.insightDescription),
  },
  {
    key: 'recipient',
    label: 'Пользователь',
    headerTooltip: 'Идентификатор пользователя, для которого предназначено сообщение.',
    width: 'minmax(140px, max-content)',
    stretch: false,
    sortable: true,
    visible: false,
    order: 5,
    render: (item) => item.recipient === '—' ? (
      <span className={styles.sourceCellText}>Не указан</span>
    ) : (
      <PushButton
        type="button"
        appearance="transparent"
        className={styles.subjectFilterButton}
        aria-label={`Показать кандидатов ${item.recipient}`}
        title="Показать только кандидатов этого пользователя"
        onClick={item.filterByRecipient}
      >
        {item.recipient}
      </PushButton>
    ),
  },
  {
    key: 'qualityScore',
    label: 'Оценка',
    headerTooltip: 'Итоговая оценка строки по завершённым проверкам.',
    ...TABLE_SCORE_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 6,
    align: 'right',
    render: item => <PushScoreBadge value={item.qualityScore} />,
  },
  {
    key: 'tokens',
    label: 'Токены',
    headerTooltip: 'Количество токенов, использованных при обработке строки.',
    width: '72px',
    sortable: true,
    visible: false,
    order: 7,
    align: 'right',
    render: (item) => textCell(
      item.tokens,
      undefined,
      undefined,
      item.tokensTitle,
    ),
  },
  {
    key: 'duration',
    label: 'Время',
    headerTooltip: 'Продолжительность обработки строки.',
    width: '72px',
    sortable: true,
    visible: false,
    order: 8,
    align: 'right',
    render: (item) => textCell(item.duration),
  },
  {
    key: 'processingStatus',
    label: 'Статус',
    headerTooltip: 'Текущее состояние обработки строки и её проверок.',
    ...TABLE_STATUS_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 9,
    render: (item) => (
      <TableStatusBadge
        tone={sourceRowStatusTone(item.processingStatusTone)}
        data-status={item.processingStatusTone}
        title={item.processingStatus}
      >
        {item.processingStatus}
      </TableStatusBadge>
    ),
  },
  {
    key: 'effectiveVerdict',
    label: 'Вердикт',
    headerTooltip: 'Итоговое решение по строке с учётом результатов и правил профиля.',
    width: '123px',
    sortable: true,
    visible: true,
    order: 10,
    render: (item) => (
      <TableStatusBadge
        tone={sourceRowVerdictTone(item.effectiveVerdictCode)}
        data-verdict={item.effectiveVerdictCode ?? 'UNKNOWN'}
        title={item.effectiveVerdict}
      >
        {item.effectiveVerdict}
      </TableStatusBadge>
    ),
  },
  {
    key: 'checks',
    label: 'Проверок',
    headerTooltip: 'Количество проверок, запланированных или выполненных для строки.',
    width: '80px',
    sortable: true,
    visible: true,
    order: 11,
    align: 'right',
    render: (item) => textCell(item.checks),
  },
  {
    key: 'maxSeverity',
    label: 'Критичность',
    headerTooltip: 'Максимальный уровень критичности среди результатов строки.',
    width: '88px',
    sortable: true,
    visible: true,
    order: 12,
    render: (item) => textCell(item.maxSeverity),
  },
  {
    key: 'revision',
    label: 'Ревизия',
    headerTooltip: 'Номер актуальной ревизии строки.',
    width: '56px',
    sortable: true,
    visible: true,
    order: 13,
    align: 'right',
    render: (item) => textCell(item.revision),
  },
  {
    key: 'requiresHumanReview',
    label: 'Ручная проверка',
    headerTooltip: 'Признак того, что строка требует проверки человеком.',
    width: '96px',
    sortable: true,
    visible: true, order: 14, render: (item) => textCell(item.requiresHumanReview),
  },
  {
    key: 'systemVerdict',
    label: 'Системный вердикт',
    headerTooltip: 'Решение, рассчитанное системными правилами до применения итоговой политики.',
    width: '104px',
    sortable: true,
    visible: false,
    order: 15,
    render: (item) => textCell(item.systemVerdict),
  },
  {
    key: 'semanticState',
    label: 'Семантика',
    headerTooltip: 'Состояние семантического анализа строки.',
    width: '80px',
    sortable: true,
    visible: false,
    order: 16,
    render: (item) => textCell(item.semanticState),
  },
  {
    key: 'reviewState',
    label: 'Проверка',
    headerTooltip: 'Состояние ручной проверки строки.',
    width: '80px',
    sortable: true,
    visible: false,
    order: 17,
    render: (item) => textCell(item.reviewState),
  },
  {
    key: 'clusterId',
    label: 'ID кластера',
    headerTooltip: 'Идентификатор кластера похожих строк.',
    width: 'minmax(144px, max-content)',
    sortable: true,
    visible: false, order: 18, render: (item) => textCell(item.clusterId),
  },
  {
    key: 'clusterSize',
    label: 'Размер кластера',
    headerTooltip: 'Количество строк в кластере похожих сообщений.',
    width: '96px',
    sortable: true,
    visible: false, order: 19, align: 'right', render: (item) => textCell(item.clusterSize),
  },
  {
    key: 'semanticNearDuplicate',
    label: 'Семантический дубликат',
    headerTooltip: 'Признак семантического сходства строки с другой строкой.',
    width: '144px',
    sortable: true,
    visible: false, order: 20, render: (item) => textCell(item.semanticNearDuplicate),
  },
  {
    key: 'latestRevisionStatus',
    label: 'Статус ревизии',
    headerTooltip: 'Состояние последней ревизии строки.',
    width: '112px',
    sortable: true,
    visible: false, order: 21, render: (item) => textCell(item.latestRevisionStatus),
  },
  {
    key: 'updatedAt',
    label: 'Обновлено',
    headerTooltip: 'Дата и время последнего обновления строки.',
    width: '136px',
    sortable: true,
    visible: false, order: 22, render: (item) => textCell(item.updatedAt),
  },
];

export const SOURCE_ROW_COLUMNS: ColumnDef<SourceRowTableItem>[] =
  SOURCE_ROW_COLUMN_DEFINITIONS.map((column, order) => ({
    ...column,
    stretch: column.stretch ?? false,
    order,
  }));

const sourceValue = (value: string | null | undefined): string => (
  value?.trim() || '—'
);

const integerFormat = new Intl.NumberFormat('ru-RU');

export const pushSourceRowsPollInterval = (
  live: boolean,
  visibility: DocumentVisibilityState,
): number | false => pushQualityPollInterval(live, visibility);

const nonNegativeNumber = (value: unknown): number | null => (
  typeof value === 'number' && Number.isFinite(value) && value >= 0
    ? value
    : null
);

const processingStatus = (
  row: PushEvaluationRow,
  completedChecks: number,
  totalChecks: number,
): string => (
  totalChecks > 0
    && completedChecks > 0
    && completedChecks < totalChecks
    ? 'Выполняется'
    : row.latestRevisionStatus
    ? pushMachineValueLabel(row.latestRevisionStatus)
    : 'Ещё не обработано'
);

const processingStatusTone = (
  row: PushEvaluationRow,
  completedChecks: number,
  totalChecks: number,
): SourceRowTableItem['processingStatusTone'] => {
  if (row.latestRevisionStatus === 'COMPLETED') return 'COMPLETED';
  if (
    (totalChecks > 0 && completedChecks > 0 && completedChecks < totalChecks)
    || ['QUEUED', 'VALIDATING', 'EVALUATING', 'AGGREGATING'].includes(
      row.latestRevisionStatus ?? '',
    )
  ) return 'PARTIAL';
  return 'NOT_CALCULATED';
};

const initialPageSize = (): number => {
  if (typeof window === 'undefined') return DEFAULT_PAGE_SIZE;
  try {
    const persisted = Number(window.localStorage.getItem(
      PAGE_SIZE_STORAGE_KEY,
    ));
    return PAGE_SIZE_OPTIONS.some(option => option === persisted)
      ? persisted
      : DEFAULT_PAGE_SIZE;
  } catch {
    return DEFAULT_PAGE_SIZE;
  }
};

export const PushSourceRowsTable: React.FC<Props> = ({
  runId,
  live,
  poll = live,
  sourceState,
  expectedTotalChecks,
  snapshotToken,
  snapshotReady = true,
  snapshotError = false,
  filters,
  onFiltersChange,
  checksFilterState,
  onChecksFilterStateChange,
  resultsFilterState,
  onResultsFilterStateChange,
  sourceFilterErrors = [],
  checksFilterErrors = [],
  resultsFilterErrors = [],
  evaluatorResultsSectionId,
  allEvaluatorResultsSectionId,
}) => {
  const { navigate } = useRouter();
  const [page, setPage] = useState(0);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [rerunPickerOpen, setRerunPickerOpen] = useState(false);
  const [pageSize, setPageSize] = useState<number>(initialPageSize);
  const [searchQuery, setSearchQuery] = useState('');
  const [sortState, setSortState] = useState<SortState>({
    field: 'rowNumber',
    desc: false,
  });
  const [downloadBusy, setDownloadBusy] = useState(false);
  const [downloadError, setDownloadError] = useState<string | null>(null);
  const [localEvaluatorCodeFilter, setLocalEvaluatorCodeFilter] = useState<string | null>(null);
  const [localEffectiveVerdictFilter, setLocalEffectiveVerdictFilter] = useState<
    PushQualitySourceRowsFilterState['effectiveVerdict']
  >(null);
  const [localSeverityFilter, setLocalSeverityFilter] = useState<
    PushQualitySourceRowsFilterState['severity']
  >(null);
  const [filterVisibility, setFilterVisibility] = useState(
    DEFAULT_SOURCE_ROWS_FILTER_VISIBILITY,
  );
  useEffect(() => {
    try {
      window.localStorage.setItem(PAGE_SIZE_STORAGE_KEY, String(pageSize));
    } catch {
      // Storage can be unavailable in restricted browser contexts.
    }
  }, [pageSize]);
  useEffect(() => {
    if (filters === undefined) return;
    setLocalEvaluatorCodeFilter(filters.evaluatorCode ?? null);
    setLocalEffectiveVerdictFilter(filters.effectiveVerdict ?? null);
    setLocalSeverityFilter(filters.severity ?? null);
  }, [filters?.effectiveVerdict, filters?.evaluatorCode, filters?.severity]);
  const evaluatorCodeFilter = filters !== undefined
    ? filters.evaluatorCode ?? null
    : localEvaluatorCodeFilter;
  const effectiveVerdictFilter = filters !== undefined
    ? filters.effectiveVerdict ?? null
    : localEffectiveVerdictFilter;
  const severityFilter = filters !== undefined
    ? filters.severity ?? null
    : localSeverityFilter;
  const rowFilters = useMemo<PushQualitySourceRowsFilterState>(() => ({
    ...(evaluatorCodeFilter ? { evaluatorCode: evaluatorCodeFilter } : {}),
    ...(effectiveVerdictFilter
      ? { effectiveVerdict: effectiveVerdictFilter }
      : {}),
    ...(severityFilter ? { severity: severityFilter } : {}),
  }), [effectiveVerdictFilter, evaluatorCodeFilter, severityFilter]);
  const exportFilters = useMemo<PushQualitySourceRowsFilterState>(() => {
    const next = { ...rowFilters };
    delete next.evaluatorCode;
    return next;
  }, [rowFilters]);
  const downloadExport = useCallback(async (
    format: 'csv' | 'detailed-csv' | 'json' | 'text',
  ) => {
    if (downloadBusy) return;
    if (evaluatorCodeFilter) {
      setDownloadError(
        'Экспорт по блокирующей проверке пока недоступен. Снимите этот фильтр и повторите попытку.',
      );
      return;
    }
    if (format === 'detailed-csv' && Object.keys(exportFilters).length === 0) {
      setDownloadError(null);
      startPushUrlDownload(getPushEvaluatorResultsExportUrl(runId));
      return;
    }
    setDownloadBusy(true);
    setDownloadError(null);
    try {
      const download = format === 'csv'
        ? await downloadPushAnnotatedExport(
            runId,
            exportFilters,
            snapshotToken,
          )
        : format === 'detailed-csv'
        ? await downloadPushEvaluatorResultsExport(
            runId,
            exportFilters,
            snapshotToken,
          )
        : await downloadPushDocumentExport(
            format === 'json'
              ? getPushDashboardJsonUrl(runId, exportFilters)
              : getPushHumanSummaryUrl(runId, exportFilters),
            snapshotToken,
            format === 'json' ? 'application/json' : 'text/plain',
            `push-quality-${runId}-summary.${format === 'json' ? 'json' : 'txt'}`,
          );
      savePushDownload(download.blob, download.filename);
    } catch (error) {
      setDownloadError(pushErrorText(error, 'Не удалось скачать экспорт'));
    } finally {
      setDownloadBusy(false);
    }
  }, [downloadBusy, evaluatorCodeFilter, exportFilters, runId, snapshotToken]);
  const activeFilters = Object.values(rowFilters).filter(value => Boolean(value)).length;
  const clearAllFilters = () => {
    setPage(0);
    setLocalEvaluatorCodeFilter(null);
    setLocalEffectiveVerdictFilter(null);
    setLocalSeverityFilter(null);
    onFiltersChange?.({});
  };
  const handleFilterVisibilityChange = (
    key: string,
    visible: boolean,
  ) => {
    if (!isSourceRowsFilterKey(key)) return;
    setFilterVisibility(current => ({ ...current, [key]: visible }));
    if (!visible) {
      const nextFilters = { ...rowFilters };
      delete nextFilters[key];
      if (key === 'evaluatorCode') setLocalEvaluatorCodeFilter(null);
      if (key === 'effectiveVerdict') setLocalEffectiveVerdictFilter(null);
      if (key === 'severity') setLocalSeverityFilter(null);
      onFiltersChange?.(nextFilters);
    }
    setPage(0);
  };
  const isNaturalServerSort = sortState.field === 'rowNumber' && !sortState.desc;
  const requiresGlobalSort = Boolean(sortState.field) && !isNaturalServerSort;
  const normalizedSearchQuery = searchQuery.trim().toLocaleLowerCase('ru-RU');
  const isSearchActive = normalizedSearchQuery.length > 0;
  const isClientPaged = requiresGlobalSort || isSearchActive;
  const fitFilteredRows = activeFilters > 0 || isSearchActive;
  useEffect(() => {
    setPage(0);
  }, [normalizedSearchQuery]);
  useEffect(() => {
    setPage(0);
  }, [evaluatorCodeFilter, effectiveVerdictFilter, severityFilter]);
  const requestedPage = isClientPaged ? 0 : page;
  const requestedPageSize = isClientPaged || activeFilters > 0
    ? SORT_PAGE_SIZE
    : pageSize;
  const rowsScopeKey = [
    runId,
    requestedPage,
    requestedPageSize,
    snapshotToken ?? '',
    live ? 'live' : 'snapshot',
    evaluatorCodeFilter ?? '',
    effectiveVerdictFilter ?? '',
    severityFilter ?? '',
    sortState.field,
    sortState.desc ? 'desc' : 'asc',
  ].join('|');
  useEffect(() => {
    setSelectedIds(new Set());
  }, [rowsScopeKey]);
  const retainedRows = useRef<{
    scopeKey: string;
    data: PushEvaluationRowsResponse;
  } | null>(null);
  const visibility = useSyncExternalStore(
    subscribeToPushQualityVisibility,
    currentPushQualityVisibility,
    (): DocumentVisibilityState => 'visible',
  );
  const evaluatorSummaryQuery = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(runId),
    queryFn: () => getPushEvaluatorResultsSummary(runId),
    ...pushIdentityQuery,
  });
  const hasSourceFilterErrors = sourceFilterErrors.length > 0;
  const rowsQuery = useQuery({
    queryKey: [
      ...pushQualityKeys.sourceRows(
        runId,
        requestedPage,
        requestedPageSize,
        snapshotToken ?? null,
        live,
      ),
      rowFilters,
      sortState,
    ] as const,
    enabled: snapshotReady && sourceFilterErrors.length === 0,
    staleTime: 0,
    queryFn: () => {
      const firstPageRequest = getPushEvaluationRows(
        runId,
        rowFilters,
        requestedPage,
        requestedPageSize,
        snapshotToken,
        live,
      );
      if (!isClientPaged) return firstPageRequest;
      return firstPageRequest.then(async firstPage => {
        if (firstPage.totalPages <= 1) return firstPage;

        const remainingPages = await Promise.all(
          Array.from(
            { length: firstPage.totalPages - 1 },
            (_, index) => getPushEvaluationRows(
              runId,
              rowFilters,
              index + 1,
              requestedPageSize,
              snapshotToken,
              live,
            ),
          ),
        );
        return {
          ...firstPage,
          items: [
            firstPage,
            ...remainingPages,
          ].flatMap(response => response.items),
        };
      });
    },
    refetchInterval: pushSourceRowsPollInterval(live && poll, visibility),
    refetchIntervalInBackground: true,
    ...pushIdentityQuery,
    placeholderData: previousData => previousData,
  });
  useEffect(() => {
    if (!snapshotReady || !rowsQuery.data || rowsQuery.isPlaceholderData) return;
    retainedRows.current = {
      scopeKey: rowsScopeKey,
      data: rowsQuery.data,
    };
  }, [rowsQuery.data, rowsQuery.isPlaceholderData, rowsScopeKey, snapshotReady]);
  const rows = !snapshotReady || hasSourceFilterErrors || rowsQuery.isPlaceholderData
    ? undefined
    : rowsQuery.data ?? (
      retainedRows.current?.scopeKey === rowsScopeKey
        ? retainedRows.current.data
        : undefined
    );
  const effectiveVerdictFilterOptions = useMemo(() => (
    EFFECTIVE_VERDICT_FILTER_OPTIONS.map(option => ({
      ...option,
      count: rows?.effectiveVerdictCounts?.[option.value] ?? 0,
    }))
  ), [rows?.effectiveVerdictCounts]);
  const severityFilterOptions = useMemo(() => (
    SEVERITY_FILTER_OPTIONS.map(option => ({
      ...option,
      count: rows?.severityCounts?.[option.value] ?? 0,
    }))
  ), [rows?.severityCounts]);
  const evaluatorCodeFilterOptions = useMemo(() => {
    const options = (evaluatorSummaryQuery.data?.items ?? [])
      .filter(item => (
        item.blockedRows != null
        && Number.isFinite(item.blockedRows)
        && item.blockedRows > 0
      ))
      .sort((left, right) => {
        const countDifference = right.blockedRows! - left.blockedRows!;
        if (countDifference !== 0) return countDifference;
        return left.evaluatorCode.localeCompare(right.evaluatorCode);
      })
      .map(item => ({
        value: item.evaluatorCode,
        label: item.evaluatorName,
        count: item.blockedRows!,
      }));
    return options;
  }, [evaluatorSummaryQuery.data?.items]);
  const items = rows?.items ?? [];
  const tableItems = useMemo<SourceRowTableItem[]>(
    () => items.map((row) => {
      const totalChecks = nonNegativeNumber(row.totalChecks)
        ?? nonNegativeNumber(expectedTotalChecks)
        ?? 0;
      const completedChecks = Math.min(
        totalChecks,
        nonNegativeNumber(row.completedChecks)
          ?? (row.latestRevisionStatus === 'COMPLETED' ? totalChecks : 0),
      );
      const inputTokens = nonNegativeNumber(row.inputTokens);
      const outputTokens = nonNegativeNumber(row.outputTokens);
      const processingDurationMillis = nonNegativeNumber(
        row.processingDurationMillis,
      );
      const tokensAvailable = inputTokens != null && outputTokens != null;
      const detailAvailable = Boolean(
        row.latestRowEvaluationId ?? row.initialRowEvaluationId,
      );
      const detailPath = buildPushQualityRowNextRoute({
        runId,
        rowId: row.rowId,
      });
      const projectId = typeof window === 'undefined'
        ? null
        : new URLSearchParams(window.location.search).get('projectId');

      return {
        id: row.rowId,
        rowNumber: String(row.rowNumber),
        recipient: sourceValue(row.id),
        insightTitle: row.content?.insightTitle?.trim() || 'Не передан',
        insightDescription:
          row.content?.insightDescription?.trim() || 'Не передано',
        title: sourceValue(row.content?.title),
        description: sourceValue(row.content?.description),
        processingStatus: processingStatus(
          row,
          completedChecks,
          totalChecks,
        ),
        processingStatusTone: processingStatusTone(
          row,
          completedChecks,
          totalChecks,
        ),
        checks: `${completedChecks}/${totalChecks}`,
        tokens: tokensAvailable
          ? formatCompactTableNumber(inputTokens + outputTokens)
          : '—',
        tokensTitle: tokensAvailable
          ? `Входные: ${formatCompactTableNumber(inputTokens)} · выходные: ${
            formatCompactTableNumber(outputTokens)
          }`
          : 'Данные о токенах ещё не доступны',
        duration: processingDurationMillis == null
          ? '—'
          : formatPushClockDuration(processingDurationMillis),
        revision: row.latestRevisionNumber == null
          ? '—'
          : String(row.latestRevisionNumber),
        systemVerdict: pushMachineValueLabel(row.systemVerdict),
        effectiveVerdict: pushMachineValueLabel(row.effectiveVerdict),
        effectiveVerdictCode: row.effectiveVerdict,
        qualityScore: row.qualityScore,
        maxSeverity: pushMachineValueLabel(row.maxSeverity),
        semanticState: pushMachineValueLabel(row.semanticState),
        clusterId: row.clusterId ?? '—',
        clusterSize: row.clusterId == null ? '—' : String(row.clusterSize),
        semanticNearDuplicate: row.semanticNearDuplicate ? 'Да' : 'Нет',
        reviewState: `${pushMachineValueLabel(row.reviewState)}${
          row.requiresHumanReview ? ' · требуется' : ''
        }`,
        requiresHumanReview: row.requiresHumanReview ? 'Требуется' : 'Не требуется',
        latestRevisionStatus: pushMachineValueLabel(row.latestRevisionStatus ?? 'UNKNOWN'),
        updatedAt: new Date(row.updatedAt).toLocaleString('ru-RU'),
        detailHref: detailAvailable
          ? `${detailPath}${projectId
            ? `?projectId=${encodeURIComponent(projectId)}`
            : ''}`
          : undefined,
        filterByRecipient: () => {
          setPage(0);
          if (row.id) setSearchQuery(row.id);
        },
      };
    }),
    [expectedTotalChecks, items, runId],
  );
  const sortedTableItems = useMemo(() => {
    if (!sortState.field) return tableItems;
    const activeColumn = SOURCE_ROW_COLUMNS.find(
      column => column.key === sortState.field,
    );
    if (!activeColumn) return tableItems;
    const itemSortValue = (item: SourceRowTableItem): TableSortableValue => {
      const value = activeColumn.sortValue
        ? activeColumn.sortValue(item)
        : item[activeColumn.key as keyof SourceRowTableItem];
      if (typeof value === 'string' || typeof value === 'number') return value;
      return undefined;
    };
    return [...tableItems].sort((left, right) => compareTableSortValues(
      itemSortValue(left),
      itemSortValue(right),
      sortState.desc,
    ));
  }, [sortState, tableItems]);
  const filteredTableItems = useMemo(() => {
    if (!normalizedSearchQuery) return sortedTableItems;

    return sortedTableItems.filter((item) => [
      item.rowNumber,
      item.recipient,
      item.insightTitle,
      item.insightDescription,
      item.title,
      item.description,
      item.processingStatus,
      item.checks,
      item.tokens,
      item.duration,
      item.effectiveVerdict,
      item.maxSeverity,
    ].some((value) => (
      value.toLocaleLowerCase('ru-RU').includes(normalizedSearchQuery)
    )));
  }, [normalizedSearchQuery, sortedTableItems]);
  const filterBadgeCount = isSearchActive
    ? filteredTableItems.length
    : rows?.totalItems ?? 0;
  const filterMatchCount = isClientPaged
    ? filteredTableItems.length
    : rows?.totalItems ?? filteredTableItems.length;
  const displayPageSize = fitFilteredRows
    ? Math.max(1, Math.min(filterMatchCount, SORT_PAGE_SIZE))
    : pageSize;
  const pageTableItems = useMemo(() => (
    isClientPaged
      ? filteredTableItems.slice(
        page * displayPageSize,
        (page + 1) * displayPageSize,
      )
      : filteredTableItems
  ), [displayPageSize, filteredTableItems, isClientPaged, page]);
  const sortRows = useCallback((field: string) => {
    setSortState(current => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  }, []);
  const {
    columns,
    isLoaded: areColumnSettingsLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<SourceRowTableItem>(
    'push-quality-source-rows-v5',
    SOURCE_ROW_COLUMNS,
    {
      columnOrderRevision: COLUMN_ORDER_REVISION,
      columnVisibilityRevision: COLUMN_VISIBILITY_REVISION,
    },
  );
  const configurableColumns = useMemo(
    () => columns.filter((column) => (
      column.key !== 'checkbox' && column.key !== 'actions'
    )),
    [columns],
  );
  const visibleColumnsCount = useMemo(
    () => configurableColumns.filter((column) => column.visible).length,
    [configurableColumns],
  );
  const openRow = useCallback((item: SourceRowTableItem) => {
    if (!item.detailHref) return;
    navigate(item.detailHref);
  }, [navigate]);
  const { getRerunActionItems, runAuditRerun } = usePushEvaluatorRerunAction(runId);
  const getRowActionItems = useCallback((
    item: SourceRowTableItem,
  ): ContextMenuItem[] => {
    const navigationItems: ContextMenuItem[] = item.detailHref
      ? [{
          key: 'open',
          label: 'Открыть строку',
          icon: <ExternalLink />,
          onClick: () => window.open(item.detailHref, '_blank', 'noopener,noreferrer'),
        }]
      : [];
    const executionItems = getRerunActionItems(
      evaluatorCodeFilter,
      () => setRerunPickerOpen(true),
    );
    return [
      ...navigationItems,
      ...(navigationItems.length > 0 ? [{
        key: 'row-command-divider',
        label: '-',
        type: 'divider' as const,
      }] : []),
      ...executionItems,
    ];
  }, [evaluatorCodeFilter, getRerunActionItems]);

  return (
    <div className={styles.auditTablesStack}>
    <section
      className={`${styles.card} ${styles.sourceRowsCard} table-section-shell`}
      data-table-section="true"
      aria-labelledby="push-source-rows-title"
      aria-busy={!snapshotReady && !snapshotError || rowsQuery.isFetching}
    >
      <div
        className={`${styles.sectionHeading} table-section-heading`}
        data-table-section-heading="true"
      >
        <h2
          id="push-source-rows-title"
          data-table-section-title="true"
          tabIndex={-1}
        >
          Строки файла
        </h2>
        {rows && (
          <TablePagination
            className="table-section-heading-pagination"
            currentPage={(isClientPaged ? page : rows.page) + 1}
            totalPages={isClientPaged
              ? Math.max(Math.ceil(
                (isSearchActive ? filteredTableItems.length : rows.totalItems)
                  / displayPageSize,
              ), 1)
              : Math.max(rows.totalPages, 1)}
            pageSize={displayPageSize}
            pageSizeOptions={PAGE_SIZE_OPTIONS}
            showPageSizeSelector={!fitFilteredRows}
            showSummaryLabel={false}
            variant="numbered"
            placement="header"
            selectedRowCount={selectedIds.size}
            totalRowCount={fitFilteredRows
              ? filterMatchCount
              : isSearchActive
              ? filteredTableItems.length
              : rows.totalItems}
            onPageChange={(nextPage) => setPage(nextPage - 1)}
            onPageSizeChange={(nextPageSize) => {
              setPageSize(nextPageSize);
              setPage(0);
            }}
          />
        )}
        <span
          className={styles.visuallyHidden}
          role="status"
          aria-live="polite"
        >
          {rowsQuery.isFetching && rows
            ? 'Обновляем строки в фоне'
            : ''}
        </span>
      </div>

      {sourceState === 'EXPIRED' && (
        <PushFeedbackBanner intent="warning">
          <PushFeedbackBody>
            Срок хранения исходного файла истёк. Статусы сохранены, содержимое
            строк больше недоступно.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {hasSourceFilterErrors && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>
            <div>
              Некорректные параметры фильтров таблицы «Строки файла».
              Сбросьте фильтры и попробуйте снова.
            </div>
            {sourceFilterErrors.map(error => (
              <div key={`${error.scope}-${error.key}-${error.code}`}>
                {error.message}
              </div>
            ))}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {rowsQuery.isError && (
        <PushFeedbackBanner intent={rows ? 'warning' : 'error'}>
          <PushFeedbackBody>
            {rows
              ? PUSH_STALE_DATA_MESSAGE
              : pushErrorText(
                  rowsQuery.error,
                  'Не удалось загрузить строки файла',
                )}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {(rows || !snapshotReady || rowsQuery.isFetching || rowsQuery.isError
        || hasSourceFilterErrors) && (
        <>
          <DataTableToolbar
            visible
            marginBottom={0}
            layout="table"
            filtering={(
              <>
                <TableFilterVisibilityControl
                  tooltip={activeFilters > 0 || hasSourceFilterErrors
                    ? `Фильтры строк: ${activeFilters + Number(hasSourceFilterErrors)}`
                    : 'Фильтры строк'}
                  activeCount={activeFilters + Number(hasSourceFilterErrors)}
                  onClearFilters={clearAllFilters}
                  popoverLabel="Отображаемые фильтры строк"
                  options={[
                    {
                      key: 'evaluatorCode',
                      label: 'Блокирующая проверка',
                      visible: filterVisibility.evaluatorCode,
                    },
                    {
                      key: 'effectiveVerdict',
                      label: 'Итог',
                      visible: filterVisibility.effectiveVerdict,
                    },
                    {
                      key: 'severity',
                      label: 'Критичность',
                      visible: filterVisibility.severity,
                    },
                  ]}
                  onChange={handleFilterVisibilityChange}
                />
                {filterVisibility.evaluatorCode && (
                  <TableOptionFilterControl
                    label="Блокирующая проверка"
                    value={evaluatorCodeFilter}
                    options={evaluatorCodeFilterOptions}
                    onChange={(value) => {
                      setPage(0);
                      setLocalEvaluatorCodeFilter(value);
                      onFiltersChange?.({
                        ...rowFilters,
                        evaluatorCode: value ?? undefined,
                      });
                    }}
                    ariaLabel="Фильтр по блокирующей проверке"
                    popoverLabel="Выбор блокирующей проверки"
                    allOptionsLabel="Все блокирующие проверки"
                  />
                )}
                {filterVisibility.effectiveVerdict && (
                  <TableOptionFilterControl
                    label="Итог"
                    value={effectiveVerdictFilter}
                    options={effectiveVerdictFilterOptions}
                    badgeCount={effectiveVerdictFilter
                      ? filterBadgeCount
                      : undefined}
                    onChange={(value) => {
                      setPage(0);
                      const next = value as PushQualitySourceRowsFilterState[
                        'effectiveVerdict'
                      ];
                      setLocalEffectiveVerdictFilter(next);
                      onFiltersChange?.({
                        ...rowFilters,
                        effectiveVerdict: next ?? undefined,
                      });
                    }}
                    ariaLabel="Фильтр по итогу"
                    popoverLabel="Выбор итога"
                    allOptionsLabel="Все итоги"
                  />
                )}
                {filterVisibility.severity && (
                  <TableOptionFilterControl
                    label="Критичность"
                    value={severityFilter}
                    options={severityFilterOptions}
                    badgeCount={severityFilter
                      ? filterBadgeCount
                      : undefined}
                    onChange={(value) => {
                      setPage(0);
                      const next = value as PushQualitySourceRowsFilterState[
                        'severity'
                      ];
                      setLocalSeverityFilter(next);
                      onFiltersChange?.({
                        ...rowFilters,
                        severity: next ?? undefined,
                      });
                    }}
                    ariaLabel="Фильтр по критичности"
                    popoverLabel="Выбор критичности"
                    allOptionsLabel="Все уровни"
                  />
                )}
              </>
            )}
            left={(
              <SearchInput
                className={styles.sourceRowsSearch}
                aria-label="Поиск по строкам"
                placeholder="Поиск по строкам..."
                value={searchQuery}
                onChange={(value) => {
                  setPage(0);
                  setSearchQuery(value);
                }}
              />
            )}
            sorting={(
              <TableSortControl
                columns={columns}
                sortState={sortState}
                onSort={sortRows}
                ariaLabel="Сортировка"
              />
            )}
            right={(
              <>
              <Tooltip
                content="Экспорт строк файла"
                position="top"
                showOnFocus={false}
                dismissOnClick
              >
                <DropdownMenu
                  className={styles.sourceRowsExportMenu}
                  triggerIcon={<Download aria-hidden="true" />}
                  triggerSize="sm"
                  triggerAriaLabel="Экспорт строк файла"
                  disabled={downloadBusy || !snapshotReady}
                  minWidth={224}
                  items={[
                    {
                      key: 'csv',
                      label: 'CSV по строкам',
                      icon: <Download aria-hidden="true" />,
                      disabled: downloadBusy || !snapshotReady,
                      onClick: () => void downloadExport('csv'),
                    },
                    {
                      key: 'detailed-csv',
                      label: 'Подробный CSV по проверкам',
                      icon: <Download aria-hidden="true" />,
                      disabled: downloadBusy || !snapshotReady,
                      onClick: () => void downloadExport('detailed-csv'),
                    },
                    {
                      key: 'json',
                      label: 'JSON оценки',
                      icon: <Download aria-hidden="true" />,
                      disabled: downloadBusy || !snapshotReady,
                      onClick: () => void downloadExport('json'),
                    },
                    {
                      key: 'text',
                      label: 'Текстовый отчёт',
                      icon: <Download aria-hidden="true" />,
                      disabled: downloadBusy || !snapshotReady,
                      onClick: () => void downloadExport('text'),
                    },
                  ]}
                />
              </Tooltip>
                <TableToolbarButton
                  type="button"
                  icon={<RefreshCw />}
                  tooltip="Обновить"
                  aria-label="Обновить строки файла"
                  aria-busy={rowsQuery.isFetching}
                  disabled={!snapshotReady || rowsQuery.isFetching}
                  onClick={() => rowsQuery.refetch()}
                />
                {areColumnSettingsLoaded && (
                  <TableColumnSettings
                    columns={columns}
                    onToggleVisibility={toggleColumnVisibility}
                    onMoveColumn={moveColumn}
                    onReset={resetSettings}
                    trigger={(
                      <TableToolbarButton
                        type="button"
                        icon={<Columns3 size={16} aria-hidden="true" />}
                        iconOnly
                        tooltip="Настройка колонок"
                        aria-label={`Настройка колонок: ${
                          visibleColumnsCount
                        } из ${configurableColumns.length}`}
                      />
                    )}
                  />
                )}
              </>
            )}
          />

          {downloadError && (
            <PushFeedbackBanner intent="error">
              <PushFeedbackBody>{downloadError}</PushFeedbackBody>
            </PushFeedbackBanner>
          )}

          {rows && (
            <div className={styles.sourceRowsTableRegion}>
              {areColumnSettingsLoaded ? (
                <DataTable<SourceRowTableItem>
                  data={pageTableItems}
                  columns={columns}
                  getItemId={(item) => item.id}
                  ariaLabel="Строки загруженного файла"
                  getAdditionalContextMenuItems={getRowActionItems}
                  selectedIds={selectedIds}
                  onSelectIds={setSelectedIds}
                  onMoveColumn={moveColumn}
                  onSort={sortRows}
                  pagination={false}
                  routeVerticalWheelToAncestor
                  stablePaginationHeight
                  stablePageSize={displayPageSize}
                  sortState={sortState}
                  emptyMessage={searchQuery.trim()
                    ? 'Строки по запросу не найдены'
                    : activeFilters > 0
                    ? 'Строки по выбранным фильтрам не найдены'
                    : 'Строк пока нет'}
                  className={`data-table-frame ${styles.sourceRowsDataTable} ${
                    fitFilteredRows ? styles.autoFitFilteredRowsTable : ''
                  }`}
                />
              ) : (
                <PushSpinner size="small" label="Загрузка таблицы" />
              )}

            </div>
          )}

        </>
      )}
    </section>
    <PushEvaluatorResultsSummaryTable
      runId={runId}
      live={live}
      filterState={checksFilterState}
      onFilterStateChange={onChecksFilterStateChange}
      filterErrors={checksFilterErrors}
      sectionId={evaluatorResultsSectionId}
      analysisRowHref={tableItems.find(item => item.detailHref)?.detailHref}
    />
    <PushAllEvaluatorResultsTable
      runId={runId}
      live={live}
      filterState={resultsFilterState}
      onFilterStateChange={onResultsFilterStateChange}
      filterErrors={resultsFilterErrors}
      sectionId={allEvaluatorResultsSectionId}
    />
    <PushEvaluatorRerunPicker
      runId={runId}
      isOpen={rerunPickerOpen}
      initialEvaluatorCode={evaluatorCodeFilter}
      onClose={() => setRerunPickerOpen(false)}
      onRun={runAuditRerun}
    />
    </div>
  );
};
