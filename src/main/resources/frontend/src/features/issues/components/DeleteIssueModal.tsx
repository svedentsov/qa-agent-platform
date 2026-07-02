import React, { useState } from 'react';
import { X, AlertTriangle, Trash2 } from 'lucide-react';
import toast from 'react-hot-toast';
import { issueErrorMessage } from '../issueErrorMessage';
import styles from './DeleteIssueModal.module.css';

interface DeleteIssueModalProps {
    isOpen: boolean;
    onClose: () => void;
    issueId: string;
    issueKey: string;
    onDeleted: () => void;
}

/**
 * Модальное окно подтверждения удаления задачи
 */
export const DeleteIssueModal: React.FC<DeleteIssueModalProps> = ({
    isOpen,
    onClose,
    issueId,
    issueKey,
    onDeleted
}) => {
    const [confirmText, setConfirmText] = useState('');
    const [isSubmitting, setIsSubmitting] = useState(false);

    const isConfirmed = confirmText.trim().toUpperCase() === issueKey.toUpperCase();

    const handleDelete = async () => {
        if (!isConfirmed) return;

        setIsSubmitting(true);

        try {
            // TODO: Вызвать API метод удаления задачи
            await new Promise(resolve => setTimeout(resolve, 700));
            toast.success(`Задача ${issueKey} успешно удалена`);
            onDeleted();
            onClose();
        } catch (err) {
            toast.error(issueErrorMessage(err, 'Ошибка при удалении задачи'));
        } finally {
            setIsSubmitting(false);
            setConfirmText('');
        }
    };

    if (!isOpen) return null;

    return (
        <div className={styles.overlay} onClick={onClose}>
            <div className={styles.modal} onClick={e => e.stopPropagation()}>
                <div className={styles.header}>
                    <div className={styles.warningIcon}>
                        <AlertTriangle size={24} />
                    </div>
                    <h2 className={styles.title}>Удалить задачу?</h2>
                    <button className={styles.closeButton} onClick={onClose}>
                        <X size={20} />
                    </button>
                </div>

                <div className={styles.content}>
                    <p className={styles.warningText}>
                        Вы собираетесь <strong>безвозвратно удалить</strong> задачу <span className={styles.issueKey}>{issueKey}</span>
                    </p>
                    <p className={styles.description}>
                        Это действие нельзя отменить. Все комментарии, вложения и история изменений будут удалены.
                    </p>

                    <div className={styles.field}>
                        <label className={styles.label}>
                            Для подтверждения введите код задачи: <strong>{issueKey}</strong>
                        </label>
                        <input
                            type="text"
                            className={`${styles.input} ${isConfirmed ? styles.valid : ''}`}
                            value={confirmText}
                            onChange={e => setConfirmText(e.target.value)}
                            placeholder={issueKey}
                            disabled={isSubmitting}
                            autoComplete="off"
                            spellCheck={false}
                            autoFocus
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
                        className={`${styles.button} ${styles.danger}`}
                        onClick={handleDelete}
                        disabled={!isConfirmed || isSubmitting}
                    >
                        <Trash2 size={16} />
                        {isSubmitting ? 'Удаление...' : 'Удалить задачу'}
                    </button>
                </div>
            </div>
        </div>
    );
};
