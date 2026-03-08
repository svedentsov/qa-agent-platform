import React from 'react';
import { ItemType } from '../types';
import styles from '../../../components/table/styles/Table.module.css';

export interface ContentPreviewCellProps {
  type: ItemType;
  content?: string;
  mimeType?: string;
  className?: string;
}

export const ContentPreviewCell: React.FC<ContentPreviewCellProps> = ({
  type,
  content,
  mimeType,
  className = '',
}) => {
  const preview = type === 'page'
    ? (content?.substring(0, 100) || '')
    : (mimeType || 'Файл');

  return (
    <div 
      className={`${styles.cell} ${className}`}
      style={{
        color: 'hsl(var(--muted-foreground))',
        overflow: 'hidden',
        textOverflow: 'ellipsis',
        whiteSpace: 'nowrap',
      }}
      title={preview}
    >
      {preview}
    </div>
  );
};

export default ContentPreviewCell;