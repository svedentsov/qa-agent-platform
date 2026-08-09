import {
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import {
  ArrowClockwise20Regular,
  ArrowDownload20Regular,
  Open20Regular,
  Settings20Regular,
} from '@fluentui/react-icons';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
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
  getPushAnnotatedExportUrl,
  getPushDashboardJsonUrl,
  getPushEvaluationRows,
  getPushHumanSummaryUrl,
  getPushStructuredExportUrl,
} from './api';
import type { PushEvaluationRow, PushRowFilters } from './types';
import {
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { PUSH_QUALITY_PAGE_LIMITS } from './pushQualityApiContract.generated';
import styles from './PushQualityPage.module.css';

const DEFAULT_PAGE_SIZE = PUSH_QUALITY_PAGE_LIMITS.rows.max;
const PAGE_SIZE_OPTIONS = [...PUSH_QUALITY_PAGE_LIMITS.rows.options];
const ACTIVE_POLL_INTERVAL_MS = 2_000;
const HIDDEN_POLL_INTERVAL_MS = 15_000;

type Props = {
  runId: string;
  live: boolean;
  sourceState: string;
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
  detailHref: string;
  scoreAriaLabel: string;
};

const textCell = (
  value: string,
  emphasized = false,
  href?: string,
  ariaLabel?: string,
) => {
  const className = `${styles.sourceCellText} ${
    emphasized ? styles.sourceCellTextStrong : ''
  } ${href ? styles.sourceRowCellLink : ''}`;

  return href ? (
    <a
      className={className}
      href={href}
      title={value}
      aria-label={ariaLabel}
    >
      {value}
    </a>
  ) : (
    <span className={className} title={value}>
      {value}
    </span>
  );
};

const SOURCE_ROW_COLUMNS: ColumnDef<SourceRowTableItem>[] = [
  {
    key: 'rowNumber',
    label: 'Строка',
    width: '56px',
    sortable: true,
    visible: true,
    order: 0,
    render: (item) => textCell(item.rowNumber, true),
  },
  {
    key: 'recipient',
    label: 'Получатель',
    width: '100px',
    sortable: true,
    visible: true,
    order: 1,
    render: (item) => textCell(item.recipient),
  },
  {
    key: 'title',
    label: 'Заголовок',
    width: 'minmax(160px, 1.1fr)',
    sortable: true,
    visible: true,
    order: 2,
    render: (item) => textCell(item.title, true, item.detailHref),
  },
  {
    key: 'description',
    label: 'Описание',
    width: 'minmax(220px, 1.7fr)',
    sortable: true,
    visible: true,
    order: 3,
    render: (item) => textCell(item.description),
  },
  {
    key: 'processingStatus',
    label: 'Статус обработки',
    width: '160px',
    sortable: true,
    visible: true,
    order: 4,
    render: (item) => textCell(item.processingStatus),
  },
  {
    key: 'revision',
    label: 'Ревизия',
    width: '100px',
    sortable: true,
    visible: true,
    order: 5,
    align: 'right',
    render: (item) => textCell(item.revision),
  },
  {
    key: 'systemVerdict',
    label: 'Системный вердикт',
    width: '168px',
    sortable: true,
    visible: false,
    order: 6,
    render: (item) => textCell(item.systemVerdict),
  },
  {
    key: 'effectiveVerdict',
    label: 'Итоговый вердикт',
    width: '168px',
    sortable: true,
    visible: true,
    order: 7,
    render: (item) => textCell(item.effectiveVerdict),
  },
  {
    key: 'qualityScore',
    label: 'Оценка строки',
    width: '132px',
    sortable: true,
    visible: true,
    order: 8,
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
    width: '128px',
    sortable: true,
    visible: true,
    order: 9,
    render: (item) => textCell(item.maxSeverity),
  },
  {
    key: 'semanticState',
    label: 'Семантика',
    width: '104px',
    sortable: true,
    visible: false,
    order: 10,
    render: (item) => textCell(item.semanticState),
  },
  {
    key: 'reviewState',
    label: 'Проверка',
    width: '120px',
    sortable: true,
    visible: false,
    order: 11,
    render: (item) => textCell(item.reviewState),
  },
  {
    key: 'clusterId', label: 'ID кластера', width: 'minmax(180px, 1.2fr)', sortable: true,
    visible: false, order: 12, render: (item) => textCell(item.clusterId),
  },
  {
    key: 'clusterSize', label: 'Размер кластера', width: '128px', sortable: true,
    visible: false, order: 13, align: 'right', render: (item) => textCell(item.clusterSize),
  },
  {
    key: 'semanticNearDuplicate', label: 'Семантический дубликат', width: '190px', sortable: true,
    visible: false, order: 14, render: (item) => textCell(item.semanticNearDuplicate),
  },
  {
    key: 'requiresHumanReview', label: 'Ручная проверка', width: '152px', sortable: true,
    visible: true, order: 15, render: (item) => textCell(item.requiresHumanReview),
  },
  {
    key: 'latestRevisionStatus', label: 'Статус ревизии', width: '152px', sortable: true,
    visible: false, order: 16, render: (item) => textCell(item.latestRevisionStatus),
  },
  {
    key: 'updatedAt', label: 'Обновлено', width: '168px', sortable: true,
    visible: false, order: 17, render: (item) => textCell(item.updatedAt),
  },
];

const summaryCell = (
  row: PushEvaluationRow,
  value: string | null | undefined,
): string => {
  if (!row.latestRowEvaluationId) return 'Ещё не обработано';
  return value?.trim() || '—';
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

const processingStatus = (row: PushEvaluationRow): string => (
  row.latestRevisionStatus
    ? pushMachineValueLabel(row.latestRevisionStatus)
    : 'Ещё не обработано'
);

export const PushSourceRowsTable: React.FC<Props> = ({
  runId,
  live,
  sourceState,
  snapshotToken,
  filters,
  onFiltersChange,
}) => {
  const { navigate } = useRouter();
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState<number>(DEFAULT_PAGE_SIZE);
  const [searchQuery, setSearchQuery] = useState('');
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
  const activeFilters = Number(Boolean(effectiveVerdictFilter))
    + Number(Boolean(severityFilter));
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
  });
  const items = rowsQuery.data?.items ?? [];
  const tableItems = useMemo<SourceRowTableItem[]>(
    () => items.map((row) => ({
        id: row.rowId,
        rowNumber: `#${row.rowNumber}`,
        recipient: summaryCell(
          row,
          row.maskedUserId,
        ),
        title: summaryCell(
          row,
          row.content?.title,
        ),
        description: summaryCell(
          row,
          row.content?.description,
        ),
        processingStatus: processingStatus(row),
        revision: row.latestRevisionNumber == null
          ? '—'
          : `№ ${row.latestRevisionNumber}`,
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
        detailHref: `/ai-agent-testing/push-quality/${
          encodeURIComponent(runId)
        }/rows/${encodeURIComponent(row.rowId)}`,
        scoreAriaLabel: `Открыть оценку строки #${row.rowNumber}: ${
          row.qualityScore == null
            ? 'нет данных'
            : row.qualityScore.toLocaleString('ru-RU')
        }`,
      })),
    [items, runId],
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
    'push-quality-source-rows-v2',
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
  const rows = rowsQuery.data;
  const openRow = useCallback((item: SourceRowTableItem) => {
    navigate(item.detailHref);
  }, [navigate]);
  const openRowInNewTab = useCallback((item: SourceRowTableItem) => {
    window.open(item.detailHref, '_blank', 'noopener,noreferrer');
  }, []);
  const getRowActionItems = useCallback((
    item: SourceRowTableItem,
  ): ContextMenuItem[] => [{
    key: 'open',
    label: 'Открыть строку',
    icon: <Open20Regular />,
    onClick: () => openRow(item),
  }], [openRow]);

  return (
    <section
      className={`${styles.card} ${styles.sourceRowsCard}`}
      aria-labelledby="push-source-rows-title"
    >
      <div className={styles.sectionHeading}>
        <div>
          <h2 id="push-source-rows-title" tabIndex={-1}>
            Строки файла и статусы обработки
          </h2>
        </div>
        {rowsQuery.isFetching && (
          <Spinner size="small" label="Обновление строк" />
        )}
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
                <TableToolbarButton
                  type="button"
                  icon={<ArrowDownload20Regular />}
                  iconOnly={false}
                  tooltip="Скачать CSV"
                  aria-label="Скачать CSV строк файла"
                  onClick={() => { window.location.href = getPushAnnotatedExportUrl(runId, rowFilters); }}
                >
                  Экспорт CSV
                </TableToolbarButton>
                <TableToolbarButton
                  type="button"
                  icon={<ArrowDownload20Regular />}
                  iconOnly={false}
                  tooltip="Скачать JSON"
                  aria-label="Скачать JSON оценки"
                  onClick={() => { window.location.href = getPushDashboardJsonUrl(runId, rowFilters); }}
                >
                  Экспорт JSON
                </TableToolbarButton>
                <TableToolbarButton
                  type="button"
                  icon={<ArrowDownload20Regular />}
                  iconOnly={false}
                  tooltip="Скачать план исправлений"
                  aria-label="Скачать план исправлений"
                  onClick={() => { window.location.href = getPushStructuredExportUrl(runId, rowFilters); }}
                >
                  План исправлений
                </TableToolbarButton>
                <TableToolbarButton
                  type="button"
                  icon={<ArrowDownload20Regular />}
                  iconOnly={false}
                  tooltip="Скачать текстовый отчёт"
                  aria-label="Скачать текстовый отчёт"
                  onClick={() => { window.location.href = getPushHumanSummaryUrl(runId, rowFilters); }}
                >
                  Текстовый отчёт
                </TableToolbarButton>
                {areColumnSettingsLoaded && (
                  <TableColumnSettings
                    columns={columns}
                    onToggleVisibility={toggleColumnVisibility}
                    onMoveColumn={moveColumn}
                    onReset={resetSettings}
                    trigger={(
                      <TableToolbarButton
                        type="button"
                        icon={<Settings20Regular />}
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
                <TableToolbarButton
                  type="button"
                  icon={rowsQuery.isFetching
                    ? <Spinner size="tiny" />
                    : <ArrowClockwise20Regular />}
                  tooltip="Обновить"
                  aria-label="Обновить строки файла"
                  disabled={rowsQuery.isFetching}
                  onClick={() => rowsQuery.refetch()}
                />
              </>
            )}
          />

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
                pagination={false}
                routeVerticalWheelToAncestor
                emptyMessage={searchQuery.trim()
                  ? 'На текущей странице строки не найдены'
                  : 'Обработанных строк пока нет'}
                className={`data-table-frame ${styles.sourceRowsDataTable}`}
              />
            ) : (
              <Spinner size="small" label="Загрузка таблицы" />
            )}

            <TablePagination
              className={styles.sourceRowsPagination}
              currentPage={page + 1}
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
