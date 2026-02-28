import React, { useMemo, useCallback, useState } from 'react';
import { Play, Pause, CheckCircle, XCircle, Clock, PlayCircle, StopCircle } from 'lucide-react';
import { TestRun, RunStatus, RunStatusLabels, RunStatusColors, RunStatusType } from '../../types';
import {
  DataTable,
  ColumnDef,
  useTableSettings,
  useTableSelection,
  CHECKBOX_COLUMN_WIDTH,
  SortState,
} from '../../../../components/table';
import styles from '../../../../components/table/styles/Table.module.css';

interface TestRunsTableProps {
  runs: TestRun[];
  onOpen: (run: TestRun) => void;
  onStart: (run: TestRun) => void;
  onComplete: (run: TestRun) => void;
  onDelete: (run: TestRun) => void;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
}

const DEFAULT_COLUMNS: ColumnDef<TestRun>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'name', label: 'Название', width: 'minmax(150px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'status', label: 'Статус', width: '120px', sortable: true, visible: true, order: 2, align: 'center' },
  { key: 'progress', label: 'Прогресс', width: '100px', sortable: false, visible: true, order: 3, align: 'center' },
  { key: 'passRate', label: 'Pass Rate', width: '80px', sortable: true, visible: true, order: 4, align: 'right' },
  { key: 'createdAt', label: 'Дата', width: '140px', sortable: true, visible: true, order: 5, align: 'right' },
  { key: 'actions', label: '', width: '50px', sortable: false, visible: true, order: 6, align: 'center' },
];

const getStatusIcon = (status: RunStatusType) => {
  switch (status) {
    case RunStatus.PLANNED:
      return <Clock size={14} />;
    case RunStatus.IN_PROGRESS:
      return <PlayCircle size={14} />;
    case RunStatus.COMPLETED:
      return <CheckCircle size={14} />;
    case RunStatus.CANCELLED:
      return <XCircle size={14} />;
    case RunStatus.PAUSED:
      return <Pause size={14} />;
    default:
      return <Clock size={14} />;
  }
};

const formatDate = (dateStr: string) => {
  return new Date(dateStr).toLocaleDateString('ru-RU', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
};

export const TestRunsTable: React.FC<TestRunsTableProps> = ({
  runs,
  onOpen,
  onStart,
  onComplete,
  onDelete,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
}) => {
  const runIds = runs.map(r => r.id);

  const {
    columns,
    pageSize,
    setPageSize,
    isLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<TestRun>('testruns-table', DEFAULT_COLUMNS);

  const {
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
  } = useTableSelection(runIds);

  const activeSelectedIds = externalSelectedIds ?? internalSelectedIds;
  const activeIsAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const activeIsIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const activeSelectAll = onSelectAll ?? internalSelectAll;
  const activeSelectRow = onSelectRow ?? internalSelectRow;

  // Состояние сортировки
  const [sortState, setSortState] = useState<SortState>({ field: 'name', desc: false });

  const handleSort = useCallback((field: string) => {
    setSortState(prev => ({
      field,
      desc: prev.field === field ? !prev.desc : true,
    }));
  }, []);

  // Сортированные данные
  const sortedRuns = useMemo(() => {
    return [...runs].sort((a, b) => {
      let valA: unknown = a[sortState.field as keyof TestRun];
      let valB: unknown = b[sortState.field as keyof TestRun];

      if (sortState.field === 'createdAt' || sortState.field === 'completedAt') {
        valA = valA ? new Date(valA as string).getTime() : 0;
        valB = valB ? new Date(valB as string).getTime() : 0;
      }

      if (sortState.field === 'passRate') {
        valA = a.totalCases > 0 ? (a.passedCount / a.totalCases) * 100 : 0;
        valB = b.totalCases > 0 ? (b.passedCount / b.totalCases) * 100 : 0;
      }

      if (typeof valA === 'string' && typeof valB === 'string') {
        valA = valA.toLowerCase();
        valB = valB.toLowerCase();
      }

      if (valA < valB) return sortState.desc ? 1 : -1;
      if (valA > valB) return sortState.desc ? -1 : 1;
      return 0;
    });
  }, [runs, sortState]);

  const columnsWithRenderers = useMemo((): ColumnDef<TestRun>[] => {
    return columns.map(col => {
      if (col.key === 'checkbox') return col;

      return {
        ...col,
        render: (run: TestRun) => {
          switch (col.key) {
            case 'name':
              return (
                <div className={styles.titleCell}>
                  <a 
                    href="#" 
                    className={styles.titleLink}
                    title={run.name}
                    onClick={(e) => {
                      e.preventDefault();
                      onOpen(run);
                    }}
                  >
                    {run.name}
                  </a>
                  {run.description && (
                    <span className={styles.tags}>{run.description}</span>
                  )}
                </div>
              );

            case 'status':
              return (
                <span
                  className={styles.statusBadge}
                  style={{ backgroundColor: RunStatusColors[run.status] }}
                >
                  {getStatusIcon(run.status)}
                  {RunStatusLabels[run.status]}
                </span>
              );

            case 'progress':
              const progressPercent = run.totalCases > 0 
                ? Math.round(((run.passedCount + run.failedCount + run.blockedCount + run.skippedCount) / run.totalCases) * 100) 
                : 0;
              return (
                <div className={styles.miniProgress}>
                  <div className={styles.miniProgressBar}>
                    <div
                      className={styles.miniProgressFill}
                      style={{ width: `${progressPercent}%` }}
                    />
                  </div>
                  <span>{progressPercent}%</span>
                </div>
              );

            case 'passRate':
              const passRate = run.totalCases > 0 ? Math.round((run.passedCount / run.totalCases) * 100) : 0;
              const passRateColor = run.totalCases > 0 && passRate >= 80 
                ? '#28a745' 
                : run.totalCases > 0 && passRate >= 50 
                  ? '#ffc107' 
                  : '#dc3545';
              return (
                <span className={styles.passRateValue} style={{ color: passRateColor }}>
                  {passRate}%
                </span>
              );

            case 'createdAt':
              return (
                <span className={styles.dateCell}>
                  {run.createdAt ? formatDate(run.createdAt) : '-'}
                </span>
              );

            default:
              return null;
          }
        },
      };
    });
  }, [columns, onOpen]);

  const handleEdit = useCallback((run: TestRun) => {
    onOpen(run);
  }, [onOpen]);

  const handleDelete = useCallback((run: TestRun) => {
    if (confirm(`Удалить прогон "${run.name}"?`)) {
      onDelete(run);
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
    <DataTable<TestRun>
      data={sortedRuns}
      columns={columnsWithRenderers}
      getItemId={(run) => run.id}
      onEdit={handleEdit}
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
      emptyMessage="Нет тестовых прогонов"
    />
  );
};

export default TestRunsTable;