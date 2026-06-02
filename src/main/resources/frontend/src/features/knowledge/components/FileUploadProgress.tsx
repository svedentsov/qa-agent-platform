import React, { FC } from 'react';
import { CheckCircle, AlertCircle, Loader } from 'lucide-react';
import { UploadProgress } from '../../../types';
import { FileTypeIcon } from '../../../components/FileTypeIcon';
import { formatFileSize } from '../../../utils/formatters';
import styles from './FileUploadProgress.module.css';

interface FileUploadProgressProps {
  uploads: UploadProgress[];
}

export const FileUploadProgress: FC<FileUploadProgressProps> = ({ uploads }) => {
  return (
    <div className={styles.progressContainer}>
      <h3 className={styles.progressTitle}>Загрузки</h3>
      {uploads.map(upload => (
        <div key={upload.id} className={styles.progressItem}>
          <FileTypeIcon mimeType={upload.file.type} />
          <div className={styles.fileInfo}>
            <span className={styles.fileName}>{upload.file.name}</span>
            <span className={styles.fileSize}>{formatFileSize(upload.file.size)}</span>
          </div>
          <div className={styles.statusWrapper}>
            {upload.status === 'uploading' && (
              <div className={styles.progressBar}>
                <div className={styles.progressFill} style={{ width: `50%` }} />
              </div>
            )}
            {upload.status === 'success' && <CheckCircle size={20} className={styles.successIcon} />}
            {upload.status === 'error' && <AlertCircle size={20} className={styles.errorIcon} aria-label={upload.error} />}
            {upload.status === 'pending' && <Loader size={16} className={styles.pendingIcon} />}
          </div>
        </div>
      ))}
    </div>
  );
};
