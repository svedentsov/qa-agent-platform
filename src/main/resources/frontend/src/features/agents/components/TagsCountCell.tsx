import React, { useState, useCallback, useRef, useLayoutEffect } from 'react';
import { createPortal } from 'react-dom';
import tooltipStyles from '../../../components/shared/tooltip.module.css';
import { cspClassName } from '../../../security/cspDynamicStyles';
import styles from './TagsCountCell.module.css';

interface TagsCountCellProps {
  tags: string[];
}

export const TagsCountCell: React.FC<TagsCountCellProps> = ({ tags }) => {
  const [showTooltip, setShowTooltip] = useState(false);
  const [tooltipPos, setTooltipPos] = useState({ top: 0, left: 0 });
  const triggerRef = useRef<HTMLDivElement>(null);
  const tooltipRef = useRef<HTMLDivElement>(null);
  const tooltipRoot = document.getElementById('tooltip-root');

  const calculatePosition = useCallback(() => {
    if (!triggerRef.current || !tooltipRef.current) return;

    const triggerRect = triggerRef.current.getBoundingClientRect();
    const tooltipRect = tooltipRef.current.getBoundingClientRect();
    const space = 8;

    let top = triggerRect.top - tooltipRect.height - space;
    let left = triggerRect.left + (triggerRect.width - tooltipRect.width) / 2;

    if (left < space) left = space;
    if (left + tooltipRect.width > window.innerWidth - space) {
      left = window.innerWidth - tooltipRect.width - space;
    }
    if (top < space) {
      top = triggerRect.bottom + space;
    }

    setTooltipPos({ top, left });
  }, []);

  useLayoutEffect(() => {
    if (showTooltip) calculatePosition();
  }, [showTooltip, calculatePosition]);

  const count = tags.length;
  const content = count > 0 ? tags.join(', ') : 'Нет тегов';

  return (
    <>
      <div
        ref={triggerRef}
        className={styles.container}
        onMouseEnter={() => setShowTooltip(true)}
        onMouseLeave={() => setShowTooltip(false)}
      >
        <span className={styles.count}>{count}</span>
      </div>

      {tooltipRoot &&
        createPortal(
          <div
            ref={tooltipRef}
            className={cspClassName(
              { top: tooltipPos.top, left: tooltipPos.left },
              `${tooltipStyles.tooltipPortal} ${showTooltip ? tooltipStyles.visible : ''}`,
            )}
            role="tooltip"
          >
            <div className={tooltipStyles.tooltipBody}>{content}</div>
          </div>,
          tooltipRoot
        )}
    </>
  );
};

export default TagsCountCell;
