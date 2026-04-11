import React from 'react';
import { IssueResponse } from '../types';
import { Flag, Calendar, User, MessageSquare } from 'lucide-react';
import styles from './IssuesListView.module.css';

interface IssuesListViewProps {
  issues: IssueResponse[];
  onEdit: (issueId: string) => void;
  onDelete?: (issue: IssueResponse) => void;
}

const STATUS_LABELS: Record<string, string> = {
  OPEN: 'Открыто',
  IN_PROGRESS: 'В работе',
  IN_REVIEW: 'На проверке',
  RESOLVED: 'Решено',
  CLOSED: 'Закрыто',
  BLOCKED: 'Заблокировано',
  REJECTED: 'Отклонено'
};

const PRIORITY_COLORS: Record<string, string> = {
  CRITICAL: '#ef4444',
  HIGH: '#f97316',
  MEDIUM: '#eab308',
  LOW: '#22c55e'
};

const STATUS_COLORS: Record<string, string> = {
  OPEN: '#3b82f6',
  IN_PROGRESS: '#f59e0b',
  IN_REVIEW: '#8b5cf6',
  RESOLVED: '#10b981',
  CLOSED: '#6b7280',
  BLOCKED: '#ef4444',
  REJECTED: '#dc2626'
};

export const IssuesListView: React.FC<IssuesListViewProps> = ({
  issues,
  onEdit,
  onDelete
}) => {
  const formatDate = (dateStr: string | null) => {
    if (!dateStr) return '-';
    return new Date(dateStr).toLocaleDateString('ru-RU', {
      day: 'numeric',
      month: 'short',
      year: 'numeric'
    });
  };

  return (
    <div className={styles.list}>
      {issues.map(issue => (
        <div
          key={issue.id}
          className={styles.item}
          onClick={() => onEdit(issue.id)}
        >
          <div className={styles.main}>
            <div className={styles.key}>{issue.key}</div>
            <div className={styles.title}>{issue.title}</div>
          </div>
          
          <div className={styles.meta}>
            <div 
              className={styles.status} 
              style={{ color: STATUS_COLORS[issue.status] || '#6c757d' }}
            >
              {STATUS_LABELS[issue.status] || issue.status}
            </div>
            <div 
              className={styles.priority}
              style={{ color: PRIORITY_COLORS[issue.priority] || '#6c757d' }}
            >
              <Flag size={12} />
              {issue.priority}
            </div>
            {issue.assignee && (
              <div className={styles.assignee}>
                <User size={12} />
                {issue.assignee.displayName}
              </div>
            )}
            {issue.dueDate && (
              <div className={styles.dueDate}>
                <Calendar size={12} />
                {formatDate(issue.dueDate)}
              </div>
            )}
            {issue.commentCount > 0 && (
              <div className={styles.comments}>
                <MessageSquare size={12} />
                {issue.commentCount}
              </div>
            )}
          </div>
        </div>
      ))}
    </div>
  );
};