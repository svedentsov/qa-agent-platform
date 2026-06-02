import React, { useCallback, useMemo, useState } from 'react';
import { Clock, MessageSquare, User } from 'lucide-react';
import { IssueResponse } from '../types';
import { DataTable, ColumnDef } from '../../../components/table';
import { StatusBadge } from './StatusBadge';
import { formatRelativeTime } from '../utils/formatters';
import styles from './IssuesGrid.module.css';

interface IssuesGridProps {
  issues: IssueResponse[];
  onEdit: (issueId: string) => void;
  onClone?: (issue: IssueResponse) => void;
  onDelete?: (issue: IssueResponse) => void;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
}

export const IssuesGrid: React.FC<IssuesGridProps> = ({
  issues,
  onEdit,
  onClone,
  onDelete,
  selectedIds: externalSelectedIds,
  onSelectRow: externalOnSelectRow,
}) => {
  const [internalSelectedIds, setInternalSelectedIds] = useState<Set<string>>(new Set());
  const selectedIds = externalSelectedIds ?? internalSelectedIds;

  const setSelectedIds = useCallback((ids: Set<string>) => {
    setInternalSelectedIds(new Set(ids));
  }, []);

  const handleSelectRow = useCallback((id: string) => {
    if (externalOnSelectRow) {
      externalOnSelectRow(id);
      return;
    }

    setInternalSelectedIds(prev => {
      const next = new Set(prev);
      if (next.has(id)) {
        next.delete(id);
      } else {
        next.add(id);
      }
      return next;
    });
  }, [externalOnSelectRow]);

  const columns = useMemo<ColumnDef<IssueResponse>[]>(() => [
    {
      key: 'key',
      label: 'Р—Р°РґР°С‡Р°',
      width: '350px',
      sortable: true,
      visible: true,
      order: 0,
      render: (issue) => (
        <div className={styles.issueInfo}>
          <span className={styles.key}>{issue.key}</span>
          <span className={styles.summary}>{issue.summary}</span>
        </div>
      )
    },
    {
      key: 'status',
      label: 'РЎС‚Р°С‚СѓСЃ',
      width: '120px',
      sortable: true,
      visible: true,
      order: 1,
      render: (issue) => <StatusBadge status={issue.status} size="sm" />
    },
    {
      key: 'priority',
      label: 'РџСЂРёРѕСЂРёС‚РµС‚',
      width: '120px',
      sortable: true,
      visible: true,
      order: 2,
      render: (issue) => (
        <span className={`${styles.priority} ${styles[issue.priority.toLowerCase()]}`}>
          {issue.priority}
        </span>
      )
    },
    {
      key: 'assignee',
      label: 'РСЃРїРѕР»РЅРёС‚РµР»СЊ',
      width: '180px',
      sortable: true,
      visible: true,
      order: 3,
      render: (issue) => (
        <div className={styles.assignee}>
          <User size={14} className={styles.icon} />
          <span>{issue.assignee?.displayName || '—'}</span>
        </div>
      )
    },
    {
      key: 'commentCount',
      label: 'РљРѕРјРјРµРЅС‚Р°СЂРёРё',
      width: '120px',
      sortable: true,
      visible: true,
      order: 4,
      render: (issue) => (
        <div className={styles.comments}>
          <MessageSquare size={14} className={styles.icon} />
          <span>{issue.commentCount || 0}</span>
        </div>
      )
    },
    {
      key: 'updatedAt',
      label: 'РћР±РЅРѕРІР»РµРЅРѕ',
      width: '150px',
      sortable: true,
      visible: true,
      order: 5,
      render: (issue) => (
        <div className={styles.updated}>
          <Clock size={14} className={styles.icon} />
          <span>{formatRelativeTime(issue.updatedAt)}</span>
        </div>
      )
    },
  ], []);

  const handleRowClick = useCallback((issue: IssueResponse) => {
    onEdit(issue.id);
  }, [onEdit]);

  const handleEdit = useCallback((issue: IssueResponse) => {
    onEdit(issue.id);
  }, [onEdit]);

  const handleClone = useCallback((issue: IssueResponse) => {
    onClone?.(issue);
  }, [onClone]);

  const handleDelete = useCallback((issue: IssueResponse) => {
    onDelete?.(issue);
  }, [onDelete]);

  return (
    <DataTable
      data={issues}
      columns={columns}
      getItemId={issue => issue.id}
      selectedIds={selectedIds}
      onRowClick={handleRowClick}
      onSelectRow={handleSelectRow}
      onSelectIds={setSelectedIds}
      onEdit={handleEdit}
      onClone={handleClone}
      onDelete={handleDelete}
      className={styles.gridContainer}
    />
  );
};
