import React, { useMemo, useCallback } from 'react';
import { RequirementDto, RequirementLinkDto } from '../../api/requirementsApi';
import {
  DataTable,
  ColumnDef,
  useTableSettings,
  useTableSelection,
  CHECKBOX_COLUMN_WIDTH,
  SortState,
  TitleCell,
} from '../../../../components/table';
import { RequirementStatusBadge } from './RequirementStatusBadge';
import styles from './styles/Traceability.module.css';

interface RequirementsTableProps {
  requirements: RequirementDto[];
  linksMap: Record<string, RequirementLinkDto[]>;
  coverageScores: Record<string, number>;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  onSelectIds?: (ids: Set<string>) => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  onEdit?: (requirement: RequirementDto) => void;
  onApprove?: (id: string) => void;
  onReject?: (id: string) => void;
}

const DEFAULT_COLUMNS: ColumnDef<RequirementDto>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'title', label: 'Название', width: 'minmax(200px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'type', label: 'Тип', width: '120px', sortable: true, visible: true, order: 2 },
  { key: 'priority', label: 'Приоритет', width: '100px', sortable: true, visible: true, order: 3 },
  { key: 'status', label: 'Статус', width: '110px', sortable: true, visible: true, order: 4 },
  { key: 'coverage', label: 'Покрытие', width: '100px', sortable: true, visible: true, order: 5 },
  { key: 'links', label: 'Связи', width: '80px', sortable: true, visible: true, order: 6 },
  { key: 'createdAt', label: 'Создан', width: '120px', sortable: true, visible: false, order: 7 },
  { key: 'actions', label: '', width: '50px', sortable: false, visible: true, order: 8 },
];

export const RequirementsTable: React.FC<RequirementsTableProps> = ({
  requirements,
  linksMap,
  coverageScores,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  onSelectIds,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
  onEdit,
  onApprove,
  onReject,
}) => {
  const requirementIds = requirements.map(r => r.id);

  const {
    columns,
    isLoaded,
    toggleColumnVisibility,
    moveColumn,
    resetSettings,
  } = useTableSettings<RequirementDto>('requirements-table', DEFAULT_COLUMNS);

  // Внутреннее состояние выделения
  const {
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
    setSelectedIds: internalSetSelectedIds,
  } = useTableSelection(requirementIds);

  // Используем внешнее или внутреннее состояние
  const selectedIds = externalSelectedIds ?? internalSelectedIds;
  const activeIsAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const activeIsIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const activeSelectAll = onSelectAll ?? internalSelectAll;
  const activeSelectRow = onSelectRow ?? internalSelectRow;
  const activeSetSelectedIds = onSelectIds ?? internalSetSelectedIds;

  // Состояние сортировки
  const [sortState, setSortState] = React.useState<SortState>({
    field: 'title',
    desc: false,
  });

  const handleSort = useCallback((field: string) => {
    setSortState(prev => ({
      field,
      desc: prev.field === field ? !prev.desc : true,
    }));
  }, []);

  // Сортировка требований
  const sortedRequirements = useMemo(() => {
    return [...requirements].sort((a, b) => {
      let valA: unknown;
      let valB: unknown;

      switch (sortState.field) {
        case 'coverage':
          valA = coverageScores[a.id] ?? 0;
          valB = coverageScores[b.id] ?? 0;
          break;
        case 'links':
          valA = (linksMap[a.id]?.length ?? 0);
          valB = (linksMap[b.id]?.length ?? 0);
          break;
        case 'createdAt':
          valA = new Date(a.createdAt).getTime();
          valB = new Date(b.createdAt).getTime();
          break;
        default:
          valA = a[sortState.field as keyof RequirementDto];
          valB = b[sortState.field as keyof RequirementDto];
      }

      if (typeof valA === 'string' && typeof valB === 'string') {
        valA = valA.toLowerCase();
        valB = valB.toLowerCase();
      }

      if (valA < valB) return sortState.desc ? 1 : -1;
      if (valA > valB) return sortState.desc ? -1 : 1;
      return 0;
    });
  }, [requirements, sortState, coverageScores, linksMap]);

  // Колонки с рендерерами
  const columnsWithRenderers = useMemo((): ColumnDef<RequirementDto>[] => {
    return columns.map(col => {
      if (col.key === 'checkbox') return col;

      return {
        ...col,
        render: (req: RequirementDto) => {
          switch (col.key) {
            case 'title':
              return (
                <TitleCell
                  title={req.title}
                  href={undefined}
                  onClick={() => onEdit?.(req)}
                />
              );

            case 'type':
              return (
                <span className={styles.typeBadge}>
                  {req.type || '—'}
                </span>
              );

            case 'priority':
              return (
                <span className={`${styles.priorityBadge} ${styles[req.priority?.toLowerCase() || 'medium']}`}>
                  {req.priority || 'MEDIUM'}
                </span>
              );

            case 'status':
              return <RequirementStatusBadge status={req.status} size="small" />;

            case 'coverage': {
              const coverage = coverageScores[req.id] ?? 0;
              const fillClass = coverage >= 90 ? styles.full : coverage >= 50 ? styles.partial : styles.low;
              return (
                <div className={styles.coverageBar} style={{ width: '60px' }}>
                  <div
                    className={`${styles.coverageFill} ${fillClass}`}
                    style={{ width: `${coverage}%` }}
                  />
                </div>
              );
            }

            case 'links': {
              const linksCount = linksMap[req.id]?.length ?? 0;
              return (
                <span className={styles.linksCount}>
                  {linksCount}
                </span>
              );
            }

            case 'createdAt':
              return (
                <span className={styles.dateCell}>
                  {new Date(req.createdAt).toLocaleDateString('ru-RU')}
                </span>
              );

            default:
              return null;
          }
        },
      };
    });
  }, [columns, onEdit, coverageScores, linksMap]);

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
    <DataTable<RequirementDto>
      data={sortedRequirements}
      columns={columnsWithRenderers}
      getItemId={(req) => req.id}
      selectedIds={selectedIds}
      onSelectRow={activeSelectRow}
      onSelectAll={activeSelectAll}
      onSelectIds={activeSetSelectedIds}
      isAllSelected={activeIsAllSelected}
      isIndeterminate={activeIsIndeterminate}
      sortState={sortState}
      onSort={handleSort}
      columnSettings={columnSettings}
      emptyMessage="Требования не найдены"
    />
  );
};