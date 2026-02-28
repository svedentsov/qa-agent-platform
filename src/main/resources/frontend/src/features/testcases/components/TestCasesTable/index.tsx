import React, { useState, useMemo, useEffect } from 'react';
import { ChevronUp, ChevronDown, Settings } from 'lucide-react';
import { TestCase } from '../../types';
import { useTableSettings } from './useTableSettings';
import { TestCasesTableRow } from './TestCasesTableRow';
import { Pagination } from './Pagination';
import { ColumnSettings } from './ColumnSettings';
import { PAGE_SIZE_OPTIONS } from './types';
import { useTestCasesStore, SortField } from '../../useTestCasesStore';
import styles from './TestCasesTable.module.css';

interface TestCasesTableProps {
  testCases: TestCase[];
  onEdit: (testCase: TestCase) => void;
  onDelete: (testCase: TestCase) => void;
  // Selection props - passed from parent
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  // Column settings props
  allColumns?: { key: string; label: string; visible: boolean; order: number; width: string; sortable: boolean }[];
  onToggleColumnVisibility?: (key: string) => void;
  onMoveColumn?: (key: string, direction: 'up' | 'down') => void;
  onResetSettings?: () => void;
}

export const TestCasesTable: React.FC<TestCasesTableProps> = ({
  testCases,
  onEdit,
  onDelete,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
  allColumns: externalAllColumns,
  onToggleColumnVisibility,
  onMoveColumn,
  onResetSettings,
}) => {
  const testCaseIds = testCases.map(tc => tc.id);
  const {
    visibleColumns,
    gridTemplateColumns,
    pageSize,
    isLoaded,
    setPageSize,
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
    allColumns: internalAllColumns,
    toggleColumnVisibility: internalToggleColumnVisibility,
    moveColumn: internalMoveColumn,
    resetSettings: internalResetSettings,
  } = useTableSettings(testCaseIds);

  // Use external column settings if provided, otherwise use internal
  const allColumns = externalAllColumns ?? internalAllColumns;
  const toggleColumnVisibility = onToggleColumnVisibility ?? internalToggleColumnVisibility;
  const moveColumn = onMoveColumn ?? internalMoveColumn;
  const resetSettings = onResetSettings ?? internalResetSettings;

  // Use external selection state if provided, otherwise use internal
  const selectedIds = externalSelectedIds ?? internalSelectedIds;
  const isAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const isIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const selectAll = onSelectAll ?? internalSelectAll;
  const selectRow = onSelectRow ?? internalSelectRow;

  // Header checkbox ref for indeterminate state
  const headerCheckboxRef = React.useCallback((node: HTMLInputElement | null) => {
    if (node) node.indeterminate = isIndeterminate;
  }, [isIndeterminate]);

  // Глобальное состояние сортировки из store
  const storeSortField = useTestCasesStore((state) => state.sortField);
  const storeSortDesc = useTestCasesStore((state) => state.sortDesc);
  const setSortSettings = useTestCasesStore((state) => state.setSortSettings);
  const setSortedTestCaseIds = useTestCasesStore((state) => state.setSortedTestCaseIds);

  const [currentPage, setCurrentPage] = useState(1);

  // Handle sort - сохраняем в глобальный store
  const handleSort = (field: SortField) => {
    if (storeSortField === field) {
      setSortSettings(field, !storeSortDesc);
    } else {
      setSortSettings(field, true);
    }
    setCurrentPage(1);
  };

  // Sort test cases - используем глобальное состояние сортировки
  const sortedTestCases = useMemo(() => {
    return [...testCases].sort((a, b) => {
      let valA: any = a[storeSortField];
      let valB: any = b[storeSortField];

      // Handle date fields
      if (storeSortField === 'createdAt' || storeSortField === 'updatedAt') {
        valA = new Date(valA).getTime();
        valB = new Date(valB).getTime();
      }

      // Handle string comparison (case insensitive)
      if (typeof valA === 'string' && typeof valB === 'string') {
        valA = valA.toLowerCase();
        valB = valB.toLowerCase();
      }

      if (valA < valB) return storeSortDesc ? 1 : -1;
      if (valA > valB) return storeSortDesc ? -1 : 1;
      return 0;
    });
  }, [testCases, storeSortField, storeSortDesc]);

  // Сохраняем отсортированные ID в store для навигации
  useEffect(() => {
    const sortedIds = sortedTestCases.map(tc => tc.id);
    setSortedTestCaseIds(sortedIds);
  }, [sortedTestCases, setSortedTestCaseIds]);

  // Paginate test cases
  const totalPages = Math.ceil(sortedTestCases.length / pageSize);
  const paginatedTestCases = useMemo(() => {
    const start = (currentPage - 1) * pageSize;
    return sortedTestCases.slice(start, start + pageSize);
  }, [sortedTestCases, currentPage, pageSize]);

  // Handle page change
  const handlePageChange = (page: number) => {
    setCurrentPage(page);
  };

  // Handle page size change
  const handlePageSizeChange = (size: number) => {
    setPageSize(size);
    setCurrentPage(1);
  };

  if (!isLoaded) {
    return <div className={styles.loading}>Загрузка...</div>;
  }

  if (testCases.length === 0) {
    return (
      <div className={styles.emptyState}>
        <p>Тест-кейсы не найдены</p>
      </div>
    );
  }

  // Split columns: skip checkbox, first column (title) and the rest
  const columnsWithoutCheckbox = visibleColumns.filter(col => col.key !== 'checkbox');
  const firstColumn = columnsWithoutCheckbox[0];
  const otherColumns = columnsWithoutCheckbox.slice(1);

  return (
    <div className={styles.tableContainer}>
      {/* Table body - scrollable with sticky header inside */}
      <div className={styles.tableWrapper}>
        {/* Header - sticky inside scrollable area */}
        <div
          className={styles.headerGrid}
          style={{ gridTemplateColumns }}
        >
          {/* Checkbox column */}
          <div role="columnheader" className={`${styles.headerCell} ${styles.checkboxCell}`}>
            <input
              ref={headerCheckboxRef}
              type="checkbox"
              className={styles.checkbox}
              checked={isAllSelected}
              onChange={selectAll}
            />
          </div>
          {/* First column (title) */}
          {firstColumn && (
            <div
              key={firstColumn.key}
              role="columnheader"
              className={`${styles.headerCell} ${styles.firstDataCell} ${firstColumn.key === 'actions' ? styles.actionsHeader : ''} ${['type', 'priority', 'status', 'createdAt', 'createdBy'].includes(firstColumn.key) ? styles.headerRight : ''} ${!firstColumn.sortable ? styles.noSort : ''}`}
              style={{ width: firstColumn.width }}
              onClick={() => firstColumn.sortable && handleSort(firstColumn.key as SortField)}
            >
              {firstColumn.key === 'actions' ? (
                <ColumnSettings
                  columns={allColumns}
                  onToggleVisibility={toggleColumnVisibility}
                  onMoveColumn={moveColumn}
                  onReset={resetSettings}
                  trigger={
                    <button className={styles.settingsIconBtn} title="Настройка колонок">
                      <Settings size={16} />
                    </button>
                  }
                />
              ) : (
                <span className={`${styles.sortableHeader} ${['type', 'priority', 'status', 'createdAt', 'createdBy'].includes(firstColumn.key) ? styles.sortableHeaderRight : ''}`}>
                  {['type', 'priority', 'status', 'createdAt', 'createdBy'].includes(firstColumn.key) ? (
                    <>
                      <span className={styles.sortIconPlaceholder}>
                        {firstColumn.sortable && storeSortField === firstColumn.key && (
                          storeSortDesc ? <ChevronDown size={14} /> : <ChevronUp size={14} />
                        )}
                      </span>
                      {firstColumn.label}
                    </>
                  ) : (
                    <>
                      {firstColumn.label}
                      {firstColumn.sortable && storeSortField === firstColumn.key && (
                        storeSortDesc ? <ChevronDown size={14} /> : <ChevronUp size={14} />
                      )}
                    </>
                  )}
                </span>
              )}
            </div>
          )}
          {/* Other columns */}
          {otherColumns.map((column) => (
            <div
              key={column.key}
              role="columnheader"
              className={`${styles.headerCell} ${column.key === 'actions' ? styles.actionsHeader : ''} ${['type', 'priority', 'status', 'createdAt', 'createdBy'].includes(column.key) ? styles.headerRight : ''} ${!column.sortable ? styles.noSort : ''}`}
              style={{ width: column.width }}
              onClick={() => column.sortable && handleSort(column.key as SortField)}
            >
              {column.key === 'actions' ? (
                <ColumnSettings
                  columns={allColumns}
                  onToggleVisibility={toggleColumnVisibility}
                  onMoveColumn={moveColumn}
                  onReset={resetSettings}
                  trigger={
                    <button className={styles.settingsIconBtn} title="Настройка колонок">
                      <Settings size={16} />
                    </button>
                  }
                />
              ) : (
                <span className={`${styles.sortableHeader} ${['type', 'priority', 'status', 'createdAt', 'createdBy'].includes(column.key) ? styles.sortableHeaderRight : ''}`}>
                  {['type', 'priority', 'status', 'createdAt', 'createdBy'].includes(column.key) ? (
                    <>
                      {column.sortable && storeSortField === column.key && (
                        storeSortDesc ? <ChevronDown size={14} /> : <ChevronUp size={14} />
                      )}
                      {column.label}
                    </>
                  ) : (
                    <>
                      {column.label}
                      {column.sortable && storeSortField === column.key && (
                        storeSortDesc ? <ChevronDown size={14} /> : <ChevronUp size={14} />
                      )}
                    </>
                  )}
                </span>
              )}
            </div>
          ))}
        </div>

        {/* Table rows */}
        <div
          className={styles.grid}
          style={{ gridTemplateColumns }}
        >
          {/* Rows */}
          {paginatedTestCases.map((testCase) => (
            <TestCasesTableRow
              key={testCase.id}
              testCase={testCase}
              columns={visibleColumns}
              onEdit={onEdit}
              onDelete={onDelete}
              isSelected={selectedIds.has(testCase.id)}
              onSelect={(e) => { e.stopPropagation(); selectRow(testCase.id); }}
            />
          ))}
        </div>
      </div>

      {/* Pagination */}
      {totalPages > 1 && (
        <Pagination
          currentPage={currentPage}
          totalPages={totalPages}
          pageSize={pageSize}
          totalItems={sortedTestCases.length}
          pageSizeOptions={PAGE_SIZE_OPTIONS}
          onPageChange={handlePageChange}
          onPageSizeChange={handlePageSizeChange}
        />
      )}
    </div>
  );
};

export default TestCasesTable;
