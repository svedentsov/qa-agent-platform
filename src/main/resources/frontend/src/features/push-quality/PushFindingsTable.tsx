import {
  PushButton,
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import {
  ExternalLink,
  RefreshCw,
} from 'lucide-react';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import type { ContextMenuItem } from '../../components/menu';
import {
  TABLE_SCORE_COLUMN_PRESET,
  type ColumnDef,
  TablePagination,
} from '../../components/table';
import {
  FilterButton,
  SearchInput,
  TableToolbarButton,
} from '../../components/table-toolbar';
import { useRouter } from '../../hooks/useRouter';
import {
  downloadPushAnnotatedExport,
  downloadPushDocumentExport,
  getPushAnnotatedExportUrl,
  getPushDashboard,
  getPushDashboardJsonUrl,
  getPushEvaluationRows,
  getPushHumanSummaryUrl,
} from './api';
import { PushDataTable } from './PushDataTable';
import { PushEvaluatorRerunPicker } from './PushEvaluatorRerunPicker';
import { PushFindingsFilters } from './PushFindingsFilters';
import { PushScoreBadge } from './PushScoreBadge';
import { savePushDownload } from './pushQualityDownloads';
import type {
  PushDashboardResponse,
  PushEvaluationRow,
  PushRowFilters,
} from './types';
import {
  PUSH_STALE_DATA_MESSAGE,
  pushErrorText,
  pushMachineValueLabel,
} from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { buildPushQualityRowNextRoute } from './pushQualityRowNextRoute';
import { usePushEvaluatorRerunAction } from './usePushEvaluatorRerunAction';
import styles from './PushQualityPage.module.css';

const MAX_PAGE_SIZE = 200;
const DEFAULT_PAGE_SIZE = MAX_PAGE_SIZE;
const PAGE_SIZE_OPTIONS = [DEFAULT_PAGE_SIZE, 100, MAX_PAGE_SIZE];
const EMPTY_FILTERS: PushRowFilters = {};

const displayValue = (value: string | null): string => (
  pushMachineValueLabel(value)
);

const errorText = (error: unknown): string => pushErrorText(
  error,
  'Не удалось загрузить результаты по строкам',
);

type Props = {
  runId: string;
  live: boolean;
  sourceState: string;
  filters?: PushRowFilters;
  onFiltersChange?: (filters: PushRowFilters) => void;
  snapshotToken?: string;
  dashboardSummary?: PushDashboardResponse;
};

export const PushFindingsTable: React.FC<Props> = ({
  runId,
  live,
  sourceState,
  filters: controlledFilters,
  onFiltersChange,
  snapshotToken,
  dashboardSummary,
}) => {
  const { navigate } = useRouter();
  const [draftFilters, setDraftFilters] =
    useState<PushRowFilters>(controlledFilters ?? EMPTY_FILTERS);
  const [localFilters, setLocalFilters] =
    useState<PushRowFilters>(EMPTY_FILTERS);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_PAGE_SIZE);
  const [searchQuery, setSearchQuery] = useState('');
  const [downloadBusy, setDownloadBusy] = useState(false);
  const [downloadError, setDownloadError] = useState<string | null>(null);
  const [rerunPickerOpen, setRerunPickerOpen] = useState(false);
  const filters = controlledFilters ?? localFilters;
  const columns = useMemo<ColumnDef<PushEvaluationRow>[]>(() => [
    {
      key: 'rowNumber',
      label: 'Строка',
      settingsLabel: 'Номер строки',
      width: '64px',
      sortable: false,
      visible: true,
      order: 0,
      render: row => (
        <a
          className={`${styles.rowDetailLink} ${styles.tableCellLine}`}
          href={buildPushQualityRowNextRoute({
            runId,
            rowId: row.rowId,
          })}
        >
          #{row.rowNumber}
        </a>
      ),
    },
    {
      key: 'systemVerdict',
      label: 'Системный вердикт',
      width: 'minmax(140px, 0.8fr)',
      sortable: false,
      visible: false,
      order: 1,
      render: row => displayValue(row.systemVerdict),
    },
    {
      key: 'effectiveVerdict',
      label: 'Итоговый вердикт',
      width: 'minmax(140px, 0.8fr)',
      sortable: false,
      visible: true,
      order: 2,
      render: row => displayValue(row.effectiveVerdict),
    },
    {
      key: 'qualityScore',
      label: 'Оценка',
      ...TABLE_SCORE_COLUMN_PRESET,
      sortable: false,
      visible: true,
      order: 3,
      align: 'right',
      render: row => <PushScoreBadge value={row.qualityScore} />,
    },
    {
      key: 'maxSeverity',
      label: 'Критичность',
      width: 'minmax(120px, 0.7fr)',
      sortable: false,
      visible: true,
      order: 4,
      render: row => displayValue(row.maxSeverity),
    },
    {
      key: 'semanticState',
      label: 'Семантика',
      width: 'minmax(130px, 0.8fr)',
      sortable: false,
      visible: false,
      order: 5,
      render: row => pushMachineValueLabel(row.semanticState),
    },
    {
      key: 'clusterId',
      label: 'ID кластера',
      width: 'minmax(180px, 1.2fr)',
      sortable: false,
      visible: false,
      order: 6,
      render: row => (
        <span
          className={styles.tableCellLine}
          title={row.clusterId ?? undefined}
        >
          {row.clusterId ?? '—'}
        </span>
      ),
    },
    {
      key: 'clusterSize',
      label: 'Размер кластера',
      width: '128px',
      sortable: false,
      visible: false,
      order: 7,
      align: 'right',
      render: row => row.clusterId == null ? '—' : row.clusterSize,
    },
    {
      key: 'semanticNearDuplicate',
      label: 'Семантический дубликат',
      width: '190px',
      sortable: false,
      visible: false,
      order: 8,
      render: row => row.semanticNearDuplicate ? 'Да' : 'Нет',
    },
    {
      key: 'reviewState',
      label: 'Статус проверки',
      width: '152px',
      sortable: false,
      visible: true,
      order: 9,
      render: row => pushMachineValueLabel(row.reviewState),
    },
    {
      key: 'requiresHumanReview',
      label: 'Ручная проверка',
      width: '152px',
      sortable: false,
      visible: true,
      order: 10,
      render: row => row.requiresHumanReview ? 'Требуется' : 'Не требуется',
    },
    {
      key: 'latestRevisionNumber',
      label: 'Ревизия',
      width: '96px',
      sortable: false,
      visible: true,
      order: 11,
      align: 'right',
      render: row => row.latestRevisionNumber == null
        ? '—'
        : `№ ${row.latestRevisionNumber}`,
    },
    {
      key: 'latestRevisionStatus',
      label: 'Статус ревизии',
      width: '152px',
      sortable: false,
      visible: false,
      order: 12,
      render: row => pushMachineValueLabel(
        row.latestRevisionStatus ?? 'UNKNOWN',
      ),
    },
    {
      key: 'updatedAt',
      label: 'Обновлено',
      width: '168px',
      sortable: false,
      visible: false,
      order: 13,
      render: row => new Date(row.updatedAt).toLocaleString('ru-RU'),
    },
  ], [runId]);

  const rowDetailHref = useCallback((row: PushEvaluationRow) => (
    buildPushQualityRowNextRoute({ runId, rowId: row.rowId })
  ), [runId]);
  const openRow = useCallback((row: PushEvaluationRow) => {
    navigate(rowDetailHref(row));
  }, [navigate, rowDetailHref]);
  const openRowInNewTab = useCallback((row: PushEvaluationRow) => {
    window.open(rowDetailHref(row), '_blank', 'noopener,noreferrer');
  }, [rowDetailHref]);
  const { getRerunActionItems, runAuditRerun } = usePushEvaluatorRerunAction(runId);
  const getRowActionItems = useCallback((
    row: PushEvaluationRow,
  ): ContextMenuItem[] => {
    const navigationItems: ContextMenuItem[] = [{
      key: 'open',
      label: 'Открыть оценку',
      icon: <ExternalLink />,
      onClick: () => openRow(row),
    }];
    return [
      ...navigationItems,
      {
        key: 'row-command-divider',
        label: '-',
        type: 'divider',
      },
      ...getRerunActionItems(
        filters.evaluatorCode,
        () => setRerunPickerOpen(true),
      ),
    ];
  }, [filters.evaluatorCode, getRerunActionItems, openRow]);

  useEffect(() => {
    if (controlledFilters) {
      setDraftFilters(controlledFilters);
      setPage(0);
    }
  }, [controlledFilters]);

  const rowsQuery = useQuery({
    queryKey: pushQualityKeys.rows(
      runId,
      filters,
      page,
      pageSize,
      snapshotToken,
    ),
    // Revisit the server even when this page/filter tuple is still present in
    // the application-wide five-minute cache. The response carries snapshot
    // freshness, which can change after a review while the anchored row data
    // itself remains stable.
    staleTime: 0,
    placeholderData: previousData => previousData,
    queryFn: () => getPushEvaluationRows(
      runId,
      filters,
      page,
      pageSize,
      snapshotToken,
      live,
    ),
    refetchInterval: live ? 2000 : false,
    ...pushIdentityQuery,
  });
  const rows = rowsQuery.data;
  const filterActive = Object.values(filters).some(Boolean);
  const activeFilterCount = Object.values(filters).filter(Boolean).length;
  const filteredRows = useMemo(() => {
    const normalizedQuery = searchQuery.trim().toLocaleLowerCase('ru-RU');
    if (!rows || !normalizedQuery) return rows?.items ?? [];

    return rows.items.filter((row) => [
      `#${row.rowNumber}`,
      displayValue(row.systemVerdict),
      displayValue(row.effectiveVerdict),
      row.qualityScore?.toLocaleString('ru-RU') ?? '',
      displayValue(row.maxSeverity),
      pushMachineValueLabel(row.semanticState),
      row.clusterId ?? '',
      pushMachineValueLabel(row.reviewState),
      pushMachineValueLabel(row.latestRevisionStatus ?? 'UNKNOWN'),
      row.latestRevisionNumber == null ? '' : `№ ${row.latestRevisionNumber}`,
    ].some((value) => (
      value.toLocaleLowerCase('ru-RU').includes(normalizedQuery)
    )));
  }, [rows, searchQuery]);
  const csvExportDisabled = live || sourceState === 'EXPIRED';
  const summaryExportDisabled = live;

  const updateFilter = (name: keyof PushRowFilters, value: string) => {
    setDraftFilters((current) => ({
      ...current,
      [name]: value || undefined,
    }));
  };

  const applyFilters = () => {
    const next = { ...draftFilters };
    if (onFiltersChange) onFiltersChange(next);
    else setLocalFilters(next);
    setPage(0);
  };

  const resetFilters = () => {
    setDraftFilters(EMPTY_FILTERS);
    if (onFiltersChange) onFiltersChange(EMPTY_FILTERS);
    else setLocalFilters(EMPTY_FILTERS);
    setPage(0);
  };

  const downloadCsv = async (extra: PushRowFilters = {}) => {
    if (!snapshotToken || csvExportDisabled || downloadBusy) return;
    setDownloadBusy(true);
    setDownloadError(null);
    try {
      const exportFilters = { ...filters, ...extra };
      // Snapshot tokens are filter-bound. Quick-export buttons add a filter
      // without changing the visible dashboard, so first derive a matching
      // token anchored to the same immutable decision projection.
      const exportSnapshotToken = Object.keys(extra).length > 0
        ? (await getPushDashboard(
            runId,
            exportFilters,
            snapshotToken,
          )).snapshotToken
        : snapshotToken;
      const download = await downloadPushAnnotatedExport(
        runId,
        exportFilters,
        exportSnapshotToken,
      );
      savePushDownload(download.blob, download.filename);
    } catch (error) {
      setDownloadError(errorText(error));
    } finally {
      setDownloadBusy(false);
    }
  };

  const downloadSummary = () => {
    if (!dashboardSummary || summaryExportDisabled) return;
    savePushDownload(
      new Blob(
        [JSON.stringify(dashboardSummary, null, 2)],
        { type: 'application/json' },
      ),
      `push-quality-${runId}-summary.json`,
    );
  };

  const downloadDocument = async (
    url: string,
    accept: 'application/json' | 'text/plain',
  ) => {
    if (!snapshotToken || csvExportDisabled || downloadBusy) return;
    setDownloadBusy(true);
    setDownloadError(null);
    try {
      const download = await downloadPushDocumentExport(
        url,
        snapshotToken,
        accept,
      );
      savePushDownload(download.blob, download.filename);
    } catch (error) {
      setDownloadError(errorText(error));
    } finally {
      setDownloadBusy(false);
    }
  };

  return (
    <section className={styles.card} aria-labelledby="push-findings-title">
      <div className={styles.sectionHeading}>
        <div>
          <h2 id="push-findings-title" tabIndex={-1}>
            Замечания по строкам
          </h2>
          <p>
            Серверная выборка и постраничный просмотр; вердикт относится
            к исходной пакетной проекции.
          </p>
        </div>
        {rowsQuery.isFetching && <PushSpinner size="small" />}
      </div>

      {live && (
        <PushFeedbackBanner intent="info">
          <PushFeedbackBody>
            Результаты обновляются во время обработки. Показаны только уже
            сохранённые строки; экспорт станет доступен после завершения
            запуска.
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      <div className={styles.exportActions} aria-label="Экспорт результатов">
        <div>
          <strong>Выгрузить CSV</strong>
          <span>
            {sourceState === 'EXPIRED'
              ? 'Срок хранения исходника истёк: загрузка на его основе '
                + 'больше недоступна (SOURCE_EXPIRED).'
              : 'Сервер применит тот же типизированный фильтр; полный CSV не '
                + 'загружается в память браузера.'}
          </span>
        </div>
        {snapshotToken ? (
          <>
            <PushButton
              className={styles.exportLink}
              type="button"
              variant="link"
              disabled={csvExportDisabled || downloadBusy}
              onClick={() => void downloadCsv()}
            >
              Скачать текущую выборку
            </PushButton>
            <PushButton
              className={styles.exportLink}
              type="button"
              variant="link"
              disabled={csvExportDisabled || downloadBusy}
              onClick={() => void downloadCsv({
                effectiveVerdict: 'BLOCK',
              })}
            >
              Только заблокированные
            </PushButton>
            <PushButton
              className={styles.exportLink}
              type="button"
              variant="link"
              disabled={csvExportDisabled || downloadBusy}
              onClick={() => void downloadCsv({
                ruleCode: 'REQUIRES_FACT_CHECK',
              })}
            >
              Требуют проверки фактов
            </PushButton>
            <PushButton
              className={styles.exportLink}
              type="button"
              variant="link"
              disabled={summaryExportDisabled || !dashboardSummary}
              onClick={downloadSummary}
            >
              Сводка JSON
            </PushButton>
            <PushButton
              className={styles.exportLink}
              type="button"
              variant="link"
              disabled={csvExportDisabled || downloadBusy}
              onClick={() => void downloadDocument(
                getPushHumanSummaryUrl(runId, filters),
                'text/plain',
              )}
            >
              Текстовый отчёт
            </PushButton>
          </>
        ) : (
          <>
            <a
              className={styles.exportLink}
              href={getPushAnnotatedExportUrl(runId, filters)}
              download
              aria-disabled={csvExportDisabled}
              onClick={(event) => {
                if (csvExportDisabled) event.preventDefault();
              }}
            >
              Скачать текущую выборку
            </a>
            <a
              className={styles.exportLink}
              href={getPushAnnotatedExportUrl(runId, {
                ...filters,
                effectiveVerdict: 'BLOCK',
              })}
              download
              aria-disabled={csvExportDisabled}
              onClick={(event) => {
                if (csvExportDisabled) event.preventDefault();
              }}
            >
              Только заблокированные
            </a>
            <a
              className={styles.exportLink}
              href={getPushAnnotatedExportUrl(runId, {
                ...filters,
                ruleCode: 'REQUIRES_FACT_CHECK',
              })}
              download
              aria-disabled={csvExportDisabled}
              onClick={(event) => {
                if (csvExportDisabled) event.preventDefault();
              }}
            >
              Требуют проверки фактов
            </a>
            <a
              className={styles.exportLink}
              href={getPushDashboardJsonUrl(runId, filters)}
              download={`push-quality-${runId}-summary.json`}
              aria-disabled={summaryExportDisabled}
              onClick={(event) => {
                if (summaryExportDisabled) event.preventDefault();
              }}
            >
              Сводка JSON
            </a>
            <a
              className={styles.exportLink}
              href={getPushHumanSummaryUrl(runId, filters)}
              download={`push-quality-${runId}-summary.txt`}
              aria-disabled={csvExportDisabled}
              onClick={(event) => {
                if (csvExportDisabled) event.preventDefault();
              }}
            >
              Текстовый отчёт
            </a>
          </>
        )}
      </div>

      {downloadError && (
        <PushFeedbackBanner intent="error">
          <PushFeedbackBody>{downloadError}</PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {rowsQuery.isError && (
        <PushFeedbackBanner intent={rows ? 'warning' : 'error'}>
          <PushFeedbackBody>
            {rows ? PUSH_STALE_DATA_MESSAGE : errorText(rowsQuery.error)}
          </PushFeedbackBody>
        </PushFeedbackBanner>
      )}

      {rows && (
        <>
          {rows.isCurrent === false && (
            <PushFeedbackBanner intent="warning" data-push-stale-snapshot-banner>
              <PushFeedbackBody>
                Доступна новая версия результата. Таблица, диаграммы и экспорт
                пока остаются согласованными со старым снимком; перезагрузите
                страницу для перехода на новый срез.
              </PushFeedbackBody>
            </PushFeedbackBanner>
          )}

          <PushDataTable<PushEvaluationRow>
            framed
            tableId="push-quality-findings-v2"
            ariaLabel="Результаты проверки push-сообщений"
            data={filteredRows}
            defaultColumns={columns}
            getItemId={row => row.rowId}
            onRowClick={openRow}
            onAuxClick={openRowInNewTab}
            getAdditionalContextMenuItems={getRowActionItems}
            pagination={false}
            emptyMessage={searchQuery.trim()
              ? 'На текущей странице замечания не найдены'
              : 'По выбранным фильтрам строк нет'}
            toolbar={{
              className: styles.findingsToolbar,
              left: (
                <>
                  <SearchInput
                    aria-label="Поиск по замечаниям на текущей странице"
                    placeholder="Поиск на текущей странице..."
                    value={searchQuery}
                    onChange={(value) => {
                      setPage(0);
                      setSearchQuery(value);
                    }}
                  />
                  <FilterButton
                    tooltip={live
                      ? 'Фильтры доступны после завершения обработки'
                      : activeFilterCount > 0
                        ? `Фильтры строк: ${activeFilterCount}`
                        : 'Фильтры строк'}
                    active={activeFilterCount > 0}
                    count={activeFilterCount}
                    disabled={live}
                    dropdownAlign="left"
                    onClearFilters={resetFilters}
                    dropdown={live ? undefined : (
                      <div className={styles.findingsFilterPopover}>
                        <div className={styles.findingsFilterPopoverHeader}>
                          <strong>Фильтры строк</strong>
                          <span>
                            Настройки применяются к серверной выборке и экспорту.
                          </span>
                        </div>
                        <PushFindingsFilters
                          draftFilters={draftFilters}
                          filterActive={filterActive}
                          onApply={applyFilters}
                          onReset={resetFilters}
                          onUpdate={updateFilter}
                        />
                      </div>
                    )}
                  />
                </>
              ),
              right: (
                <TableToolbarButton
                  type="button"
                  icon={rowsQuery.isFetching
                    ? <PushSpinner size="tiny" />
                    : <RefreshCw />}
                  tooltip="Обновить"
                  aria-label="Обновить замечания"
                  disabled={rowsQuery.isFetching}
                  onClick={() => rowsQuery.refetch()}
                />
              ),
            }}
          />

          <TablePagination
            currentPage={rows.page + 1}
            totalPages={Math.max(rows.totalPages, 1)}
            pageSize={pageSize}
            pageSizeOptions={PAGE_SIZE_OPTIONS}
            showAllRowsOption={rows.totalItems <= MAX_PAGE_SIZE}
            selectedRowCount={0}
            totalRowCount={rows.totalItems}
            onPageChange={nextPage => setPage(nextPage - 1)}
            onPageSizeChange={nextPageSize => {
              setPageSize(nextPageSize);
              setPage(0);
            }}
          />
        </>
      )}
      <PushEvaluatorRerunPicker
        runId={runId}
        isOpen={rerunPickerOpen}
        initialEvaluatorCode={filters.evaluatorCode}
        onClose={() => setRerunPickerOpen(false)}
        onRun={runAuditRerun}
      />
    </section>
  );
};
