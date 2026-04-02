import React from 'react';
import { Book, FileText } from 'lucide-react';
import { ItemType } from '../types';
import styles from '../../../components/table/styles/Table.module.css';

export interface KnowledgeTitleCellProps {
  title: string;
  type: ItemType;
  onClick?: () => void;
  className?: string;
}

export const KnowledgeTitleCell: React.FC<KnowledgeTitleCellProps> = ({
  title,
  type,
  onClick,
  className = '',
}) => {
  const handleClick = (e: React.MouseEvent) => {
    e.preventDefault();
    onClick?.();
  };

  return (
    <div className={`${styles.titleCell} ${className}`}>
      <div style={{
        display: 'flex',
        alignItems: 'center',
        gap: '0.75rem',
        width: '100%',
      }}>
        <div style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          width: '32px',
          height: '32px',
          borderRadius: 'var(--radius)',
          backgroundColor: 'hsl(var(--muted) / 0.5)',
          color: 'hsl(var(--muted-foreground))',
          flexShrink: 0,
        }}>
          {type === 'page' ? <Book size={16} /> : <FileText size={16} />}
        </div>
        <a
          href="#"
          className={styles.titleLink}
          title={title}
          onClick={handleClick}
          onContextMenu={(e) => e.preventDefault()}
          style={{
            overflow: 'hidden',
            textOverflow: 'ellipsis',
            whiteSpace: 'nowrap',
          }}
        >
          {title}
        </a>
      </div>
    </div>
  );
};

export default KnowledgeTitleCell;