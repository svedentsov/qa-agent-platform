import React, { useCallback, useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { cspClassName } from '../../../security/cspDynamicStyles';
import styles from '../styles/InlineEditableSelect.module.css';

export interface InlineEditableSelectOption {
  value: string;
  label: string;
  indicatorColor?: string;
  disabled?: boolean;
}

export interface InlineEditableSelectProps {
  value: string;
  options: InlineEditableSelectOption[];
  onChange: (option: InlineEditableSelectOption) => Promise<void> | void;
  renderValue: (value: string) => React.ReactNode;
  disabled?: boolean;
  className?: string;
  triggerClassName?: string;
  isPill?: boolean;
  tableCellControl?: boolean;
  buttonHeight?: 'auto';
  ariaLabel?: string;
  ariaDescribedBy?: string;
  title?: string;
}

const CheckIcon = () => (
  <svg
    width="14"
    height="14"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    strokeWidth="2.5"
    strokeLinecap="round"
    strokeLinejoin="round"
  >
    <polyline points="20 6 9 17 4 12" />
  </svg>
);

export const InlineEditableSelect: React.FC<InlineEditableSelectProps> = ({
  value,
  options,
  onChange,
  renderValue,
  disabled = false,
  className = '',
  triggerClassName = '',
  isPill = false,
  tableCellControl = false,
  buttonHeight,
  ariaLabel,
  ariaDescribedBy,
  title,
}) => {
  const [isOpen, setIsOpen] = useState(false);
  const [isLoading, setIsLoading] = useState(false);
  const [currentValue, setCurrentValue] = useState(value);
  const [dropdownPosition, setDropdownPosition] = useState({ top: 0, left: 0 });
  const dropdownRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    setCurrentValue(value);
  }, [value]);

  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      if (
        dropdownRef.current &&
        !dropdownRef.current.contains(event.target as Node) &&
        triggerRef.current &&
        !triggerRef.current.contains(event.target as Node)
      ) {
        setIsOpen(false);
      }
    };

    if (isOpen) {
      document.addEventListener('mousedown', handleClickOutside);
    }

    return () => {
      document.removeEventListener('mousedown', handleClickOutside);
    };
  }, [isOpen]);

  const handleToggle = useCallback((event?: React.MouseEvent | React.KeyboardEvent) => {
    if (event?.shiftKey || event?.ctrlKey || event?.metaKey) {
      return;
    }

    event?.stopPropagation();
    event?.preventDefault();

    if (disabled || isLoading) {
      return;
    }

    if (triggerRef.current) {
      const rect = triggerRef.current.getBoundingClientRect();
      setDropdownPosition({
        top: rect.bottom + 4,
        left: rect.left,
      });
    }

    setIsOpen((prev) => !prev);
  }, [disabled, isLoading]);

  const handleSelect = useCallback(async (option: InlineEditableSelectOption) => {
    if (option.disabled) {
      return;
    }

    if (option.value === currentValue) {
      setIsOpen(false);
      return;
    }

    setIsLoading(true);
    try {
      await onChange(option);
      setCurrentValue(option.value);
      setIsOpen(false);
    } finally {
      setIsLoading(false);
    }
  }, [currentValue, onChange]);

  const handleKeyDown = useCallback((event: React.KeyboardEvent) => {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      handleToggle(event);
    } else if (event.key === 'Escape' && isOpen) {
      setIsOpen(false);
    }
  }, [handleToggle, isOpen]);

  const handleContainerClick = useCallback((event: React.MouseEvent) => {
    if (event.shiftKey || event.ctrlKey || event.metaKey) {
      return;
    }

    event.stopPropagation();
    event.preventDefault();
  }, []);

  const handleDropdownMouseDown = useCallback((event: React.MouseEvent) => {
    event.stopPropagation();
  }, []);

  const handleDropdownMouseUp = useCallback((event: React.MouseEvent) => {
    event.stopPropagation();
  }, []);

  const triggerClasses = [
    styles.trigger,
    isPill ? styles.pillTrigger : '',
    triggerClassName,
    isOpen ? styles.open : '',
    disabled ? styles.disabled : '',
    isLoading ? styles.loading : '',
  ].filter(Boolean).join(' ');

  return (
    <div
      className={`${styles.container} ${tableCellControl ? styles.cellControl : ''} ${className}`}
      data-table-cell-control={tableCellControl ? 'true' : undefined}
      onClick={tableCellControl ? handleToggle : handleContainerClick}
    >
      <div
        ref={triggerRef}
        className={triggerClasses}
        data-button-height={buttonHeight}
        onClick={handleToggle}
        onKeyDown={handleKeyDown}
        tabIndex={disabled ? -1 : 0}
        role="button"
        aria-label={ariaLabel}
        aria-describedby={ariaDescribedBy}
        title={title}
        aria-disabled={disabled || undefined}
        aria-haspopup="listbox"
        aria-expanded={isOpen}
      >
        {renderValue(currentValue)}
      </div>

      {isOpen && createPortal(
        <div
          ref={dropdownRef}
          className={cspClassName({
            top: dropdownPosition.top,
            left: dropdownPosition.left,
          }, styles.dropdown)}
          role="listbox"
          onMouseDown={handleDropdownMouseDown}
          onMouseUp={handleDropdownMouseUp}
        >
          {options.map((option) => {
            const isSelected = option.value === currentValue;

            return (
              <div
                key={option.value}
                className={`${styles.option} ${isSelected ? styles.selected : ''} ${option.disabled ? styles.optionDisabled : ''}`}
                onClick={() => { void handleSelect(option); }}
                role="option"
                aria-selected={isSelected}
                aria-disabled={option.disabled || undefined}
                tabIndex={option.disabled ? -1 : 0}
              >
                {option.indicatorColor && (
                  <span
                    className={cspClassName(
                      { backgroundColor: option.indicatorColor },
                      styles.colorIndicator,
                    )}
                  />
                )}
                <span className={option.indicatorColor ? styles.optionLabel : styles.optionText}>
                  {option.label}
                </span>
                {isSelected && (
                  <span className={styles.checkmark}>
                    <CheckIcon />
                  </span>
                )}
              </div>
            );
          })}
        </div>,
        document.body
      )}
    </div>
  );
};

export default InlineEditableSelect;
