import React, { useEffect, useRef, useState } from 'react';
import { Popover } from '../../Popover';
import { FilterActiveBadge, TableToolbarButton } from '../atoms';
import compoundStyles from './TableSortControl.module.css';
import styles from './TableFilterControl.module.css';

export const TABLE_FILTER_OPEN_EVENT = 'qa-platform:table-filter-open';

export interface TableFilterControlProps {
  label: string;
  valueLabel?: string;
  emptyValueLabel?: string;
  active?: boolean;
  badgeCount?: number;
  onClear?: () => void;
  clearVariant?: 'none' | 'badge';
  children: React.ReactNode | ((close: () => void) => React.ReactNode);
  className?: string;
  ariaLabel?: string;
  popoverLabel?: string;
}

/**
 * Compact table filter. The text button opens the filter. An optional clear
 * badge can be shown over the button while the filter is active.
 */
export const TableFilterControl: React.FC<TableFilterControlProps> = ({
  label,
  valueLabel,
  emptyValueLabel,
  active = false,
  badgeCount = 1,
  onClear,
  clearVariant = 'none',
  children,
  className = '',
  ariaLabel = `Фильтр по ${label.toLocaleLowerCase('ru-RU')}`,
  popoverLabel = ariaLabel,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const controlIdRef = useRef(Symbol('table-filter-control'));
  const triggerRef = useRef<HTMLButtonElement>(null);
  const panelRef = useRef<HTMLDivElement>(null);
  const stateLabel = active && valueLabel
    ? valueLabel
    : emptyValueLabel ?? 'все значения';
  const accessibleLabel = `${ariaLabel}: ${stateLabel}`;
  const hasClearBadge = active
    && clearVariant === 'badge'
    && Boolean(onClear);
  const actionLabel = ariaLabel.length > 0
    ? `${ariaLabel[0].toLocaleLowerCase('ru-RU')}${ariaLabel.slice(1)}`
    : ariaLabel;

  useEffect(() => {
    const closeForOtherFilter = (event: Event) => {
      if (
        event instanceof CustomEvent
        && event.detail === controlIdRef.current
      ) {
        return;
      }
      setIsOpen(false);
    };
    document.addEventListener(TABLE_FILTER_OPEN_EVENT, closeForOtherFilter);
    return () => {
      document.removeEventListener(
        TABLE_FILTER_OPEN_EVENT,
        closeForOtherFilter,
      );
    };
  }, []);

  useEffect(() => {
    if (!isOpen) return undefined;
    const closeOnPageScroll = (event: Event) => {
      const target = event.target;
      if (target instanceof HTMLElement && panelRef.current?.contains(target)) {
        return;
      }
      setIsOpen(false);
    };
    window.addEventListener('scroll', closeOnPageScroll, true);
    document.addEventListener('scroll', closeOnPageScroll, true);
    return () => {
      window.removeEventListener('scroll', closeOnPageScroll, true);
      document.removeEventListener('scroll', closeOnPageScroll, true);
    };
  }, [isOpen]);

  const toggleOpen = () => {
    if (isOpen) {
      setIsOpen(false);
      return;
    }
    document.dispatchEvent(new CustomEvent(TABLE_FILTER_OPEN_EVENT, {
      detail: controlIdRef.current,
    }));
    setIsOpen(true);
  };
  const close = () => setIsOpen(false);

  return (
    <div
      className={`${compoundStyles.control} ${[
        hasClearBadge ? styles.badgeControl : '',
        className,
      ].filter(Boolean).join(' ')}`}
      role="group"
      aria-label={accessibleLabel}
      data-table-filter-control="true"
    >
      <Popover
        trigger={(
          <TableToolbarButton
            ref={triggerRef}
            type="button"
            className={`${compoundStyles.columnButton} ${styles.singleTrigger}`}
            iconOnly={false}
            active={active}
            data-table-filter-trigger="true"
            aria-label={accessibleLabel}
            aria-pressed={active}
            onMouseDown={event => event.stopPropagation()}
            onTouchStart={event => event.stopPropagation()}
            onClick={toggleOpen}
          >
            {active && valueLabel
              ? `${label} · ${valueLabel}`
              : emptyValueLabel ?? label}
          </TableToolbarButton>
        )}
        isOpen={isOpen}
        onClose={close}
        triggerRef={triggerRef}
        position="bottom"
        role="dialog"
        ariaLabel={popoverLabel}
      >
        <div ref={panelRef}>
          {typeof children === 'function' ? children(close) : children}
        </div>
      </Popover>
      {hasClearBadge && (
        <FilterActiveBadge
          count={badgeCount}
          title={`Сбросить ${actionLabel}`}
          ariaLabel={`Сбросить ${actionLabel}`}
          onClear={() => {
            onClear?.();
            setIsOpen(false);
          }}
        />
      )}
    </div>
  );
};
