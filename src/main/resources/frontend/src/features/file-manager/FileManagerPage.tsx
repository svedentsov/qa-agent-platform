import React, { FC, useState, useCallback, DragEvent, useEffect } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useFileList } from './useFileList';
import { useFileUpload } from './useFileUpload';
import { useFileManagerStore } from './useFileManagerStore';
import { useThemeStore } from '../../state/useThemeStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { FileList } from './components/FileList';
import { FileUploadProgress } from './components/FileUploadProgress';
import { PaginationControls } from './components/PaginationControls';
import { Modal } from '../../components/Modal';
import { CodeBlock } from '../chat/components/CodeBlock';
import { useDebounce } from '../../hooks/useDebounce';
import { api } from '../../api';
import { FileDto } from '../../types';
import styles from './FileManager.module.css';

/**
 * Компонент-страница для "Файлового менеджера", выступающий в роли оркестратора.
 * Управляет состоянием Drag-and-Drop, пагинацией, сортировкой и отображением данных.
 * @returns {React.ReactElement}
 */
export const FileManagerPage: FC = () => {
  const [pagination, setPagination] = useState({ page: 0, size: 20 });
  const [sorting, setSorting] = useState({ id: 'createdAt', desc: true });
  const { searchTerm, isDragging, setIsDragging } = useFileManagerStore();
  const debouncedSearchTerm = useDebounce(searchTerm, 300);
  const [viewingFile, setViewingFile] = useState<FileDto | null>(null);
  const setTitle = usePageTitleStore(state => state.setTitle);

  const contentLayout = useThemeStore(state => state.contentLayout);

  useEffect(() => {
    setTitle('Файловый менеджер');
    return () => {
      setTitle(null); // Очищаем заголовок при уходе со страницы
    };
  }, [setTitle]);

  const {
    pageData, isLoading, error, deleteFiles
  } = useFileList(pagination.page, pagination.size, sorting, debouncedSearchTerm);

  const { uploads, uploadFilesAsync } = useFileUpload();

  const { data: fileContent, isLoading: isContentLoading } = useQuery({
    queryKey: ['fileContent', viewingFile?.id],
    queryFn: () => viewingFile ? api.getFileContent(viewingFile.id) : Promise.resolve(''),
    enabled: !!viewingFile,
  });

  const handleDelete = useCallback((fileIds: string[]) => {
    if (window.confirm(`Вы уверены, что хотите удалить ${fileIds.length} файл(а)?`)) {
      deleteFiles(fileIds);
    }
  }, [deleteFiles]);

  const handleSort = useCallback((columnId: string) => {
    setSorting(current => ({
      id: columnId,
      desc: current.id === columnId ? !current.desc : false,
    }));
  }, []);

  // --- Обработчики для Drag-and-Drop на уровне страницы ---
  const handleDragEnter = (e: DragEvent<HTMLDivElement>) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(true);
  };

  const handleDragLeave = (e: DragEvent<HTMLDivElement>) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(false);
  };

  const handleDrop = (e: DragEvent<HTMLDivElement>) => {
    e.preventDefault();
    e.stopPropagation();
    setIsDragging(false);
    if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
      uploadFilesAsync(Array.from(e.dataTransfer.files));
    }
  };


  const renderContent = () => {
    if (isLoading) return <div className={styles.centered}><div className={styles.spinner} /></div>;
    if (error) return <div className={styles.centered}><div className={styles.errorAlert}>{error.message}</div></div>;
    return (
        <>
            <FileList
                files={pageData?.content ?? []}
                sort={sorting}
                onSort={handleSort}
                onDelete={(fileId) => handleDelete([fileId])}
                onView={setViewingFile}
            />
            {pageData && pageData.totalPages > 1 && (
                <PaginationControls
                    page={pagination.page}
                    totalPages={pageData.totalPages}
                    onPageChange={(p) => setPagination(prev => ({...prev, page: p}))}
                />
            )}
        </>
    );
  };

  const containerClass = `${styles.fileManagerContainer} ${contentLayout === 'centered' ? styles.centeredLayout : ''}`;
  const fileListContainerClass = `${styles.fileListContainer} ${isDragging ? styles.dragging : ''}`;


  return (
    <div
      className={containerClass}
      onDragEnter={handleDragEnter}
      onDragOver={handleDragEnter}
      onDragLeave={handleDragLeave}
      onDrop={handleDrop}
    >
      {uploads.length > 0 && <FileUploadProgress uploads={uploads} />}
      <div className={fileListContainerClass}>
        {renderContent()}
      </div>
      <Modal isOpen={!!viewingFile} onClose={() => setViewingFile(null)} title={viewingFile?.fileName || ''}>
        {isContentLoading
          ? <div className={styles.centered}><div className={styles.spinner}/></div>
          : <CodeBlock language={viewingFile?.mimeType.includes('java') ? 'java' : 'text'}>{fileContent || ""}</CodeBlock>
        }
      </Modal>
    </div>
  );
};
