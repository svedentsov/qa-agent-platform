import { useQuery } from '@tanstack/react-query';
import { ExternalLink, RefreshCw } from 'lucide-react';
import React, {
  useCallback,
  useDeferredValue,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import {
  CHECKBOX_COLUMN_WIDTH,
  TABLE_SCORE_COLUMN_PRESET,
  TABLE_STATUS_COLUMN_PRESET,
  TableStatusBadge,
  type TableStatusTone,
  type ColumnDef,
  type SortState,
  TablePagination,
} from '../../components/table';
import {
  DataTableToolbar,
  SearchInput,
  TableFilterVisibilityControl,
  TableNumberRangeFilterControl,
  TableOptionFilterControl,
  TableToolbarButton,
} from '../../components/table-toolbar';
import {
  getPushAllEvaluatorRows,
  getPushAllEvaluatorRowsFilterCount,
  getPushEvaluatorResultsSummary,
} from './api';
import { PushDataTable } from './PushDataTable';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import { PushScoreBadge } from './PushScoreBadge';
import type {
  PushAllEvaluatorRow,
  PushAllEvaluatorRowsFilters,
  PushAllEvaluatorRowsSortField,
  PushAllEvaluatorRowsSortOrder,
} from './types';
import {
  PUSH_QUALITY_COLUMN_LABELS,
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import {
  pushEvaluatorGroupLabelForFamily,
} from './pushQualityEvaluatorGroups';
import { PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS } from './pushQualityEvaluatorColumnPresentation';
import {
  PUSH_QUALITY_CONTENT_COLUMN_PRESETS,
  PUSH_QUALITY_INPUT_COLUMN_WIDTHS,
} from './pushQualityInputColumnPresentation';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import type {
  PushQualityResultsFilterState,
  PushQualityTableFilterError,
} from './pushQualityTableFilterUrl';
import {
  buildPushQualityEvaluatorAnalysisRoute,
  buildPushQualityRowNextRoute,
} from './pushQualityRowNextRoute';
import styles from './PushQualityPage.module.css';
import {
  pushEvaluatorRerunProgressLabel,
  usePushEvaluatorRerunAction,
} from './usePushEvaluatorRerunAction';

const DEFAULT_PAGE_SIZE = 10;
const PAGE_SIZE_OPTIONS = [10, 20, 50, 100, 200];
const GROUPING_STORAGE_KEY = 'push-quality-all-evaluator-results-grouping';
const DEFAULT_EVALUATOR_DESCRIPTION_COLUMN_WIDTH =
  PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.description;
const GROUPED_EVALUATOR_DESCRIPTION_COLUMN_WIDTH = 'minmax(280px, 1fr)';
const ROW_GROUP_HIDDEN_COLUMN_KEYS = [
  'rowNumber',
  'title',
  'description',
] as const;
const EVALUATOR_GROUP_HIDDEN_COLUMN_KEYS = [
  'rowNumber',
  'evaluatorName',
  'evaluatorDescription',
] as const;
const MINIMUM_SCORE = 0;
const MAXIMUM_SCORE = 100;
const groupScoreFormat = new Intl.NumberFormat('ru-RU', {
  minimumFractionDigits: 1,
  maximumFractionDigits: 1,
});

type GroupingMode = 'none' | 'evaluator' | 'row';
type ResultsFilterKey = 'status' | 'score' | 'evaluator';

const DEFAULT_FILTER_VISIBILITY: Record<ResultsFilterKey, boolean> = {
  status: true,
  score: true,
  evaluator: true,
};

const isResultsFilterKey = (key: string): key is ResultsFilterKey => (
  key === 'status' || key === 'score' || key === 'evaluator'
);

const initialGroupingMode = (): GroupingMode => {
  if (typeof window === 'undefined') return 'none';
  try {
    const persisted = window.localStorage.getItem(GROUPING_STORAGE_KEY);
    if (persisted === 'evaluator' || persisted === 'row') return persisted;
    return persisted === 'true' ? 'evaluator' : 'none';
  } catch {
    return 'none';
  }
};

const SORT_FIELD_BY_COLUMN: Record<string, PushAllEvaluatorRowsSortField> = {
  rowNumber: 'ROW_NUMBER',
  title: 'TITLE',
  description: 'DESCRIPTION',
  insightTitle: 'INSIGHT_TITLE',
  insightDescription: 'INSIGHT_DESCRIPTION',
  id: 'USER_ID',
  evaluatorName: 'EVALUATOR_NAME',
  familyCode: 'FAMILY_CODE',
  status: 'STATUS',
  score: 'SCORE',
  reason: 'REASON',
  evaluatorCode: 'EVALUATOR_CODE',
  evaluatorDescription: 'EVALUATOR_DESCRIPTION',
};

const ROW_GROUP_PRESERVING_SORT_FIELD_BY_COLUMN: Record<
string,
PushAllEvaluatorRowsSortField
> = {
  rowNumber: 'ROW_NUMBER',
  title: 'TITLE',
  description: 'DESCRIPTION',
  insightTitle: 'INSIGHT_TITLE',
  insightDescription: 'INSIGHT_DESCRIPTION',
  id: 'USER_ID',
  score: 'ROW_SCORE',
};

const EVALUATOR_GROUP_PRESERVING_SORT_FIELD_BY_COLUMN: Record<
string,
PushAllEvaluatorRowsSortField
> = {
  score: 'EVALUATOR_GROUP_SCORE',
  evaluatorName: 'EVALUATOR_NAME',
  familyCode: 'FAMILY_CODE',
  evaluatorCode: 'EVALUATOR_CODE',
  evaluatorDescription: 'EVALUATOR_DESCRIPTION',
};

const buildApiSortOrders = (
  sortStates: readonly SortState[],
  groupingMode: GroupingMode,
): PushAllEvaluatorRowsSortOrder[] => {
  const orders: PushAllEvaluatorRowsSortOrder[] = [];
  const usedFields = new Set<PushAllEvaluatorRowsSortField>();
  const appendOrder = (
    field: PushAllEvaluatorRowsSortField | undefined,
    descending: boolean,
  ) => {
    if (!field || usedFields.has(field)) return;
    usedFields.add(field);
    orders.push({ field, descending });
  };

  if (groupingMode === 'none') {
    sortStates.forEach(state => appendOrder(
      SORT_FIELD_BY_COLUMN[state.field],
      state.desc,
    ));
    if (orders.length === 0) appendOrder('ROW_NUMBER', false);
    return orders;
  }

  const groupSortFields = groupingMode === 'row'
    ? ROW_GROUP_PRESERVING_SORT_FIELD_BY_COLUMN
    : EVALUATOR_GROUP_PRESERVING_SORT_FIELD_BY_COLUMN;
  sortStates.forEach(state => appendOrder(
    groupSortFields[state.field],
    state.desc,
  ));

  appendOrder(groupingMode === 'row' ? 'ROW_NUMBER' : 'EVALUATOR_CODE', false);

  // The server first keeps whole groups ordered and contiguous, then applies
  // the same selected priorities to individual rows inside every group.
  sortStates.forEach(state => appendOrder(
    SORT_FIELD_BY_COLUMN[state.field],
    state.desc,
  ));
  return orders;
};

const SOURCE_CONTENT_SORT_FIELDS = new Set<PushAllEvaluatorRowsSortField>([
  'TITLE',
  'DESCRIPTION',
  'INSIGHT_TITLE',
  'INSIGHT_DESCRIPTION',
]);

type Props = {
  runId: string;
  live: boolean;
  sectionId?: string;
  filterState: PushQualityResultsFilterState;
  onFilterStateChange: (next: PushQualityResultsFilterState) => void;
  filterErrors?: readonly PushQualityTableFilterError[];
};

const sourceValue = (value: string | null | undefined): string => (
  value?.trim() || '—'
);

const STATUS_FILTER_OPTIONS = [
  { value: 'COMPLETED', label: 'Рассчитано', countTone: 'success' },
  { value: 'ABSTAINED', label: 'Без оценки', countTone: 'info' },
  { value: 'SKIPPED', label: 'Пропущено', countTone: 'neutral' },
  { value: 'UNAVAILABLE', label: 'Недоступно', countTone: 'warning' },
  { value: 'FAILED', label: 'Ошибка', countTone: 'danger' },
  { value: 'NOT_CALCULATED', label: 'Не рассчитано', countTone: 'danger' },
] satisfies readonly {
  value: PushAllEvaluatorRow['status'];
  label: string;
  countTone: 'neutral' | 'info' | 'success' | 'warning' | 'danger';
}[];

const statusLabel = (status: PushAllEvaluatorRow['status']): string => (
  STATUS_FILTER_OPTIONS.find(option => option.value === status)?.label
  ?? status
);

const statusTone = (
  status: PushAllEvaluatorRow['status'],
): TableStatusTone => (
  STATUS_FILTER_OPTIONS.find(option => option.value === status)?.countTone
  ?? 'neutral'
);

const latestRerunResultText = (item: PushAllEvaluatorRow): string | null => {
  const rerun = item.latestRerun;
  if (!rerun) return null;
  if (!rerun.result) {
    return rerun.status === 'QUEUED' || rerun.status === 'RUNNING'
      ? 'ожидает завершения'
      : 'недоступен';
  }
  const result = rerun.result;
  const parts = [
    result.score == null
      ? null
      : `оценка ${groupScoreFormat.format(result.score)}`,
    result.outcomeCode
      ? `исход: ${pushMachineValueLabel(result.outcomeCode)}`
      : null,
    result.reason?.trim() || null,
  ].filter((value): value is string => Boolean(value));
  return parts.join(' · ') || 'детали не предоставлены';
};

const rowDetailHref = (
  runId: string,
  item: PushAllEvaluatorRow,
): string => {
  const base = buildPushQualityRowNextRoute({
    runId,
    rowId: item.rowId,
  });
  const projectId = typeof window === 'undefined'
    ? null
    : new URLSearchParams(window.location.search).get('projectId');
  const rowHref = projectId
    ? `${base}?projectId=${encodeURIComponent(projectId)}`
    : base;
  return rowHref;
};

const rowAnalysisHref = (
  runId: string,
  item: PushAllEvaluatorRow,
): string => {
  return buildPushQualityEvaluatorAnalysisRoute(
    rowDetailHref(runId, item),
    item.evaluatorCode,
  );
};

const columns = (
  runId: string,
  groupingMode: GroupingMode,
): ColumnDef<PushAllEvaluatorRow>[] => {
  const definitions: ColumnDef<PushAllEvaluatorRow>[] = [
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
    align: 'right',
    sortValue: item => item.rowNumber,
    render: item => (
      <a
        className={styles.sourceRowCellLink}
        href={rowAnalysisHref(runId, item)}
        aria-label={`Открыть строку ${item.rowNumber}, проверка ${item.evaluatorName}`}
      >
        {item.rowNumber}
      </a>
    ),
  },
  {
    key: 'insightTitle',
    label: PUSH_QUALITY_COLUMN_LABELS.insightTitle,
    headerTooltip: 'Заголовок инсайта, загруженный вместе со строкой.',
    ...PUSH_QUALITY_CONTENT_COLUMN_PRESETS.insightTitle,
    sortable: true,
    visible: false,
    order: 1,
    sortValue: item => item.content?.insightTitle ?? null,
    render: item => (
      <span
        className={styles.sourceCellText}
        title={item.content?.insightTitle ?? ''}
      >
        {sourceValue(item.content?.insightTitle)}
      </span>
    ),
  },
  {
    key: 'insightDescription',
    label: PUSH_QUALITY_COLUMN_LABELS.insightDescription,
    headerTooltip: 'Описание инсайта, загруженное вместе со строкой.',
    ...PUSH_QUALITY_CONTENT_COLUMN_PRESETS.insightDescription,
    sortable: true,
    visible: false,
    order: 2,
    sortValue: item => item.content?.insightDescription ?? null,
    render: item => (
      <span
        className={styles.sourceCellText}
        title={item.content?.insightDescription ?? ''}
      >
        {sourceValue(item.content?.insightDescription)}
      </span>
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
    sortValue: item => item.content?.title ?? null,
    render: item => (
      <span
        className={styles.sourceCellText}
        title={`Открыть результат проверки «${item.evaluatorName}»`}
      >
        <a
          className={styles.sourceRowCellLink}
          href={rowAnalysisHref(runId, item)}
        >
          {sourceValue(item.content?.title)}
        </a>
      </span>
    ),
  },
  {
    key: 'description',
    label: PUSH_QUALITY_COLUMN_LABELS.pushText,
    headerTooltip: 'Текст push-сообщения из исходного файла.',
    ...PUSH_QUALITY_CONTENT_COLUMN_PRESETS.pushText,
    sortable: true,
    visible: true,
    order: 2,
    sortValue: item => item.content?.description ?? null,
    render: item => (
      <span
        className={styles.sourceCellText}
        title={`Открыть результат проверки «${item.evaluatorName}»`}
      >
        <a
          className={styles.sourceRowCellLink}
          href={rowAnalysisHref(runId, item)}
        >
          {sourceValue(item.content?.description)}
        </a>
      </span>
    ),
  },
  {
    key: 'evaluatorName',
    label: PUSH_QUALITY_COLUMN_LABELS.evaluatorName,
    headerTooltip: 'Название проверки из каталога.',
    width: PUSH_QUALITY_EVALUATOR_COLUMN_WIDTHS.name,
    stretch: false,
    sortable: true,
    visible: true,
    order: 8,
    sortValue: item => item.evaluatorName,
    render: item => (
      <a
        className={`${styles.sourceCellText} ${styles.sourceRowCellLink}`}
        href={rowAnalysisHref(runId, item)}
        title={`Открыть результат проверки «${item.evaluatorName}»`}
      >
        {item.evaluatorName}
      </a>
    ),
  },
  {
    key: 'evaluatorDescription',
    label: PUSH_QUALITY_COLUMN_LABELS.evaluatorDescription,
    headerTooltip: 'Описание того, что проверяет evaluator.',
    width: groupingMode === 'none'
      ? DEFAULT_EVALUATOR_DESCRIPTION_COLUMN_WIDTH
      : GROUPED_EVALUATOR_DESCRIPTION_COLUMN_WIDTH,
    stretch: true,
    sortable: true,
    visible: true,
    order: 12,
    sortValue: item => item.evaluatorDescription,
    render: item => (
      <span
        className={styles.evaluatorSummaryDescription}
        title={item.evaluatorDescription ?? ''}
      >
        {sourceValue(item.evaluatorDescription)}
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
    sortValue: item => statusLabel(item.status),
    render: item => (
      <span>
        <TableStatusBadge
          tone={statusTone(item.status)}
          data-status={item.status}
          title={statusLabel(item.status)}
        >
          {statusLabel(item.status)}
        </TableStatusBadge>
        {item.latestRerun && (
          <span
            role="status"
            data-latest-rerun-status={item.latestRerun.status}
            style={{ display: 'block' }}
          >
            <small
              aria-label={`Повторная проверка: ${pushEvaluatorRerunProgressLabel(item.latestRerun)}`}
            >
              Повторная проверка: {pushEvaluatorRerunProgressLabel(item.latestRerun)}
            </small>
            <span
              className={styles.evaluatorSummaryDescription}
              title={latestRerunResultText(item) ?? ''}
            >
              Результат повтора: {latestRerunResultText(item)}
            </span>
          </span>
        )}
      </span>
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
    render: item => <PushScoreBadge value={item.score} fallback="—" />,
  },
  {
    key: 'id',
    label: 'Пользователь',
    headerTooltip: 'Идентификатор пользователя, для которого предназначено сообщение.',
    width: 'minmax(140px, max-content)',
    sortable: true,
    visible: false,
    order: 7,
    sortValue: item => item.id,
    render: item => (
      <span className={styles.sourceCellText} title={item.id ?? ''}>
        {sourceValue(item.id)}
      </span>
    ),
  },
  {
    key: 'familyCode',
    label: 'Группа',
    headerTooltip: 'Группа, к которой относится проверка.',
    width: 'minmax(160px, max-content)',
    sortable: true,
    visible: false,
    order: 9,
    sortValue: item => pushEvaluatorGroupLabelForFamily(item.familyCode),
    render: item => pushEvaluatorGroupLabelForFamily(item.familyCode),
  },
  {
    key: 'reason',
    label: PUSH_QUALITY_COLUMN_LABELS.scoreRationale,
    headerTooltip: 'Обоснование оценки, возвращённое проверкой.',
    width: '260px',
    stretch: true,
    sortable: true,
    visible: true,
    order: 10,
    sortValue: item => item.reason,
    render: item => (
      <span
        className={styles.evaluatorSummaryDescription}
        title={item.reason ?? ''}
      >
        {sourceValue(item.reason)}
      </span>
    ),
  },
  {
    key: 'evaluatorCode',
    label: 'Код проверки',
    headerTooltip: 'Стабильный код проверки.',
    width: 'minmax(196px, max-content)',
    sortable: true,
    visible: false,
    order: 11,
    sortValue: item => item.evaluatorCode,
    render: item => <code>{item.evaluatorCode}</code>,
  },
  ];
  return definitions.map((column, order) => ({
    ...column,
    stretch: column.stretch ?? false,
    order,
  }));
};

export const PushAllEvaluatorResultsTable: React.FC<Props> = ({
  runId,
  live,
  sectionId,
  filterState,
  onFilterStateChange,
  filterErrors = [],
}) => {
  const [page, setPage] = useState(0);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE);
  const [searchQuery, setSearchQuery] = useState('');
  const evaluatorFilters = filterState.evaluatorCodes;
  const excludeSelectedEvaluators = filterState.evaluatorMode === 'exclude';
  const statusFilters = filterState.statuses;
  const minimumScore = filterState.minimumScore == null
    ? '' : String(filterState.minimumScore);
  const maximumScore = filterState.maximumScore == null
    ? '' : String(filterState.maximumScore);
  const [filterVisibility, setFilterVisibility] = useState(
    DEFAULT_FILTER_VISIBILITY,
  );
  const [groupingMode, setGroupingMode] = useState<GroupingMode>(
    initialGroupingMode,
  );
  const [sortStates, setSortStates] = useState<SortState[]>(() => [{
    field: initialGroupingMode() === 'none' ? 'rowNumber' : 'score',
    desc: false,
  }]);
  const hasCustomizedSortRef = useRef(false);
  const sortState = sortStates[0] ?? { field: '', desc: false };
  const sortStateSignature = sortStates
    .map(state => `${state.field}:${state.desc ? 'desc' : 'asc'}`)
    .join('|');
  const deferredSearchQuery = useDeferredValue(searchQuery.trim());
  const filters = useMemo<PushAllEvaluatorRowsFilters>(() => ({
    ...(deferredSearchQuery ? { query: deferredSearchQuery } : {}),
    ...(evaluatorFilters.length > 0
      ? excludeSelectedEvaluators
        ? { excludedEvaluatorCodes: evaluatorFilters }
        : { evaluatorCodes: evaluatorFilters }
      : {}),
    ...(statusFilters.length > 0
      ? { statuses: statusFilters }
      : {}),
    ...(minimumScore ? { minimumScore } : {}),
    ...(maximumScore ? { maximumScore } : {}),
  }), [
    deferredSearchQuery,
    evaluatorFilters,
    excludeSelectedEvaluators,
    maximumScore,
    minimumScore,
    statusFilters,
  ]);
  const fitFilteredRows = Boolean(deferredSearchQuery)
    || evaluatorFilters.length > 0
    || statusFilters.length > 0
    || minimumScore !== ''
    || maximumScore !== '';
  const queryPageSize = fitFilteredRows
    ? PUSH_QUALITY_PAGE_LIMITS.rows.max
    : pageSize;
  const apiSortOrders = useMemo<PushAllEvaluatorRowsSortOrder[]>(() => {
    return buildApiSortOrders(sortStates, groupingMode);
  }, [groupingMode, sortStates]);
  const apiSortField = apiSortOrders[0]?.field ?? 'ROW_NUMBER';
  const apiSortDescending = apiSortOrders[0]?.descending ?? false;
  const apiSortOrderSignature = apiSortOrders.map(order => (
    `${order.field}:${order.descending ? 'desc' : 'asc'}`
  ));
  useEffect(() => setPage(0), [filters]);
  useEffect(() => {
    try {
      window.localStorage.setItem(
        GROUPING_STORAGE_KEY,
        groupingMode,
      );
    } catch {
      // Storage can be unavailable in restricted browser contexts.
    }
  }, [groupingMode]);
  useEffect(() => {
    setSelectedIds(new Set());
  }, [
    deferredSearchQuery,
    evaluatorFilters,
    excludeSelectedEvaluators,
    maximumScore,
    minimumScore,
    page,
    pageSize,
    sortStateSignature,
    statusFilters,
  ]);

  const query = useQuery({
    queryKey: pushQualityKeys.allEvaluatorRows(
      runId,
      filters,
      page,
      queryPageSize,
      apiSortField,
      apiSortDescending,
      apiSortOrderSignature,
    ),
    queryFn: () => getPushAllEvaluatorRows(
      runId,
      filters,
      page,
      queryPageSize,
      apiSortOrders,
    ),
    enabled: filterErrors.length === 0,
    refetchInterval: live && !apiSortOrders.some(order => (
      SOURCE_CONTENT_SORT_FIELDS.has(order.field)
    ))
      ? 2_000
      : false,
    refetchIntervalInBackground: true,
    ...pushIdentityQuery,
    placeholderData: previousData => previousData,
  });
  const statusFilterOptions = useMemo(() => {
    const countsByStatus = new Map(
      query.data?.statusCounts.map(item => [item.status, item.count]) ?? [],
    );
    return STATUS_FILTER_OPTIONS.map(option => ({
      ...option,
      count: query.data ? countsByStatus.get(option.value) ?? 0 : undefined,
    }));
  }, [query.data?.statusCounts]);
  const displayPageSize = fitFilteredRows
    ? Math.max(1, Math.min(
      query.data?.totalItems ?? query.data?.items.length ?? 0,
      PUSH_QUALITY_PAGE_LIMITS.rows.max,
    ))
    : pageSize;
  const summaryQuery = useQuery({
    queryKey: pushQualityKeys.evaluatorResultsSummary(runId),
    queryFn: () => getPushEvaluatorResultsSummary(runId),
    ...pushIdentityQuery,
  });
  const tableColumns = useMemo(
    () => columns(runId, groupingMode),
    [groupingMode, runId],
  );
  const { getRerunActionItems } = usePushEvaluatorRerunAction(runId);
  const getRowActionItems = useCallback((
    item: PushAllEvaluatorRow,
  ) => [
    {
      key: 'open',
      label: 'Открыть строку',
      icon: <ExternalLink />,
      onClick: () => window.open(rowAnalysisHref(runId, item), '_blank', 'noopener,noreferrer'),
    },
    { key: 'row-command-divider', label: '-', type: 'divider' as const },
    ...getRerunActionItems(item.evaluatorCode),
  ], [
    runId,
    getRerunActionItems,
  ]);
  const evaluatorOptions = useMemo(() => (
    (summaryQuery.data?.items ?? []).map(item => ({
      value: item.evaluatorCode,
      label: item.evaluatorName,
      count: item.observedRows,
      countTone: 'info' as const,
    }))
  ), [summaryQuery.data?.items]);
  const scoreRangeActive = Boolean(
    (minimumScore !== '' && Number(minimumScore) !== MINIMUM_SCORE)
    || (maximumScore !== '' && Number(maximumScore) !== MAXIMUM_SCORE),
  );
  const scoreCountQuery = useQuery({
    queryKey: [
      'push-quality-all-evaluator-score-filter-count',
      runId,
      minimumScore,
      maximumScore,
    ],
    queryFn: () => getPushAllEvaluatorRowsFilterCount(runId, {
      ...(minimumScore ? { minimumScore } : {}),
      ...(maximumScore ? { maximumScore } : {}),
    }),
    enabled: scoreRangeActive && filterErrors.length === 0,
    refetchInterval: live ? 2_000 : false,
    refetchIntervalInBackground: true,
    ...pushIdentityQuery,
  });
  const statusBadgeCount = statusFilterOptions
    .filter(option => statusFilters.includes(option.value))
    .reduce((total, option) => total + (option.count ?? 0), 0);
  const evaluatorBadgeCount = evaluatorOptions
    .filter(option => evaluatorFilters.includes(option.value))
    .reduce((total, option) => total + (option.count ?? 0), 0);
  const scoreBadgeCount = scoreCountQuery.data ?? 0;
  const activeFilterCount = Number(statusFilters.length > 0)
    + Number(scoreRangeActive)
    + Number(evaluatorFilters.length > 0);
  const clearAllFilters = () => {
    onFilterStateChange({
      statuses: [],
      evaluatorCodes: [],
      evaluatorMode: 'include',
      minimumScore: null,
      maximumScore: null,
    });
    setPage(0);
  };
  const clearScoreRange = () => {
    onFilterStateChange({
      ...filterState,
      minimumScore: null,
      maximumScore: null,
    });
    setPage(0);
  };
  const handleFilterVisibilityChange = (
    key: string,
    visible: boolean,
  ) => {
    if (!isResultsFilterKey(key)) return;
    setFilterVisibility(current => ({ ...current, [key]: visible }));
    if (!visible) {
      if (key === 'status') {
        onFilterStateChange({ ...filterState, statuses: [] });
      }
      if (key === 'score') {
        onFilterStateChange({
          ...filterState,
          minimumScore: null,
          maximumScore: null,
        });
      }
      if (key === 'evaluator') {
        onFilterStateChange({
          ...filterState,
          evaluatorCodes: [],
          evaluatorMode: 'include',
        });
      }
    }
    setPage(0);
  };
  const handleSort = (field: string) => {
    if (!SORT_FIELD_BY_COLUMN[field]) return;
    hasCustomizedSortRef.current = true;
    setSortStates(current => [{
      field,
      desc: current[0]?.field === field ? !current[0].desc : false,
    }]);
  };
  const handleGroupingModeChange = (nextMode: GroupingMode) => {
    setGroupingMode(nextMode);
    setPage(0);
    if (nextMode === 'none' || hasCustomizedSortRef.current) return;
    setSortStates(current => [{
      field: 'score',
      desc: current[0]?.desc ?? false,
    }]);
  };

  const filtersToolbar = (
    <>
      <TableFilterVisibilityControl
        tooltip={activeFilterCount > 0
          ? `Фильтры всех результатов: ${activeFilterCount}`
          : 'Фильтры всех результатов'}
        activeCount={activeFilterCount}
        onClearFilters={clearAllFilters}
        popoverLabel="Отображаемые фильтры"
        options={[
          {
            key: 'status',
            label: 'Статус',
            visible: filterVisibility.status,
          },
          {
            key: 'score',
            label: 'Оценка',
            visible: filterVisibility.score,
          },
          {
            key: 'evaluator',
            label: 'Проверка',
            visible: filterVisibility.evaluator,
          },
        ]}
        onChange={handleFilterVisibilityChange}
      />
      {filterErrors.length > 0 && activeFilterCount === 0 && (
        <TableToolbarButton
          type="button"
          aria-label="Сбросить фильтры"
          tooltip="Сбросить некорректные фильтры URL"
          iconOnly={false}
          onClick={clearAllFilters}
        >
          Сбросить фильтры
        </TableToolbarButton>
      )}
      {filterVisibility.status && (
        <TableOptionFilterControl
          label="Статус"
          multiple
          values={statusFilters}
          options={statusFilterOptions}
          badgeCount={statusBadgeCount}
          onValuesChange={(nextStatuses) => {
            onFilterStateChange({
              ...filterState,
              statuses: nextStatuses as PushAllEvaluatorRow['status'][],
            });
            setPage(0);
          }}
          ariaLabel="Фильтр по статусу"
          popoverLabel="Выбор статуса"
          allOptionsLabel="Все статусы"
        />
      )}
      {filterVisibility.score && (
        <TableNumberRangeFilterControl
          label="Оценка"
          minimum={MINIMUM_SCORE}
          maximum={MAXIMUM_SCORE}
          step={0.1}
          minimumValue={minimumScore}
          maximumValue={maximumScore}
          badgeCount={scoreBadgeCount}
          onApply={(nextMinimum, nextMaximum) => {
            onFilterStateChange({
              ...filterState,
              minimumScore: nextMinimum === '' ? null : Number(nextMinimum),
              maximumScore: nextMaximum === '' ? null : Number(nextMaximum),
            });
            setPage(0);
          }}
          onClear={clearScoreRange}
          ariaLabel="Фильтр по оценке"
          popoverLabel="Интервал оценки"
          title="Оценка"
          sliderAriaLabel="Ползунок интервала оценки"
          minimumSliderAriaLabel="Нижняя граница оценки"
          maximumSliderAriaLabel="Верхняя граница оценки"
          minimumInputAriaLabel="Оценка от"
          maximumInputAriaLabel="Оценка до"
          valueUnit="баллов"
          allValuesLabel="Все оценки"
        />
      )}
      {filterVisibility.evaluator && (
        <TableOptionFilterControl
          label="Проверка"
          multiple
          values={evaluatorFilters}
          options={evaluatorOptions}
          badgeCount={evaluatorBadgeCount}
          selectionMode={excludeSelectedEvaluators ? 'exclude' : 'include'}
          onSelectionModeChange={(mode) => {
            onFilterStateChange({ ...filterState, evaluatorMode: mode });
            setPage(0);
          }}
          selectionModeLabel="Исключать выбранные проверки"
          onValuesChange={(nextEvaluators) => {
            onFilterStateChange({
              ...filterState,
              evaluatorCodes: nextEvaluators,
            });
            setPage(0);
          }}
          ariaLabel="Фильтр по проверке"
          popoverLabel="Выбор проверки"
          allOptionsLabel="Все проверки"
        />
      )}
    </>
  );

  return (
    <section
      id={sectionId}
      className={`${styles.card} ${styles.sourceRowsCard} table-section-shell`}
      data-table-section="true"
      aria-labelledby="push-all-evaluator-results-title"
      aria-busy={query.isFetching}
    >
      <div
        className={`${styles.sectionHeading} table-section-heading`}
        data-table-section-heading="true"
      >
        <h2
          id="push-all-evaluator-results-title"
          data-table-section-title="true"
        >
          Все проверки по строкам
        </h2>
        {query.data && (
          <TablePagination
            className="table-section-heading-pagination"
            currentPage={query.data.page + 1}
            totalPages={Math.max(query.data.totalPages, 1)}
            pageSize={displayPageSize}
            pageSizeOptions={PAGE_SIZE_OPTIONS}
            showPageSizeSelector={!fitFilteredRows}
            showSummaryLabel={false}
            variant="numbered"
            placement="header"
            selectedRowCount={selectedIds.size}
            currentPageRowCount={query.data.items.length}
            totalRowCount={query.data.totalItems}
            onPageChange={nextPage => setPage(nextPage - 1)}
            onPageSizeChange={(nextPageSize) => {
              setPageSize(nextPageSize);
              setPage(0);
            }}
          />
        )}
      </div>

      {query.isLoading && (
        <PushSpinner size="small" label="Загрузка всех результатов проверок" />
      )}
      {query.isError && (
        <PushFeedbackBanner intent={query.data ? 'warning' : 'error'}>
          <PushFeedbackBody>
            {query.data
              ? PUSH_STALE_DATA_MESSAGE
              : pushErrorText(
                  query.error,
                  'Не удалось загрузить все результаты проверок',
                )}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {filterErrors.length > 0 && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>
            Некорректные фильтры URL. Сбросьте фильтры этой таблицы.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}
      {(!query.data || filterErrors.length > 0) && (
        <DataTableToolbar visible layout="table" filtering={filtersToolbar} />
      )}
      {query.data && filterErrors.length === 0 && (
        <PushDataTable<PushAllEvaluatorRow>
          framed
          columnSettingsIconOnly
          className={fitFilteredRows ? styles.autoFitFilteredRowsTable : undefined}
          stablePaginationHeight
          stablePageSize={displayPageSize}
          tableId="push-quality-all-evaluator-results-v3"
          columnOrderRevision={2}
          columnVisibilityRevision={1}
          ariaLabel="Все проверки по всем строкам файла"
          data={query.data.items}
          defaultColumns={tableColumns}
          temporarilyHiddenColumnKeys={groupingMode === 'row'
            ? ROW_GROUP_HIDDEN_COLUMN_KEYS
            : groupingMode === 'evaluator'
              ? EVALUATOR_GROUP_HIDDEN_COLUMN_KEYS
              : undefined}
          getItemId={item => `${item.rowId}:${item.evaluatorCode}`}
          getAdditionalContextMenuItems={getRowActionItems}
          selectedIds={selectedIds}
          onSelectIds={setSelectedIds}
          onSort={handleSort}
          pagination={false}
          sortState={sortState}
          sortStates={sortStates}
          grouping={{
            enabled: groupingMode !== 'none',
            getGroupKey: item => groupingMode === 'row'
              ? item.rowId
              : item.evaluatorCode,
            getGroupSortValue: (_groupKey, groupItems, field) => {
              const firstItem = groupItems[0];
              if (!firstItem) return null;
              if (field === 'score') {
                return groupingMode === 'row'
                  ? firstItem.rowScore
                  : firstItem.evaluatorGroupAverageScore;
              }
              const groupSortFields = groupingMode === 'row'
                ? ROW_GROUP_PRESERVING_SORT_FIELD_BY_COLUMN
                : EVALUATOR_GROUP_PRESERVING_SORT_FIELD_BY_COLUMN;
              if (!groupSortFields[field]) return undefined;
              const column = tableColumns.find(item => item.key === field);
              const value = column?.sortValue?.(firstItem);
              return value == null
                || typeof value === 'string'
                || typeof value === 'number'
                ? value
                : undefined;
            },
            renderGroupHeader: (groupKey, groupItems) => {
              const firstItem = groupItems[0];
              const groupLabel = groupingMode === 'row'
                ? `Строка ${firstItem?.rowNumber ?? '—'} · ${
                  sourceValue(firstItem?.content?.title)
                } · ${sourceValue(firstItem?.content?.description)}`
                : firstItem?.evaluatorName ?? groupKey;
              const groupCount = groupingMode === 'row'
                ? firstItem?.rowGroupCount
                : firstItem?.evaluatorGroupCount;
              const groupScore = groupingMode === 'row'
                ? firstItem?.rowScore
                : firstItem?.evaluatorGroupAverageScore;
              const effectiveGroupCount = Number.isFinite(groupCount)
                && Number(groupCount) > 0
                ? Number(groupCount)
                : groupItems.length;
              const formattedGroupScore = groupScore == null
                ? '—'
                : groupScoreFormat.format(groupScore);
              const countLabel = groupingMode === 'row'
                ? 'Проверок'
                : 'Строк';
              const scoreLabel = groupingMode === 'row'
                ? 'Оценка строки'
                : 'Средний балл группы';
              return (
                <span className={styles.evaluatorSummaryGroupHeader}>
                  <span title={groupLabel}>{groupLabel}</span>
                  <span className={styles.evaluatorSummaryGroupMetrics}>
                    <strong
                      className={styles.evaluatorSummaryGroupMetric}
                      data-count-positive={effectiveGroupCount > 0 || undefined}
                      aria-label={`${countLabel}: ${effectiveGroupCount}`}
                      title={`${countLabel}: ${effectiveGroupCount}`}
                    >
                      {effectiveGroupCount}
                    </strong>
                    <strong
                      className={styles.evaluatorSummaryGroupMetric}
                      data-average-score="true"
                      aria-label={`${scoreLabel}: ${formattedGroupScore}`}
                      title={`${scoreLabel}: ${formattedGroupScore}`}
                    >
                      {formattedGroupScore}
                    </strong>
                  </span>
                </span>
              );
            },
          }}
          toolbar={{
            layout: 'table',
            filtering: filtersToolbar,
            grouping: [
              {
                enabled: groupingMode === 'evaluator',
                onChange: enabled => handleGroupingModeChange(
                  enabled ? 'evaluator' : 'none',
                ),
                iconOnly: true,
                icon: 'tree',
                label: 'Группировка по проверке',
                enableTooltip: 'Включить группировку по проверке',
                disableTooltip: 'Отключить группировку по проверке',
              },
              {
                enabled: groupingMode === 'row',
                onChange: enabled => handleGroupingModeChange(
                  enabled ? 'row' : 'none',
                ),
                iconOnly: true,
                icon: 'rows',
                label: 'Группировка по строкам',
                enableTooltip: 'Включить группировку по строкам',
                disableTooltip: 'Отключить группировку по строкам',
              },
            ],
            left: (
              <SearchInput
                className={styles.sourceRowsSearch}
                aria-label="Поиск по всем результатам проверок"
                placeholder="Строка, проверка, статус, причина..."
                value={searchQuery}
                onChange={setSearchQuery}
              />
            ),
            right: (
              <TableToolbarButton
                type="button"
                icon={<RefreshCw />}
                tooltip="Обновить"
                aria-label="Обновить все результаты проверок"
                aria-busy={query.isFetching}
                disabled={query.isFetching}
                onClick={() => query.refetch()}
              />
            ),
          }}
          emptyMessage={deferredSearchQuery
            || activeFilterCount > 0
            ? 'Результаты по заданным условиям не найдены'
            : 'Результаты проверок пока отсутствуют'}
        />
      )}
    </section>
  );
};
