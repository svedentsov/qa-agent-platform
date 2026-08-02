import {
  Button,
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import { Open20Regular } from '@fluentui/react-icons';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useMemo,
  useState,
} from 'react';
import type { ContextMenuItem } from '../../components/menu';
import {
  type ColumnDef,
  TablePagination,
} from '../../components/table';
import {
  FilterInput,
  FilterSelect,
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
  getPushStructuredExportUrl,
} from './api';
import { PushDataTable } from './PushDataTable';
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
import styles from './PushQualityPage.module.css';

const DEFAULT_PAGE_SIZE = 50;
const MAX_PAGE_SIZE = 200;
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
  const [downloadBusy, setDownloadBusy] = useState(false);
  const [downloadError, setDownloadError] = useState<string | null>(null);
  const filters = controlledFilters ?? localFilters;
  const columns = useMemo<ColumnDef<PushEvaluationRow>[]>(() => [
    {
      key: 'rowNumber',
      label: 'Строка',
      width: '64px',
      sortable: false,
      visible: true,
      order: 0,
      render: row => (
        <a
          className={`${styles.rowDetailLink} ${styles.tableCellLine}`}
          href={`/ai-agent-testing/push-quality/${
            encodeURIComponent(runId)
          }/rows/${encodeURIComponent(row.rowId)}`}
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
      width: '96px',
      sortable: false,
      visible: true,
      order: 3,
      align: 'right',
      render: row => row.qualityScore == null
        ? 'Нет данных'
        : row.qualityScore.toLocaleString('ru-RU'),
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
    `/ai-agent-testing/push-quality/${encodeURIComponent(runId)}/rows/${
      encodeURIComponent(row.rowId)
    }`
  ), [runId]);
  const openRow = useCallback((row: PushEvaluationRow) => {
    navigate(rowDetailHref(row));
  }, [navigate, rowDetailHref]);
  const openRowInNewTab = useCallback((row: PushEvaluationRow) => {
    window.open(rowDetailHref(row), '_blank', 'noopener,noreferrer');
  }, [rowDetailHref]);
  const getRowActionItems = useCallback((
    row: PushEvaluationRow,
  ): ContextMenuItem[] => [{
    key: 'open',
    label: 'Открыть оценку',
    icon: <Open20Regular />,
    onClick: () => openRow(row),
  }], [openRow]);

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
        {rowsQuery.isFetching && <Spinner size="small" />}
      </div>

      {live && (
        <MessageBar intent="info">
          <MessageBarBody>
            Результаты обновляются во время обработки. Показаны только уже
            сохранённые строки; экспорт станет доступен после завершения
            запуска.
          </MessageBarBody>
        </MessageBar>
      )}

      <form
        className={styles.findingsFilters}
        hidden={live}
        onSubmit={(event) => {
          event.preventDefault();
          applyFilters();
        }}
      >
        <label>
          <span>Системный вердикт</span>
          <FilterSelect
            aria-label="Системный вердикт"
            value={draftFilters.systemVerdict ?? ''}
            onChange={(event) => updateFilter(
              'systemVerdict',
              event.target.value,
            )}
          >
            <option value="">Все</option>
            <option value="PASS">Пройдено</option>
            <option value="WARN">Предупреждение</option>
            <option value="REVIEW">Требует проверки</option>
            <option value="BLOCK">Заблокировано</option>
          </FilterSelect>
        </label>
        <label>
          <span>Итоговый вердикт</span>
          <FilterSelect
            aria-label="Итоговый вердикт"
            value={draftFilters.effectiveVerdict ?? ''}
            onChange={(event) => updateFilter(
              'effectiveVerdict',
              event.target.value,
            )}
          >
            <option value="">Все</option>
            <option value="PASS">Пройдено</option>
            <option value="WARN">Предупреждение</option>
            <option value="REVIEW">Требует проверки</option>
            <option value="BLOCK">Заблокировано</option>
          </FilterSelect>
        </label>
        <label>
          <span>Критичность</span>
          <FilterSelect
            aria-label="Критичность"
            value={draftFilters.severity ?? ''}
            onChange={(event) => updateFilter(
              'severity',
              event.target.value,
            )}
          >
            <option value="">Все</option>
            <option value="CRITICAL">Критическая</option>
            <option value="HIGH">Высокая</option>
            <option value="MEDIUM">Средняя</option>
            <option value="LOW">Низкая</option>
            <option value="INFO">Информационная</option>
          </FilterSelect>
        </label>
        <label>
          <span>Код правила</span>
          <FilterInput
            aria-label="Код правила"
            type="text"
            inputMode="text"
            placeholder="Например, REQUIRES_FACT_CHECK"
            value={draftFilters.ruleCode ?? ''}
            onChange={(event) => updateFilter(
              'ruleCode',
              event.target.value,
            )}
          />
        </label>
        <label>
          <span>Тип утверждения</span>
          <FilterInput
            aria-label="Тип утверждения"
            type="text"
            inputMode="text"
            placeholder="Например, DISCOUNT"
            value={draftFilters.claimType ?? ''}
            onChange={(event) => updateFilter(
              'claimType',
              event.target.value,
            )}
          />
        </label>
        <label>
          <span>Язык</span>
          <FilterInput
            aria-label="Язык"
            type="text"
            inputMode="text"
            placeholder="Код BCP 47, например ru"
            value={draftFilters.language ?? ''}
            onChange={(event) => updateFilter(
              'language',
              event.target.value,
            )}
          />
        </label>
        <label>
          <span>Состояние проверки</span>
          <FilterSelect
            aria-label="Состояние проверки"
            value={draftFilters.reviewState ?? ''}
            onChange={(event) => updateFilter(
              'reviewState',
              event.target.value,
            )}
          >
            <option value="">Все</option>
            <option value="PENDING">Ожидает проверки</option>
            <option value="UNREVIEWED">Не проверено</option>
            <option value="APPROVED">Подтверждено</option>
            <option value="REJECTED">Отклонено</option>
            <option value="OVERRIDDEN">Переопределено</option>
          </FilterSelect>
        </label>
        <label>
          <span>Строка-выброс</span>
          <FilterSelect
            aria-label="Строка-выброс"
            value={draftFilters.outlier ?? ''}
            onChange={(event) => updateFilter(
              'outlier',
              event.target.value,
            )}
          >
            <option value="">Все</option>
            <option value="true">Только выбросы</option>
            <option value="false">Без выбросов</option>
          </FilterSelect>
        </label>
        <label>
          <span>Точный дубликат</span>
          <FilterSelect
            aria-label="Точный дубликат"
            value={draftFilters.duplicate ?? ''}
            onChange={(event) => updateFilter(
              'duplicate',
              event.target.value,
            )}
          >
            <option value="">Все</option>
            <option value="true">Только точные дубликаты</option>
            <option value="false">Без точных дубликатов</option>
          </FilterSelect>
        </label>
        <label>
          <span>Состояние семантической оценки</span>
          <FilterSelect
            aria-label="Состояние семантической оценки"
            value={draftFilters.semanticState ?? ''}
            onChange={(event) => updateFilter(
              'semanticState',
              event.target.value,
            )}
          >
            <option value="">Все</option>
            <option value="NOT_REQUESTED">Не запрошено</option>
            <option value="QUEUED">В очереди</option>
            <option value="RUNNING">Выполняется</option>
            <option value="COMPLETED">Завершено</option>
            <option value="PARTIAL">Частично</option>
            <option value="ABSTAINED">Модель воздержалась</option>
            <option value="FAILED">Ошибка</option>
            <option value="UNCALIBRATED">Не откалибровано</option>
          </FilterSelect>
        </label>
        <label>
          <span>Идентификатор кластера</span>
          <FilterInput
            aria-label="Идентификатор кластера"
            type="text"
            inputMode="text"
            placeholder="UUID семантического кластера"
            value={draftFilters.clusterId ?? ''}
            onChange={(event) => updateFilter(
              'clusterId',
              event.target.value,
            )}
          />
        </label>
        <label>
          <span>Оценка от</span>
          <FilterInput
            aria-label="Оценка от"
            type="number"
            min="0"
            max="100"
            step="0.1"
            value={draftFilters.minimumScore ?? ''}
            onChange={(event) => updateFilter(
              'minimumScore',
              event.target.value,
            )}
          />
        </label>
        <label>
          <span>Оценка до</span>
          <FilterInput
            aria-label="Оценка до"
            type="number"
            min="0"
            max="100"
            step="0.1"
            value={draftFilters.maximumScore ?? ''}
            onChange={(event) => updateFilter(
              'maximumScore',
              event.target.value,
            )}
          />
        </label>
        <label>
          <span>Платформа</span>
          <FilterInput
            aria-label="Платформа"
            type="text"
            inputMode="text"
            placeholder="Например, ANDROID"
            value={draftFilters.platform ?? ''}
            onChange={(event) => updateFilter(
              'platform',
              event.target.value,
            )}
          />
        </label>
        <label>
          <span>Провайдер</span>
          <FilterInput
            aria-label="Провайдер"
            type="text"
            inputMode="text"
            placeholder="Например, FCM"
            value={draftFilters.provider ?? ''}
            onChange={(event) => updateFilter(
              'provider',
              event.target.value,
            )}
          />
        </label>
        <div className={styles.filterActions}>
          <Button appearance="primary" type="submit">
            Применить фильтры
          </Button>
          <Button
            appearance="subtle"
            type="button"
            disabled={!filterActive
              && !Object.values(draftFilters).some(Boolean)}
            onClick={resetFilters}
          >
            Сбросить
          </Button>
        </div>
      </form>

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
            <button
              className={styles.exportLink}
              type="button"
              disabled={csvExportDisabled || downloadBusy}
              onClick={() => void downloadCsv()}
            >
              Скачать текущую выборку
            </button>
            <button
              className={styles.exportLink}
              type="button"
              disabled={csvExportDisabled || downloadBusy}
              onClick={() => void downloadCsv({
                effectiveVerdict: 'BLOCK',
              })}
            >
              Только заблокированные
            </button>
            <button
              className={styles.exportLink}
              type="button"
              disabled={csvExportDisabled || downloadBusy}
              onClick={() => void downloadCsv({
                ruleCode: 'REQUIRES_FACT_CHECK',
              })}
            >
              Требуют проверки фактов
            </button>
            <button
              className={styles.exportLink}
              type="button"
              disabled={summaryExportDisabled || !dashboardSummary}
              onClick={downloadSummary}
            >
              Сводка JSON
            </button>
            <button
              className={styles.exportLink}
              type="button"
              disabled={csvExportDisabled || downloadBusy}
              onClick={() => void downloadDocument(
                getPushStructuredExportUrl(runId, filters),
                'application/json',
              )}
            >
              Полный план исправлений (JSON)
            </button>
            <button
              className={styles.exportLink}
              type="button"
              disabled={csvExportDisabled || downloadBusy}
              onClick={() => void downloadDocument(
                getPushHumanSummaryUrl(runId, filters),
                'text/plain',
              )}
            >
              Текстовый отчёт
            </button>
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
              href={getPushStructuredExportUrl(runId, filters)}
              download={`push-quality-${runId}-remediations.json`}
              aria-disabled={csvExportDisabled}
              onClick={(event) => {
                if (csvExportDisabled) event.preventDefault();
              }}
            >
              Полный план исправлений (JSON)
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
        <MessageBar intent="error">
          <MessageBarBody>{downloadError}</MessageBarBody>
        </MessageBar>
      )}

      {rowsQuery.isError && (
        <MessageBar intent={rows ? 'warning' : 'error'}>
          <MessageBarBody>
            {rows ? PUSH_STALE_DATA_MESSAGE : errorText(rowsQuery.error)}
          </MessageBarBody>
        </MessageBar>
      )}

      {rows && (
        <>
          <div className={styles.findingsSummary} aria-live="polite">
            <span>
              Найдено: {rows.totalItems.toLocaleString('ru-RU')}
            </span>
            {rows.runDecisionVersion != null && (
              <span>Версия решения: {rows.runDecisionVersion}</span>
            )}
          </div>
          {rows.isCurrent === false && (
            <MessageBar intent="warning" data-push-stale-snapshot-banner>
              <MessageBarBody>
                Доступна новая версия результата. Таблица, диаграммы и экспорт
                пока остаются согласованными со старым снимком; используйте
                «Обновить снимок» для явного перехода.
              </MessageBarBody>
            </MessageBar>
          )}

          <PushDataTable<PushEvaluationRow>
            framed
            tableId="push-quality-findings-v2"
            ariaLabel="Результаты проверки push-сообщений"
            data={rows.items}
            defaultColumns={columns}
            getItemId={row => row.rowId}
            onRowClick={openRow}
            onAuxClick={openRowInNewTab}
            getAdditionalContextMenuItems={getRowActionItems}
            pagination={false}
            emptyMessage="По выбранным фильтрам строк нет"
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
    </section>
  );
};
