import React, { FC } from 'react';
import { Trash2 } from 'lucide-react';
import { FileDto } from '../../../types';
import { formatFileSize, formatDate } from '../../../utils/formatters';
import { FileTypeIcon } from '../../../components/FileTypeIcon';
import styles from './FileCard.module.css';

interface FileCardProps {
  file: FileDto;
  onDelete: (fileId: string) => void;
  onView: (file: FileDto) => void;
}

export const FileCard: FC<FileCardProps> = ({ file, onDelete, onView }) => {
  return (
    <div
        role="row"
        className={styles.row}
        onClick={() => onView(file)}
        onKeyDown={(e) => (e.key === 'Enter' || e.key === ' ') && onView(file)}
        tabIndex={0}
        aria-label={`Просмотреть файл ${file.fileName}`}
    >
      <div role="gridcell" className={styles.fileNameCell}>
        <div className={styles.iconWrapper}>
            <FileTypeIcon mimeType={file.mimeType} />
        </div>
        <span>{file.fileName}</span>
      </div>

      <div role="gridcell" className={styles.fileDetailCell}>
          {formatFileSize(file.fileSize)}
      </div>

      <div role="gridcell" className={styles.fileDetailCell}>
          {formatDate(file.createdAt)}
      </div>

      <div role="gridcell" className={styles.actionsCell} onClick={e => e.stopPropagation()}>
        <button
          className={`${styles.actionButton} ${styles.deleteButton}`}
          onClick={() => onDelete(file.id)}
          aria-label={`Удалить файл ${file.fileName}`}
          tabIndex={0}
          title="Удалить"
        >
          <Trash2 size={16} />
        </button>
      </div>
    </div>
  );
};
