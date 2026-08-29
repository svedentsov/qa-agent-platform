import React from 'react';
import { FileText, FileCode2, FileJson, FileType, FileQuestion } from 'lucide-react';
import styles from './FileTypeIcon.module.css';

interface FileTypeIconProps {
  mimeType: string;
}

export const FileTypeIcon: React.FC<FileTypeIconProps> = ({ mimeType }) => {
  const getIcon = () => {
    if (mimeType.includes('java') || mimeType.includes('xml') || mimeType.includes('javascript') || mimeType.includes('html')) return <FileCode2 size={20} />;
    if (mimeType.includes('json') || mimeType.includes('csv') || mimeType.includes('yaml')) return <FileJson size={20} />;
    if (mimeType.includes('pdf') || mimeType.includes('word') || mimeType.includes('document')) return <FileText className={styles.documentIcon} size={20} />;
    if (mimeType.includes('markdown') || mimeType.includes('plain')) return <FileType size={20} />;
    return <FileQuestion size={20} />;
  };

  return <span className={styles.fileTypeIcon} aria-hidden="true">{getIcon()}</span>;
};
