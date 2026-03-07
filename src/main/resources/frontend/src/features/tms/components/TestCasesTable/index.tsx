import React, { useMemo, useCallback, useEffect } from 'react';
import { TestCase, TestCaseStep } from '../../types';
import {
  DataTable,
  ColumnDef,
  useTableSettings,
  useTableSelection,
  CHECKBOX_COLUMN_WIDTH,
  SortState,
  GenerationRowConfig,
} from '../../../../components/table';
import { useTestCasesStore, SortField } from '../../useTestCasesStore';
import { StatusBadge } from '../StatusBadge';
import styles from '../../../../components/table/styles/Table.module.css';

interface TestCasesTableProps {
  testCases: TestCase[];
  onEdit: (testCase: TestCase) => void;
  onClone?: (testCase: TestCase) => void;
  onDelete: (testCase: TestCase) => void;
  // Selection props - passed from parent
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  onSelectIds?: (ids: Set<string>) => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  // Column settings props
  allColumns?: ColumnDef<TestCase>[];
  onToggleColumnVisibility?: (key: string) => void;
  onMoveColumn?: (key: string, direction: 'up' | 'down') => void;
  onResetSettings?: () => void;
  // Generation row
  generationRow?: GenerationRowConfig;
  // Detailing (enrichment) state
  detailingIds?: Set<string>;
}

const DEFAULT_COLUMNS: ColumnDef<TestCase>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'title', label: 'Название', width: 'minmax(150px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'steps', label: 'Шагов', width: '80px', sortable: true, visible: false, order: 2, align: 'right' },
  { key: 'type', label: 'Тип', width: '100px', sortable: true, visible: true, order: 3, align: 'right' },
  { key: 'priority', label: 'Приоритет', width: '100px', sortable: true, visible: true, order: 4, align: 'right' },
  { key: 'status', label: 'Статус', width: '110px', sortable: true, visible: true, order: 5, align: 'right' },
  { key: 'createdAt', label: 'Создан', width: '120px', sortable: true, visible: true, order: 6, align: 'right' },
  { key: 'createdBy', label: 'Автор', width: '110px', sortable: true, visible: false, order: 7, align: 'right' },
  { key: 'actions', label: '', width: '50px', sortable: false, visible: true, order: 8, align: 'right' },
];

const formatDate = (dateString: string): string => {
  const date = new Date(dateString);
  return date.toLocaleDateString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  });
};

export const TestCasesTable: React.FC<TestCasesTableProps> = ({
  testCases,
  onEdit,
  onClone,
  onDelete,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  onSelectIds,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
  allColumns: externalAllColumns,
  onToggleColumnVisibility,
  onMoveColumn,
  onResetSettings,
  generationRow,
  detailingIds,
}) => {
  const testCaseIds = testCases.map(tc => tc.id);

  const {
    columns,
    isLoaded,
    toggleColumnVisibility: internalToggleColumnVisibility,
    moveColumn: internalMoveColumn,
    resetSettings: internalResetSettings,
  } = useTableSettings<TestCase>('testcases-table', DEFAULT_COLUMNS);

  const {
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
  } = useTableSelection(testCaseIds);

  // Use external column settings if provided, otherwise use internal
  const toggleColumnVisibility = onToggleColumnVisibility ?? internalToggleColumnVisibility;
  const moveColumn = onMoveColumn ?? internalMoveColumn;
  const resetSettings = onResetSettings ?? internalResetSettings;

  // Use external selection state if provided, otherwise use internal
  const activeSelectedIds = externalSelectedIds ?? internalSelectedIds;
  const activeIsAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const activeIsIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const activeSelectAll = onSelectAll ?? internalSelectAll;
  const activeSelectRow = onSelectRow ?? internalSelectRow;

  // Глобальное состояние сортировки из store
  const storeSortField = useTestCasesStore((state) => state.sortField);
  const storeSortDesc = useTestCasesStore((state) => state.sortDesc);
  const setSortSettings = useTestCasesStore((state) => state.setSortSettings);
  const setSortedTestCaseIds = useTestCasesStore((state) => state.setSortedTestCaseIds);

  // Преобразуем состояние сортировки из store в формат SortState
  const sortState: SortState = useMemo(() => ({
    field: storeSortField,
    desc: storeSortDesc,
  }), [storeSortField, storeSortDesc]);

  // Handle sort - сохраняем в глобальный store
  const handleSort = useCallback((field: string) => {
    if (storeSortField === field) {
      setSortSettings(field as SortField, !storeSortDesc);
    } else {
      setSortSettings(field as SortField, true);
    }
  }, [storeSortField, storeSortDesc, setSortSettings]);

  // Sort test cases - используем глобальное состояние сортировки
  const sortedTestCases = useMemo(() => {
    return [...testCases].sort((a, b) => {
      let valA: unknown = a[storeSortField as keyof TestCase];
      let valB: unknown = b[storeSortField as keyof TestCase];

      // Handle date fields
      if (storeSortField === 'createdAt' || storeSortField === 'updatedAt') {
        valA = new Date(valA as string).getTime();
        valB = new Date(valB as string).getTime();
      }

      // Handle steps field (sort by array length)
      if (storeSortField === 'steps') {
        valA = (valA as TestCaseStep[])?.length ?? 0;
        valB = (valB as TestCaseStep[])?.length ?? 0;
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

  // Column renderers
  const columnsWithRenderers = useMemo((): ColumnDef<TestCase>[] => {
    return columns.map(col => {
      if (col.key === 'checkbox') return col;

      return {
        ...col,
        render: (testCase: TestCase) => {
          switch (col.key) {
            case 'title':
              return (
                <div className={styles.titleCell}>
                  <a 
                    href={`/tms/${testCase.id}/edit`} 
                    className={styles.titleLink}
                    title={testCase.title}
                    onClick={(e) => {
                      // Ctrl+ЛКМ - браузер сам откроет в новой вкладке
                      if (e.ctrlKey || e.metaKey) {
                        return;
                      }
                      e.preventDefault();
                      onEdit(testCase);
                    }}
                    onMouseDown={(e) => {
                      // Средняя кнопка мыши (button === 1)
                      if (e.button === 1) {
                        e.preventDefault();
                        window.open(`/tms/${testCase.id}/edit`, '_blank');
                      }
                    }}
                  >
                    {testCase.title}
                  </a>
                  {testCase.tags && testCase.tags.length > 0 && (
                    <span className={styles.tags}>
                      {testCase.tags.slice(0, 2).join(', ')}
                      {testCase.tags.length > 2 && '...'}
                    </span>
                  )}
                </div>
              );

            case 'steps':
              return (
                <span className={styles.stepsCell}>
                  {testCase.steps?.length ?? 0}
                </span>
              );

            case 'type':
              return <StatusBadge status={testCase.type} type="type" />;

            case 'priority':
              return <StatusBadge status={testCase.priority} type="priority" />;

            case 'status':
              return <StatusBadge status={testCase.status} type="status" />;

            case 'createdAt':
              return (
                <span className={styles.dateCell}>
                  {formatDate(testCase.createdAt)}
                </span>
              );

            case 'createdBy':
              return (
                <span className={styles.authorCell} title={testCase.createdBy}>
                  {testCase.createdBy}
                </span>
              );

            default:
              return null;
          }
        },
      };
    });
  }, [columns, onEdit]);

  const handleEdit = useCallback((testCase: TestCase) => {
    onEdit(testCase);
  }, [onEdit]);

  const handleClone = useCallback((testCase: TestCase) => {
    onClone?.(testCase);
  }, [onClone]);

  const handleDelete = useCallback((testCase: TestCase) => {
    onDelete(testCase);
  }, [onDelete]);

  const columnSettings = {
    allColumns: columns,
    onToggleVisibility: toggleColumnVisibility,
    onMoveColumn: moveColumn,
    onReset: resetSettings,
  };

  if (!isLoaded) {
    return <div className={styles.loading}>Загрузка...</div>;
  }

  return (
    <DataTable<TestCase>
      data={sortedTestCases}
      columns={columnsWithRenderers}
      getItemId={(testCase) => testCase.id}
      generationRow={generationRow}
      onEdit={handleEdit}
      onClone={handleClone}
      onDelete={handleDelete}
      selectedIds={activeSelectedIds}
      onSelectRow={activeSelectRow}
      onSelectAll={activeSelectAll}
      onSelectIds={onSelectIds}
      isAllSelected={activeIsAllSelected}
      isIndeterminate={activeIsIndeterminate}
      sortState={sortState}
      onSort={handleSort}
      columnSettings={columnSettings}
      emptyMessage="Тест-кейсы не найдены"
      detailingIds={detailingIds}
  />
  );
};

export default TestCasesTable;