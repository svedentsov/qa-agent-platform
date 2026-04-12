import React, { useCallback, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { AgentCategory, CategoryInfo } from '../../../types';
import tooltipStyles from '../../../components/shared/tooltip.module.css';
import { CategoryBadge } from './CategoryBadge';
import styles from './CategoryCell.module.css';

interface CategoryCellProps {
  category?: AgentCategory;
  categoryInfo?: CategoryInfo;
  onClick?: () => void;
  size?: 'sm' | 'md' | 'lg';
}

export const CategoryCell: React.FC<CategoryCellProps> = ({ category, categoryInfo, onClick, size = 'sm' }) => {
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

  const tooltipText = useMemo(() => {
    if (!category) return 'Без категории';
    return categoryInfo?.description || categoryInfo?.displayName || category;
  }, [category, categoryInfo]);

  return (
    <>
      <div
        ref={triggerRef}
        className={styles.container}
        onMouseEnter={() => setShowTooltip(true)}
        onMouseLeave={() => setShowTooltip(false)}
      >
        {category ? (
          <CategoryBadge
            category={category}
            categoryInfo={categoryInfo}
            size={size}
            onClick={onClick}
            showNativeTitle={false}
          />
        ) : (
          <span className={styles.empty}>—</span>
        )}
      </div>

      {tooltipRoot &&
        createPortal(
          <div
            ref={tooltipRef}
            className={`${tooltipStyles.tooltipPortal} ${showTooltip ? tooltipStyles.visible : ''}`}
            style={{ top: tooltipPos.top, left: tooltipPos.left }}
            role="tooltip"
          >
            <div className={tooltipStyles.tooltipBody}>{tooltipText}</div>
          </div>,
          tooltipRoot
        )}
    </>
  );
};

export default CategoryCell;
