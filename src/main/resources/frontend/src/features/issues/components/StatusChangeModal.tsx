import React, { useState } from 'react';
import { X, Check } from 'lucide-react';
import { IssueStatus } from '../types';
import { StatusBadge } from './StatusBadge';
import toast from 'react-hot-toast';
import { issueErrorMessage } from '../issueErrorMessage';
import styles from './StatusChangeModal.module.css';

interface StatusChangeModalProps {
    isOpen: boolean;
    onClose: () => void;
    issueId: string;
    currentStatus: IssueStatus;
    onStatusChanged: () => void;
}

/**
 * Модальное окно изменения статуса задачи
 */
export const StatusChangeModal: React.FC<StatusChangeModalProps> = ({
    isOpen,
    onClose,
    issueId,
    currentStatus,
    onStatusChanged
}) => {
    const [selectedStatus, setSelectedStatus] = useState<IssueStatus>(currentStatus);
    const [comment, setComment] = useState('');
    const [isSubmitting, setIsSubmitting] = useState(false);

    const statusOrder = [
        IssueStatus.OPEN,
        IssueStatus.IN_PROGRESS,
        IssueStatus.IN_REVIEW,
        IssueStatus.RESOLVED,
        IssueStatus.CLOSED
    ];

    const handleSubmit = async () => {
        if (selectedStatus === currentStatus) {
            onClose();
            return;
        }

        setIsSubmitting(true);

        try {
            // TODO: Вызвать API метод изменения статуса
            await new Promise(resolve => setTimeout(resolve, 500));
            toast.success(`Статус изменен на ${selectedStatus}`);
            onStatusChanged();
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
            <div className={styles.modal} onClick={e => e.stopPropagation()}>
                <div className={styles.header}>
                    <h2 className={styles.title}>Изменить статус задачи</h2>
                    <button className={styles.closeButton} onClick={onClose}>
                        <X size={20} />
                    </button>
                </div>

                <div className={styles.content}>
                    <div className={styles.currentStatus}>
                        <span className={styles.label}>Текущий статус:</span>
                        <StatusBadge status={currentStatus} size="md" />
                    </div>

                    <div className={styles.statusGrid}>
                        {statusOrder.map(status => (
                            <button
                                key={status}
                                className={`${styles.statusOption} ${selectedStatus === status ? styles.selected : ''}`}
                                onClick={() => setSelectedStatus(status)}
                                disabled={isSubmitting}
                            >
                                <StatusBadge status={status} size="md" />
                            </button>
                        ))}
                    </div>

                    <div className={styles.field}>
                        <label className={styles.label}>Комментарий (необязательно)</label>
                        <textarea
                            className={styles.textarea}
                            value={comment}
                            onChange={e => setComment(e.target.value)}
                            placeholder="Укажите причину изменения статуса..."
                            rows={3}
                            disabled={isSubmitting}
                        />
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
