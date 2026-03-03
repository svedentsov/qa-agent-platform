import React, { useMemo, useState, useCallback } from 'react';
import { FiMoreVertical } from 'react-icons/fi';
import {
  DataTable,
  ColumnDef,
  useTableSettings,
  useTableSelection,
  CHECKBOX_COLUMN_WIDTH,
  SortState,
} from '../../../../components/table';
import styles from '../../../../components/table/styles/Table.module.css';

export interface ExecutionRecord {
  id: string;
  agentId: string;
  agentName: string;
  status: 'pending' | 'running' | 'success' | 'error';
  progress: number;
  currentStep?: string;
  startedAt: string;
  completedAt?: string;
  error?: string;
}

interface AIAgentHistoryTableProps {
  executions: ExecutionRecord[];
  onViewResult: (execution: ExecutionRecord) => void;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
}

const DEFAULT_COLUMNS: ColumnDef<ExecutionRecord>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'agentName', label: 'Агент', width: 'minmax(150px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'status', label: 'Статус', width: '100px', sortable: true, visible: true, order: 2, align: 'center' },
  { key: 'startedAt', label: 'Время', width: '120px', sortable: true, visible: true, order: 3, align: 'right' },
  { key: 'actions', label: '', width: '60px', sortable: false, visible: true, order: 4, align: 'center' },
];

const getStatusColor = (status: string): string => {
  switch (status) {
    case 'success': return '#28a745';
    case 'error': return '#dc3545';
    case 'running': return '#007bff';
    case 'pending': return '#6c757d';
    default: return '#6c757d';
  }
};

const getStatusLabel = (status: string): string => {
  switch (status) {
    case 'success': return 'Успешно';
    case 'error': return 'Ошибка';
    case 'running': return 'Выполняется';
    case 'pending': return 'Ожидание';
    default: return status;
  }
};

export const AIAgentHistoryTable: React.FC<AIAgentHistoryTableProps> = ({
  executions,
  onViewResult,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
}) => {
  const executionIds = executions.map(e => e.id);

  const {
    columns,
    isLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<ExecutionRecord>('aiagents-history-table', DEFAULT_COLUMNS);

  const {
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
  } = useTableSelection(executionIds);

  const activeSelectedIds = externalSelectedIds ?? internalSelectedIds;
  const activeIsAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const activeIsIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const activeSelectAll = onSelectAll ?? internalSelectAll;
  const activeSelectRow = onSelectRow ?? internalSelectRow;

  const [sortState, setSortState] = useState<SortState>({ field: 'startedAt', desc: true });

  const handleSort = useCallback((field: string) => {
    setSortState(prev => ({
      field,
      desc: prev.field === field ? !prev.desc : true,
    }));
  }, []);

  const sortedExecutions = useMemo(() => {
    return [...executions].sort((a, b) => {
      let valA: unknown = a[sortState.field as keyof ExecutionRecord];
      let valB: unknown = b[sortState.field as keyof ExecutionRecord];

      if (sortState.field === 'startedAt' || sortState.field === 'completedAt') {
        valA = valA ? new Date(valA as string).getTime() : 0;
        valB = valB ? new Date(valB as string).getTime() : 0;
      }

      if (typeof valA === 'string' && typeof valB === 'string') {
        valA = valA.toLowerCase();
        valB = valB.toLowerCase();
      }

      if (valA < valB) return sortState.desc ? 1 : -1;
      if (valA > valB) return sortState.desc ? -1 : 1;
      return 0;
    });
  }, [executions, sortState]);

  const columnsWithRenderers = useMemo((): ColumnDef<ExecutionRecord>[] => {
    return columns.map(col => {
      if (col.key === 'checkbox') return col;

      return {
        ...col,
        render: (execution: ExecutionRecord) => {
          switch (col.key) {
            case 'agentName':
              return (
                <span className={styles.agentNameText} title={execution.agentName}>
                  {execution.agentName}
                </span>
              );

            case 'status':
              return (
                <span
                  className={styles.statusBadge}
                  style={{ backgroundColor: getStatusColor(execution.status) }}
                >
                  {getStatusLabel(execution.status)}
                </span>
              );

            case 'startedAt':
              return (
                <span className={styles.timeText}>
                  {new Date(execution.startedAt).toLocaleTimeString('ru-RU')}
                </span>
              );

            case 'actions':
              return (
                <button
                  className={styles.viewButton}
                  onClick={() => onViewResult(execution)}
                  title="Просмотр"
                  style={{
                    background: 'none',
                    border: 'none',
                    cursor: 'pointer',
                    padding: '4px',
                    color: 'hsl(var(--muted-foreground))',
                  }}
                >
                  <FiMoreVertical size={16} />
                </button>
              );

            default:
              return null;
          }
        },
      };
    });
  }, [columns, onViewResult]);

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
    <DataTable<ExecutionRecord>
      data={sortedExecutions}
      columns={columnsWithRenderers}
      getItemId={(execution) => execution.id}
      selectedIds={activeSelectedIds}
      onSelectRow={activeSelectRow}
      onSelectAll={activeSelectAll}
      isAllSelected={activeIsAllSelected}
      isIndeterminate={activeIsIndeterminate}
      sortState={sortState}
      onSort={handleSort}
      columnSettings={columnSettings}
      emptyMessage="История выполнений пуста"
    />
  );
};

export default AIAgentHistoryTable;
