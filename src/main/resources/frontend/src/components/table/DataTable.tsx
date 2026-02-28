import React, { useState, useMemo, useCallback } from 'react';
import { Settings } from 'lucide-react';
import { DataTableProps, ColumnDef, SortState, DEFAULT_PAGE_SIZE_OPTIONS, DEFAULT_PAGE_SIZE } from './types';
import { TableHeader } from './molecules/TableHeader';
import { TableRow } from './molecules/TableRow';
import { TablePagination } from './molecules/TablePagination';
import { TableColumnSettings } from './molecules/TableColumnSettings';
import styles from './styles/Table.module.css';

export const DataTable = <T,>({
  data,
  columns,
  getItemId,
  onEdit,
  onDelete,
  selectedIds,
  onSelectRow,
  onSelectAll,
  isAllSelected,
  isIndeterminate,
  sortState,
  onSort,
  pageSize = DEFAULT_PAGE_SIZE,
  pageSizeOptions = DEFAULT_PAGE_SIZE_OPTIONS,
  onPageSizeChange,
  renderActions,
  renderColumnSettings,
  columnSettings,
  isLoading = false,
  emptyMessage = 'Данные не найдены',
  className = '',
}: DataTableProps<T>) => {
  const [currentPage, setCurrentPage] = useState(1);
  const [internalSortState, setInternalSortState] = useState<SortState>({ field: '', desc: true });

  const activeSortState = sortState ?? internalSortState;

  const handleSort = useCallback((field: string) => {
    const newDesc = activeSortState.field === field ? !activeSortState.desc : true;
    
    if (onSort) {
      onSort(field);
    } else {
      setInternalSortState({ field, desc: newDesc });
    }
    setCurrentPage(1);
  }, [activeSortState, onSort]);

  const sortedData = useMemo(() => {
    if (!activeSortState.field) return data;

    return [...data].sort((a, b) => {
      const valA = (a as Record<string, unknown>)[activeSortState.field];
      const valB = (b as Record<string, unknown>)[activeSortState.field];

      if (typeof valA === 'string' && typeof valB === 'string') {
        const dateA = Date.parse(valA);
        const dateB = Date.parse(valB);
        if (!isNaN(dateA) && !isNaN(dateB)) {
          return activeSortState.desc ? dateB - dateA : dateA - dateB;
        }
      }

      if (typeof valA === 'string' && typeof valB === 'string') {
        const comparison = valA.toLowerCase().localeCompare(valB.toLowerCase());
        return activeSortState.desc ? -comparison : comparison;
      }

      if (typeof valA === 'number' && typeof valB === 'number') {
        return activeSortState.desc ? valB - valA : valA - valB;
      }

      return 0;
    });
  }, [data, activeSortState]);

  const totalPages = Math.ceil(sortedData.length / pageSize);
  const paginatedData = useMemo(() => {
    const start = (currentPage - 1) * pageSize;
    return sortedData.slice(start, start + pageSize);
  }, [sortedData, currentPage, pageSize]);

  const gridTemplateColumns = useMemo(() => {
    const visibleColumns = columns.filter(col => col.visible);
    return visibleColumns.map(col => col.width).join(' ');
  }, [columns]);

  const handlePageChange = useCallback((page: number) => {
    setCurrentPage(page);
  }, []);

  const handlePageSizeChange = useCallback((size: number) => {
    if (onPageSizeChange) {
      onPageSizeChange(size);
    }
    setCurrentPage(1);
  }, [onPageSizeChange]);

  const renderColumnSettingsTrigger = () => {
    if (columnSettings) {
      return (
        <TableColumnSettings
          columns={columnSettings.allColumns}
          onToggleVisibility={columnSettings.onToggleVisibility}
          onMoveColumn={columnSettings.onMoveColumn}
          onReset={columnSettings.onReset}
          trigger={
            <button className={styles.settingsIconBtn} title="Настройка колонок">
              <Settings size={16} />
            </button>
          }
        />
      );
    }
    return null;
  };

  if (isLoading) {
    return (
      <div className={`${styles.tableContainer} ${className}`}>
        <div className={styles.loading}>Загрузка...</div>
      </div>
    );
  }

  if (data.length === 0) {
    return (
      <div className={`${styles.tableContainer} ${className}`}>
        <div className={styles.emptyState}>
          <p>{emptyMessage}</p>
        </div>
      </div>
    );
  }

  return (
    <div className={`${styles.tableContainer} ${className}`}>
      <div className={styles.tableWrapper}>
        <TableHeader
          columns={columns}
          gridTemplateColumns={gridTemplateColumns}
          isAllSelected={isAllSelected}
          isIndeterminate={isIndeterminate}
          onSelectAll={onSelectAll}
          onSort={handleSort}
          sortState={activeSortState}
          renderColumnSettings={renderColumnSettingsTrigger}
        />

        <div className={styles.grid} style={{ gridTemplateColumns }}>
          {paginatedData.map((item) => (
            <TableRow
              key={getItemId(item)}
              item={item}
              columns={columns}
              gridTemplateColumns={gridTemplateColumns}
              isSelected={selectedIds?.has(getItemId(item))}
              onSelect={onSelectRow ? (e) => onSelectRow(getItemId(item)) : undefined}
              onEdit={onEdit}
              onDelete={onDelete}
              renderActions={renderActions}
              getItemId={getItemId}
            />
          ))}
        </div>
      </div>

      {totalPages > 1 && (
        <TablePagination
          currentPage={currentPage}
          totalPages={totalPages}
          pageSize={pageSize}
          totalItems={sortedData.length}
          pageSizeOptions={pageSizeOptions}
          onPageChange={handlePageChange}
          onPageSizeChange={handlePageSizeChange}
        />
      )}
    </div>
  );
};

export default DataTable;