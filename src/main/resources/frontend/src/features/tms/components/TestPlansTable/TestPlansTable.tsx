import React, { useMemo, useCallback, useState } from 'react';
import { PlayCircle, Copy, Archive, Trash2 } from 'lucide-react';
import { TestPlan, PlanTypeLabels, PlanStatusLabels, PlanStatusColors, PlanType, PlanStatusType, PlanStatus } from '../../types';
import { Badge } from '../../../../components/elements/Badge';
import {
  DataTable,
  ColumnDef,
  useTableSettings,
  useTableSelection,
  CHECKBOX_COLUMN_WIDTH,
  SortState,
} from '../../../../components/table';
import { naturalSortCompare } from '../../../../utils/formatters';
import { confirmAction } from '@/components/confirmation/confirmAction';
import styles from '../../../../components/table/styles/Table.module.css';

export interface TestPlansTableProps {
  plans: TestPlan[];
  onOpen: (plan: TestPlan) => void;
  onCreateRun: (plan: TestPlan) => void;
  onClone: (plan: TestPlan) => void;
  onArchive: (plan: TestPlan) => void;
  onDelete: (plan: TestPlan) => void;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  onSelectIds?: (ids: Set<string>) => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
}

const DEFAULT_COLUMNS: ColumnDef<TestPlan>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'name', label: 'Название', width: 'minmax(150px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'type', label: 'Тип', width: '100px', sortable: true, visible: true, order: 2 },
  { key: 'status', label: 'Статус', width: '100px', sortable: true, visible: true, order: 3 },
  { key: 'testCaseCount', label: 'Тест-кейсов', width: '120px', sortable: true, visible: true, order: 4 },
  { key: 'lastRunAt', label: 'Последний прогон', width: '140px', sortable: true, visible: true, order: 5 },
  { key: 'actions', label: '', width: '50px', sortable: false, visible: true, order: 6 },
];

const formatDate = (dateStr: string) => {
  return new Date(dateStr).toLocaleDateString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  });
};

export const TestPlansTable: React.FC<TestPlansTableProps> = ({
  plans,
  onOpen,
  onCreateRun,
  onClone,
  onArchive,
  onDelete,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  onSelectIds,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
}) => {
  const planIds = plans.map(p => p.id);

  const {
    columns,
    isLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<TestPlan>('testplans-table', DEFAULT_COLUMNS);

  const {
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
    setSelectedIds: internalSetSelectedIds,
  } = useTableSelection(planIds);

  const activeSelectedIds = externalSelectedIds ?? internalSelectedIds;
  const activeIsAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const activeIsIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const activeSelectAll = onSelectAll ?? internalSelectAll;
  const activeSelectRow = onSelectRow ?? internalSelectRow;
  const activeSetSelectedIds = onSelectIds ?? internalSetSelectedIds;

  // Состояние сортировки
  const [sortState, setSortState] = useState<SortState>({ field: 'name', desc: false });

  const handleSort = useCallback((field: string) => {
    setSortState(prev => ({
      field,
      desc: prev.field === field ? !prev.desc : true,
    }));
  }, []);

  // Сортированные данные
  const sortedPlans = useMemo(() => {
    return [...plans].sort((a, b) => {
      let valA: unknown = a[sortState.field as keyof TestPlan];
      let valB: unknown = b[sortState.field as keyof TestPlan];

      if (sortState.field === 'lastRunAt' || sortState.field === 'createdAt') {
        valA = valA ? new Date(valA as string).getTime() : 0;
        valB = valB ? new Date(valB as string).getTime() : 0;
      }

      // Handle string comparison with natural sort (English first, then Russian)
      if (typeof valA === 'string' && typeof valB === 'string') {
        const result = naturalSortCompare(valA, valB);
        return sortState.desc ? -result : result;
      }

      // Handle numeric comparison
      if (typeof valA === 'number' && typeof valB === 'number') {
        return sortState.desc ? valB - valA : valA - valB;
      }

      if (valA < valB) return sortState.desc ? 1 : -1;
      if (valA > valB) return sortState.desc ? -1 : 1;
      return 0;
    });
  }, [plans, sortState]);

  const columnsWithRenderers = useMemo((): ColumnDef<TestPlan>[] => {
    return columns.map(col => {
      if (col.key === 'checkbox') return col;

      return {
        ...col,
        render: (plan: TestPlan) => {
          switch (col.key) {
            case 'name':
              return (
                <div className={styles.titleCell}>
                  <a 
                    href="#" 
                    className={styles.titleLink}
                    title={plan.name}
                    onClick={(e) => {
                      e.preventDefault();
                      onOpen(plan);
                    }}
                  >
                    {plan.name}
                  </a>
                  {plan.description && (
                    <span className={styles.tags}>{plan.description}</span>
                  )}
                </div>
              );

            case 'type':
              return (
                <span className={styles.tableText}>
                  {PlanTypeLabels[plan.type]}
                </span>
              );

            case 'status':
              return (
                <Badge color={PlanStatusColors[plan.status]} size="sm" className={styles.statusBadge}>
                  {PlanStatusLabels[plan.status]}
                </Badge>
              );

            case 'testCaseCount':
              return <span>{plan.testCaseCount}</span>;

            case 'lastRunAt':
              return (
                <span className={styles.dateCell}>
                  {plan.lastRunAt ? formatDate(plan.lastRunAt) : '-'}
                </span>
              );

            default:
              return null;
          }
        },
      };
    });
  }, [columns, onOpen]);

  const handleEdit = useCallback((plan: TestPlan) => {
    onOpen(plan);
  }, [onOpen]);

  const handleClone = useCallback((plan: TestPlan) => {
    onClone(plan);
  }, [onClone]);

  const handleDelete = useCallback(async (plan: TestPlan) => {
    if (await confirmAction(`Удалить план "${plan.name}"?`)) {
      onDelete(plan);
    }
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
    <DataTable<TestPlan>
      data={sortedPlans}
      columns={columnsWithRenderers}
      getItemId={(plan) => plan.id}
      onEdit={handleEdit}
      onClone={handleClone}
      onDelete={handleDelete}
      selectedIds={activeSelectedIds}
      onSelectRow={activeSelectRow}
      onSelectAll={activeSelectAll}
      onSelectIds={activeSetSelectedIds}
      isAllSelected={activeIsAllSelected}
      isIndeterminate={activeIsIndeterminate}
      sortState={sortState}
      onSort={handleSort}
      columnSettings={columnSettings}
      emptyMessage="Нет планов тестирования"
    />
  );
};

export default TestPlansTable;
