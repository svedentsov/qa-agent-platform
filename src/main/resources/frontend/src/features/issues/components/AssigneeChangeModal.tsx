import React, { useEffect, useState } from 'react';
import { Check, X } from 'lucide-react';
import toast from 'react-hot-toast';
import { issueErrorMessage } from '../issueErrorMessage';
import styles from './StatusChangeModal.module.css';

interface AssigneeChangeModalProps {
    isOpen: boolean;
    onClose: () => void;
    issueCount: number;
    currentAssigneeId: string | null;
    onSubmit: (assigneeId: string | null) => Promise<void>;
}

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export const AssigneeChangeModal: React.FC<AssigneeChangeModalProps> = ({
    isOpen,
    onClose,
    issueCount,
    currentAssigneeId,
    onSubmit,
}) => {
    const [assigneeId, setAssigneeId] = useState(currentAssigneeId ?? '');
    const [validationError, setValidationError] = useState<string | null>(null);
    const [isSubmitting, setIsSubmitting] = useState(false);

    useEffect(() => {
        if (isOpen) {
            setAssigneeId(currentAssigneeId ?? '');
            setValidationError(null);
            setIsSubmitting(false);
        }
    }, [currentAssigneeId, isOpen]);

    if (!isOpen) return null;

    const handleSubmit = async () => {
        const normalized = assigneeId.trim();
        if (normalized && !UUID_PATTERN.test(normalized)) {
            setValidationError('Введите корректный UUID исполнителя');
            return;
        }

        setValidationError(null);
        setIsSubmitting(true);
        try {
            await onSubmit(normalized || null);
            toast.success(normalized
                ? (issueCount > 1 ? `Исполнитель назначен для ${issueCount} задач` : 'Исполнитель назначен')
                : (issueCount > 1 ? `Назначение снято с ${issueCount} задач` : 'Назначение снято'));
            onClose();
        } catch (err) {
            toast.error(issueErrorMessage(err, 'Ошибка при назначении исполнителя'));
        } finally {
            setIsSubmitting(false);
        }
    };

    return (
        <div className={styles.overlay} onClick={onClose}>
            <div
                className={styles.modal}
                role="dialog"
                aria-modal="true"
                aria-labelledby="issue-assignee-dialog-title"
                onClick={event => event.stopPropagation()}
            >
                <div className={styles.header}>
                    <h2 id="issue-assignee-dialog-title" className={styles.title}>
                        {issueCount > 1 ? `Назначить исполнителя (${issueCount})` : 'Назначить исполнителя'}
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
                    <div className={styles.field}>
                        <label className={styles.label} htmlFor="bulk-issue-assignee-id">
                            UUID исполнителя
                        </label>
                        <input
                            id="bulk-issue-assignee-id"
                            className={styles.input}
                            value={assigneeId}
                            onChange={event => setAssigneeId(event.target.value)}
                            placeholder="xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"
                            aria-invalid={validationError != null}
                            aria-describedby="bulk-issue-assignee-hint"
                            disabled={isSubmitting}
                            autoFocus
                        />
                        <span id="bulk-issue-assignee-hint" className={validationError ? styles.error : styles.hint}>
                            {validationError ?? 'Оставьте поле пустым, чтобы снять назначение'}
                        </span>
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
                        {isSubmitting ? 'Сохранение...' : 'Применить'}
                    </button>
                </div>
            </div>
        </div>
    );
};
