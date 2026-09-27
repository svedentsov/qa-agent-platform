import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  History,
  LogIn,
  LogOut,
  RefreshCw,
  Trash2,
} from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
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
import {
  formatCompactTableNumber,
  formatCompactTableUsd,
  formatDateTimeFull,
} from '../../utils/formatters';
import type {
  ColumnDef,
  SortState,
} from '../../components/table';
import type {
  PushEvaluationHistoryItem,
  PushProjectOption,
} from './types';
import { pushMachineValueLabel } from './pushQualityLabels';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { PushScoreBadge } from './PushScoreBadge';
import {
  formatPushClockDuration,
  formatPushDuration,
  formatPushScoreBadge,
} from './pushQualityFormatting';
import styles from './PushQualityPage.module.css';
import { usePushEvaluationHistoryCommands } from './pushEvaluationHistoryCommands';
import {
  formatHistoryAverageCheckDuration,
  formatHistoryChecksPerSecond,
  formatHistoryDirectionalDuration,
  formatHistoryTokensPerSecond,
  historyAverageCheckDurationMillis,
  historyCheckProgressPercent,
  historyExecutionEstimate,
  type HistoryExecutionBaseline,
} from './pushEvaluationHistoryTelemetry';
import type { PushEvaluationHistoryResources } from './usePushEvaluationHistoryResources';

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
const sourceFileType = (filename: string | null | undefined): 'CSV' | 'XLSX' => (
  filename?.trim().toLowerCase().endsWith('.xlsx') ? 'XLSX' : 'CSV'
);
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

const historyTitle = (item: PushEvaluationHistoryItem): string => {
  const auditName = item.auditName?.trim();
  if (auditName) return auditName;
  const filename = item.sourceFilename?.trim();
  if (filename) return filename;
  if (item.sourceSha256) return `${item.sourceSha256.slice(0, 12)}…`;
  return `Аудит ${shortRunId(item.runId)}`;
};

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
  resources: PushEvaluationHistoryResources;
};

export const PushEvaluationHistoryTable: React.FC<Props> = ({
  projectId,
  allProjects = false,
  projects = [],
  projectsLoading = false,
  onOpen,
  onOpenScore,
  resources,
}) => {
  const {
    page,
    setPage,
    pageSize,
    setPageSize,
    historyEnabled,
    historyQuery,
    history,
    tokenCostsQuery,
    activeHistoryRunsById,
  } = resources;
  const [searchQuery, setSearchQuery] = useState('');
  const [showFilters, setShowFilters] = useState(false);
  const [statusFilter, setStatusFilter] = useState<string | null>(null);
  const [verdictFilter, setVerdictFilter] = useState<string | null>(null);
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
  const currentProjectName = useMemo(
    () => projects.find(project => project.id === projectId)?.name,
    [projectId, projects],
  );

  useEffect(() => {
    setSearchQuery('');
    setStatusFilter(null);
    setVerdictFilter(null);
    setSortState(createDefaultHistorySortState());
  }, [allProjects, projectId]);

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
        item.sourceSha256 ?? '',
        item.sourceFilename ?? '',
        sourceFileType(item.sourceFilename),
        statusLabel(item.status),
        activeHistoryRunsById.get(item.runId)?.job?.status === 'PAUSED'
          ? 'На паузе'
          : '',
        historyVerdictLabel(item.verdict),
        verdictLabel(item.verdict),
        historyRunTypeLabel(item.runType),
        pushMachineValueLabel(item.runType),
        historyTitle(item),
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
                title={item.sourceFilename?.trim() || (item.sourceSha256
                  ? `SHA-256: ${item.sourceSha256}`
                  : `Исходный файл недоступен. ID аудита: ${item.runId}`)}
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
                <span className={styles.historyCellText}>
                  {historyTitle(item)}
                </span>
                {item.auditName?.trim()
                  && item.sourceFilename?.trim()
                  && item.auditName.trim() !== item.sourceFilename.trim() && (
                  <span
                    className={styles.historySourceFilename}
                    title="Имя исходного файла"
                  >
                    {item.sourceFilename.trim()}
                  </span>
                )}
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
  const {
    downloadRunId,
    downloadError,
    deleteRunId,
    deleteError,
    bulkDeletePending,
    bulkDeleteError,
    rescoreRunId,
    rescoreError,
    handleBulkDelete,
    getHistoryActionItems,
  } = usePushEvaluationHistoryCommands({
    projectId,
    allProjects,
    onOpen,
    history,
    page,
    pageSize,
    setPage,
    selectedHistoryItems,
    setSelectedIds,
  });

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
                onClick={() => void handleBulkDelete(selectedHistoryItems)}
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
              footerPlacement="outside"
              footer={(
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
              )}
              className={`data-table-frame ${styles.historyTableFrame}`}
            />
          )}
        </>
      )}
    </section>
  );
};
