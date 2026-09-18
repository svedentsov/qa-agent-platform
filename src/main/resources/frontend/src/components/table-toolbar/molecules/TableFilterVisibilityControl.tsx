import { SlidersHorizontal } from 'lucide-react';
import React, { useEffect, useRef, useState } from 'react';
import {
  OptionMenuPanel,
  OptionMenuStatePill,
} from '../../option-menu';
import { Popover } from '../../Popover';
import { FilterActiveBadge, TableToolbarButton } from '../atoms';
import { TABLE_FILTER_OPEN_EVENT } from './TableFilterControl';
import styles from './TableFilterVisibilityControl.module.css';

export interface TableFilterVisibilityOption {
  key: string;
  label: string;
  visible: boolean;
}

export interface TableFilterVisibilityControlProps {
  options: readonly TableFilterVisibilityOption[];
  onChange: (key: string, visible: boolean) => void;
  activeCount?: number;
  onClearFilters?: () => void;
  tooltip?: string;
  popoverLabel?: string;
  panelLabel?: string;
}

/** Selects which inline filters are available in a shared table toolbar. */
export const TableFilterVisibilityControl: React.FC<
TableFilterVisibilityControlProps
> = ({
  options,
  onChange,
  activeCount = 0,
  onClearFilters,
  tooltip = 'Фильтры',
  popoverLabel = 'Видимость фильтров',
  panelLabel = 'Фильтры',
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const controlIdRef = useRef(Symbol('table-filter-visibility-control'));
  const triggerRef = useRef<HTMLButtonElement>(null);
  const panelRef = useRef<HTMLDivElement>(null);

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

  return (
    <div
      className={styles.control}
      role="group"
      aria-label={tooltip}
      data-table-filter-control="true"
    >
      <Popover
        trigger={(
          <TableToolbarButton
            ref={triggerRef}
            type="button"
            icon={<SlidersHorizontal size={16} aria-hidden="true" />}
            tooltip={isOpen ? undefined : tooltip}
            active={activeCount > 0}
            data-table-filter-trigger="true"
            aria-label={tooltip}
            aria-pressed={activeCount > 0}
            onClick={toggleOpen}
          />
        )}
        isOpen={isOpen}
        onClose={() => setIsOpen(false)}
        triggerRef={triggerRef}
        position="bottom"
        role="dialog"
        ariaLabel={popoverLabel}
      >
        <div ref={panelRef}>
          <OptionMenuPanel
            label={panelLabel}
            ariaLabel={popoverLabel}
            options={options.map(option => ({
              value: option.key,
              label: option.label,
            }))}
            selectedValues={options
              .filter(option => option.visible)
              .map(option => option.key)}
            selectionRole="switch"
            optionsRole="group"
            renderMeta={option => (
              <OptionMenuStatePill
                enabled={options.find(item => item.key === option.value)
                  ?.visible ?? false}
              />
            )}
            onSelect={(key) => {
              const option = options.find(item => item.key === key);
              if (option) onChange(key, !option.visible);
            }}
          />
        </div>
      </Popover>
      {activeCount > 0 && (
        <FilterActiveBadge
          count={activeCount}
          title="Сбросить фильтры"
          ariaLabel="Сбросить фильтры"
          onClear={() => {
            onClearFilters?.();
            setIsOpen(false);
          }}
        />
      )}
    </div>
  );
};
