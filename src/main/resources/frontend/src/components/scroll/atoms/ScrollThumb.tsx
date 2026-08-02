import React from 'react';
import styles from './ScrollThumb.module.css';

interface ScrollThumbProps {
  position: number;
  size: number;
  orientation?: 'vertical' | 'horizontal';
  onMouseDown: (e: React.MouseEvent) => void;
}

export const ScrollThumb: React.FC<ScrollThumbProps> = ({ position, size, orientation = 'vertical', onMouseDown }) => {
  const style = orientation === 'horizontal'
    ? { left: position, width: size }
    : { top: position, height: size };

  return (
    <div
      className={`${styles.thumb} ${orientation === 'horizontal' ? styles.thumbHorizontal : styles.thumbVertical}`}
      style={style}
      onMouseDown={onMouseDown}
      data-orientation={orientation}
      data-scrollbar-thumb="true"
    />
  );
};
