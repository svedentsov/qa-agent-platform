import React, { FC, ReactNode, useState, useRef, useLayoutEffect, useCallback } from 'react';
import { createPortal } from 'react-dom';
import styles from './Tooltip.module.css';

interface TooltipProps {
  children: ReactNode;
  content: ReactNode;
  position?: 'top' | 'bottom' | 'left' | 'right';
  disabled?: boolean;
}

export const Tooltip: FC<TooltipProps> = ({ children, content, position = 'top', disabled = false }) => {
  const [isVisible, setIsVisible] = useState(false);
  const [pos, setPos] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLDivElement>(null);
  const tooltipRef = useRef<HTMLDivElement>(null);
  const tooltipRoot = document.getElementById('tooltip-root');

  const handleMouseEnter = () => setIsVisible(true);
  const handleMouseLeave = () => setIsVisible(false);

  const calculatePosition = useCallback(() => {
    if (!triggerRef.current || !tooltipRef.current) return;
    const triggerRect = triggerRef.current.getBoundingClientRect();
    const tooltipRect = tooltipRef.current.getBoundingClientRect();
    const space = 8;
    let newPos = { top: 0, left: 0 };
    switch (position) {
      case 'bottom':
        newPos = { top: triggerRect.bottom + space, left: triggerRect.left + (triggerRect.width - tooltipRect.width) / 2 };
        break;
      case 'left':
        newPos = { top: triggerRect.top + (triggerRect.height - tooltipRect.height) / 2, left: triggerRect.left - tooltipRect.width - space };
        break;
      case 'right':
        newPos = { top: triggerRect.top + (triggerRect.height - tooltipRect.height) / 2, left: triggerRect.right + space };
        break;
      default:
        newPos = { top: triggerRect.top - tooltipRect.height - space, left: triggerRect.left + (triggerRect.width - tooltipRect.width) / 2 };
        break;
    }
    if (newPos.left < space) newPos.left = space;
    if (newPos.left + tooltipRect.width > window.innerWidth - space) newPos.left = window.innerWidth - tooltipRect.width - space;
    if (newPos.top < space) newPos.top = triggerRect.bottom + space;
    if (newPos.top + tooltipRect.height > window.innerHeight - space) newPos.top = triggerRect.top - tooltipRect.height - space;
    setPos(newPos);
  }, [position]);

  useLayoutEffect(() => {
    if (isVisible) calculatePosition();
  }, [isVisible, calculatePosition]);

  if (!tooltipRoot || disabled) return <>{children}</>;

  return (
    <div ref={triggerRef} className={styles.tooltipContainer} onMouseEnter={handleMouseEnter} onMouseLeave={handleMouseLeave}>
      {children}
      {createPortal(
        <div
          ref={tooltipRef}
          className={`${styles.tooltipContent} ${isVisible ? styles.visible : ''}`}
          style={{ top: `${pos.top}px`, left: `${pos.left}px` }}
          data-position={position}
          role="tooltip"
        >
          {content}
        </div>,
        tooltipRoot
      )}
    </div>
  );
};
