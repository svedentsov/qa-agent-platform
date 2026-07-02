import React, { FC } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Modal } from '../../../components/Modal';
import { CodeBlock } from '../../chat/components/CodeBlock';
import { api } from '../../../api';
import type { FileDto } from '../types/fileApiTypes';
import styles from './FileUploadProgress.module.css';

interface FileViewerModalProps {
  file: FileDto | null;
  onClose: () => void;
}

export const FileViewerModal: FC<FileViewerModalProps> = ({ file, onClose }) => {
  const { data: fileContent, isLoading: isContentLoading } = useQuery({
    queryKey: ['fileContent', file?.id],
    queryFn: () => file ? api.getFileContent(file.id) : Promise.resolve(''),
    enabled: !!file,
  });

  const getLanguage = (mimeType: string | undefined): string => {
    if (!mimeType) return 'text';
    if (mimeType.includes('java')) return 'java';
    if (mimeType.includes('javascript') || mimeType.includes('json')) return 'javascript';
    if (mimeType.includes('typescript')) return 'typescript';
    if (mimeType.includes('markdown')) return 'markdown';
    if (mimeType.includes('xml') || mimeType.includes('yaml') || mimeType.includes('yml')) return 'yaml';
    return 'text';
  };

  return (
    <Modal isOpen={!!file} onClose={onClose} title={file?.fileName || ''}>
      {isContentLoading ? (
        <div className={styles.centered}>
          <div className={styles.spinner} />
        </div>
      ) : (
        <CodeBlock language={getLanguage(file?.mimeType)}>
          {fileContent || ''}
        </CodeBlock>
      )}
    </Modal>
  );
};
