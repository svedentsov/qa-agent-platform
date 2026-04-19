import React from 'react';
import { ScrollThumb } from '../atoms/ScrollThumb';
import styles from './ScrollBar.module.css';

interface ScrollBarProps {
  scrollTop: number;
  scrollHeight: number;
  containerHeight: number;
  orientation?: 'vertical' | 'horizontal';
  onScroll: (scrollTop: number) => void;
}

export const ScrollBar: React.FC<ScrollBarProps> = ({
  scrollTop,
  scrollHeight,
  containerHeight,
  orientation = 'vertical',
  onScroll
}) => {
  const maxScroll = scrollHeight - containerHeight;
  
  if (maxScroll <= 0) {
    return null;
  }

  const scrollRatio = scrollTop / maxScroll;
  const thumbSize = Math.max(20, (containerHeight / scrollHeight) * containerHeight);
  const thumbPosition = scrollRatio * (containerHeight - thumbSize);

  const handleTrackClick = (e: React.MouseEvent) => {
    e.stopPropagation();
    e.preventDefault();
    const rect = e.currentTarget.getBoundingClientRect();
    const clickOffset = orientation === 'horizontal'
      ? e.clientX - rect.left
      : e.clientY - rect.top;
    const trackSize = orientation === 'horizontal' ? rect.width : rect.height;
    const newScrollTop = (clickOffset / trackSize) * scrollHeight - containerHeight / 2;
    onScroll(Math.max(0, Math.min(newScrollTop, maxScroll)));
  };

  const handleThumbMouseDown = (e: React.MouseEvent) => {
    e.preventDefault();
    e.stopPropagation();
    const startPointer = orientation === 'horizontal' ? e.clientX : e.clientY;
    const startScrollTop = scrollTop;
    const previousUserSelect = document.body.style.userSelect;
    const previousWebkitUserSelect = (document.body.style as CSSStyleDeclaration & { webkitUserSelect: string }).webkitUserSelect;
    document.body.style.userSelect = 'none';
    (document.body.style as CSSStyleDeclaration & { webkitUserSelect: string }).webkitUserSelect = 'none';
    window.getSelection()?.removeAllRanges();

    const handleMouseMove = (moveEvent: MouseEvent) => {
      moveEvent.preventDefault();
      const currentPointer = orientation === 'horizontal' ? moveEvent.clientX : moveEvent.clientY;
      const deltaPointer = currentPointer - startPointer;
      const deltaScroll = (deltaPointer / containerHeight) * scrollHeight;
      onScroll(Math.max(0, Math.min(startScrollTop + deltaScroll, maxScroll)));
    };

    const handleMouseUp = () => {
      document.body.style.userSelect = previousUserSelect;
      (document.body.style as CSSStyleDeclaration & { webkitUserSelect: string }).webkitUserSelect = previousWebkitUserSelect;
      document.removeEventListener('mousemove', handleMouseMove);
      document.removeEventListener('mouseup', handleMouseUp);
    };

    document.addEventListener('mousemove', handleMouseMove);
    document.addEventListener('mouseup', handleMouseUp);
  };

  return (
    <div 
      className={`${styles.scrollBar} ${orientation === 'horizontal' ? styles.scrollBarHorizontal : styles.scrollBarVertical}`}
      onClick={handleTrackClick}
      style={orientation === 'horizontal' ? { width: containerHeight } : { height: containerHeight }}
    >
      <ScrollThumb
        position={thumbPosition}
        size={thumbSize}
        orientation={orientation}
        onMouseDown={handleThumbMouseDown}
      />
    </div>
  );
};
