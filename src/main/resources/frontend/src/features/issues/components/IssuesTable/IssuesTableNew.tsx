import React, { useMemo, useCallback } from 'react';
import { IssueResponse } from '../../types';
import { useIssuesStore } from '../../store/useIssuesStore';
import {
  DataTable,
  ColumnDef,
  useTableSettings,
  useTableSelection,
  CHECKBOX_COLUMN_WIDTH,
  DATE_TIME_COLUMN_WIDTH,
  SortState,
  TitleCell,
  DateCell,
  AuthorCell,
} from '../../../../components/table';
import type { ContextMenuItem } from '../../../../components/menu';

import { InlineEditableIssueField } from './InlineEditableIssueField';
import styles from '../../../../components/table/styles/Table.module.css';

interface IssuesTableNewProps {
  issues: IssueResponse[];
  className?: string;
  onEdit: (issue: IssueResponse) => void;
  onClone?: (issue: IssueResponse) => void;
  onDelete: (issue: IssueResponse) => void;
  onBulkClone?: (issues: IssueResponse[]) => void;
  onBulkDelete?: (issues: IssueResponse[]) => void;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  onSelectIds?: (ids: Set<string>) => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  getAdditionalContextMenuItems?: (issue: IssueResponse, actionIssues: IssueResponse[]) => ContextMenuItem[];
  allColumns?: ColumnDef<IssueResponse>[];
  areColumnSettingsLoaded?: boolean;
  onToggleColumnVisibility?: (key: string) => void;
  onMoveColumn?: (key: string, direction: 'up' | 'down') => void;
  onResetSettings?: () => void;
}

export const ISSUE_DEFAULT_COLUMNS: ColumnDef<IssueResponse>[] = [
  { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
  { key: 'key', label: 'Номер', width: '90px', sortable: true, visible: true, order: 1 },
  { key: 'title', label: 'Название', width: 'minmax(320px, 3fr)', sortable: true, visible: true, order: 2 },
  { key: 'type', label: 'Тип', width: '110px', sortable: true, visible: true, order: 3 },
  { key: 'priority', label: 'Приоритет', width: '100px', sortable: true, visible: true, order: 4 },
  { key: 'status', label: 'Статус', width: '120px', sortable: true, visible: true, order: 5 },
  { key: 'assignee', label: 'Исполнитель', width: '130px', sortable: true, visible: true, order: 6 },
  { key: 'comments', label: 'Комментарии', width: '100px', sortable: true, visible: false, order: 7 },
  { key: 'createdAt', label: 'Создан', width: DATE_TIME_COLUMN_WIDTH, sortable: true, visible: false, order: 8 },
  { key: 'updatedAt', label: 'Обновлен', width: DATE_TIME_COLUMN_WIDTH, sortable: true, visible: true, order: 9 },
  { key: 'author', label: 'Автор', width: '110px', sortable: true, visible: false, order: 10 },
];

export const IssuesTableNew: React.FC<IssuesTableNewProps> = ({
  issues,
  className,
  onEdit,
  onClone,
  onDelete,
  onBulkClone,
  onBulkDelete,
  selectedIds: externalSelectedIds,
  onSelectRow,
  onSelectAll,
  onSelectIds,
  isAllSelected: externalIsAllSelected,
  isIndeterminate: externalIsIndeterminate,
  getAdditionalContextMenuItems,
  allColumns: externalAllColumns,
  areColumnSettingsLoaded,
  onToggleColumnVisibility,
  onMoveColumn,
  onResetSettings,
}) => {
  const updateIssue = useIssuesStore(state => state.updateIssue);
  const issueIds = issues.map(issue => issue.id);

  const {
    columns: internalColumns,
    isLoaded: areInternalColumnSettingsLoaded,
    toggleColumnVisibility: internalToggleColumnVisibility,
    moveColumn: internalMoveColumn,
    resetSettings: internalResetSettings,
  } = useTableSettings<IssueResponse>('issues-table', ISSUE_DEFAULT_COLUMNS);
  const columns = externalAllColumns ?? internalColumns;
  const isLoaded = externalAllColumns
    ? (areColumnSettingsLoaded ?? true)
    : areInternalColumnSettingsLoaded;
  const toggleColumnVisibility = onToggleColumnVisibility ?? internalToggleColumnVisibility;
  const moveColumn = onMoveColumn ?? internalMoveColumn;
  const resetSettings = onResetSettings ?? internalResetSettings;

  const {
    selectedIds: internalSelectedIds,
    isAllSelected: internalIsAllSelected,
    isIndeterminate: internalIsIndeterminate,
    selectAll: internalSelectAll,
    selectRow: internalSelectRow,
  } = useTableSelection(issueIds);

  const activeSelectedIds = externalSelectedIds ?? internalSelectedIds;
  const activeIsAllSelected = externalIsAllSelected ?? internalIsAllSelected;
  const activeIsIndeterminate = externalIsIndeterminate ?? internalIsIndeterminate;
  const activeSelectAll = onSelectAll ?? internalSelectAll;
  const activeSelectRow = onSelectRow ?? internalSelectRow;

  // TODO: Перенести сортировку в глобальный стор useIssuesStore
  const [sortState, setSortState] = React.useState<SortState>({ field: 'updatedAt', desc: true });

  const handleSort = useCallback((field: string) => {
    setSortState(prev => ({
      field,
      desc: prev.field === field ? !prev.desc : true
    }));
  }, []);

  const sortedIssues = useMemo(() => {
    return [...issues].sort((a, b) => {
      const valA = a[sortState.field as keyof IssueResponse];
      const valB = b[sortState.field as keyof IssueResponse];

      if (sortState.field === 'createdAt' || sortState.field === 'updatedAt') {
        const dateA = new Date(valA as string).getTime();
        const dateB = new Date(valB as string).getTime();
        return sortState.desc ? dateB - dateA : dateA - dateB;
      }

      if (sortState.field === 'comments') {
        const countA = a.commentCount ?? 0;
        const countB = b.commentCount ?? 0;
        return sortState.desc ? countB - countA : countA - countB;
      }

      if (typeof valA === 'string' && typeof valB === 'string') {
        return sortState.desc ? valB.localeCompare(valA, 'ru') : valA.localeCompare(valB, 'ru');
      }

      return 0;
    });
  }, [issues, sortState]);

  const handleFieldUpdate = useCallback(
    async (issueId: string, field: 'type' | 'priority' | 'status', value: string) => {
      await updateIssue(issueId, {
        id: issueId,
        [field]: value,
      });
    },
    [updateIssue]
  );

  const columnsWithRenderers = useMemo((): ColumnDef<IssueResponse>[] => {
    return columns.map(col => {
      if (col.key === 'checkbox') return col;

      return {
        ...col,
        render: (issue: IssueResponse) => {
          switch (col.key) {
            case 'key':
              return (
                <a
                  href={`/issues/${issue.id}`}
                  className={styles.titleLink}
                  title={issue.key}
                >
                  {issue.key}
                </a>
              );

            case 'title':
              return (
                <TitleCell
                  title={issue.title}
                  href={`/issues/${issue.id}`}
                  tags={issue.labels?.map(l => l.name)}
                  onMiddleClick={() => window.open(`/issues/${issue.id}`, '_blank')}
                />
              );

            case 'type':
              return (
                <InlineEditableIssueField
                  issueId={issue.id}
                  field="type"
                  value={issue.type}
                  onUpdate={handleFieldUpdate}
                />
              );

            case 'priority':
              return (
                <InlineEditableIssueField
                  issueId={issue.id}
                  field="priority"
                  value={issue.priority}
                  onUpdate={handleFieldUpdate}
                />
              );

            case 'status':
              return (
                <InlineEditableIssueField
                  issueId={issue.id}
                  field="status"
                  value={issue.status}
                  onUpdate={handleFieldUpdate}
                />
              );

            case 'assignee':
              return issue.assigneeName || issue.assignee?.displayName || issue.assigneeId ? (
                <AuthorCell author={issue.assigneeName || issue.assignee?.displayName || issue.assigneeId || ''} />
              ) : (
                <span className={styles.tableTextMuted}>—</span>
              );

            case 'comments':
              return <span className={`${styles.tableText} ${styles.tableNumeric}`}>{issue.commentCount || 0}</span>;

            case 'createdAt':
              return <DateCell date={issue.createdAt} />;

            case 'updatedAt':
              return <DateCell date={issue.updatedAt} />;

            case 'author':
              return <AuthorCell author={issue.createdBy} />;

            default:
              return null;
          }
        },
      };
    });
  }, [columns, handleFieldUpdate]);

  const handleEdit = useCallback((issue: IssueResponse) => {
    onEdit(issue);
  }, [onEdit]);

  const handleClone = useCallback((issue: IssueResponse) => {
    onClone?.(issue);
  }, [onClone]);

  const handleDelete = useCallback((issue: IssueResponse) => {
    onDelete(issue);
  }, [onDelete]);

  const columnSettings = externalAllColumns ? undefined : {
    allColumns: columns,
    onToggleVisibility: toggleColumnVisibility,
    onMoveColumn: moveColumn,
    onReset: resetSettings,
  };

  if (!isLoaded) {
    return <div className={styles.loading}>Загрузка...</div>;
  }

  return (
    <DataTable<IssueResponse>
      data={sortedIssues}
      columns={columnsWithRenderers}
      getItemId={(issue) => issue.id}
      onEdit={handleEdit}
      onClone={handleClone}
      onDelete={handleDelete}
      onBulkClone={onBulkClone}
      onBulkDelete={onBulkDelete}
      getAdditionalContextMenuItems={getAdditionalContextMenuItems}
      selectedIds={activeSelectedIds}
      onSelectRow={activeSelectRow}
      onSelectAll={activeSelectAll}
      onSelectIds={onSelectIds}
      isAllSelected={activeIsAllSelected}
      isIndeterminate={activeIsIndeterminate}
      sortState={sortState}
      onSort={handleSort}
      columnSettings={columnSettings}
      pagination={false}
      className={className}
      emptyMessage="Задачи не найдены"
    />
  );
};

export default IssuesTableNew;
