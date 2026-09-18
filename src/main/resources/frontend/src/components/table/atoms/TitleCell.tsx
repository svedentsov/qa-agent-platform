import React from 'react';
import styles from '../styles/Table.module.css';

export interface TitleCellProps {
  title: string;
  href?: string;
  target?: React.HTMLAttributeAnchorTarget;
  rel?: string;
  tags?: string[];
  onClick?: (e: React.MouseEvent) => void;
  onMiddleClick?: () => void;
  isDetailing?: boolean;
  className?: string;
}

export const TitleCell: React.FC<TitleCellProps> = ({
  title,
  href,
  target,
  rel,
  tags,
  onClick,
  onMiddleClick,
  isDetailing = false,
  className = '',
}) => {
  const handleClick = (e: React.MouseEvent) => {
    // Modifier clicks and native links without an onClick handler keep the
    // browser's default navigation behavior.
    if (e.shiftKey || e.ctrlKey || e.metaKey || !onClick) {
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
        target={target}
        rel={rel}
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
