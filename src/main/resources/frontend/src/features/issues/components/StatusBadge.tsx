import React from 'react';
import { IssueStatus } from '../types';
import styles from './StatusBadge.module.css';

interface StatusBadgeProps {
    status: IssueStatus;
    size?: 'sm' | 'md' | 'lg';
    showLabel?: boolean;
    className?: string;
}

const statusConfig: Record<IssueStatus, { label: string; className: string }> = {
    [IssueStatus.OPEN]: { label: 'Открыто', className: styles.open },
    [IssueStatus.IN_PROGRESS]: { label: 'В работе', className: styles.inProgress },
    [IssueStatus.IN_REVIEW]: { label: 'На проверке', className: styles.inReview },
    [IssueStatus.RESOLVED]: { label: 'Решено', className: styles.resolved },
    [IssueStatus.CLOSED]: { label: 'Закрыто', className: styles.closed },
    [IssueStatus.REJECTED]: { label: 'Отклонено', className: styles.rejected },
    [IssueStatus.BLOCKED]: { label: 'Заблокировано', className: styles.blocked },
};

export const StatusBadge: React.FC<StatusBadgeProps> = ({ status, size = 'md', showLabel = true, className = '' }) => {
    const config = statusConfig[status] || statusConfig[IssueStatus.OPEN];

    return (
        <span className={`${styles.badge} ${config.className} ${styles[size]} ${className}`}>
            {showLabel && config.label}
        </span>
    );
};
