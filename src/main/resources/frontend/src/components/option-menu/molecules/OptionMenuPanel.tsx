import {
  type KeyboardEvent,
  type ReactNode,
} from 'react';
import {
  OptionMenuItem,
  type OptionMenuCountTone,
  type OptionMenuItemRole,
} from '../atoms';
import styles from '../styles/OptionMenu.module.css';

export interface OptionMenuOption {
  value: string;
  label: string;
  count?: number;
  countTone?: OptionMenuCountTone;
  disabled?: boolean;
}

export interface OptionMenuPanelProps {
  label: string;
  ariaLabel: string;
  options: readonly OptionMenuOption[];
  selectedValues?: readonly string[];
  selectionRole: OptionMenuItemRole;
  optionsRole?: 'group' | 'radiogroup';
  resetLabel?: string;
  resetSelected?: boolean;
  onReset?: () => void;
  onSelect: (value: string) => void;
  beforeOptions?: ReactNode;
  renderMeta?: (option: OptionMenuOption, selected: boolean) => ReactNode;
  className?: string;
}

const focusAdjacentOption = (
  event: KeyboardEvent<HTMLButtonElement>,
) => {
  if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return;
  const options = Array.from(
    event.currentTarget.parentElement?.querySelectorAll<HTMLButtonElement>(
      '[data-option-menu-item="true"]:not(:disabled)',
    ) ?? [],
  );
  if (options.length === 0) return;
  event.preventDefault();
  const currentIndex = Math.max(options.indexOf(event.currentTarget), 0);
  const nextIndex = event.key === 'Home'
    ? 0
    : event.key === 'End'
      ? options.length - 1
      : event.key === 'ArrowDown'
        ? (currentIndex + 1) % options.length
        : (currentIndex - 1 + options.length) % options.length;
  options[nextIndex]?.focus();
};

/** Molecule: shared labelled option layer composed from option-menu atoms. */
export const OptionMenuPanel = ({
  label,
  ariaLabel,
  options,
  selectedValues = [],
  selectionRole,
  optionsRole,
  resetLabel,
  resetSelected = false,
  onReset,
  onSelect,
  beforeOptions,
  renderMeta,
  className = '',
}: OptionMenuPanelProps) => {
  const selectedValueSet = new Set(selectedValues);

  return (
    <div
      className={[styles.panel, className].filter(Boolean).join(' ')}
      data-option-menu-panel="true"
    >
      <div className={styles.panelHeader}>
        <span className={styles.panelLabel}>{label}</span>
        {resetLabel && onReset && (
          <button
            type="button"
            className={styles.resetButton}
            aria-pressed={resetSelected}
            onClick={onReset}
          >
            {resetLabel}
          </button>
        )}
      </div>
      {beforeOptions}
      <div
        className={styles.options}
        role={optionsRole}
        aria-label={optionsRole ? ariaLabel : undefined}
      >
        {options.map((option) => {
          const isSelected = selectedValueSet.has(option.value);
          return (
            <OptionMenuItem
              key={option.value}
              role={selectionRole}
              label={option.label}
              checked={isSelected}
              count={option.count}
              countTone={option.countTone}
              disabled={option.disabled}
              meta={renderMeta?.(option, isSelected)}
              onKeyDown={focusAdjacentOption}
              onClick={() => onSelect(option.value)}
            />
          );
        })}
      </div>
    </div>
  );
};

