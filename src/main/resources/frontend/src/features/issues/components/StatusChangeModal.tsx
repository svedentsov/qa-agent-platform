import React, { useEffect, useState } from 'react';
import { X, Check } from 'lucide-react';
import { IssueStatus } from '../types';
import { StatusBadge } from './StatusBadge';
import toast from 'react-hot-toast';
import { issueErrorMessage } from '../issueErrorMessage';
import styles from './StatusChangeModal.module.css';

interface StatusChangeModalProps {
    isOpen: boolean;
    onClose: () => void;
    issueCount: number;
    currentStatus: IssueStatus | null;
    onSubmit: (status: IssueStatus) => Promise<void>;
}

const STATUS_ORDER: IssueStatus[] = [
    IssueStatus.OPEN,
    IssueStatus.IN_PROGRESS,
    IssueStatus.IN_REVIEW,
    IssueStatus.RESOLVED,
    IssueStatus.CLOSED,
    IssueStatus.BLOCKED,
    IssueStatus.REJECTED,
];

/**
 * Модальное окно изменения статуса задачи
 */
export const StatusChangeModal: React.FC<StatusChangeModalProps> = ({
    isOpen,
    onClose,
    issueCount,
    currentStatus,
    onSubmit,
}) => {
    const [selectedStatus, setSelectedStatus] = useState<IssueStatus>(currentStatus ?? IssueStatus.OPEN);
    const [isSubmitting, setIsSubmitting] = useState(false);

    useEffect(() => {
        if (isOpen) {
            setSelectedStatus(currentStatus ?? IssueStatus.OPEN);
            setIsSubmitting(false);
        }
    }, [currentStatus, isOpen]);

    const handleSubmit = async () => {
        if (currentStatus != null && selectedStatus === currentStatus) {
            onClose();
            return;
        }

        setIsSubmitting(true);

        try {
            await onSubmit(selectedStatus);
            toast.success(issueCount > 1
                ? `Статус обновлён для ${issueCount} задач`
                : 'Статус задачи обновлён');
            onClose();
        } catch (err) {
            toast.error(issueErrorMessage(err, 'Ошибка при изменении статуса'));
        } finally {
            setIsSubmitting(false);
        }
    };

    if (!isOpen) return null;

    return (
        <div className={styles.overlay} onClick={onClose}>
            <div
                className={styles.modal}
                role="dialog"
                aria-modal="true"
                aria-labelledby="issue-status-dialog-title"
                onClick={e => e.stopPropagation()}
            >
                <div className={styles.header}>
                    <h2 id="issue-status-dialog-title" className={styles.title}>
                        {issueCount > 1 ? `Изменить статус (${issueCount})` : 'Изменить статус задачи'}
                    </h2>
                    <button
                        type="button"
                        className={styles.closeButton}
                        onClick={onClose}
                        aria-label="Закрыть"
                        disabled={isSubmitting}
                    >
                        <X size={20} />
                    </button>
                </div>

                <div className={styles.content}>
                    <div className={styles.currentStatus}>
                        <span className={styles.label}>Текущий статус:</span>
                        {currentStatus == null
                            ? <span>Разные статусы</span>
                            : <StatusBadge status={currentStatus} size="md" />}
                    </div>

                    <div className={styles.statusGrid}>
                        {STATUS_ORDER.map(status => (
                            <button
                                type="button"
                                key={status}
                                className={`${styles.statusOption} ${selectedStatus === status ? styles.selected : ''}`}
                                onClick={() => setSelectedStatus(status)}
                                disabled={isSubmitting}
                                aria-pressed={selectedStatus === status}
                            >
                                <StatusBadge status={status} size="md" />
                            </button>
                        ))}
                    </div>
                </div>

                <div className={styles.actions}>
                    <button
                        type="button"
                        className={`${styles.button} ${styles.secondary}`}
                        onClick={onClose}
                        disabled={isSubmitting}
                    >
                        Отмена
                    </button>
                    <button
                        type="button"
                        className={`${styles.button} ${styles.primary}`}
                        onClick={handleSubmit}
                        disabled={isSubmitting}
                    >
                        <Check size={16} />
                        {isSubmitting ? 'Сохранение...' : 'Изменить статус'}
                    </button>
                </div>
            </div>
        </div>
    );
};
