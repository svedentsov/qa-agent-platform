import {
  MessageBar,
  MessageBarBody,
  Menu,
  MenuItem,
  MenuList,
  MenuPopover,
  MenuTrigger,
  Spinner,
} from '@fluentui/react-components';
import {
  ArrowClockwise20Regular,
  ArrowDownload20Regular,
  Open20Regular,
} from '@fluentui/react-icons';
import { useQuery } from '@tanstack/react-query';
import { ChevronDownIcon } from 'lucide-react';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
} from 'react';
import {
  type ColumnDef,
  DataTable,
  TableColumnSettings,
  TablePagination,
  useTableSettings,
} from '../../components/table';
import {
  DataTableToolbar,
  FilterButton,
  FilterDropdown,
  SearchInput,
  TableToolbarButton,
} from '../../components/table-toolbar';
import type { ContextMenuItem } from '../../components/menu/molecules';
import { useRouter } from '../../hooks/useRouter';
import {
  downloadPushAnnotatedExport,
  downloadPushDocumentExport,
  getPushDashboardJsonUrl,
  getPushEvaluationRows,
  getPushHumanSummaryUrl,
} from './api';
import { savePushDownload } from './pushQualityDownloads';
import type {
  PushEvaluationRow,
  PushEvaluationRowsResponse,
  PushRowFilters,
} from './types';
import {
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import styles from './PushQualityPage.module.css';

const DEFAULT_PAGE_SIZE = PUSH_QUALITY_PAGE_LIMITS.rows.uiDefault;
const PAGE_SIZE_OPTIONS = [...PUSH_QUALITY_PAGE_LIMITS.rows.options];
const ACTIVE_POLL_INTERVAL_MS = 2_000;
const HIDDEN_POLL_INTERVAL_MS = 15_000;

type Props = {
  runId: string;
  live: boolean;
  sourceState: string;
  expectedTotalChecks?: number;
  snapshotToken?: string;
  filters?: PushRowFilters;
  onFiltersChange?: (filters: PushRowFilters) => void;
};

type SourceRowTableItem = {
  id: string;
  rowNumber: string;
  recipient: string;
  title: string;
  description: string;
  processingStatus: string;
  checks: string;
  tokens: string;
  tokensTitle: string;
  duration: string;
  revision: string;
  systemVerdict: string;
  effectiveVerdict: string;
  qualityScore: string;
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
  scoreAriaLabel: string;
};

const textCell = (
  value: string,
  emphasized = false,
  href?: string,
  ariaLabel?: string,
  title = value,
) => {
  const className = `${styles.sourceCellText} ${
    emphasized ? styles.sourceCellTextStrong : ''
  } ${href ? styles.sourceRowCellLink : ''}`;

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

const SOURCE_ROW_COLUMNS: ColumnDef<SourceRowTableItem>[] = [
  {
    key: 'rowNumber',
    label: '№',
    width: '32px',
    sortable: false,
    visible: true,
    order: 0,
    render: (item) => textCell(item.rowNumber, true),
  },
  {
    key: 'title',
    label: 'Заголовок',
    width: 'minmax(160px, 1.1fr)',
    sortable: true,
    visible: true,
    order: 1,
    render: (item) => textCell(item.title, true, item.detailHref),
  },
  {
    key: 'description',
    label: 'Описание',
    width: 'minmax(220px, 1.7fr)',
    sortable: true,
    visible: true,
    order: 2,
    render: (item) => textCell(item.description),
  },
  {
    key: 'processingStatus',
    label: 'Статус обработки',
    width: '136px',
    sortable: true,
    visible: true,
    order: 3,
    render: (item) => textCell(item.processingStatus),
  },
  {
    key: 'checks',
    label: 'Проверок',
    width: '88px',
    sortable: true,
    visible: true,
    order: 4,
    align: 'right',
    render: (item) => textCell(item.checks, true),
  },
  {
    key: 'effectiveVerdict',
    label: 'Итоговый вердикт',
    width: '144px',
    sortable: true,
    visible: true,
    order: 5,
    render: (item) => textCell(item.effectiveVerdict),
  },
  {
    key: 'qualityScore',
    label: 'Оценка строки',
    width: '112px',
    sortable: true,
    visible: true,
    order: 6,
    align: 'right',
    render: (item) => textCell(
      item.qualityScore,
      true,
      item.detailHref,
      item.scoreAriaLabel,
    ),
  },
  {
    key: 'maxSeverity',
    label: 'Критичность',
    width: '112px',
    sortable: true,
    visible: true,
    order: 7,
    render: (item) => textCell(item.maxSeverity),
  },
  {
    key: 'tokens',
    label: 'Токены',
    width: '96px',
    sortable: true,
    visible: true,
    order: 8,
    align: 'right',
    render: (item) => textCell(
      item.tokens,
      false,
      undefined,
      undefined,
      item.tokensTitle,
    ),
  },
  {
    key: 'duration',
    label: 'Время',
    width: '88px',
    sortable: true,
    visible: true,
    order: 9,
    align: 'right',
    render: (item) => textCell(item.duration),
  },
  {
    key: 'recipient',
    label: 'Получатель',
    width: '96px',
    sortable: true,
    visible: true,
    order: 10,
    render: (item) => textCell(item.recipient),
  },
  {
    key: 'revision',
    label: 'Ревизия',
    width: '72px',
    sortable: true,
    visible: true,
    order: 11,
    align: 'right',
    render: (item) => textCell(item.revision),
  },
  {
    key: 'requiresHumanReview', label: 'Ручная проверка', width: '132px', sortable: true,
    visible: true, order: 12, render: (item) => textCell(item.requiresHumanReview),
  },
  {
    key: 'systemVerdict',
    label: 'Системный вердикт',
    width: '168px',
    sortable: true,
    visible: false,
    order: 13,
    render: (item) => textCell(item.systemVerdict),
  },
  {
    key: 'semanticState',
    label: 'Семантика',
    width: '104px',
    sortable: true,
    visible: false,
    order: 14,
    render: (item) => textCell(item.semanticState),
  },
  {
    key: 'reviewState',
    label: 'Проверка',
    width: '120px',
    sortable: true,
    visible: false,
    order: 15,
    render: (item) => textCell(item.reviewState),
  },
  {
    key: 'clusterId', label: 'ID кластера', width: 'minmax(180px, 1.2fr)', sortable: true,
    visible: false, order: 16, render: (item) => textCell(item.clusterId),
  },
  {
    key: 'clusterSize', label: 'Размер кластера', width: '128px', sortable: true,
    visible: false, order: 17, align: 'right', render: (item) => textCell(item.clusterSize),
  },
  {
    key: 'semanticNearDuplicate', label: 'Семантический дубликат', width: '190px', sortable: true,
    visible: false, order: 18, render: (item) => textCell(item.semanticNearDuplicate),
  },
  {
    key: 'latestRevisionStatus', label: 'Статус ревизии', width: '152px', sortable: true,
    visible: false, order: 19, render: (item) => textCell(item.latestRevisionStatus),
  },
  {
    key: 'updatedAt', label: 'Обновлено', width: '168px', sortable: true,
    visible: false, order: 20, render: (item) => textCell(item.updatedAt),
  },
];

const sourceValue = (value: string | null | undefined): string => (
  value?.trim() || '—'
);

const integerFormat = new Intl.NumberFormat('ru-RU');

const formatDuration = (durationMillis: number): string => {
  if (durationMillis <= 0) return '0 с';
  if (durationMillis < 1_000) return '<1 с';
  const seconds = Math.round(durationMillis / 1_000);
  if (seconds < 60) return `${seconds} с`;
  const minutes = Math.floor(seconds / 60);
  const remainingSeconds = seconds % 60;
  return remainingSeconds === 0
    ? `${minutes} мин`
    : `${minutes} мин ${remainingSeconds} с`;
};

const subscribeToVisibility = (onChange: () => void) => {
  if (typeof document === 'undefined') return () => undefined;
  document.addEventListener('visibilitychange', onChange);
  return () => document.removeEventListener('visibilitychange', onChange);
};

const currentVisibility = (): DocumentVisibilityState => (
  typeof document === 'undefined' ? 'visible' : document.visibilityState
);

export const pushSourceRowsPollInterval = (
  live: boolean,
  visibility: DocumentVisibilityState,
): number | false => {
  if (!live) return false;
  return visibility === 'visible'
    ? ACTIVE_POLL_INTERVAL_MS
    : HIDDEN_POLL_INTERVAL_MS;
};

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

export const PushSourceRowsTable: React.FC<Props> = ({
  runId,
  live,
  sourceState,
  expectedTotalChecks,
  snapshotToken,
  filters,
  onFiltersChange,
}) => {
  const { navigate } = useRouter();
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState<number>(DEFAULT_PAGE_SIZE);
  const [searchQuery, setSearchQuery] = useState('');
  const [downloadBusy, setDownloadBusy] = useState(false);
  const [downloadError, setDownloadError] = useState<string | null>(null);
  const [effectiveVerdictFilter, setEffectiveVerdictFilter] = useState<
    string | null
  >(null);
  const [severityFilter, setSeverityFilter] = useState<string | null>(null);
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
    format: 'csv' | 'json' | 'text',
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
  const rowsScopeKey = [
    runId,
    page,
    pageSize,
    snapshotToken ?? '',
    live ? 'live' : 'snapshot',
    effectiveVerdictFilter ?? '',
    severityFilter ?? '',
  ].join('|');
  const retainedRows = useRef<{
    scopeKey: string;
    data: PushEvaluationRowsResponse;
  } | null>(null);
  const visibility = useSyncExternalStore(
    subscribeToVisibility,
    currentVisibility,
    (): DocumentVisibilityState => 'visible',
  );
  const rowsQuery = useQuery({
    queryKey: [
      ...pushQualityKeys.sourceRows(
        runId,
        page,
        pageSize,
        snapshotToken ?? null,
        live,
      ),
      rowFilters,
    ] as const,
    staleTime: 0,
    queryFn: () => getPushEvaluationRows(
      runId,
      rowFilters,
      page,
      pageSize,
      snapshotToken,
      live,
    ),
    refetchInterval: pushSourceRowsPollInterval(live, visibility),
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

      return {
        id: row.rowId,
        rowNumber: String(row.rowNumber),
        recipient: sourceValue(row.maskedUserId),
        title: sourceValue(row.content?.title),
        description: sourceValue(row.content?.description),
        processingStatus: processingStatus(
          row,
          completedChecks,
          totalChecks,
        ),
        checks: `${completedChecks}/${totalChecks}`,
        tokens: tokensAvailable
          ? integerFormat.format(inputTokens + outputTokens)
          : '—',
        tokensTitle: tokensAvailable
          ? `Входные: ${integerFormat.format(inputTokens)} · выходные: ${
            integerFormat.format(outputTokens)
          }`
          : 'Данные о токенах ещё не доступны',
        duration: processingDurationMillis == null
          ? '—'
          : formatDuration(processingDurationMillis),
        revision: row.latestRevisionNumber == null
          ? '—'
          : String(row.latestRevisionNumber),
        systemVerdict: pushMachineValueLabel(row.systemVerdict),
        effectiveVerdict: pushMachineValueLabel(row.effectiveVerdict),
        qualityScore: row.qualityScore == null
          ? 'Нет данных'
          : row.qualityScore.toLocaleString('ru-RU'),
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
          ? `/ai-agent-testing/push-quality/${
            encodeURIComponent(runId)
          }/rows/${encodeURIComponent(row.rowId)}`
          : undefined,
        scoreAriaLabel: `Открыть оценку строки ${row.rowNumber}: ${
          row.qualityScore == null
            ? 'нет данных'
            : row.qualityScore.toLocaleString('ru-RU')
        }`,
      };
    }),
    [expectedTotalChecks, items, runId],
  );
  const filteredTableItems = useMemo(() => {
    const normalizedQuery = searchQuery.trim().toLocaleLowerCase('ru-RU');
    if (!normalizedQuery) return tableItems;

    return tableItems.filter((item) => [
      item.rowNumber,
      item.recipient,
      item.title,
      item.description,
      item.processingStatus,
      item.checks,
      item.tokens,
      item.duration,
      item.effectiveVerdict,
      item.maxSeverity,
    ].some((value) => (
      value.toLocaleLowerCase('ru-RU').includes(normalizedQuery)
    )));
  }, [searchQuery, tableItems]);
  const {
    columns,
    isLoaded: areColumnSettingsLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<SourceRowTableItem>(
    'push-quality-source-rows-v3',
    SOURCE_ROW_COLUMNS,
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
  const openRowInNewTab = useCallback((item: SourceRowTableItem) => {
    if (!item.detailHref) return;
    window.open(item.detailHref, '_blank', 'noopener,noreferrer');
  }, []);
  const getRowActionItems = useCallback((
    item: SourceRowTableItem,
  ): ContextMenuItem[] => (
    item.detailHref
      ? [{
          key: 'open',
          label: 'Открыть строку',
          icon: <Open20Regular />,
          onClick: () => openRow(item),
        }]
      : []
  ), [openRow]);

  return (
    <section
      className={`${styles.card} ${styles.sourceRowsCard}`}
      aria-labelledby="push-source-rows-title"
      aria-busy={rowsQuery.isFetching}
    >
      <div className={styles.sectionHeading}>
        <div>
          <h2 id="push-source-rows-title" tabIndex={-1}>
            Строки файла и статусы обработки
          </h2>
        </div>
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
        <MessageBar intent="warning">
          <MessageBarBody>
            Срок хранения исходного файла истёк. Статусы сохранены, содержимое
            строк больше недоступно.
          </MessageBarBody>
        </MessageBar>
      )}

      {rowsQuery.isError && (
        <MessageBar intent={rows ? 'warning' : 'error'}>
          <MessageBarBody>
            {rows
              ? PUSH_STALE_DATA_MESSAGE
              : pushErrorText(
                  rowsQuery.error,
                  'Не удалось загрузить строки файла',
                )}
          </MessageBarBody>
        </MessageBar>
      )}

      {rows && (
        <>
          <DataTableToolbar
            visible
            marginBottom={0}
            className={styles.sourceRowsToolbar}
            left={(
              <>
                <SearchInput
                  className={styles.sourceRowsSearch}
                  aria-label="Поиск по строкам на текущей странице"
                  placeholder="Поиск на текущей странице..."
                  value={searchQuery}
                  onChange={(event) => {
                    setPage(0);
                    setSearchQuery(event.target.value);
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
            right={(
              <>
                <Menu positioning="below-end">
                  <MenuTrigger disableButtonEnhancement>
                    <TableToolbarButton
                      type="button"
                      iconOnly={false}
                      tooltip="Выбрать формат экспорта"
                      aria-label="Экспорт строк файла"
                      aria-busy={downloadBusy}
                      disabled={downloadBusy}
                    >
                      <span className={styles.sourceRowsToolbarButtonLabel}>
                        Экспорт
                        <ChevronDownIcon size={14} aria-hidden="true" />
                      </span>
                    </TableToolbarButton>
                  </MenuTrigger>
                  <MenuPopover>
                    <MenuList>
                      <MenuItem
                        icon={<ArrowDownload20Regular />}
                        disabled={downloadBusy}
                        onClick={() => void downloadExport('csv')}
                      >
                        CSV с результатами
                      </MenuItem>
                      <MenuItem
                        icon={<ArrowDownload20Regular />}
                        disabled={downloadBusy}
                        onClick={() => void downloadExport('json')}
                      >
                        JSON оценки
                      </MenuItem>
                      <MenuItem
                        icon={<ArrowDownload20Regular />}
                        disabled={downloadBusy}
                        onClick={() => void downloadExport('text')}
                      >
                        Текстовый отчёт
                      </MenuItem>
                    </MenuList>
                  </MenuPopover>
                </Menu>
                <TableToolbarButton
                  type="button"
                  icon={<ArrowClockwise20Regular />}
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
                        iconOnly={false}
                        tooltip="Настройка колонок"
                        aria-label={`Настройка колонок: ${
                          visibleColumnsCount
                        } из ${configurableColumns.length}`}
                      >
                        Колонки {visibleColumnsCount}/{configurableColumns.length}
                      </TableToolbarButton>
                    )}
                  />
                )}
              </>
            )}
          />

          {downloadError && (
            <MessageBar intent="error">
              <MessageBarBody>{downloadError}</MessageBarBody>
            </MessageBar>
          )}

          <div className={styles.sourceRowsTableRegion}>
            {areColumnSettingsLoaded ? (
              <DataTable<SourceRowTableItem>
                data={filteredTableItems}
                columns={columns}
                getItemId={(item) => item.id}
                ariaLabel="Строки загруженного файла"
                onRowClick={openRow}
                onAuxClick={openRowInNewTab}
                getAdditionalContextMenuItems={getRowActionItems}
                onMoveColumn={moveColumn}
                pagination={false}
                routeVerticalWheelToAncestor
                emptyMessage={searchQuery.trim()
                  ? 'На текущей странице строки не найдены'
                  : 'Строк пока нет'}
                className={`data-table-frame ${styles.sourceRowsDataTable}`}
              />
            ) : (
              <Spinner size="small" label="Загрузка таблицы" />
            )}

            <TablePagination
              className={styles.sourceRowsPagination}
              currentPage={rows.page + 1}
              totalPages={Math.max(rows.totalPages, 1)}
              pageSize={pageSize}
              pageSizeOptions={PAGE_SIZE_OPTIONS}
              selectedRowCount={0}
              totalRowCount={rows.totalItems}
              onPageChange={(nextPage) => setPage(nextPage - 1)}
              onPageSizeChange={(nextPageSize) => {
                setPageSize(nextPageSize);
                setPage(0);
              }}
            />
          </div>
        </>
      )}
    </section>
  );
};
