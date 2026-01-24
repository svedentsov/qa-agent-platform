import React, { FC } from 'react';
import { FileText, X } from 'lucide-react';
import styles from './ChatInput.module.css';

interface AttachmentPreviewProps {
    count: number;
    onClear: () => void;
}

/**
 * Отображает индикатор прикрепленных файлов.
 */
export const AttachmentPreview: FC<AttachmentPreviewProps> = ({ count, onClear }) => {
    if (count === 0) return null;

    return (
        <div className={styles.attachmentPill} role="group" aria-label="Прикрепленные файлы">
            <FileText size={16} aria-hidden="true" />
            <span className={styles.attachmentName}>
                Прикреплено файлов: {count}
            </span>
            <button
                type="button"
                className={styles.removeAttachmentButton}
                onClick={onClear}
                aria-label="Удалить все прикрепленные файлы"
            >
                <X size={14} />
            </button>
        </div>
    );
};