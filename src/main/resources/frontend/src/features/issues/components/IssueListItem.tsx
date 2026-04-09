import React from 'react';
import { Calendar, Clock, MessageSquare, User } from 'lucide-react';
import { IssueResponse } from '../types';
import { StatusBadge } from './StatusBadge';
import { formatDate, formatRelativeTime } from '../utils/formatters';
import styles from './IssueListItem.module.css';

interface IssueListItemProps {
    issue: IssueResponse;
    isSelected?: boolean;
    onClick?: () => void;
}

export const IssueListItem: React.FC<IssueListItemProps> = ({ issue, isSelected, onClick }) => {
    return (
        <div
            className={`${styles.item} ${isSelected ? styles.selected : ''}`}
            onClick={onClick}
        >
            <div className={styles.header}>
                <div className={styles.title}>
                    <span className={styles.key}>{issue.key}</span>
                    <h4 className={styles.summary}>{issue.summary}</h4>
                </div>
                <StatusBadge status={issue.status} size="sm" />
            </div>

            <div className={styles.meta}>
                <div className={styles.metaRow}>
                    <User size={14} className={styles.icon} />
                    <span className={styles.assignee}>
                        {issue.assignee?.displayName || 'Не назначен'}
                    </span>
                </div>

                <div className={styles.metaRow}>
                    <Calendar size={14} className={styles.icon} />
                    <span className={styles.date}>
                        {formatDate(issue.createdAt)}
                    </span>
                </div>

                <div className={styles.metaRow}>
                    <Clock size={14} className={styles.icon} />
                    <span className={styles.relativeTime}>
                        {formatRelativeTime(issue.updatedAt)}
                    </span>
                </div>

                {issue.commentCount > 0 && (
                    <div className={styles.metaRow}>
                        <MessageSquare size={14} className={styles.icon} />
                        <span className={styles.commentCount}>
                            {issue.commentCount}
                        </span>
                    </div>
                )}
            </div>

            {issue.labels && issue.labels.length > 0 && (
                <div className={styles.labels}>
                    {issue.labels.slice(0, 3).map(label => (
                        <span key={label.id} className={styles.label} style={{ backgroundColor: label.color + '20', color: label.color }}>
                            {label.name}
                        </span>
                    ))}
                    {issue.labels.length > 3 && (
                        <span className={styles.moreLabels}>+{issue.labels.length - 3}</span>
                    )}
                </div>
            )}
        </div>
    );
};
