import React, { FC, ReactNode, useState, useCallback, useRef, useEffect, useId } from 'react';
import { createPortal } from 'react-dom';
import { useSidebarStore } from '../state/useSidebarStore';
import { cspClassName } from '../security/cspDynamicStyles';
import styles from './SidebarButton.module.css';
import tooltipStyles from './shared/tooltip.module.css';

interface SidebarButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
  icon?: ReactNode;
  label: string;
  isActive?: boolean;
  isSubItem?: boolean;
}

export const SidebarButton: FC<SidebarButtonProps> = ({
  icon,
  label,
  isActive,
  isSubItem,
  onBlur,
  onFocus,
  onMouseEnter,
  onMouseLeave,
  ...props
}) => {
  const isCollapsed = useSidebarStore(state => state.isCollapsed);
  const [showTooltip, setShowTooltip] = useState(false);
  const [tooltipPos, setTooltipPos] = useState({ top: 0, left: 0 });
  const containerRef = useRef<HTMLButtonElement>(null);
  const tooltipRef = useRef<HTMLDivElement>(null);
  const tooltipId = useId();
  const tooltipRoot = typeof document !== 'undefined' ? document.getElementById('tooltip-root') : null;

  const updateTooltipPosition = useCallback(() => {
    if (!containerRef.current || !isCollapsed) return;
    
    const triggerRect = containerRef.current.getBoundingClientRect();
    const space = 8;
    
    let top = triggerRect.top + (triggerRect.height / 2) - 12;
    let left = triggerRect.left + triggerRect.width + space;
    
    if (top < space) top = space;
    
    setTooltipPos({ top, left });
  }, [isCollapsed]);

  useEffect(() => {
    if (!isCollapsed) return;
    
    const rafId = requestAnimationFrame(() => {
      setTimeout(updateTooltipPosition, 50);
    });
    
    return () => {
      cancelAnimationFrame(rafId);
    };
  }, [isCollapsed, updateTooltipPosition]);

  const handleMouseEnter = useCallback(() => {
    if (isCollapsed) {
      updateTooltipPosition();
      setShowTooltip(true);
    }
  }, [isCollapsed, updateTooltipPosition]);

  const handleMouseLeave = useCallback(() => {
    setShowTooltip(false);
  }, []);

  const tooltipContent = (
    <div className={tooltipStyles.tooltipBody}>
      <span className={tooltipStyles.tooltipTitle}>{label}</span>
    </div>
  );

  return (
    <>
      <button
        ref={containerRef}
        className={`${styles.button} ${isActive ? styles.active : ''} ${isSubItem ? styles.subItem : ''}`}
        aria-label={label}
        aria-current={isActive ? 'page' : undefined}
        aria-describedby={isCollapsed && showTooltip ? tooltipId : undefined}
        data-button-height="auto"
        onFocus={(event) => {
          handleMouseEnter();
          onFocus?.(event);
        }}
        onBlur={(event) => {
          handleMouseLeave();
          onBlur?.(event);
        }}
        onMouseEnter={(event) => {
          handleMouseEnter();
          onMouseEnter?.(event);
        }}
        onMouseLeave={(event) => {
          handleMouseLeave();
          onMouseLeave?.(event);
        }}
        {...props}
      >
        {!isSubItem && <span className={styles.icon}>{icon}</span>}
        <span className={styles.label}>{label}</span>
      </button>
      
      {isCollapsed && tooltipRoot && createPortal(
        <div
          id={tooltipId}
          ref={tooltipRef}
          className={cspClassName(
            { top: tooltipPos.top, left: tooltipPos.left },
            `${tooltipStyles.tooltipPortal} ${showTooltip ? tooltipStyles.visible : ''}`,
          )}
          role="tooltip"
        >
          {tooltipContent}
        </div>,
        tooltipRoot
      )}
    </>
  );
};
