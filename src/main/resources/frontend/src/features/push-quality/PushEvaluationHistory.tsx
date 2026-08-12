import {
  Button,
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import {
  ArrowClockwise20Regular,
  ArrowDownload20Regular,
  Delete20Regular,
  History20Regular,
  Open20Regular,
} from '@fluentui/react-icons';
import { useQuery, useQueryClient } from '@tanstack/react-query';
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
  TableToolbarButton,
} from '../../components/table-toolbar';
import tooltipStyles from '../../components/shared/tooltip.module.css';
import { Tooltip } from '../../components/Tooltip';
import {
  CHECKBOX_COLUMN_WIDTH,
  DataTable,
  TableColumnSettings,
  TablePagination,
  TokensCell,
  useTableSelection,
  useTableSettings,
} from '../../components/table';
import type { ContextMenuItem } from '../../components/menu';
import { confirmAction } from '@/components/confirmation/confirmAction';
import type {
  ColumnDef,
  SortState,
} from '../../components/table';
import {
  deletePushEvaluation,
  downloadPushSourceCsv,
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
import {
  formatPushClockDuration,
  formatPushDateTime,
} from './pushQualityFormatting';
import {
  invalidatePushQualityMutation,
  pushIdentityQuery,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import styles from './PushQualityPage.module.css';

const MAX_PAGE_SIZE = PUSH_QUALITY_PAGE_LIMITS.history.max;
const DEFAULT_PAGE_SIZE = MAX_PAGE_SIZE;
const PAGE_SIZE_OPTIONS = [...PUSH_QUALITY_PAGE_LIMITS.history.options];
const HISTORY_TABLE_ID = 'push-quality-history';
const HISTORY_COLUMN_ORDER_REVISION = 1;
const SOURCE_FILE_TYPE = 'CSV';
const RESCORE_ELIGIBLE_STATUSES = new Set([
  'FAILED',
  'COMPLETED',
  'CANCELLED',
]);
const TERMINAL_DURATION_STATUSES = new Set([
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

const HISTORY_DEFAULT_COLUMNS: ColumnDef<PushEvaluationHistoryItem>[] = [
  {
    key: 'sourceSha256',
    label: 'Файл',
    width: 'minmax(280px, 1.8fr)',
    sortable: true,
    visible: true,
    order: 0,
  },
  {
    key: 'sourceFileType',
    label: 'Тип',
    width: '64px',
    sortable: false,
    visible: false,
    order: 1,
    renderHeader: historyHeaderTooltip('Формат загруженного исходного файла.'),
  },
  {
    key: 'runType',
    label: 'Тип проверки',
    width: '160px',
    sortable: true,
    visible: true,
    order: 2,
    renderHeader: historyHeaderTooltip(
      'Сценарий и глубина проверки, применённые к файлу.',
    ),
  },
  {
    key: 'runId',
    label: 'ID запуска',
    width: '120px',
    sortable: true,
    visible: true,
    order: 11,
  },
  {
    key: 'createdAt',
    label: 'Создано',
    width: '132px',
    sortable: true,
    visible: true,
    order: 9,
    renderHeader: historyHeaderTooltip('Дата и время создания аудита.'),
  },
  {
    key: 'updatedAt',
    label: 'Обновлено',
    width: '132px',
    sortable: true,
    visible: true,
    order: 10,
    renderHeader: historyHeaderTooltip(
      'Дата и время последнего обновления аудита.',
    ),
  },
  {
    key: 'status',
    label: 'Статус',
    width: '160px',
    sortable: true,
    visible: true,
    order: 3,
    renderHeader: historyHeaderTooltip('Текущий этап выполнения аудита.'),
  },
  {
    key: 'verdict',
    label: 'Итог',
    width: '160px',
    sortable: true,
    visible: true,
    order: 4,
    renderHeader: historyHeaderTooltip(
      'Итоговое решение по результатам проверки.',
    ),
  },
  {
    key: 'totalRows',
    label: 'Строки',
    width: '64px',
    sortable: true,
    visible: true,
    order: 8,
    align: 'right',
  },
  {
    key: 'totalTokens',
    label: 'Токены',
    width: '72px',
    sortable: true,
    visible: true,
    order: 6,
    align: 'right',
  },
  {
    key: 'durationMillis',
    label: 'Время',
    width: '88px',
    sortable: true,
    visible: true,
    order: 7,
    align: 'right',
  },
  {
    key: 'totalScore',
    label: 'Оценка',
    width: '88px',
    sortable: true,
    visible: true,
    order: 5,
    align: 'right',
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

const HISTORY_PROJECT_COLUMN: ColumnDef<PushEvaluationHistoryItem> = {
  key: 'projectName',
  label: 'Проект',
  width: 'minmax(176px, 1fr)',
  sortable: true,
  visible: true,
  order: 1,
  renderHeader: historyHeaderTooltip(
    'Проект, в котором был загружен и обработан файл.',
  ),
};

const HISTORY_ALL_PROJECTS_COLUMNS: ColumnDef<PushEvaluationHistoryItem>[] = [
  HISTORY_DEFAULT_COLUMNS[0],
  HISTORY_PROJECT_COLUMN,
  ...HISTORY_DEFAULT_COLUMNS.slice(1).map(column => ({
    ...column,
    order: column.order + 1,
  })),
];

const statusLabel = (status: string): string => ({
  UPLOADED: 'Ожидает запуска',
  VALIDATING: 'Проверка структуры',
  EVALUATING: 'Проверка контента',
  DETERMINISTIC_RUNNING: 'Детерминированные правила',
  SEMANTIC_RUNNING: 'Смысловая проверка',
  AGGREGATING: 'Подведение итогов',
  COMPLETED: 'Завершено',
  PARTIAL: 'Завершено частично',
  FAILED: 'Ошибка',
  CANCELLED: 'Отменено',
}[status] ?? pushMachineValueLabel(status));

const verdictLabel = (verdict: string | null): string => ({
  PASS: 'Можно отправлять',
  REVIEW: 'Нужна проверка',
  WARN: 'Есть замечания',
  BLOCK: 'Отправка заблокирована',
}[verdict ?? ''] ?? (verdict ?? 'Ещё нет итога'));

const historyTitle = (item: PushEvaluationHistoryItem): string => (
  item.sourceFilename?.trim() || `${item.sourceSha256.slice(0, 12)}…`
);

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
  const [rescoreRunId, setRescoreRunId] = useState<string | null>(null);
  const [rescoreError, setRescoreError] = useState<string | null>(null);
  const rescoreIdempotencyKeys = useRef(new Map<string, string>());
  const [sortState, setSortState] = useState<SortState>({
    field: '',
    desc: true,
  });
  const {
    columns: configurableColumns,
    isLoaded: areColumnSettingsLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<PushEvaluationHistoryItem>(
    allProjects ? `${HISTORY_TABLE_ID}-all-projects` : HISTORY_TABLE_ID,
    allProjects ? HISTORY_ALL_PROJECTS_COLUMNS : HISTORY_DEFAULT_COLUMNS,
    { columnOrderRevision: HISTORY_COLUMN_ORDER_REVISION },
  );
  const queryClient = useQueryClient();
  useEffect(() => {
    setPage(0);
    setSearchQuery('');
    setStatusFilter(null);
    setVerdictFilter(null);
    setDeleteError(null);
    setRescoreError(null);
    setSortState({ field: '', desc: true });
  }, [allProjects, projectId]);

  const projectSignature = useMemo(
    () => [...projects]
      .sort((left, right) => left.id.localeCompare(right.id))
      .map(project => `${project.id}:${project.name}`)
      .join('|'),
    [projects],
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
  const activeFilters = Number(Boolean(statusFilter))
    + Number(Boolean(verdictFilter));
  const filteredItems = useMemo(() => {
    const query = searchQuery.trim().toLocaleLowerCase('ru-RU');
    return (history?.items ?? []).filter((item) => {
      if (statusFilter && item.status !== statusFilter) return false;
      if (verdictFilter && item.verdict !== verdictFilter) return false;
      if (!query) return true;
      return [
        item.runId,
        item.sourceSha256,
        SOURCE_FILE_TYPE,
        statusLabel(item.status),
        verdictLabel(item.verdict),
        pushMachineValueLabel(item.runType),
        item.sourceFilename ?? '',
        item.projectName ?? '',
      ].some((value) => value.toLocaleLowerCase('ru-RU').includes(query));
    });
  }, [history?.items, searchQuery, statusFilter, verdictFilter]);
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
            render: (item: PushEvaluationHistoryItem) => (
              <span
                className={styles.historyCellText}
                title={item.sourceFilename?.trim() || `SHA-256: ${item.sourceSha256}`}
              >
                {historyTitle(item)}
              </span>
            ),
          };
        case 'sourceFileType':
          return {
            ...column,
            render: () => (
              <HistoryHintTooltip
                title="Тип"
                details={[{ label: 'Формат:', value: SOURCE_FILE_TYPE }]}
              >
                <span className={styles.historyCellText}>
                  {SOURCE_FILE_TYPE.toLowerCase()}
                </span>
              </HistoryHintTooltip>
            ),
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
              const label = pushMachineValueLabel(item.runType);
              return (
                <HistoryHintTooltip
                  title="Тип проверки"
                  details={[
                    { label: 'Значение:', value: label },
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
              <HistoryHintTooltip
                title="Создано"
                details={[{
                  label: 'Дата и время:',
                  value: formatPushDateTime(item.createdAt, 'medium'),
                }]}
              >
                <span className={styles.historyCellText}>
                  {formatPushDateTime(item.createdAt, 'short')}
                </span>
              </HistoryHintTooltip>
            ),
          };
        case 'status':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              const label = statusLabel(item.status);
              return (
                <HistoryHintTooltip
                  title="Статус"
                  details={[
                    { label: 'Значение:', value: label },
                    { label: 'Код:', value: item.status },
                  ]}
                >
                  <span
                    className={styles.historyStatus}
                    data-status={item.status}
                  >
                    {label}
                  </span>
                </HistoryHintTooltip>
              );
            },
          };
        case 'verdict':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              const label = verdictLabel(item.verdict);
              return (
                <HistoryHintTooltip
                  title="Итог"
                  details={[
                    { label: 'Значение:', value: label },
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
                      <span className={tooltipStyles.tooltipLabel}>Оценено:</span>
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
                return <span className={styles.historyNumeric}>—</span>;
              }
              const score = item.totalScore.toLocaleString('ru-RU', {
                maximumFractionDigits: 1,
              });
              return (
                <button
                  type="button"
                  className={styles.historyScoreLink}
                  aria-label={`Открыть расчёт оценки ${score}`}
                  title="Посмотреть, как рассчитана оценка"
                  onClick={(event) => {
                    event.stopPropagation();
                    onOpenScore(item.runId, item.projectId ?? projectId);
                  }}
                >
                  {score}
                </button>
              );
            },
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
                />
              );
            },
          };
        }
        case 'durationMillis':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => {
              const isFinished = TERMINAL_DURATION_STATUSES.has(item.status);
              if (isFinished) {
                const totalSeconds = Math.max(
                  0,
                  Math.round(item.durationMillis / 1_000),
                );
                const hours = Math.floor(totalSeconds / 3_600);
                const minutes = Math.floor((totalSeconds % 3_600) / 60);
                const seconds = totalSeconds % 60;

                return (
                  <Tooltip
                    content={(
                      <div className={tooltipStyles.tooltipSection}>
                        <span className={tooltipStyles.tooltipTitle}>
                          Время выполнения
                        </span>
                        <div className={tooltipStyles.tooltipRow}>
                          <span className={tooltipStyles.tooltipLabel}>Часы:</span>
                          <span className={tooltipStyles.tooltipValue}>{hours}</span>
                        </div>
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
                      </div>
                    )}
                  >
                    <span className={styles.historyNumeric}>
                      {formatPushClockDuration(item.durationMillis)}
                    </span>
                  </Tooltip>
                );
              }

              const text = item.startedAt == null ? '—' : 'В процессе';
              const title = item.startedAt == null
                ? 'Аудит ещё не запущен'
                : 'Итоговое время появится после завершения аудита';
              return (
                <span
                  className={styles.historyCellText}
                  title={title}
                >
                  {text}
                </span>
              );
            },
          };
        case 'updatedAt':
          return {
            ...column,
            render: (item: PushEvaluationHistoryItem) => (
              <HistoryHintTooltip
                title="Обновлено"
                details={[{
                  label: 'Дата и время:',
                  value: formatPushDateTime(item.updatedAt, 'medium'),
                }]}
              >
                <span className={styles.historyCellText}>
                  {formatPushDateTime(item.updatedAt, 'short')}
                </span>
              </HistoryHintTooltip>
            ),
          };
        default:
          return column;
      }
    }),
  ], [
    configurableColumns,
    onOpenScore,
    projectId,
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
    if (item.sourceState !== 'AVAILABLE' || downloadRunId) return;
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
  }, [downloadRunId]);
  const handleDelete = useCallback(async (
    item: PushEvaluationHistoryItem,
  ) => {
    if (deleteRunId) return;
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
    deleteRunId,
    history?.items.length,
    page,
    projectId,
    queryClient,
  ]);
  const handleRescore = useCallback(async (
    item: PushEvaluationHistoryItem,
  ) => {
    if (rescoreRunId || deleteRunId || !canRescore(item)) return;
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
  }, [deleteRunId, onOpen, projectId, queryClient, rescoreRunId]);
  const getHistoryActionItems = useCallback((
    item: PushEvaluationHistoryItem,
  ): ContextMenuItem[] => [
    {
      key: 'download',
      label: 'Скачать исходный CSV',
      icon: downloadRunId === item.runId
        ? <Spinner size="tiny" />
        : <ArrowDownload20Regular />,
      onClick: () => void handleDownload(item),
      disabled: item.sourceState !== 'AVAILABLE'
        || downloadRunId !== null
        || deleteRunId !== null,
    },
    {
      key: 'audit',
      label: 'Аудит',
      icon: <Open20Regular />,
      onClick: () => onOpen(item.runId, item.projectId ?? projectId),
      disabled: deleteRunId !== null || rescoreRunId !== null,
    },
    ...(item.startedAt != null ? [{
      key: 'rescore',
      label: 'Повторный аудит',
      icon: rescoreRunId === item.runId
        ? <Spinner size="tiny" />
        : <ArrowClockwise20Regular />,
      onClick: () => void handleRescore(item),
      disabled: !canRescore(item)
        || deleteRunId !== null
        || rescoreRunId !== null,
    }] : []),
    {
      key: 'divider',
      label: '-',
      type: 'divider',
    },
    {
      key: 'delete',
      label: 'Удалить',
      icon: <Delete20Regular />,
      onClick: () => void handleDelete(item),
      variant: 'danger',
      disabled: deleteRunId !== null || rescoreRunId !== null,
    },
  ], [
    deleteRunId,
    downloadRunId,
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
        left={(
          <>
            <SearchInput
              aria-label="Поиск по аудитам на текущей странице"
              placeholder="Поиск на текущей странице..."
              value={searchQuery}
              onChange={(event) => {
                setPage(0);
                setSearchQuery(event.target.value);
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
        right={(
          <>
            <TableToolbarButton
              type="button"
              icon={historyQuery.isFetching
                ? <Spinner size="tiny" />
                : <ArrowClockwise20Regular />}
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
              <option value="UPLOADED">Ожидает запуска</option>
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
          <History20Regular />
          <span>Выберите проект, чтобы увидеть его проверки.</span>
        </div>
      )}
      {allProjects && projectsLoading && (
        <div className={styles.historyEmpty} data-history-state>
          <Spinner label="Загружаем проекты…" />
        </div>
      )}
      {historyEnabled && historyQuery.isLoading && (
        <div className={styles.historyEmpty} data-history-state>
          <Spinner label={allProjects
            ? 'Собираем проверки по всем проектам…'
            : 'Загружаем историю проверок…'} />
        </div>
      )}
      {allProjects && history?.failedProjectIds
        && history.failedProjectIds.length > 0 && (
        <div className={styles.historyMessage} aria-live="polite">
          <MessageBar intent="warning">
            <MessageBarBody>
              Не удалось получить данные по {history.failedProjectIds.length}
              {' '}из {projects.length} проектов. Остальные файлы показаны.
              {' '}
              <Button
                appearance="transparent"
                size="small"
                disabled={historyQuery.isFetching}
                onClick={() => void historyQuery.refetch()}
              >
                Повторить загрузку
              </Button>
            </MessageBarBody>
          </MessageBar>
        </div>
      )}
      {history?.degradedSources && history.degradedSources.length > 0 && (
        <div className={styles.historyMessage} aria-live="polite">
          <MessageBar intent="warning">
            <MessageBarBody>
              История загружена не полностью: записи аудитов нового формата
              временно недоступны.
              {' '}
              <Button
                appearance="transparent"
                size="small"
                disabled={historyQuery.isFetching}
                onClick={() => void historyQuery.refetch()}
              >
                Повторить загрузку
              </Button>
            </MessageBarBody>
          </MessageBar>
        </div>
      )}
      {historyQuery.isError && (
        <>
          <div className={styles.historyMessage}>
            <MessageBar intent="error">
              <MessageBarBody>
                Не удалось загрузить историю проверок.
                {' '}
                <Button
                  appearance="transparent"
                  size="small"
                  disabled={historyQuery.isFetching}
                  onClick={() => void historyQuery.refetch()}
                >
                  Повторить загрузку
                </Button>
              </MessageBarBody>
            </MessageBar>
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
          <MessageBar intent="error">
            <MessageBarBody>{downloadError}</MessageBarBody>
          </MessageBar>
        </div>
      )}
      {deleteError && (
        <div className={styles.historyMessage}>
          <MessageBar intent="error">
            <MessageBarBody>{deleteError}</MessageBarBody>
          </MessageBar>
        </div>
      )}
      {rescoreError && (
        <div className={styles.historyMessage}>
          <MessageBar intent="error">
            <MessageBarBody>{rescoreError}</MessageBarBody>
          </MessageBar>
        </div>
      )}
      {history && history.items.length === 0 && (
        <div className={styles.historyEmpty} data-history-state>
          <History20Regular />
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
              onRowClick={item => onOpen(
                item.runId,
                item.projectId ?? projectId,
              )}
              selectedIds={selectedIds}
              onSelectRow={selectRow}
              onSelectAll={selectAll}
              onSelectIds={setSelectedIds}
              isAllSelected={isAllSelected}
              isIndeterminate={isIndeterminate}
              getAdditionalContextMenuItems={getHistoryActionItems}
              sortState={sortState}
              onSort={handleSort}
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
            showAllRowsOption={history.totalItems <= MAX_PAGE_SIZE}
            selectedRowCount={selectedIds.size}
            totalRowCount={history.totalItems}
            onPageChange={(nextPage) => setPage(nextPage - 1)}
            onPageSizeChange={(nextPageSize) => {
              setPageSize(nextPageSize);
              setPage(0);
            }}
          />
        </>
      )}
    </section>
  );
};
