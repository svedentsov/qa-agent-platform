import React from 'react';
import { useDroppable } from '@dnd-kit/core';
import {
  SortableContext,
  verticalListSortingStrategy
} from '@dnd-kit/sortable';
import { IssueResponse, IssueStatus } from '../../types';
import { KanbanCard } from './KanbanCard';
import styles from './KanbanColumn.module.css';

interface KanbanColumnProps {
  id: IssueStatus;
  title: string;
  color: string;
  issues: IssueResponse[];
  onEditIssue: (issueId: string) => void;
  onCloneIssue?: (issueId: string) => void;
  onDeleteIssue?: (issueId: string) => void;
}

export const KanbanColumn: React.FC<KanbanColumnProps> = ({
  id,
  title,
  color,
  issues,
  onEditIssue,
  onCloneIssue,
  onDeleteIssue
}) => {
  const { setNodeRef, isOver } = useDroppable({
    id
  });

  return (
    <div
      ref={setNodeRef}
      className={`${styles.column} ${isOver ? styles.columnOver : ''}`}
    >
      <div className={styles.header} style={{ borderColor: color }}>
        <div className={styles.headerContent}>
          <div className={styles.colorDot} style={{ backgroundColor: color }} />
          <span className={styles.title}>{title}</span>
        </div>
        <span className={styles.count}>{issues.length}</span>
      </div>

      <div className={styles.cards}>
        <SortableContext
          items={issues.map(i => i.id)}
          strategy={verticalListSortingStrategy}
        >
          {issues.map(issue => (
            <KanbanCard
              key={issue.id}
              issue={issue}
              onEditIssue={onEditIssue}
              onCloneIssue={onCloneIssue}
              onDeleteIssue={onDeleteIssue}
            />
          ))}
        </SortableContext>
      </div>
    </div>
  );
};
