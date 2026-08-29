import React, { useMemo } from 'react';
import { Tabs, type Tab } from '../../Tabs';
import { ToggleGroupNav } from '../../toggle-group';
import styles from './TableStatusFilterTabs.module.css';

export interface TableStatusFilterOption {
  id: string;
  label: string;
  count?: number;
  disabled?: boolean;
}

export interface TableStatusFilterTabsProps {
  ariaLabel: string;
  options: readonly TableStatusFilterOption[];
  value: string;
  onChange: (value: string) => void;
  className?: string;
}

/**
 * Low-emphasis status/result selector for table toolbars.
 *
 * The molecule owns the shared visual treatment and horizontal overflow
 * behaviour so feature pages only provide state and options.
 */
export const TableStatusFilterTabs: React.FC<TableStatusFilterTabsProps> = ({
  ariaLabel,
  options,
  value,
  onChange,
  className,
}) => {
  const tabs = useMemo<Tab[]>(() => options.map(option => ({
    id: option.id,
    label: option.label,
    count: option.count,
    disabled: option.disabled,
  })), [options]);

  return (
    <div
      className={[styles.root, className].filter(Boolean).join(' ')}
      data-table-status-filter="true"
      data-emphasis="subtle"
      data-scroll-indicator-wrapper="true"
    >
      <ToggleGroupNav
        activeItemId={value}
        as="div"
        className={styles.nav}
        indicator
        indicatorMeasurement="border-box"
        inset="none"
        variant="plain"
      >
        <Tabs
          className={styles.tabs}
          ariaLabel={ariaLabel}
          tabs={tabs}
          activeTab={value}
          tabButtonHeight="auto"
          onChange={onChange}
        />
      </ToggleGroupNav>
    </div>
  );
};
