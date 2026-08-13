import { useEffect, useMemo, useState, type HTMLAttributes, type ReactNode } from 'react';
import {
  Button,
  DataGrid,
  DataGridBody,
  DataGridCell,
  DataGridHeader,
  DataGridHeaderCell,
  DataGridRow,
  Text,
  createTableColumn,
  type TableColumnDefinition,
  type TableColumnId,
  type TableRowId,
} from '@fluentui/react-components';
import { ChevronLeft20Regular, ChevronRight20Regular } from '@fluentui/react-icons';
import { AppPageState } from './AppPageState';
import styles from './AppFluent.module.css';
import { cspClassName } from '../../security/cspDynamicStyles';
import { applyTableCellTooltip } from '../table/cellTooltip';

export interface AppDataGridColumn<T> {
  columnId: string;
  label: ReactNode;
  renderCell: (item: T) => ReactNode;
  compare?: (a: T, b: T) => number;
  minWidth?: number;
  idealWidth?: number;
  ariaSort?: 'ascending' | 'descending' | 'none';
}

type AppDataGridRowProps = HTMLAttributes<HTMLDivElement> & {
  'data-event-id'?: string;
};

interface AppDataGridProps<T> {
  items: T[];
  columns: AppDataGridColumn<T>[];
  getRowId: (item: T) => TableRowId;
  ariaLabel: string;
  loading?: boolean;
  emptyTitle?: string;
  emptyDescription?: ReactNode;
  emptyAction?: ReactNode;
  selectionMode?: 'single' | 'multiselect';
  selectedItems?: Set<TableRowId>;
  onSelectionChange?: (selectedItems: Set<TableRowId>) => void;
  onRowClick?: (item: T, trigger: HTMLElement) => void;
  getRowLabel?: (item: T) => string;
  getRowProps?: (item: T) => AppDataGridRowProps;
  pageSize?: number;
  pageResetKey?: string;
  responsiveCards?: boolean;
  fillAvailableWidth?: boolean;
  className?: string;
}

export const AppDataGrid = <T,>({
  items,
  columns,
  getRowId,
  ariaLabel,
  loading = false,
  emptyTitle,
  emptyDescription,
  emptyAction,
  selectionMode,
  selectedItems,
  onSelectionChange,
  onRowClick,
  getRowLabel,
  getRowProps,
  pageSize,
  pageResetKey,
  responsiveCards = false,
  fillAvailableWidth = false,
  className = '',
}: AppDataGridProps<T>) => {
  const [page, setPage] = useState(0);
  const [sortState, setSortState] = useState<{
    sortColumn: TableColumnId | undefined;
    sortDirection: 'ascending' | 'descending';
  }>({ sortColumn: undefined, sortDirection: 'ascending' });
  const pageCount = pageSize ? Math.max(1, Math.ceil(items.length / pageSize)) : 1;

  useEffect(() => {
    setPage((current) => Math.min(current, pageCount - 1));
  }, [pageCount]);

  useEffect(() => {
    setPage(0);
  }, [pageResetKey]);

  const sortedItems = useMemo(() => {
    const activeColumn = columns.find((column) => column.columnId === sortState.sortColumn);
    if (!activeColumn?.compare) return items;

    const direction = sortState.sortDirection === 'ascending' ? 1 : -1;
    return [...items].sort((left, right) => activeColumn.compare!(left, right) * direction);
  }, [columns, items, sortState]);
  const visibleItems = useMemo(
    () => pageSize ? sortedItems.slice(page * pageSize, (page + 1) * pageSize) : sortedItems,
    [page, pageSize, sortedItems],
  );
  const tableColumns = useMemo<TableColumnDefinition<T>[]>(
    () => columns.map((column) => createTableColumn<T>({
      columnId: column.columnId,
      renderHeaderCell: () => column.label,
      renderCell: column.renderCell,
      compare: column.compare,
    })),
    [columns],
  );
  const getColumnClassName = (columnId: TableColumnId): string => {
    const column = columns.find((candidate) => candidate.columnId === columnId);
    const minWidth = column?.minWidth ?? 120;
    const width = column?.idealWidth ?? minWidth;
    return cspClassName(
      { width, minWidth, maxWidth: width },
      fillAvailableWidth && styles.dataGridFillWidthCell,
    );
  };
  const fillWidthClassName = fillAvailableWidth
    ? cspClassName({
        '--app-data-grid-column-template': [
          selectionMode ? '44px' : null,
          ...columns.map((column) => `${column.idealWidth ?? column.minWidth ?? 120}fr`),
        ].filter(Boolean).join(' '),
      })
    : '';
  const sortable = columns.some((column) => Boolean(column.compare));

  if (loading) return <AppPageState kind="loading" />;
  if (items.length === 0) {
    return (
      <AppPageState
        kind="empty"
        title={emptyTitle}
        description={emptyDescription}
        action={emptyAction}
      />
    );
  }

  const firstItem = page * (pageSize ?? items.length) + 1;
  const lastItem = Math.min(items.length, firstItem + visibleItems.length - 1);

  return (
    <div className={className}>
      <div className={`${styles.dataGridShell} ${responsiveCards ? styles.dataGridResponsiveCards : ''}`}>
        <DataGrid
          className={`${styles.dataGrid} ${fillWidthClassName}`.trim()}
          aria-label={ariaLabel}
          items={visibleItems}
          columns={tableColumns}
          getRowId={getRowId}
          sortable={sortable}
          sortState={sortState}
          onSortChange={(_, data) => {
            setSortState(data);
            setPage(0);
          }}
          focusMode="composite"
          selectionMode={selectionMode}
          selectedItems={selectedItems}
          onSelectionChange={(_, data) => onSelectionChange?.(new Set(data.selectedItems))}
        >
          <DataGridHeader className={styles.dataGridHeader}>
            <DataGridRow
              className={fillAvailableWidth ? styles.dataGridFillWidthRow : undefined}
              selectionCell={selectionMode ? { checkboxIndicator: { 'aria-label': 'Выбрать все строки' } } : undefined}
            >
              {({ renderHeaderCell, columnId }) => (
                <DataGridHeaderCell
                  className={getColumnClassName(columnId)}
                  aria-sort={sortState.sortColumn === columnId
                    ? sortState.sortDirection
                    : columns.find((column) => column.columnId === columnId)?.ariaSort ?? (columns.find((column) => column.columnId === columnId)?.compare ? 'none' : undefined)}
                >
                  {renderHeaderCell()}
                </DataGridHeaderCell>
              )}
            </DataGridRow>
          </DataGridHeader>
          <DataGridBody<T>>
            {({ item, rowId }) => {
              const rowProps = getRowProps?.(item);
              return (
                <DataGridRow<T>
                  key={rowId}
                  {...rowProps}
                  aria-label={getRowLabel?.(item)}
                  className={`${rowProps?.className ?? ''} ${onRowClick ? styles.dataGridRowInteractive : ''} ${fillAvailableWidth ? styles.dataGridFillWidthRow : ''}`.trim() || undefined}
                  tabIndex={onRowClick ? 0 : rowProps?.tabIndex}
                  onClick={onRowClick ? (event) => {
                    const target = event.target as HTMLElement;
                    if (target.closest('a, button, input, select, textarea, [role="menuitem"]')) return;
                    onRowClick(item, event.currentTarget);
                  } : rowProps?.onClick}
                  onKeyDown={onRowClick ? (event) => {
                    rowProps?.onKeyDown?.(event);
                    if (event.defaultPrevented || (event.key !== 'Enter' && event.key !== ' ')) return;
                    const target = event.target as HTMLElement;
                    if (target.closest('a, button, input, select, textarea, [role="menuitem"]')) return;
                    event.preventDefault();
                    onRowClick(item, event.currentTarget);
                  } : rowProps?.onKeyDown}
                  selectionCell={selectionMode ? {
                    checkboxIndicator: {
                      'aria-label': `Выбрать ${getRowLabel?.(item) ?? `строку ${String(rowId)}`}`,
                    },
                  } : undefined}
                >
                  {({ renderCell, columnId }: { renderCell: (item: T) => ReactNode; columnId: TableColumnId }) => (
                    <DataGridCell
                      key={String(columnId)}
                      className={getColumnClassName(columnId)}
                      onMouseEnter={(event) => applyTableCellTooltip(event.currentTarget)}
                      data-label={typeof columns.find((column) => column.columnId === columnId)?.label === 'string'
                        ? columns.find((column) => column.columnId === columnId)?.label as string
                        : undefined}
                    >
                      {renderCell(item)}
                    </DataGridCell>
                  )}
                </DataGridRow>
              );
            }}
          </DataGridBody>
        </DataGrid>
      </div>
      {pageSize && pageCount > 1 && (
        <nav className={styles.pagination} aria-label={`Страницы таблицы ${ariaLabel}`}>
          <Text size={200}>{firstItem}–{lastItem} из {items.length}</Text>
          <Button
            appearance="subtle"
            icon={<ChevronLeft20Regular />}
            aria-label="Предыдущая страница"
            disabled={page === 0}
            onClick={() => setPage((current) => Math.max(0, current - 1))}
          />
          <Button
            appearance="subtle"
            icon={<ChevronRight20Regular />}
            aria-label="Следующая страница"
            disabled={page >= pageCount - 1}
            onClick={() => setPage((current) => Math.min(pageCount - 1, current + 1))}
          />
        </nav>
      )}
    </div>
  );
};
