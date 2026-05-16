import React from 'react';
import { ScrollThumb } from '../atoms/ScrollThumb';
import styles from './ScrollBar.module.css';

interface ScrollBarProps {
  scrollTop: number;
  scrollHeight: number;
  containerHeight: number;
  trackSize?: number;
  orientation?: 'vertical' | 'horizontal';
  onScroll: (scrollTop: number) => void;
  onDragChange?: (isDragging: boolean) => void;
}

export const ScrollBar: React.FC<ScrollBarProps> = ({
  scrollTop,
  scrollHeight,
  containerHeight,
  trackSize = containerHeight,
  orientation = 'vertical',
  onScroll,
  onDragChange
}) => {
  const maxScroll = scrollHeight - containerHeight;
  
  if (maxScroll <= 0) {
    return null;
  }

  const scrollRatio = scrollTop / maxScroll;
  const thumbSize = Math.max(20, (containerHeight / scrollHeight) * trackSize);
  const thumbTravel = Math.max(1, trackSize - thumbSize);
  const thumbPosition = scrollRatio * thumbTravel;

  const handleTrackClick = (e: React.MouseEvent) => {
    e.stopPropagation();
    e.preventDefault();
    const rect = e.currentTarget.getBoundingClientRect();
    const clickOffset = orientation === 'horizontal'
      ? e.clientX - rect.left
      : e.clientY - rect.top;
    const measuredTrackSize = orientation === 'horizontal' ? rect.width : rect.height;
    const measuredThumbSize = Math.max(20, (containerHeight / scrollHeight) * measuredTrackSize);
    const measuredThumbTravel = Math.max(1, measuredTrackSize - measuredThumbSize);
    const newScrollTop = ((clickOffset - measuredThumbSize / 2) / measuredThumbTravel) * maxScroll;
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
    onDragChange?.(true);

    const handleMouseMove = (moveEvent: MouseEvent) => {
      moveEvent.preventDefault();
      const currentPointer = orientation === 'horizontal' ? moveEvent.clientX : moveEvent.clientY;
      const deltaPointer = currentPointer - startPointer;
      const deltaScroll = (deltaPointer / thumbTravel) * maxScroll;
      onScroll(Math.max(0, Math.min(startScrollTop + deltaScroll, maxScroll)));
    };

    const handleMouseUp = () => {
      document.body.style.userSelect = previousUserSelect;
      (document.body.style as CSSStyleDeclaration & { webkitUserSelect: string }).webkitUserSelect = previousWebkitUserSelect;
      onDragChange?.(false);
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
      style={orientation === 'horizontal' ? { width: trackSize } : { height: trackSize }}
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
