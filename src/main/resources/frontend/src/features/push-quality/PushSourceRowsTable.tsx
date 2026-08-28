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
  FilterButton,
  FilterDropdown,
  SearchInput,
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
  getPushEvaluationRows,
  getPushHumanSummaryUrl,
} from './api';
import { savePushDownload } from './pushQualityDownloads';
import { formatPushClockDuration } from './pushQualityFormatting';
import { PushEvaluatorResultsSummaryTable } from './PushEvaluatorResultsSummaryTable';
import { PushAllEvaluatorResultsTable } from './PushAllEvaluatorResultsTable';
import { PushScoreBadge } from './PushScoreBadge';
import type {
  PushEvaluationRow,
  PushEvaluationRowsResponse,
  PushRowFilters,
} from './types';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { buildPushQualityRowNextRoute } from './pushQualityRowNextRoute';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import { PUSH_QUALITY_INPUT_COLUMN_WIDTHS } from './pushQualityInputColumnPresentation';
import {
  currentPushQualityVisibility,
  pushQualityPollInterval,
  subscribeToPushQualityVisibility,
} from './pushQualityPolling';
import {
  type PushRowExecutionTarget,
  usePushRowExecutionActions,
} from './usePushRowExecutionActions';
import styles from './PushQualityPage.module.css';

const DEFAULT_PAGE_SIZE = PUSH_QUALITY_PAGE_LIMITS.rows.uiDefault;
const PAGE_SIZE_OPTIONS = [...PUSH_QUALITY_PAGE_LIMITS.rows.options];
const SORT_PAGE_SIZE = PUSH_QUALITY_PAGE_LIMITS.rows.max;
const PAGE_SIZE_STORAGE_KEY = 'push-quality-source-rows-page-size';
const COLUMN_VISIBILITY_REVISION = 1;

type Props = {
  runId: string;
  live: boolean;
  poll?: boolean;
  sourceState: string;
  expectedTotalChecks?: number;
  snapshotToken?: string;
  filters?: PushRowFilters;
  onFiltersChange?: (filters: PushRowFilters) => void;
  evaluatorResultsSectionId?: string;
  allEvaluatorResultsSectionId?: string;
};

type SourceRowTableItem = {
  id: string;
  rowEvaluationId: string | null;
  evaluationStatus: string | null;
  latestIsBatch: boolean;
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
    width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushTitle,
    sortable: true,
    visible: true,
    order: 1,
    render: (item) => textCell(item.title, item.detailHref),
  },
  {
    key: 'description',
    label: PUSH_QUALITY_COLUMN_LABELS.pushText,
    width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.pushText,
    sortable: true,
    visible: true,
    order: 2,
    render: (item) => textCell(item.description),
  },
  {
    key: 'insightTitle',
    label: PUSH_QUALITY_COLUMN_LABELS.insightTitle,
    width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.insightTitle,
    sortable: true,
    visible: true,
    order: 3,
    render: (item) => textCell(item.insightTitle),
  },
  {
    key: 'insightDescription',
    label: PUSH_QUALITY_COLUMN_LABELS.insightDescription,
    width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.insightDescription,
    sortable: true,
    visible: true,
    order: 4,
    render: (item) => textCell(item.insightDescription),
  },
  {
    key: 'recipient',
    label: 'Пользователь',
    width: PUSH_QUALITY_INPUT_COLUMN_WIDTHS.recipient,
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
    ...TABLE_SCORE_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 6,
    align: 'right',
    render: item => <PushScoreBadge value={item.qualityScore} />,
  },
  {
    key: 'processingStatus',
    label: 'Статус',
    ...TABLE_STATUS_COLUMN_PRESET,
    sortable: true,
    visible: true,
    order: 7,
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
    key: 'checks',
    label: 'Проверок',
    width: '80px',
    sortable: true,
    visible: true,
    order: 8,
    align: 'right',
    render: (item) => textCell(item.checks),
  },
  {
    key: 'effectiveVerdict',
    label: 'Вердикт',
    width: '96px',
    sortable: true,
    visible: true,
    order: 9,
    render: (item) => textCell(item.effectiveVerdict),
  },
  {
    key: 'maxSeverity',
    label: 'Критичность',
    width: '88px',
    sortable: true,
    visible: true,
    order: 10,
    render: (item) => textCell(item.maxSeverity),
  },
  {
    key: 'tokens',
    label: 'Токены',
    width: '72px',
    sortable: true,
    visible: true,
    order: 11,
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
    width: '72px',
    sortable: true,
    visible: true,
    order: 12,
    align: 'right',
    render: (item) => textCell(item.duration),
  },
  {
    key: 'revision',
    label: 'Ревизия',
    width: '56px',
    sortable: true,
    visible: true,
    order: 13,
    align: 'right',
    render: (item) => textCell(item.revision),
  },
  {
    key: 'requiresHumanReview', label: 'Ручная проверка', width: '96px', sortable: true,
    visible: true, order: 14, render: (item) => textCell(item.requiresHumanReview),
  },
  {
    key: 'systemVerdict',
    label: 'Системный вердикт',
    width: '104px',
    sortable: true,
    visible: false,
    order: 15,
    render: (item) => textCell(item.systemVerdict),
  },
  {
    key: 'semanticState',
    label: 'Семантика',
    width: '80px',
    sortable: true,
    visible: false,
    order: 16,
    render: (item) => textCell(item.semanticState),
  },
  {
    key: 'reviewState',
    label: 'Проверка',
    width: '80px',
    sortable: true,
    visible: false,
    order: 17,
    render: (item) => textCell(item.reviewState),
  },
  {
    key: 'clusterId', label: 'ID кластера', width: '144px', sortable: true,
    visible: false, order: 18, render: (item) => textCell(item.clusterId),
  },
  {
    key: 'clusterSize', label: 'Размер кластера', width: '96px', sortable: true,
    visible: false, order: 19, align: 'right', render: (item) => textCell(item.clusterSize),
  },
  {
    key: 'semanticNearDuplicate', label: 'Семантический дубликат', width: '144px', sortable: true,
    visible: false, order: 20, render: (item) => textCell(item.semanticNearDuplicate),
  },
  {
    key: 'latestRevisionStatus', label: 'Статус ревизии', width: '112px', sortable: true,
    visible: false, order: 21, render: (item) => textCell(item.latestRevisionStatus),
  },
  {
    key: 'updatedAt', label: 'Обновлено', width: '136px', sortable: true,
    visible: false, order: 22, render: (item) => textCell(item.updatedAt),
  },
];

export const SOURCE_ROW_COLUMNS: ColumnDef<SourceRowTableItem>[] =
  SOURCE_ROW_COLUMN_DEFINITIONS.map((column, order) => ({
    ...column,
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
  filters,
  onFiltersChange,
  evaluatorResultsSectionId,
  allEvaluatorResultsSectionId,
}) => {
  const { navigate } = useRouter();
  const [page, setPage] = useState(0);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [pageSize, setPageSize] = useState<number>(initialPageSize);
  const [searchQuery, setSearchQuery] = useState('');
  const [sortState, setSortState] = useState<SortState>({
    field: 'rowNumber',
    desc: false,
  });
  const [downloadBusy, setDownloadBusy] = useState(false);
  const [downloadError, setDownloadError] = useState<string | null>(null);
  const [effectiveVerdictFilter, setEffectiveVerdictFilter] = useState<
    string | null
  >(null);
  const [severityFilter, setSeverityFilter] = useState<string | null>(null);
  useEffect(() => {
    try {
      window.localStorage.setItem(PAGE_SIZE_STORAGE_KEY, String(pageSize));
    } catch {
      // Storage can be unavailable in restricted browser contexts.
    }
  }, [pageSize]);
  useEffect(() => {
    if (!filters) return;
    setEffectiveVerdictFilter(filters.effectiveVerdict ?? null);
    setSeverityFilter(filters.severity ?? null);
  }, [filters]);
  const rowFilters = useMemo<PushRowFilters>(() => ({
    ...(effectiveVerdictFilter
      ? { effectiveVerdict: effectiveVerdictFilter }
      : {}),
    ...(severityFilter ? { severity: severityFilter } : {}),
  }), [effectiveVerdictFilter, severityFilter]);
  const downloadExport = useCallback(async (
    format: 'csv' | 'detailed-csv' | 'json' | 'text',
  ) => {
    if (downloadBusy) return;
    setDownloadBusy(true);
    setDownloadError(null);
    try {
      const download = format === 'csv'
        ? await downloadPushAnnotatedExport(
            runId,
            rowFilters,
            snapshotToken,
          )
        : format === 'detailed-csv'
        ? await downloadPushEvaluatorResultsExport(
            runId,
            rowFilters,
            snapshotToken,
          )
        : await downloadPushDocumentExport(
            format === 'json'
              ? getPushDashboardJsonUrl(runId, rowFilters)
              : getPushHumanSummaryUrl(runId, rowFilters),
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
  }, [downloadBusy, rowFilters, runId, snapshotToken]);
  const activeFilters = Number(Boolean(effectiveVerdictFilter))
    + Number(Boolean(severityFilter));
  const isNaturalServerSort = sortState.field === 'rowNumber' && !sortState.desc;
  const requiresGlobalSort = Boolean(sortState.field) && !isNaturalServerSort;
  const normalizedSearchQuery = searchQuery.trim().toLocaleLowerCase('ru-RU');
  const isSearchActive = normalizedSearchQuery.length > 0;
  const isClientPaged = requiresGlobalSort || isSearchActive;
  useEffect(() => {
    setPage(0);
  }, [normalizedSearchQuery]);
  const requestedPage = isClientPaged ? 0 : page;
  const requestedPageSize = isClientPaged ? SORT_PAGE_SIZE : pageSize;
  const rowsScopeKey = [
    runId,
    requestedPage,
    requestedPageSize,
    snapshotToken ?? '',
    live ? 'live' : 'snapshot',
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
    if (!rowsQuery.data) return;
    retainedRows.current = {
      scopeKey: rowsScopeKey,
      data: rowsQuery.data,
    };
  }, [rowsQuery.data, rowsScopeKey]);
  const rows = rowsQuery.data ?? (
    retainedRows.current?.scopeKey === rowsScopeKey
      ? retainedRows.current.data
      : undefined
  );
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
        rowEvaluationId:
          row.latestRowEvaluationId ?? row.initialRowEvaluationId,
        evaluationStatus: row.latestRevisionStatus,
        latestIsBatch: Boolean(
          row.initialRowEvaluationId
          && (row.latestRowEvaluationId ?? row.initialRowEvaluationId)
            === row.initialRowEvaluationId,
        ),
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
  const pageTableItems = useMemo(() => (
    isClientPaged
      ? filteredTableItems.slice(page * pageSize, (page + 1) * pageSize)
      : filteredTableItems
  ), [filteredTableItems, isClientPaged, page, pageSize]);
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
    { columnVisibilityRevision: COLUMN_VISIBILITY_REVISION },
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
  const { getExecutionActionItems } = usePushRowExecutionActions(runId);
  const executionTarget = useCallback((
    item: SourceRowTableItem,
  ): PushRowExecutionTarget => ({
    rowId: item.id,
    rowNumber: item.rowNumber,
    rowEvaluationId: item.rowEvaluationId,
    evaluationStatus: item.evaluationStatus,
    latestIsBatch: item.latestIsBatch,
  }), []);
  const getRowActionItems = useCallback((
    item: SourceRowTableItem,
    actionItems: SourceRowTableItem[],
  ): ContextMenuItem[] => {
    const navigationItems: ContextMenuItem[] = item.detailHref
      ? [{
          key: 'open',
          label: 'Открыть строку',
          icon: <ExternalLink />,
          onClick: () => openRow(item),
        }]
      : [];
    const executionItems = getExecutionActionItems(
      actionItems.map(executionTarget),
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
  }, [executionTarget, getExecutionActionItems, openRow]);

  return (
    <div className={styles.auditTablesStack}>
    <section
      className={`${styles.card} ${styles.sourceRowsCard} table-section-shell`}
      data-table-section="true"
      aria-labelledby="push-source-rows-title"
      aria-busy={rowsQuery.isFetching}
    >
      <div
        className={`${styles.sectionHeading} table-section-heading`}
        data-table-section-heading="true"
      >
        <h2 id="push-source-rows-title" tabIndex={-1}>
          Строки файла
        </h2>
        {rows && (
          <TablePagination
            className="table-section-heading-pagination"
            currentPage={(isClientPaged ? page : rows.page) + 1}
            totalPages={isClientPaged
              ? Math.max(Math.ceil(
                (isSearchActive ? filteredTableItems.length : rows.totalItems)
                  / pageSize,
              ), 1)
              : Math.max(rows.totalPages, 1)}
            pageSize={pageSize}
            pageSizeOptions={PAGE_SIZE_OPTIONS}
            showSummaryLabel={false}
            variant="numbered"
            placement="header"
            selectedRowCount={selectedIds.size}
            totalRowCount={isSearchActive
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

      {rows && (
        <>
          <DataTableToolbar
            visible
            marginBottom={0}
            layout="table"
            left={(
              <>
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
                <FilterButton
                  tooltip={activeFilters > 0
                    ? `Фильтры строк: ${activeFilters}`
                    : 'Фильтры строк'}
                  active={activeFilters > 0}
                  count={activeFilters}
                  onClearFilters={() => {
                    setPage(0);
                    setEffectiveVerdictFilter(null);
                    setSeverityFilter(null);
                    onFiltersChange?.({});
                  }}
                  dropdown={(
                    <FilterDropdown
                      configs={[
                        {
                          key: 'effectiveVerdict',
                          label: 'Итог',
                          options: [
                            { value: 'PASS', label: 'Можно отправлять' },
                            { value: 'REVIEW', label: 'Нужна проверка' },
                            { value: 'WARN', label: 'Есть замечания' },
                            { value: 'BLOCK', label: 'Заблокировано' },
                          ],
                        },
                        {
                          key: 'severity',
                          label: 'Критичность',
                          options: [
                            { value: 'INFO', label: 'Информация' },
                            { value: 'LOW', label: 'Низкая' },
                            { value: 'MEDIUM', label: 'Средняя' },
                            { value: 'HIGH', label: 'Высокая' },
                            { value: 'CRITICAL', label: 'Критическая' },
                          ],
                        },
                      ]}
                      values={{
                        effectiveVerdict: effectiveVerdictFilter,
                        severity: severityFilter,
                      }}
                      onChange={(key, value) => {
                        setPage(0);
                        if (key === 'effectiveVerdict') {
                          setEffectiveVerdictFilter(value);
                        }
                        if (key === 'severity') setSeverityFilter(value);
                        onFiltersChange?.({
                          ...rowFilters,
                          ...(value == null
                            ? { [key]: undefined }
                            : { [key]: value }),
                        });
                      }}
                      onClear={() => {
                        setPage(0);
                        setEffectiveVerdictFilter(null);
                        setSeverityFilter(null);
                        onFiltersChange?.({});
                      }}
                    />
                  )}
                />
              </>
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
                  disabled={downloadBusy}
                  minWidth={224}
                  items={[
                    {
                      key: 'csv',
                      label: 'CSV по строкам',
                      icon: <Download aria-hidden="true" />,
                      disabled: downloadBusy,
                      onClick: () => void downloadExport('csv'),
                    },
                    {
                      key: 'detailed-csv',
                      label: 'Подробный CSV по проверкам',
                      icon: <Download aria-hidden="true" />,
                      disabled: downloadBusy,
                      onClick: () => void downloadExport('detailed-csv'),
                    },
                    {
                      key: 'json',
                      label: 'JSON оценки',
                      icon: <Download aria-hidden="true" />,
                      disabled: downloadBusy,
                      onClick: () => void downloadExport('json'),
                    },
                    {
                      key: 'text',
                      label: 'Текстовый отчёт',
                      icon: <Download aria-hidden="true" />,
                      disabled: downloadBusy,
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
                  disabled={rowsQuery.isFetching}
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
                stablePageSize={pageSize}
                sortState={sortState}
                emptyMessage={searchQuery.trim()
                  ? 'Строки по запросу не найдены'
                  : 'Строк пока нет'}
                className={`data-table-frame ${styles.sourceRowsDataTable}`}
              />
            ) : (
              <PushSpinner size="small" label="Загрузка таблицы" />
            )}

          </div>

        </>
      )}
    </section>
    <PushEvaluatorResultsSummaryTable
      runId={runId}
      live={live}
      sectionId={evaluatorResultsSectionId}
      analysisRowHref={tableItems.find(item => item.detailHref)?.detailHref}
    />
    <PushAllEvaluatorResultsTable
      runId={runId}
      live={live}
      sectionId={allEvaluatorResultsSectionId}
    />
    </div>
  );
};
