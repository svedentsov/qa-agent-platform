import React, { FC } from 'react';
import { SearchInput } from '../../../components/SearchInput';
import { FileUpload } from './FileUpload';
import { useFileManagerStore } from '../useFileManagerStore';
import { useFileUpload } from '../useFileUpload';
import styles from './FileManagerHeaderToolbar.module.css';

/**
 * Единая панель инструментов для страницы "Файловый менеджер".
 * Отображается в глобальном заголовке и содержит все действия для страницы:
 * поиск и загрузку файлов. Использует хуки для управления своим состоянием.
 * @returns {React.ReactElement}
 */
export const FileManagerHeaderToolbar: FC = () => {
  const { searchTerm, setSearchTerm, isDragging } = useFileManagerStore();
  const { uploadFilesAsync, isUploading } = useFileUpload();

  const handleUpload = (files: File[]) => {
    uploadFilesAsync(files);
  };

  return (
    <div className={styles.toolbar}>
        <div className={styles.searchWrapper}>
            <SearchInput
                value={searchTerm}
                onChange={setSearchTerm}
                placeholder="Поиск по файлам..."
                isAlwaysHighlighted={!!searchTerm}
            />
        </div>
        <FileUpload onUpload={handleUpload} isUploading={isUploading} isDragging={isDragging} />
    </div>
  );
};
