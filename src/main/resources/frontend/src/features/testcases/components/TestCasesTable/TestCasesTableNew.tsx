import React, { useMemo, useEffect, useCallback } from 'react';
import { TestCase } from '../../types';
import { StatusBadge } from '../StatusBadge';
import { useTestCasesStore, SortField } from '../../useTestCasesStore';
import {
  DataTable,
  ColumnDef,
  useTableSettings,
  useTableSelection,
  CHECKBOX_COLUMN_WIDTH,
} from '../../../../components/table';
import styles from '../../../../components/table/styles/Table.module.css';

interface TestCasesTableProps {
  testCases: TestCase[];
  onEdit: (testCase: TestCase) => void;
  onDelete: (testCase: TestCase) => void;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  allColumns?: ColumnDef<TestCase>[];
  onToggleColumnVisibility?: (key: string) => void;
  onMoveColumn?: (key: string, direction: 'up' | 'down') => void;
  onResetSettings?: () => void;
}

const DEFAULT_COLUMNS: ColumnDef<TestCase>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'title', label: 'Название', width: 'minmax(150px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'type', label: 'Тип', width: '100px', sortable: true, visible: true, order: 2, align: 'right' },
  { key: 'priority', label: 'Приоритет', width: '100px', sortable: true, visible: true, order: 3, align: 'right' },
  { key: 'status', label: 'Статус', width: '110px', sortable: true, visible: true, order: 4, align: 'right' },
  { key: 'createdAt', label: 'Создан', width: '120px', sortable: true, visible: true, order: 5, align: 'right' },
  { key: 'createdBy', label: 'Автор', width: '110px', sortable: true, visible: false, order: 6, align: 'right' },
  { key: 'actions', label: 'Действия', width: '50px', sortable: false, visible: true, order: 7, align: 'center' },
];

const formatDate = (dateString: string): string => {
  const date = new Date(dateString);
  return date.toLocaleDateString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  });
};

export const TestCasesTableNew: React.FC<TestCasesTableProps> = ({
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
    columns,
    pageSize,
    setPageSize,
    isLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<TestCase>('testcases-table', DEFAULT_COLUMNS);

  const {
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
  } = useTableSelection(testCaseIds);

  const activeSelectedIds = externalSelectedIds ?? internalSelectedIds;
  const activeIsAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const activeIsIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const activeSelectAll = onSelectAll ?? internalSelectAll;
  const activeSelectRow = onSelectRow ?? internalSelectRow;

  const storeSortField = useTestCasesStore((state) => state.sortField);
  const storeSortDesc = useTestCasesStore((state) => state.sortDesc);
  const setSortSettings = useTestCasesStore((state) => state.setSortSettings);
  const setSortedTestCaseIds = useTestCasesStore((state) => state.setSortedTestCaseIds);

  const sortState = useMemo(() => ({
    field: storeSortField,
    desc: storeSortDesc,
  }), [storeSortField, storeSortDesc]);

  const handleSort = useCallback((field: string) => {
    if (storeSortField === field) {
      setSortSettings(field as SortField, !storeSortDesc);
    } else {
      setSortSettings(field as SortField, true);
    }
  }, [storeSortField, storeSortDesc, setSortSettings]);

  const sortedTestCases = useMemo(() => {
    return [...testCases].sort((a, b) => {
      let valA: unknown = a[storeSortField as keyof TestCase];
      let valB: unknown = b[storeSortField as keyof TestCase];

      if (storeSortField === 'createdAt' || storeSortField === 'updatedAt') {
        valA = new Date(valA as string).getTime();
        valB = new Date(valB as string).getTime();
      }

      if (typeof valA === 'string' && typeof valB === 'string') {
        valA = valA.toLowerCase();
        valB = valB.toLowerCase();
      }

      if (valA < valB) return storeSortDesc ? 1 : -1;
      if (valA > valB) return storeSortDesc ? -1 : 1;
      return 0;
    });
  }, [testCases, storeSortField, storeSortDesc]);

  useEffect(() => {
    const sortedIds = sortedTestCases.map(tc => tc.id);
    setSortedTestCaseIds(sortedIds);
  }, [sortedTestCases, setSortedTestCaseIds]);

  const columnsWithRenderers = useMemo((): ColumnDef<TestCase>[] => {
    return columns.map(col => {
      // Не добавляем render для checkbox и actions - они обрабатываются в TableRow
      if (col.key === 'checkbox' || col.key === 'actions') return col;

      return {
        ...col,
        render: (testCase: TestCase) => {
          switch (col.key) {
            case 'title':
              return (
                <div className={styles.titleCell}>
                  <a 
                    href={`/tms/${testCase.id}`} 
                    className={styles.titleLink}
                    title={testCase.title}
                    onClick={(e) => {
                      if (e.ctrlKey || e.metaKey) return;
                      e.preventDefault();
                      onEdit(testCase);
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

            case 'type':
              return <StatusBadge status={testCase.type} type="type" />;

            case 'priority':
              return <StatusBadge status={testCase.priority} type="priority" />;

            case 'status':
              return <StatusBadge status={testCase.status} type="status" />;

            case 'createdAt':
              return <span className={styles.dateCell}>{formatDate(testCase.createdAt)}</span>;

            case 'createdBy':
              return <span className={styles.authorCell} title={testCase.createdBy}>{testCase.createdBy}</span>;

            default:
              return null;
          }
        },
      };
    });
  }, [columns, onEdit]);

  const handleDelete = useCallback((testCase: TestCase) => {
    if (confirm(`Удалить тест-кейс "${testCase.title}"?`)) {
      onDelete(testCase);
    }
  }, [onDelete]);

  const columnSettings = {
    allColumns: externalAllColumns ?? columns,
    onToggleVisibility: onToggleColumnVisibility ?? toggleColumnVisibility,
    onMoveColumn: onMoveColumn ?? moveColumn,
    onReset: onResetSettings ?? resetSettings,
  };

  if (!isLoaded) {
    return <div className={styles.loading}>Загрузка...</div>;
  }

  return (
    <DataTable<TestCase>
      data={sortedTestCases}
      columns={columnsWithRenderers}
      getItemId={(tc) => tc.id}
      onEdit={onEdit}
      onDelete={handleDelete}
      selectedIds={activeSelectedIds}
      onSelectRow={activeSelectRow}
      onSelectAll={activeSelectAll}
      isAllSelected={activeIsAllSelected}
      isIndeterminate={activeIsIndeterminate}
      sortState={sortState}
      onSort={handleSort}
      pageSize={pageSize}
      onPageSizeChange={setPageSize}
      columnSettings={columnSettings}
      emptyMessage="Тест-кейсы не найдены"
    />
  );
};

export default TestCasesTableNew;