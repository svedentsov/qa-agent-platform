import React, {
  useCallback,
  useLayoutEffect,
  useRef,
  useState,
  useId,
} from 'react';
import { createPortal } from 'react-dom';
import { cspClassName } from '../../../security/cspDynamicStyles';
import tooltipStyles from '../../shared/tooltip.module.css';
import tableStyles from '../styles/Table.module.css';

export interface TableCellDetailsTooltipProps {
  children: React.ReactNode;
  content: React.ReactNode;
  className?: string;
}

/**
 * Detailed table-cell tooltip with the same portal positioning and slide-in
 * motion as the token usage cell.
 */
export const TableCellDetailsTooltip: React.FC<
TableCellDetailsTooltipProps
> = ({ children, className = '', content }) => {
  const [showTooltip, setShowTooltip] = useState(false);
  const [tooltipPos, setTooltipPos] = useState({ top: 0, left: 0 });
  const containerRef = useRef<HTMLSpanElement>(null);
  const tooltipRef = useRef<HTMLDivElement>(null);
  const tooltipRoot = document.getElementById('tooltip-root');
  const tooltipId = useId();

  const calculatePosition = useCallback(() => {
    if (!containerRef.current || !tooltipRef.current) return;

    const triggerRect = containerRef.current.getBoundingClientRect();
    const tooltipRect = tooltipRef.current.getBoundingClientRect();
    const space = 8;
    let top = triggerRect.top - tooltipRect.height - space;
    let left = triggerRect.left
      + (triggerRect.width - tooltipRect.width) / 2;

    if (left < space) left = space;
    if (left + tooltipRect.width > window.innerWidth - space) {
      left = window.innerWidth - tooltipRect.width - space;
    }
    if (top < space) {
      top = triggerRect.bottom + space;
    }
    if (top + tooltipRect.height > window.innerHeight - space) {
      top = triggerRect.top - tooltipRect.height - space;
    }

    setTooltipPos({ top, left });
  }, []);

  useLayoutEffect(() => {
    if (showTooltip) calculatePosition();
  }, [calculatePosition, showTooltip]);

  return (
    <>
      <span
        ref={containerRef}
        className={`${tableStyles.tooltipTrigger} ${className}`}
        data-table-cell-tooltip-owner="true"
        onMouseEnter={() => setShowTooltip(true)}
        onMouseLeave={() => setShowTooltip(false)}
        onFocus={() => setShowTooltip(true)}
        onBlur={() => setShowTooltip(false)}
        tabIndex={0}
        aria-describedby={showTooltip && tooltipRoot ? tooltipId : undefined}
      >
        {children}
      </span>
      {tooltipRoot && createPortal(
        <div
          id={tooltipId}
          ref={tooltipRef}
          className={cspClassName(
            { top: tooltipPos.top, left: tooltipPos.left },
            `${tooltipStyles.tooltipPortal} ${tableStyles.tableTooltipPortal} ${
              showTooltip ? tooltipStyles.visible : ''
            }`,
          )}
          role="tooltip"
        >
          {content}
        </div>,
        tooltipRoot,
      )}
    </>
  );
};

export default TableCellDetailsTooltip;
