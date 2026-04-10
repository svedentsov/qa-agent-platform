import React, { useCallback, useState, useMemo, useRef } from 'react';
import { Pencil, Copy, Trash2 } from 'lucide-react';
import { IssueResponse } from '../types';
import { DataTable, ColumnDef, ContextMenu, ContextMenuItem, useSelectionHandlers, SelectionRect } from '../../../components/table';
import { StatusBadge } from './StatusBadge';
import { formatRelativeTime } from '../utils/formatters';
import { User, Clock, MessageSquare } from 'lucide-react';
import styles from './IssuesGrid.module.css';
import tableStyles from '../../../components/table/styles/Table.module.css';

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
    const gridContainerRef = useRef<HTMLDivElement>(null);
    const [internalSelectedIds, setInternalSelectedIds] = useState<Set<string>>(new Set());

    const selectedIds = externalSelectedIds ?? internalSelectedIds;

    const setSelectedIds = useCallback((ids: Set<string>) => {
        setInternalSelectedIds(ids);
    }, []);

    const handleSelectRow = useCallback((id: string) => {
        if (externalOnSelectRow) {
            externalOnSelectRow(id);
        } else {
            setInternalSelectedIds(prev => {
                const next = new Set(prev);
                if (next.has(id)) {
                    next.delete(id);
                } else {
                    next.add(id);
                }
                return next;
            });
        }
    }, [externalOnSelectRow]);

    const {
        handleMouseDown: handleRowMouseDown,
        handleMouseEnter: handleRowMouseEnter,
        handleMouseMove,
        dragState,
    } = useSelectionHandlers({
        items: issues,
        getItemId: (issue: IssueResponse) => issue.id,
        selectedIds,
        onSelectIds: setSelectedIds,
        onSelectRow: externalOnSelectRow,
        containerRef: gridContainerRef,
    });

    const { isSelecting: isDragSelecting, hasDragged, selectionRect } = dragState;

    const getContextMenuItems = (issue: IssueResponse): ContextMenuItem[] => [
        { label: 'Редактировать', icon: <Pencil size={14} />, onClick: () => onEdit(issue.id) },
        ...(onClone ? [{ label: 'Клонировать', icon: <Copy size={14} />, onClick: () => onClone(issue) }] : []),
        ...(onDelete ? [{ label: 'Удалить', icon: <Trash2 size={14} />, onClick: () => onDelete(issue), danger: true }] : []),
    ];

    const columns = useMemo<ColumnDef<IssueResponse>[]>(() => [
        {
            id: 'key',
            header: 'Задача',
            width: 350,
            cell: (issue) => (
                <div className={styles.issueInfo}>
                    <span className={styles.key}>{issue.key}</span>
                    <span className={styles.summary}>{issue.summary}</span>
                </div>
            ),
            sortable: true,
        },
        {
            id: 'status',
            header: 'Статус',
            width: 120,
            cell: (issue) => <StatusBadge status={issue.status} size="sm" />,
            sortable: true,
        },
        {
            id: 'priority',
            header: 'Приоритет',
            width: 120,
            cell: (issue) => (
                <span className={`${styles.priority} ${styles[issue.priority.toLowerCase()]}`}>
                    {issue.priority}
                </span>
            ),
            sortable: true,
        },
        {
            id: 'assignee',
            header: 'Исполнитель',
            width: 180,
            cell: (issue) => (
                <div className={styles.assignee}>
                    <User size={14} className={styles.icon} />
                    <span>{issue.assignee?.displayName || '—'}</span>
                </div>
            ),
            sortable: true,
        },
        {
            id: 'commentCount',
            header: 'Комментарии',
            width: 120,
            cell: (issue) => (
                <div className={styles.comments}>
                    <MessageSquare size={14} className={styles.icon} />
                    <span>{issue.commentCount || 0}</span>
                </div>
            ),
            sortable: true,
        },
        {
            id: 'updatedAt',
            header: 'Обновлено',
            width: 150,
            cell: (issue) => (
                <div className={styles.updated}>
                    <Clock size={14} className={styles.icon} />
                    <span>{formatRelativeTime(issue.updatedAt)}</span>
                </div>
            ),
            sortable: true,
        },
    ], []);

    const handleRowClick = useCallback((issue: IssueResponse, e: React.MouseEvent) => {
        if (hasDragged) {
            e.preventDefault();
            return;
        }

        if (e.ctrlKey || e.metaKey) {
            e.preventDefault();
            window.open(`/issues/${issue.id}/edit`, '_blank');
            return;
        }

        onEdit(issue.id);
    }, [hasDragged, onEdit]);

    return (
        <div 
            ref={gridContainerRef}
            className={`${styles.gridContainer} ${isDragSelecting ? tableStyles.dragSelecting : ''}`}
            onMouseMove={handleMouseMove}
        >
            <DataTable
                data={issues}
                columns={columns}
                selectedIds={selectedIds}
                onRowClick={handleRowClick}
                onRowMouseDown={handleRowMouseDown}
                onRowMouseEnter={handleRowMouseEnter}
                renderRowWrapper={(issue, children) => (
                    <ContextMenu
                        key={issue.id}
                        items={getContextMenuItems(issue)}
                        trigger="contextmenu"
                    >
                        {children}
                    </ContextMenu>
                )}
            />

            <SelectionRect
                rect={selectionRect}
                isActive={isDragSelecting}
                hasDragged={hasDragged}
            />
        </div>
    );
};