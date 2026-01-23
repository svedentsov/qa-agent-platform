import React from 'react';
import { FileDto } from '../../../types';
import { FileCard } from './FileCard';
import { ArrowUpDown } from 'lucide-react';
import styles from './FileList.module.css';

interface FileListProps {
  files: FileDto[];
  sort: { id: string; desc: boolean };
  onSort: (columnId: string) => void;
  onDelete: (fileId: string) => void;
  onView: (file: FileDto) => void;
}

export const FileList: React.FC<FileListProps> = ({ files, sort, onSort, onDelete, onView }) => {

  const SortableHeader: React.FC<{ columnId: string; children: React.ReactNode }> = ({ columnId, children }) => (
    <button onClick={() => onSort(columnId)} className={styles.sortButton}>
      {children}
      {sort.id === columnId && (
        <ArrowUpDown size={14} style={{ transform: sort.desc ? 'rotate(0deg)' : 'rotate(180deg)', transition: 'transform 0.2s' }} />
      )}
    </button>
  );

  if (files.length === 0) {
    return <div className={styles.emptyState}>Файлы еще не загружены.</div>;
  }

  return (
    <div role="grid" aria-label="Список файлов" className={styles.fileGrid}>
      {/* Заголовок таблицы */}
      <div role="row" style={{ display: 'contents' }}>
          <div role="columnheader" className={styles.headerCell}>
              <SortableHeader columnId="fileName">Имя файла</SortableHeader>
          </div>
          <div role="columnheader" className={styles.headerCell}>
              <SortableHeader columnId="fileSize">Размер</SortableHeader>
          </div>
          <div role="columnheader" className={styles.headerCell}>
              <SortableHeader columnId="createdAt">Дата загрузки</SortableHeader>
          </div>
          <div role="columnheader" className={`${styles.headerCell} ${styles.actionsColumn}`}>
              Действия
          </div>
      </div>

      {/* Строки таблицы */}
      {files.map(file => (
        <FileCard
          key={file.id}
          file={file}
          onDelete={onDelete}
          onView={onView}
        />
      ))}
    </div>
  );
};
