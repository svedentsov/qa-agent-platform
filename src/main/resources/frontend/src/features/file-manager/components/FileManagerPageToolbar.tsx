import React, { FC } from 'react';
import { FileUpload } from './FileUpload';
import styles from './FileManagerPageToolbar.module.css';

/**
 * @interface FileManagerPageToolbarProps
 * @description Пропсы для панели инструментов на странице файлового менеджера.
 */
interface FileManagerPageToolbarProps {
  /** @param onUpload - Колбэк, вызываемый при выборе файлов для загрузки. */
  onUpload: (files: File[]) => void;
  /** @param isUploading - Флаг, указывающий на процесс загрузки. */
  isUploading: boolean;
}

/**
 * Панель инструментов, отображаемая на странице файлового менеджера.
 * Содержит действия, специфичные для этой страницы, такие как загрузка файлов.
 * @param {FileManagerPageToolbarProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const FileManagerPageToolbar: FC<FileManagerPageToolbarProps> = ({ onUpload, isUploading }) => {
  return (
    <div className={styles.toolbar}>
      <FileUpload onUpload={onUpload} isUploading={isUploading} />
    </div>
  );
};
