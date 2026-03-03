import React, { useMemo, useState, useCallback } from 'react';
import { FiPlay } from 'react-icons/fi';
import {
  DataTable,
  ColumnDef,
  useTableSettings,
  useTableSelection,
  CHECKBOX_COLUMN_WIDTH,
  SortState,
} from '../../../../components/table';
import styles from '../../../../components/table/styles/Table.module.css';

export interface AgentConfig {
  id: string;
  name: string;
  description: string;
  icon: React.ReactNode;
  level: 'L3' | 'L4';
  category: string;
  requiresApproval: boolean;
}

interface AIAgentsTableProps {
  agents: AgentConfig[];
  onRunAgent: (agent: AgentConfig) => void;
  filterCategory?: string;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
}

const DEFAULT_COLUMNS: ColumnDef<AgentConfig>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'name', label: 'Название', width: 'minmax(150px, 1.5fr)', sortable: true, visible: true, order: 1 },
  { key: 'description', label: 'Описание', width: '2fr', sortable: false, visible: true, order: 2 },
  { key: 'category', label: 'Категория', width: '140px', sortable: true, visible: true, order: 3, align: 'center' },
  { key: 'level', label: 'Уровень', width: '80px', sortable: true, visible: true, order: 4, align: 'center' },
  { key: 'actions', label: '', width: '60px', sortable: false, visible: true, order: 5, align: 'center' },
];

const getCategoryColor = (category: string): string => {
  switch (category) {
    case 'Генерация': return 'hsl(142, 76%, 36%)';
    case 'Анализ': return 'hsl(221, 83%, 53%)';
    case 'Трассировка': return 'hsl(262, 83%, 58%)';
    case 'Контроль качества': return 'hsl(25, 95%, 53%)';
    default: return 'hsl(var(--primary))';
  }
};

export const AIAgentsTable: React.FC<AIAgentsTableProps> = ({
  agents,
  onRunAgent,
  filterCategory,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
}) => {
  const agentIds = agents.map(a => a.id);

  const {
    columns,
    isLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<AgentConfig>('aiagents-table', DEFAULT_COLUMNS);

  const {
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
  } = useTableSelection(agentIds);

  const activeSelectedIds = externalSelectedIds ?? internalSelectedIds;
  const activeIsAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const activeIsIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const activeSelectAll = onSelectAll ?? internalSelectAll;
  const activeSelectRow = onSelectRow ?? internalSelectRow;

  const [sortState, setSortState] = useState<SortState>({ field: 'name', desc: false });

  const handleSort = useCallback((field: string) => {
    setSortState(prev => ({
      field,
      desc: prev.field === field ? !prev.desc : true,
    }));
  }, []);

  const filteredAgents = useMemo(() => {
    if (!filterCategory) return agents;
    return agents.filter(agent => agent.category === filterCategory);
  }, [agents, filterCategory]);

  const sortedAgents = useMemo(() => {
    return [...filteredAgents].sort((a, b) => {
      let valA: unknown = a[sortState.field as keyof AgentConfig];
      let valB: unknown = b[sortState.field as keyof AgentConfig];

      if (typeof valA === 'string' && typeof valB === 'string') {
        valA = valA.toLowerCase();
        valB = valB.toLowerCase();
      }

      if (valA < valB) return sortState.desc ? 1 : -1;
      if (valA > valB) return sortState.desc ? -1 : 1;
      return 0;
    });
  }, [filteredAgents, sortState]);

  const columnsWithRenderers = useMemo((): ColumnDef<AgentConfig>[] => {
    return columns.map(col => {
      if (col.key === 'checkbox') return col;

      return {
        ...col,
        render: (agent: AgentConfig) => {
          switch (col.key) {
            case 'name':
              return (
                <div className={styles.titleCell}>
                  <span className={styles.agentIcon} style={{ marginRight: '8px', display: 'inline-flex', verticalAlign: 'middle' }}>
                    {agent.icon}
                  </span>
                  <span className={styles.titleLink} style={{ cursor: 'default' }}>
                    {agent.name}
                  </span>
                </div>
              );

            case 'description':
              return (
                <span className={styles.descriptionText} title={agent.description}>
                  {agent.description}
                </span>
              );

            case 'category':
              return (
                <span
                  className={styles.statusBadge}
                  style={{ backgroundColor: getCategoryColor(agent.category) }}
                >
                  {agent.category}
                </span>
              );

            case 'level':
              return (
                <span
                  className={styles.levelBadge}
                  style={{
                    backgroundColor: agent.level === 'L4' ? 'hsl(25, 95%, 53%)' : 'hsl(var(--muted))',
                    color: agent.level === 'L4' ? 'white' : 'hsl(var(--muted-foreground))',
                    padding: '2px 8px',
                    borderRadius: '4px',
                    fontSize: '12px',
                    fontWeight: 600,
                  }}
                >
                  {agent.level}
                </span>
              );

            case 'actions':
              return (
                <button
                  className={styles.runButton}
                  onClick={() => onRunAgent(agent)}
                  title="Запустить"
                  style={{
                    background: 'none',
                    border: 'none',
                    cursor: 'pointer',
                    padding: '4px',
                    color: 'hsl(var(--primary))',
                  }}
                >
                  <FiPlay size={16} />
                </button>
              );

            default:
              return null;
          }
        },
      };
    });
  }, [columns, onRunAgent]);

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
    <DataTable<AgentConfig>
      data={sortedAgents}
      columns={columnsWithRenderers}
      getItemId={(agent) => agent.id}
      selectedIds={activeSelectedIds}
      onSelectRow={activeSelectRow}
      onSelectAll={activeSelectAll}
      isAllSelected={activeIsAllSelected}
      isIndeterminate={activeIsIndeterminate}
      sortState={sortState}
      onSort={handleSort}
      columnSettings={columnSettings}
      emptyMessage="Нет доступных агентов"
    />
  );
};

export default AIAgentsTable;
