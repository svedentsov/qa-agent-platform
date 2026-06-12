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
import { InlineEditableRequirementField } from './InlineEditableRequirementField';
import { naturalSortCompare } from '../../../../utils/formatters';
import styles from './styles/Traceability.module.css';
import tableStyles from '../../../../components/table/styles/Table.module.css';

// Функции для перевода типа и приоритета на русский
const getRequirementTypeLabel = (type: string | undefined): string => {
  switch (type) {
    case 'FUNCTIONAL': return 'Функциональный';
    case 'NON_FUNCTIONAL': return 'Нефункциональный';
    case 'BUSINESS_RULE': return 'Бизнес-правило';
    case 'CONSTRAINT': return 'Ограничение';
    case 'SECURITY': return 'Безопасность';
    case 'PERFORMANCE': return 'Производительность';
    case 'USABILITY': return 'Юзабилити';
    case 'AVAILABILITY': return 'Доступность';
    default: return type || '—';
  }
};

const getRequirementPriorityLabel = (priority: string | undefined): string => {
  switch (priority) {
    case 'CRITICAL': return 'Критический';
    case 'HIGH': return 'Высокий';
    case 'MEDIUM': return 'Средний';
    case 'LOW': return 'Низкий';
    case 'OPTIONAL': return 'Опциональный';
    default: return priority || 'Средний';
  }
};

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
  onClone?: (requirement: RequirementDto) => void;
  onDelete?: (requirement: RequirementDto) => void;
  onBulkClone?: (requirements: RequirementDto[]) => void;
  onBulkDelete?: (requirements: RequirementDto[]) => void;
  /** ID требований, для которых открыта панель деталей (выделяются) */
  detailingIds?: Set<string>;
  /** ID требований в процессе AI-поиска (для пульсации) */
  processingIds?: Set<string>;
  /** Callback при изменении отсортированного списка */
  onSortedRequirementsChange?: (sortedRequirements: RequirementDto[]) => void;
  onUpdateField?: (requirementId: string, field: 'type' | 'priority' | 'status', value: string) => Promise<void>;
}

const DEFAULT_COLUMNS: ColumnDef<RequirementDto>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'title', label: 'Название', width: 'minmax(200px, 2fr)', sortable: true, visible: true, order: 1 },
  { key: 'type', label: 'Тип', width: '160px', sortable: true, visible: true, order: 2 },
  { key: 'priority', label: 'Приоритет', width: '130px', sortable: true, visible: true, order: 3 },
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
  onClone,
  onDelete,
  onBulkClone,
  onBulkDelete,
  detailingIds,
  processingIds,
  onSortedRequirementsChange,
  onUpdateField,
}) => {
  const normalizePercent = (value: number | undefined): number => {
    if (value == null) return 0;
    return value <= 1 ? value * 100 : value;
  };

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
      desc: prev.field === field ? !prev.desc : false,
    }));
  }, []);

  // Сортировка требований
  const sortedRequirements = useMemo(() => {
    return [...requirements].sort((a, b) => {
      let valA: unknown;
      let valB: unknown;

      switch (sortState.field) {
        case 'coverage':
          valA = normalizePercent(coverageScores[a.id]);
          valB = normalizePercent(coverageScores[b.id]);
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
  }, [requirements, sortState, coverageScores, linksMap]);

  // Уведомляем родительский компонент об изменении отсортированного списка
  React.useEffect(() => {
    onSortedRequirementsChange?.(sortedRequirements);
  }, [sortedRequirements, onSortedRequirementsChange]);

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
              return onUpdateField ? (
                <InlineEditableRequirementField
                  requirementId={req.id}
                  field="type"
                  value={req.type}
                  onUpdate={onUpdateField}
                  plain
                  hidePillBorder
                />
              ) : (
                <span className={`${tableStyles.tableText} ${tableStyles.statusBadge} ${tableStyles.borderlessPill}`}>
                  {getRequirementTypeLabel(req.type)}
                </span>
              );

            case 'priority':
              return onUpdateField ? (
                <InlineEditableRequirementField
                  requirementId={req.id}
                  field="priority"
                  value={req.priority}
                  onUpdate={onUpdateField}
                  plain
                  hidePillBorder
                />
              ) : (
                <span className={`${tableStyles.tableText} ${tableStyles.statusBadge} ${tableStyles.borderlessPill}`}>
                  {getRequirementPriorityLabel(req.priority)}
                </span>
              );

            case 'status':
              return onUpdateField ? (
                <InlineEditableRequirementField
                  requirementId={req.id}
                  field="status"
                  value={req.status}
                  onUpdate={onUpdateField}
                />
              ) : (
                <RequirementStatusBadge status={req.status} size="small" className={tableStyles.statusBadge} />
              );

            case 'coverage': {
              const coverage = normalizePercent(coverageScores[req.id]);
              return <span className={styles.coverageValue}>{Math.round(coverage)}%</span>;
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
  }, [columns, onEdit, coverageScores, linksMap, onUpdateField]);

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
      onEdit={onEdit}
      onClone={onClone}
      onDelete={onDelete}
      onBulkClone={onBulkClone}
      onBulkDelete={onBulkDelete}
      detailingIds={detailingIds}
      processingIds={processingIds}
    />
  );
};
