import { TableHeaderProps } from '../types';
import { TableCheckbox } from '../atoms/TableCheckbox';
import { TableHeaderCell } from '../atoms/TableHeaderCell';
import styles from '../styles/Table.module.css';

export const TableHeader = <T,>({
  columns,
  gridTemplateColumns,
  minTableWidth,
  isAllSelected,
  isIndeterminate,
  onSelectAll,
  onSort,
  sortState,
  renderColumnSettings,
}: TableHeaderProps<T>) => {
  const safeColumns = columns ?? [];
  const visibleColumns = safeColumns.filter(col => col.visible).sort((a, b) => a.order - b.order);
  const hasCheckboxColumn = visibleColumns.some(col => col.key === 'checkbox');
  
  // Найти первую колонку с данными (после чекбокса)
  const firstDataColumnKey = visibleColumns.find(col => col.key !== 'checkbox')?.key;

  return (
    <div
      data-table-header="true"
      className={styles.headerGrid}
      style={{ gridTemplateColumns, width: minTableWidth }}
      role="row"
    >
      {visibleColumns.map((col) => {
        if (col.key === 'checkbox') {
          return (
            <div
              key={col.key}
              className={`${styles.headerCell} ${styles.checkboxCell}`}
              role="columnheader"
            >
              {onSelectAll && (
                <TableCheckbox
                  checked={isAllSelected}
                  indeterminate={isIndeterminate}
                  ariaLabel={isAllSelected ? 'Снять выбор со всех строк' : 'Выбрать все строки'}
                  onChange={onSelectAll}
                />
              )}
            </div>
          );
        }

        if (col.key === 'actions') {
          return (
            <div
              key={col.key}
              className={`${styles.headerCell} ${styles.headerCellActions}`}
              role="columnheader"
            >
              {renderColumnSettings?.()}
            </div>
          );
        }

        const isSortable = col.sortable && Boolean(onSort);

        return (
          <TableHeaderCell
            key={col.key}
            width={col.width}
            align={col.align}
            sortable={isSortable}
            sorted={sortState?.field === col.key}
            desc={sortState?.field === col.key ? sortState.desc : true}
            isFirst={hasCheckboxColumn && col.key === firstDataColumnKey}
            hideSortIcon={col.hideSortIcon}
            onSort={isSortable ? () => onSort?.(col.key) : undefined}
          >
            {col.renderHeader ? col.renderHeader(col) : col.label}
          </TableHeaderCell>
        );
      })}
    </div>
  );
};

export default TableHeader;
