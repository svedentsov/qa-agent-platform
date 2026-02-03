import React, { FC } from 'react';
import { FileUpload } from './FileUpload';
import styles from './FileManagerPageToolbar.module.css';

interface FileManagerPageToolbarProps {
  onUpload: (files: File[]) => void;
  isUploading: boolean;
}

export const FileManagerPageToolbar: FC<FileManagerPageToolbarProps> = ({ onUpload, isUploading }) => {
  return (
    <div className={styles.toolbar}>
      <FileUpload onUpload={onUpload} isUploading={isUploading} />
    </div>
  );
};
