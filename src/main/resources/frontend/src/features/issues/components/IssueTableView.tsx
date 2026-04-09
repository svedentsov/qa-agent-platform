import React from 'react';
import { IssueResponse } from '../types';
import { StatusBadge } from './StatusBadge';
import { formatRelativeTime } from '../utils/formatters';
import { User, Clock, MessageSquare } from 'lucide-react';
import styles from './IssueTableView.module.css';

interface IssueTableViewProps {
    issues: IssueResponse[];
    onIssueClick: (issueId: string) => void;
}

/**
 * Табличный вид списка задач
 */
export const IssueTableView: React.FC<IssueTableViewProps> = ({ issues, onIssueClick }) => {
    return (
        <div className={styles.tableContainer}>
            <table className={styles.table}>
                <thead>
                    <tr>
                        <th className={styles.headerCell}>Задача</th>
                        <th className={styles.headerCell}>Статус</th>
                        <th className={styles.headerCell}>Приоритет</th>
                        <th className={styles.headerCell}>Исполнитель</th>
                        <th className={styles.headerCell}>Комментарии</th>
                        <th className={styles.headerCell}>Обновлено</th>
                    </tr>
                </thead>
                <tbody>
                    {issues.map(issue => (
                        <tr 
                            key={issue.id} 
                            className={styles.row}
                            onClick={() => onIssueClick(issue.id)}
                        >
                            <td className={styles.cell}>
                                <div className={styles.issueInfo}>
                                    <span className={styles.key}>{issue.key}</span>
                                    <span className={styles.summary}>{issue.summary}</span>
                                </div>
                            </td>
                            <td className={styles.cell}>
                                <StatusBadge status={issue.status} size="sm" />
                            </td>
                            <td className={styles.cell}>
                                <span className={`${styles.priority} ${styles[issue.priority.toLowerCase()]}`}>
                                    {issue.priority}
                                </span>
                            </td>
                            <td className={styles.cell}>
                                <div className={styles.assignee}>
                                    <User size={14} className={styles.icon} />
                                    <span>{issue.assignee?.displayName || '—'}</span>
                                </div>
                            </td>
                            <td className={styles.cell}>
                                <div className={styles.comments}>
                                    <MessageSquare size={14} className={styles.icon} />
                                    <span>{issue.commentCount || 0}</span>
                                </div>
                            </td>
                            <td className={styles.cell}>
                                <div className={styles.updated}>
                                    <Clock size={14} className={styles.icon} />
                                    <span>{formatRelativeTime(issue.updatedAt)}</span>
                                </div>
                            </td>
                        </tr>
                    ))}
                </tbody>
            </table>
        </div>
    );
};