import React from 'react';
import {
  ArrowDown,
  ArrowUp,
  Columns3,
  RefreshCw,
} from 'lucide-react';
import {
  type ColumnDef,
  DataTable,
  TableColumnSettings,
  TablePagination,
  type SortState,
} from '../../components/table';
import {
  DataTableToolbar,
  SearchInput,
  TableSortControl,
  TableStatusFilterTabs,
  TableToolbarButton,
} from '../../components/table-toolbar';
import type { ContextMenuItem } from '../../components/menu/molecules';
import {
  PushFeedbackBanner,
  PushFeedbackBody,
  PushSpinner,
} from './PushQualityPlatformUi';
import type { EvaluatorRowFilter, MatrixFilter } from './pushQualityRowNextModel';
import {
  v2EvaluatorKey,
  type V2EvaluatorResult,
} from './pushQualityRowV2Presentation';
import type { PushEvaluatorRow } from './types';
import styles from './PushQualityRowNextPage.module.css';

const PAGE_SIZE_OPTIONS = [10, 20, 50, 100, 200] as const;

type FilterTab<T extends string> = {
  id: T;
  label: string;
  count: number;
};

type EvaluatorRowsView = {
  hasData: boolean;
  isLoading: boolean;
  isError: boolean;
  isFetching: boolean;
  currentPage: number;
  totalPages: number;
  pageSize: number;
  filteredCount: number;
  totalCount: number;
  search: string;
  filter: EvaluatorRowFilter;
  filterTabs: FilterTab<EvaluatorRowFilter>[];
  sort: SortState;
  columns: ColumnDef<PushEvaluatorRow>[];
  columnsLoaded: boolean;
  visibleColumnCount: number;
  data: PushEvaluatorRow[];
  selectedIds: Set<string>;
  canSelectPrevious: boolean;
  canSelectNext: boolean;
  onPageChange: (page: number) => void;
  onPageSizeChange: (size: number) => void;
  onSearchChange: (query: string) => void;
  onFilterChange: (filter: EvaluatorRowFilter) => void;
  onSort: (field: string) => void;
  onSelectPrevious: () => void;
  onSelectNext: () => void;
  onRefresh: () => void;
  onToggleColumnVisibility: (key: string) => void;
  onMoveColumn: (key: string, direction: 'up' | 'down') => void;
  onResetColumns: () => void;
  additionalContextMenuItems: (item: PushEvaluatorRow) => ContextMenuItem[];
  onRowClick: (item: PushEvaluatorRow) => void;
};

type MatrixResultsView = {
  currentPage: number;
  totalPages: number;
  pageSize: number;
  totalCount: number;
  filteredCount: number;
  search: string;
  filter: MatrixFilter;
  filterTabs: FilterTab<MatrixFilter>[];
  sort: SortState;
  columns: ColumnDef<V2EvaluatorResult>[];
  columnsLoaded: boolean;
  visibleColumnCount: number;
  isFetching: boolean;
  data: V2EvaluatorResult[];
  selectedIds?: Set<string>;
  onPageChange: (page: number) => void;
  onPageSizeChange: (size: number) => void;
  onSearchChange: (query: string) => void;
  onFilterChange: (filter: MatrixFilter) => void;
  onSort: (field: string) => void;
  onSelectPrevious: () => void;
  onSelectNext: () => void;
  onRefresh: () => void;
  onToggleColumnVisibility: (key: string) => void;
  onMoveColumn: (key: string, direction: 'up' | 'down') => void;
  onResetColumns: () => void;
  onRowClick: (item: V2EvaluatorResult) => void;
};

export type PushQualityRowEvidenceMatrixProps = {
  evaluatorMode: boolean;
  title: string;
  paneRef: React.Ref<HTMLElement>;
  onKeyDown: React.KeyboardEventHandler<HTMLElement>;
  evaluatorRows: EvaluatorRowsView;
  matrix: MatrixResultsView;
};

export const PushQualityRowEvidenceMatrix: React.FC<
  PushQualityRowEvidenceMatrixProps
> = ({ evaluatorMode, title, paneRef, onKeyDown, evaluatorRows, matrix }) => (
  <section
    ref={paneRef}
    className={`${styles.matrixPane} table-section-shell`}
    data-table-section="true"
    aria-labelledby="push-row-next-matrix-title"
    onKeyDown={onKeyDown}
  >
    <header
      className={`${styles.matrixHeading} table-section-heading`}
      data-table-section-heading="true"
    >
      <h2
        id="push-row-next-matrix-title"
        data-table-section-title="true"
      >
        {title}
      </h2>
      {evaluatorMode && evaluatorRows.hasData ? (
        <TablePagination
          className="table-section-heading-pagination"
          currentPage={evaluatorRows.currentPage}
          totalPages={evaluatorRows.totalPages}
          pageSize={evaluatorRows.pageSize}
          pageSizeOptions={[...PAGE_SIZE_OPTIONS]}
          showSummaryLabel={false}
          variant="numbered"
          placement="header"
          selectedRowCount={0}
          totalRowCount={evaluatorRows.filteredCount}
          onPageChange={evaluatorRows.onPageChange}
          onPageSizeChange={evaluatorRows.onPageSizeChange}
        />
      ) : !evaluatorMode ? (
        <TablePagination
          className="table-section-heading-pagination"
          currentPage={matrix.currentPage}
          totalPages={matrix.totalPages}
          pageSize={matrix.pageSize}
          pageSizeOptions={[...PAGE_SIZE_OPTIONS]}
          showSummaryLabel={false}
          variant="numbered"
          placement="header"
          selectedRowCount={0}
          totalRowCount={matrix.totalCount}
          onPageChange={matrix.onPageChange}
          onPageSizeChange={matrix.onPageSizeChange}
        />
      ) : (
        <span>
          {evaluatorMode
            ? `${evaluatorRows.filteredCount} из ${evaluatorRows.totalCount}`
            : `${matrix.filteredCount} из ${matrix.totalCount}`}
        </span>
      )}
    </header>

    {evaluatorMode ? (
      <>
        <DataTableToolbar
          visible
          layout="table"
          marginBottom={0}
          left={(
            <SearchInput
              aria-label="Поиск по всем сообщениям проверки"
              placeholder="Поиск по всем сообщениям..."
              value={evaluatorRows.search}
              onChange={evaluatorRows.onSearchChange}
            />
          )}
          filtering={(
            <TableStatusFilterTabs
              ariaLabel="Фильтр сообщений выбранной проверки"
              options={evaluatorRows.filterTabs}
              value={evaluatorRows.filter}
              onChange={tabId => evaluatorRows.onFilterChange(
                tabId as EvaluatorRowFilter,
              )}
            />
          )}
          sorting={(
            <TableSortControl
              columns={evaluatorRows.columns}
              sortState={evaluatorRows.sort}
              onSort={evaluatorRows.onSort}
            />
          )}
          right={(
            <>
              <TableToolbarButton
                type="button"
                icon={<ArrowUp size={16} aria-hidden="true" />}
                iconOnly
                tooltip="Предыдущее сообщение"
                aria-label="Предыдущее сообщение"
                disabled={!evaluatorRows.canSelectPrevious}
                onClick={evaluatorRows.onSelectPrevious}
              />
              <TableToolbarButton
                type="button"
                icon={<ArrowDown size={16} aria-hidden="true" />}
                iconOnly
                tooltip="Следующее сообщение"
                aria-label="Следующее сообщение"
                disabled={!evaluatorRows.canSelectNext}
                onClick={evaluatorRows.onSelectNext}
              />
              <TableToolbarButton
                type="button"
                icon={(
                  <RefreshCw
                    className={evaluatorRows.isFetching
                      ? styles.refreshingIcon
                      : undefined}
                    size={16}
                    aria-hidden="true"
                  />
                )}
                iconOnly
                tooltip="Обновить сообщения"
                aria-label="Обновить сообщения"
                disabled={evaluatorRows.isFetching}
                onClick={evaluatorRows.onRefresh}
              />
              {evaluatorRows.columnsLoaded && (
                <TableColumnSettings
                  columns={evaluatorRows.columns}
                  onToggleVisibility={evaluatorRows.onToggleColumnVisibility}
                  onMoveColumn={evaluatorRows.onMoveColumn}
                  onReset={evaluatorRows.onResetColumns}
                  trigger={(
                    <TableToolbarButton
                      type="button"
                      icon={<Columns3 size={16} aria-hidden="true" />}
                      iconOnly
                      tooltip="Настройка колонок"
                      aria-label={`Настройка колонок: ${
                        evaluatorRows.visibleColumnCount
                      } из ${evaluatorRows.columns.length}`}
                    />
                  )}
                />
              )}
            </>
          )}
        />
        {evaluatorRows.isLoading ? (
          <PushSpinner size="small" label="Загружаем сообщения проверки" />
        ) : evaluatorRows.isError ? (
          <PushFeedbackBanner intent="error">
            <PushFeedbackBody>
              Не удалось загрузить сообщения выбранной проверки.
            </PushFeedbackBody>
          </PushFeedbackBanner>
        ) : (
          <DataTable<PushEvaluatorRow>
            ariaLabel={title}
            className={styles.matrixDataTable}
            compact
            columns={evaluatorRows.columns}
            data={evaluatorRows.data}
            detailingIds={evaluatorRows.selectedIds}
            emptyMessage="Нет сообщений для выбранного фильтра"
            getAdditionalContextMenuItems={item => (
              evaluatorRows.additionalContextMenuItems(item)
            )}
            getItemId={item => item.rowId}
            getRowLabel={item => (
              item.content?.title?.trim() || `Строка ${item.rowNumber}`
            )}
            onMoveColumn={evaluatorRows.onMoveColumn}
            onRowClick={evaluatorRows.onRowClick}
            onSort={evaluatorRows.onSort}
            pagination={false}
            sortState={evaluatorRows.sort}
          />
        )}
      </>
    ) : (
      <>
        <DataTableToolbar
          visible
          layout="table"
          marginBottom={0}
          left={(
            <SearchInput
              aria-label="Поиск результатов матрицы"
              placeholder="Поиск по проверкам..."
              value={matrix.search}
              onChange={matrix.onSearchChange}
            />
          )}
          filtering={(
            <TableStatusFilterTabs
              ariaLabel="Фильтр результатов матрицы"
              options={matrix.filterTabs}
              value={matrix.filter}
              onChange={tabId => matrix.onFilterChange(tabId as MatrixFilter)}
            />
          )}
          sorting={(
            <TableSortControl
              columns={matrix.columns}
              sortState={matrix.sort}
              onSort={matrix.onSort}
            />
          )}
          right={(
            <>
              <TableToolbarButton
                type="button"
                icon={<ArrowUp size={16} aria-hidden="true" />}
                iconOnly
                tooltip="Предыдущая проверка"
                aria-label="Предыдущая проверка"
                disabled={matrix.filteredCount === 0}
                onClick={matrix.onSelectPrevious}
              />
              <TableToolbarButton
                type="button"
                icon={<ArrowDown size={16} aria-hidden="true" />}
                iconOnly
                tooltip="Следующая проверка"
                aria-label="Следующая проверка"
                disabled={matrix.filteredCount === 0}
                onClick={matrix.onSelectNext}
              />
              <TableToolbarButton
                type="button"
                icon={(
                  <RefreshCw
                    className={matrix.isFetching
                      ? styles.refreshingIcon
                      : undefined}
                    size={16}
                    aria-hidden="true"
                  />
                )}
                iconOnly
                tooltip="Обновить результаты"
                aria-label="Обновить результаты"
                disabled={matrix.isFetching}
                onClick={matrix.onRefresh}
              />
              {matrix.columnsLoaded && (
                <TableColumnSettings
                  columns={matrix.columns}
                  onToggleVisibility={matrix.onToggleColumnVisibility}
                  onMoveColumn={matrix.onMoveColumn}
                  onReset={matrix.onResetColumns}
                  trigger={(
                    <TableToolbarButton
                      type="button"
                      icon={<Columns3 size={16} aria-hidden="true" />}
                      iconOnly
                      tooltip="Настройка колонок"
                      aria-label={`Настройка колонок: ${
                        matrix.visibleColumnCount
                      } из ${matrix.columns.length}`}
                    />
                  )}
                />
              )}
            </>
          )}
        />
        <DataTable<V2EvaluatorResult>
          ariaLabel={title}
          className={styles.matrixDataTable}
          compact
          columns={matrix.columns}
          data={matrix.data}
          detailingIds={matrix.selectedIds}
          emptyMessage="Нет результатов для выбранного фильтра"
          getItemId={v2EvaluatorKey}
          onMoveColumn={matrix.onMoveColumn}
          onRowClick={matrix.onRowClick}
          onSort={matrix.onSort}
          pagination={false}
          sortState={matrix.sort}
        />
      </>
    )}
  </section>
);
