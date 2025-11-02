import React, { FC, useState, useCallback, useRef } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useFileList } from './useFileList';
import { useFileUpload } from './useFileUpload';
import { useFileManagerStore } from './useFileManagerStore';
import { useThemeStore } from '../../state/useThemeStore';
import { FileList } from './components/FileList';
import { FileManagerPageToolbar } from './components/FileManagerPageToolbar';
import { FileUploadProgress } from './components/FileUploadProgress';
import { PaginationControls } from './components/PaginationControls';
import { Modal } from '../../components/Modal';
import { CodeBlock } from '../chat/components/CodeBlock';
import { useDebounce } from '../../hooks/useDebounce';
import { api } from '../../api';
import { FileDto } from '../../types';
import { useSuperellipse } from '../../hooks/useSuperellipse';
import containerStyles from '../../components/SuperellipseContainer.module.css';
import styles from './FileManager.module.css';

/**
 * Компонент-страница для "Файлового менеджера", выступающий в роли оркестратора.
 * @returns {React.ReactElement}
 */
export const FileManagerPage: FC = () => {
  const [pagination, setPagination] = useState({ page: 0, size: 20 });
  const [sorting, setSorting] = useState({ id: 'createdAt', desc: true });
  const { searchTerm } = useFileManagerStore();
  const debouncedSearchTerm = useDebounce(searchTerm, 300);
  const [viewingFile, setViewingFile] = useState<FileDto | null>(null);

  const contentLayout = useThemeStore(state => state.contentLayout);
  const listWrapperRef = useRef<HTMLDivElement>(null);
  useSuperellipse(listWrapperRef);

  const {
    pageData, isLoading, error, deleteFiles
  } = useFileList(pagination.page, pagination.size, sorting, debouncedSearchTerm);

  const { uploads, uploadFilesAsync, isUploading } = useFileUpload();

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


  return (
    <div className={containerClass}>
        <div className={styles.pageHeader}>
            <h1 className={styles.pageTitle}>Файлы</h1>
            <FileManagerPageToolbar
                onUpload={(files: File[]) => uploadFilesAsync(files).then(() => {
                    setPagination(prev => ({ ...prev, page: 0 }));
                })}
                isUploading={isUploading}
            />
        </div>
      {uploads.length > 0 && <FileUploadProgress uploads={uploads} />}
      <div ref={listWrapperRef} className={`${styles.fileListContainer} ${containerStyles.container}`}>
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
