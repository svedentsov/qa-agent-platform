import {
  MessageBar,
  MessageBarBody,
  Spinner,
} from '@fluentui/react-components';
import {
  ArrowClockwise20Regular,
  Open20Regular,
} from '@fluentui/react-icons';
import { useQuery } from '@tanstack/react-query';
import React, {
  useCallback,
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
  TableToolbarButton,
} from '../../components/table-toolbar';
import type { ContextMenuItem } from '../../components/menu/molecules';
import { useRouter } from '../../hooks/useRouter';
import { getPushEvaluationRows } from './api';
import type { PushEvaluationRow } from './types';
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
  snapshotToken?: string;
  scoreExplanationMode?: boolean;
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
  reviewState: string;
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
  scoreExplanationMode = false,
}) => {
  const { navigate } = useRouter();
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState<number>(DEFAULT_PAGE_SIZE);
  const visibility = useSyncExternalStore(
    subscribeToVisibility,
    currentVisibility,
    (): DocumentVisibilityState => 'visible',
  );
  const rowsQuery = useQuery({
    queryKey: pushQualityKeys.sourceRows(
      runId,
      page,
      pageSize,
      snapshotToken ?? null,
      live,
    ),
    staleTime: 0,
    queryFn: () => getPushEvaluationRows(
      runId,
      {},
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
        reviewState: `${pushMachineValueLabel(row.reviewState)}${
          row.requiresHumanReview ? ' · требуется' : ''
        }`,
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
          <h2 id="push-source-rows-title">
            {scoreExplanationMode
              ? 'Оценки отдельных строк'
              : 'Строки файла и статусы обработки'}
          </h2>
          <p>
            {scoreExplanationMode
              ? 'Здесь показан результат каждой строки. Нажмите на число в колонке «Оценка строки», чтобы открыть её расчёт, замечания и использованные LLM-промпты.'
              : 'Исходные значения показаны рядом с результатом именно этой строки. Получатели маскируются, а недоступный по сроку хранения контент не раскрывается.'}
          </p>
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
            left={(
              <div className={styles.sourceRowsSummary} aria-live="polite">
                <span>
                  Строк: {rows.totalItems.toLocaleString('ru-RU')}
                </span>
                {rows.runDecisionVersion != null && (
                  <span>Версия решения: {rows.runDecisionVersion}</span>
                )}
              </div>
            )}
            right={(
              <>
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
                data={tableItems}
                columns={columns}
                getItemId={(item) => item.id}
                ariaLabel="Строки загруженного файла"
                onRowClick={openRow}
                onAuxClick={openRowInNewTab}
                getAdditionalContextMenuItems={getRowActionItems}
                pagination={false}
                emptyMessage="Обработанных строк пока нет"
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
