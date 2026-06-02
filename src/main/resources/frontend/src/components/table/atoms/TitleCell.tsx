import React from 'react';
import styles from '../styles/Table.module.css';

export interface TitleCellProps {
  title: string;
  href?: string;
  tags?: string[];
  onClick?: (e: React.MouseEvent) => void;
  onMiddleClick?: () => void;
  isDetailing?: boolean;
  className?: string;
}

export const TitleCell: React.FC<TitleCellProps> = ({
  title,
  href,
  tags,
  onClick,
  onMiddleClick,
  isDetailing = false,
  className = '',
}) => {
  const handleClick = (e: React.MouseEvent) => {
    // Ctrl+ЛКМ - браузер сам откроет в новой вкладке
    if (e.shiftKey || e.ctrlKey || e.metaKey) {
      return;
    }
    e.preventDefault();
    onClick?.(e);
  };

  const handleMouseDown = (e: React.MouseEvent) => {
  };

  return (
    <div className={`${styles.titleCell} ${className}`}>
      <a
        href={href}
        className={styles.titleLink}
        title={title}
        onClick={handleClick}
        onMouseDown={handleMouseDown}
      >
        {title}
      </a>
      {tags && tags.length > 0 && (
        <span className={styles.tags} title={tags.join(', ')}>
          {tags.slice(0, 2).join(', ')}
          {tags.length > 2 && ` +${tags.length - 2}`}
        </span>
      )}
    </div>
  );
};

export default TitleCell;
