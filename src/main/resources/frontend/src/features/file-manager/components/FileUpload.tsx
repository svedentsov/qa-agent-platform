import React, { FC, useRef, ChangeEvent } from 'react';
import { Upload } from 'lucide-react';
import styles from './FileManagerPageToolbar.module.css';

interface FileUploadProps {
  onUpload: (files: File[]) => void;
  isUploading: boolean;
  isDragging: boolean;
}

export const FileUpload: FC<FileUploadProps> = ({ onUpload, isUploading, isDragging }) => {
  const fileInputRef = useRef<HTMLInputElement>(null);

  const handleFiles = (files: FileList | null) => {
    if (files && files.length > 0) {
      onUpload(Array.from(files));
    }
  };

  const handleFileChange = (event: ChangeEvent<HTMLInputElement>) => {
    handleFiles(event.target.files);
  };

  return (
    <>
      <input
        type="file"
        multiple
        ref={fileInputRef}
        onChange={handleFileChange}
        style={{ display: 'none' }}
        accept=".txt,.md,.json,.csv,.pdf,.docx,.doc,.java,.log,.xml,.yaml,.yml"
        disabled={isUploading}
      />
      <div className={`${styles.dropzone} ${isDragging ? styles.dragging : ''}`}>
        <button
          className={styles.uploadButton}
          onClick={() => fileInputRef.current?.click()}
          disabled={isUploading}
        >
          <Upload size={16} />
          {isUploading ? 'Загрузка...' : 'Загрузить файлы'}
        </button>
      </div>
    </>
  );
};
