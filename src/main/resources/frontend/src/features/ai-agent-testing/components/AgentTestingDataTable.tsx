import { useMemo, useState, type MouseEvent as ReactMouseEvent, type ReactNode } from 'react';
import { DataTable, type ColumnDef, type SortState } from '../../../components/table';
import { PageState } from '../../../components';

export interface AgentTestingDataTableColumn<T> {
  columnId: string;
  label: ReactNode;
  renderCell: (item: T) => ReactNode;
  compare?: (left: T, right: T) => number;
  minWidth?: number;
  idealWidth?: number;
}

type RowId = string | number;

export interface AgentTestingDataTableProps<T> {
  items: T[];
  columns: AgentTestingDataTableColumn<T>[];
  getRowId: (item: T) => RowId;
  ariaLabel: string;
  loading?: boolean;
  emptyTitle?: string;
  emptyDescription?: ReactNode;
  emptyAction?: ReactNode;
  selectionMode?: 'single' | 'multiselect';
  selectedItems?: Set<RowId>;
  onSelectionChange?: (selectedItems: Set<RowId>) => void;
  onRowClick?: (item: T, trigger: HTMLElement) => void;
  getRowLabel?: (item: T) => string;
  pageSize?: number;
  pageResetKey?: string;
  responsiveCards?: boolean;
  className?: string;
}

/**
 * Табличный контракт раздела тестирования агентов поверх общей platform DataTable.
 * Он сохраняет сортировку, пагинацию и выбор строк без vendor-specific разметки.
 */
export const AgentTestingDataTable = <T,>({
  items,
  columns,
  getRowId,
  ariaLabel,
  loading = false,
  emptyTitle = 'Данных пока нет',
  emptyDescription,
  emptyAction,
  selectionMode,
  selectedItems,
  onSelectionChange,
  onRowClick,
  getRowLabel,
  pageSize,
  pageResetKey,
  responsiveCards = false,
  className,
}: AgentTestingDataTableProps<T>) => {
  const [sortState, setSortState] = useState<SortState>({ field: '', desc: false });

  const sortedItems = useMemo(() => {
    const activeColumn = columns.find((column) => column.columnId === sortState.field);
    if (!activeColumn?.compare) return items;
    const direction = sortState.desc ? -1 : 1;
    return [...items].sort((left, right) => activeColumn.compare!(left, right) * direction);
  }, [columns, items, sortState]);

  const tableColumns = useMemo<ColumnDef<T>[]>(() => {
    const selectionColumn: ColumnDef<T>[] = selectionMode ? [{
      key: 'checkbox',
      label: 'Выбор',
      width: '32px',
      sortable: false,
      visible: true,
      order: 0,
      hideable: false,
    }] : [];

    return [
      ...selectionColumn,
      ...columns.map((column, index): ColumnDef<T> => ({
        key: column.columnId,
        label: typeof column.label === 'string' ? column.label : column.columnId,
        renderHeader: () => column.label,
        width: `${column.idealWidth ?? column.minWidth ?? 140}px`,
        sortable: Boolean(column.compare),
        visible: true,
        order: index + selectionColumn.length,
        render: (item) => column.renderCell(item),
      })),
    ];
  }, [columns, selectionMode]);
  const actionsColumn = columns.find((column) => column.columnId === 'actions');

  const selectedIds = useMemo(
    () => new Set(Array.from(selectedItems ?? [], (rowId) => String(rowId))),
    [selectedItems],
  );

  const updateSelection = (nextIds: Set<string>) => {
    if (!onSelectionChange) return;
    const originalIds = new Map(items.map((item) => [String(getRowId(item)), getRowId(item)]));
    const normalized = new Set(Array.from(nextIds, (rowId) => originalIds.get(rowId) ?? rowId));
    if (selectionMode === 'single' && normalized.size > 1) {
      onSelectionChange(new Set([Array.from(normalized).at(-1)!]));
      return;
    }
    onSelectionChange(normalized);
  };

  const handleSort = (field: string) => {
    setSortState((current) => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  };

  const handleTableClick = (event: ReactMouseEvent<HTMLDivElement>) => {
    if (!onRowClick || !(event.target instanceof HTMLElement)) return;
    const row = event.target.closest<HTMLElement>('[data-table-row]');
    if (!row || event.target !== row) return;
    const item = items.find((candidate) => String(getRowId(candidate)) === row.dataset.rowId);
    if (item) onRowClick(item, row);
  };

  return (
    <div onClick={handleTableClick}>
      <DataTable
        key={pageResetKey}
        data={sortedItems}
        columns={tableColumns}
        getItemId={(item) => String(getRowId(item))}
        getRowLabel={getRowLabel}
        ariaLabel={ariaLabel}
        isLoading={loading}
        renderLoadingState={() => (
          <PageState kind="loading" variant="compact" title="Загружаем данные…" />
        )}
        renderEmptyState={() => (
          <>
            <PageState
              kind="empty"
              variant="compact"
              title={emptyTitle}
              description={emptyDescription}
            />
            {emptyAction}
          </>
        )}
        sortState={sortState}
        onSort={columns.some((column) => column.compare) ? handleSort : undefined}
        selectedIds={selectionMode ? selectedIds : undefined}
        onSelectIds={selectionMode ? updateSelection : undefined}
        onRowClick={onRowClick ? (item) => {
          const trigger = document.activeElement instanceof HTMLElement
            ? document.activeElement
            : document.body;
          onRowClick(item, trigger);
        } : undefined}
        renderActions={actionsColumn ? (item) => actionsColumn.renderCell(item) : undefined}
        pagination={pageSize ? {
          initialPageSize: pageSize,
          pageSizeOptions: Array.from(new Set([pageSize, 10, 20, 25, 50, 100, 200])).sort((a, b) => a - b),
          showSummary: true,
        } : false}
        responsiveCards={responsiveCards}
        className={className}
      />
    </div>
  );
};
