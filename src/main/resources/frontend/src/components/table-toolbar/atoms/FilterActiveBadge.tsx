import { X } from 'lucide-react';
import React from 'react';
import styles from './FilterActiveBadge.module.css';

export interface FilterActiveBadgeProps {
  count: number;
  ariaLabel?: string;
  title?: string;
  onClear?: (event: React.MouseEvent<HTMLButtonElement>) => void;
}

/** Shared active-filter badge that turns into a clear action on interaction. */
export const FilterActiveBadge: React.FC<FilterActiveBadgeProps> = ({
  count,
  ariaLabel = 'Активные фильтры',
  title,
  onClear,
}) => {
  if (!onClear) {
    return (
      <span className={styles.badge} aria-label={ariaLabel} title={title}>
        <span className={styles.badgeCount}>{count}</span>
      </span>
    );
  }
  return (
    <button
      type="button"
      className={`${styles.badge} ${styles.clearable}`}
      data-button-height="auto"
      data-table-filter-clear-badge="true"
      aria-label={ariaLabel}
      title={title ?? ariaLabel}
      onMouseDown={event => event.stopPropagation()}
      onTouchStart={event => event.stopPropagation()}
      onClick={(event) => {
        event.preventDefault();
        event.stopPropagation();
        onClear(event);
      }}
    >
      <span className={styles.badgeCount}>{count}</span>
      <X className={styles.badgeClearIcon} size={12} aria-hidden="true" />
    </button>
  );
};
