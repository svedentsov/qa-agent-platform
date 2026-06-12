import React from 'react';
import { useSortable } from '@dnd-kit/sortable';
import { CSS } from '@dnd-kit/utilities';
import { ContextMenu } from '../../../../components/table';
import type { ContextMenuItem } from '../../../../components/table';
import { IssueResponse, IssuePriority, IssueType } from '../../types';
import { Flag, MessageSquare, Clock, Pencil, Copy, Trash2 } from 'lucide-react';
import styles from './KanbanCard.module.css';

const PRIORITY_COLORS: Record<IssuePriority, string> = {
  [IssuePriority.CRITICAL]: '#ef4444',
  [IssuePriority.HIGH]: '#f97316',
  [IssuePriority.MEDIUM]: '#eab308',
  [IssuePriority.LOW]: '#22c55e'
};

const TYPE_ICONS: Record<IssueType, string> = {
  [IssueType.ISSUE]: '📋',
  [IssueType.FEATURE]: '✨',
  [IssueType.IMPROVEMENT]: '🔧',
  [IssueType.AGENT_ISSUE]: '🤖',
  [IssueType.EPIC]: '🎯',
  [IssueType.SUB_TASK]: '☑️',
  [IssueType.BUG]: '🐛'
};

interface KanbanCardProps {
  issue: IssueResponse;
  onEditIssue: (issueId: string) => void;
  onCloneIssue?: (issueId: string) => void;
  onDeleteIssue?: (issueId: string) => void;
  isDragging?: boolean;
}

export const KanbanCard: React.FC<KanbanCardProps> = ({
  issue,
  onEditIssue,
  onCloneIssue,
  onDeleteIssue,
  isDragging = false
}) => {
  const {
    attributes,
    listeners,
    setNodeRef,
    transform,
    transition,
    isDragging: isSorting
  } = useSortable({
    id: issue.id,
    disabled: isDragging
  });

  const style: React.CSSProperties = {
    transform: isDragging ? undefined : CSS.Transform.toString(transform),
    transition
  };

  const priorityColor = PRIORITY_COLORS[issue.priority] || PRIORITY_COLORS[IssuePriority.MEDIUM];
  const typeEmoji = TYPE_ICONS[issue.type] || TYPE_ICONS[IssueType.ISSUE];

  const formatDate = (dateStr: string | null) => {
    if (!dateStr) return null;
    const date = new Date(dateStr);
    const now = new Date();
    const diffMs = date.getTime() - now.getTime();
    const diffDays = Math.ceil(diffMs / (1000 * 60 * 60 * 24));

    if (diffDays < 0) {
      return { text: `${Math.abs(diffDays)} дн. назад`, overdue: true };
    }
    if (diffDays === 0) {
      return { text: 'Сегодня', overdue: false };
    }
    if (diffDays === 1) {
      return { text: 'Завтра', overdue: false };
    }
    if (diffDays <= 7) {
      return { text: `${diffDays} дн.`, overdue: false };
    }
    return { text: date.toLocaleDateString('ru-RU', { day: 'numeric', month: 'short' }), overdue: false };
  };

  const dueDateInfo = issue.dueDate ? formatDate(issue.dueDate) : null;
  const isOverdue = dueDateInfo?.overdue;

  const menuItems: ContextMenuItem[] = [
    { key: 'edit', label: 'Редактировать', icon: <Pencil size={14} />, onClick: () => onEditIssue(issue.id) },
    ...(onCloneIssue ? [{ key: 'clone', label: 'Клонировать', icon: <Copy size={14} />, onClick: () => onCloneIssue(issue.id) }] : []),
    ...(onDeleteIssue ? [{ key: 'delete', label: 'Удалить', icon: <Trash2 size={14} />, onClick: () => onDeleteIssue(issue.id), variant: 'danger' as const }] : []),
  ];

  const handleClick = () => {
    if (!isDragging && !isSorting) {
      onEditIssue(issue.id);
    }
  };

  return (
    <div
      ref={isDragging ? undefined : setNodeRef}
      style={style}
      className={`${styles.card} ${isSorting ? styles.draggingSource : ''} ${isDragging ? styles.dragOverlay : ''}`}
      data-button-height="auto"
      {...(!isDragging ? attributes : {})}
      {...(!isDragging ? listeners : {})}
    >
      <ContextMenu items={menuItems}>
        <div onClick={handleClick}>
        <div className={styles.header}>
          <span className={styles.typeIcon}>{typeEmoji}</span>
          <span className={styles.key}>{issue.key}</span>
        </div>

        <div className={styles.title}>{issue.title}</div>

        {issue.labels && issue.labels.length > 0 && (
          <div className={styles.labels}>
            {issue.labels.slice(0, 3).map(label => (
              <span
                key={label.id}
                className={styles.label}
                style={{ backgroundColor: `${label.color}30`, color: label.color }}
              >
                {label.name}
              </span>
            ))}
            {issue.labels.length > 3 && (
              <span className={styles.moreLabels}>+{issue.labels.length - 3}</span>
            )}
          </div>
        )}

        <div className={styles.footer}>
          <div className={styles.footerLeft}>
            {issue.assignee && (
              <div className={styles.assignee} title={issue.assignee.displayName}>
                {issue.assignee.displayName.charAt(0).toUpperCase()}
              </div>
            )}
          </div>

          <div className={styles.footerRight}>
            <div className={styles.priority} style={{ color: priorityColor }}>
              <Flag size={12} fill={priorityColor} />
            </div>

            {issue.commentCount > 0 && (
              <div className={styles.commentCount}>
                <MessageSquare size={12} />
                <span>{issue.commentCount}</span>
              </div>
            )}

            {dueDateInfo && (
              <div className={`${styles.dueDate} ${isOverdue ? styles.overdue : ''}`}>
                <Clock size={12} />
                <span>{dueDateInfo.text}</span>
              </div>
            )}

            {issue.estimatedHours && (
              <div className={styles.estimate}>
                <Clock size={12} />
                <span>{issue.estimatedHours}ч</span>
              </div>
            )}
          </div>
        </div>
        </div>
      </ContextMenu>
    </div>
  );
};
