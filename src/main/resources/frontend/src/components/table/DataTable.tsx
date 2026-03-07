import React, { useMemo, useCallback } from 'react';
import { Settings } from 'lucide-react';
import { DataTableProps, ColumnDef, SortState } from './types';
import { TableHeader } from './molecules/TableHeader';
import { TableRow } from './molecules/TableRow';
import { TableColumnSettings } from './molecules/TableColumnSettings';
import styles from './styles/Table.module.css';

export const DataTable = <T,>({
  data,
  columns,
  getItemId,
  generationRow,
  onEdit,
  onClone,
  onDelete,
  selectedIds,
  onSelectRow,
  onSelectAll,
  isAllSelected,
  isIndeterminate,
  sortState,
  onSort,
  renderActions,
  renderColumnSettings,
  columnSettings,
  isLoading = false,
  emptyMessage = 'Данные не найдены',
  className = '',
  detailingIds,
}: DataTableProps<T>) => {
  const activeSortState = sortState ?? { field: '', desc: true };

  const handleSort = useCallback((field: string) => {
    if (onSort) {
      onSort(field);
    }
  }, [onSort]);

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

  const gridTemplateColumns = useMemo(() => {
    const visibleColumns = columns.filter(col => col.visible);
    return visibleColumns.map(col => col.width).join(' ');
  }, [columns]);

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

        {/* Generation Row */}
        {generationRow?.isVisible && generationRow.content}

        <div className={styles.grid} style={{ gridTemplateColumns }}>
          {sortedData.map((item) => {
            const itemId = getItemId(item);
            return (
              <TableRow
                key={itemId}
                item={item}
                columns={columns}
                gridTemplateColumns={gridTemplateColumns}
                isSelected={selectedIds?.has(itemId)}
                onSelect={onSelectRow ? (e) => onSelectRow(itemId) : undefined}
                onEdit={onEdit}
                onClone={onClone}
                onDelete={onDelete}
                renderActions={renderActions}
                getItemId={getItemId}
                isDetailing={detailingIds?.has(itemId)}
              />
            );
          })}
        </div>
      </div>
    </div>
  );
};

export default DataTable;