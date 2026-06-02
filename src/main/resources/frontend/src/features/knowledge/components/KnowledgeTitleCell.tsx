import React from 'react';
import styles from '../../../components/table/styles/Table.module.css';

export interface KnowledgeTitleCellProps {
  title: string;
  onClick?: () => void;
  className?: string;
}

export const KnowledgeTitleCell: React.FC<KnowledgeTitleCellProps> = ({
  title,
  onClick,
  className = '',
}) => {
  const handleClick = (e: React.MouseEvent) => {
    if (e.shiftKey || e.ctrlKey || e.metaKey) {
      return;
    }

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
