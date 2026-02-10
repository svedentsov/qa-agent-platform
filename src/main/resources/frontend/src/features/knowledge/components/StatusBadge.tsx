import React, { FC } from 'react';
import { Loader2, CheckCircle2, AlertCircle, Clock } from 'lucide-react';
import { Tooltip } from '../../../components/Tooltip';
import styles from '../KnowledgeBase.module.css';

interface StatusBadgeProps {
    status?: string;
    error?: string;
}

export const StatusBadge: FC<StatusBadgeProps> = ({ status, error }) => {
    switch (status) {
        case 'SUCCESS':
            return (
                <Tooltip content="Проиндексировано и доступно AI">
                    <div className={`${styles.statusBadge} ${styles.statusSuccess}`}>
                        <CheckCircle2 size={18} />
                    </div>
                </Tooltip>
            );
        case 'INDEXING':
            return (
                <Tooltip content="Идет обработка и создание эмбеддингов">
                    <div className={`${styles.statusBadge} ${styles.statusIndexing}`}>
                        <Loader2 size={18} className="animate-spin" />
                    </div>
                </Tooltip>
            );
        case 'FAILED':
            return (
                <Tooltip content={error || 'Ошибка индексации'}>
                    <div className={`${styles.statusBadge} ${styles.statusFailed}`}>
                        <AlertCircle size={18} />
                    </div>
                </Tooltip>
            );
        default:
            return (
                <Tooltip content="Ожидает индексации">
                    <div className={`${styles.statusBadge} ${styles.statusPending}`}>
                        <Clock size={18} />
                    </div>
                </Tooltip>
            );
    }
};
