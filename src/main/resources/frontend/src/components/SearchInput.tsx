import { forwardRef, useCallback, useId, useRef } from 'react';
import type { InputHTMLAttributes, KeyboardEvent } from 'react';
import { Search, X } from 'lucide-react';
import styles from './SearchInput.module.css';

export type SearchInputSize = 'default' | 'small';

export interface SearchInputProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'value' | 'size' | 'type'> {
  value: string;
  onChange: (newValue: string) => void;
  isAlwaysHighlighted?: boolean;
  wrapperClassName?: string;
  size?: SearchInputSize;
}

export const SearchInput = forwardRef<HTMLInputElement, SearchInputProps>(({
  value,
  onChange,
  placeholder = "Поиск...",
  isAlwaysHighlighted = false,
  className,
  wrapperClassName,
  size = 'small',
  id,
  disabled,
  readOnly,
  onKeyDown,
  'aria-label': ariaLabel,
  ...props
}, ref) => {
  const generatedId = `search-${useId().replace(/:/g, '')}`;
  const inputId = id ?? generatedId;
  const inputRef = useRef<HTMLInputElement | null>(null);
  const setInputRef = useCallback((node: HTMLInputElement | null) => {
    inputRef.current = node;
    if (typeof ref === 'function') {
      ref(node);
    } else if (ref) {
      ref.current = node;
    }
  }, [ref]);

  const handleKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    onKeyDown?.(e);
    if (!e.defaultPrevented && e.key === 'Escape' && value) {
      e.preventDefault();
      onChange('');
    }
  };

  const handleClear = () => {
    onChange('');
    inputRef.current?.focus();
  };

  const wrapperClasses = [
      styles.searchWrapper,
      size === 'small' ? styles.searchWrapperSmall : '',
      wrapperClassName,
      className,
      isAlwaysHighlighted && value ? styles.wrapperHighlighted : ''
  ].filter(Boolean).join(' ');

  return (
    <div
      className={wrapperClasses}
      data-search-input-root="true"
      data-has-value={value ? 'true' : 'false'}
    >
      <Search className={styles.searchIcon} size={16} aria-hidden="true" />
      <input
        {...props}
        ref={setInputRef}
        id={inputId}
        type="search"
        placeholder={placeholder}
        className={styles.searchInput}
        data-search-input-control="true"
        value={value}
        disabled={disabled}
        readOnly={readOnly}
        aria-label={ariaLabel ?? placeholder}
        onChange={(e) => onChange(e.target.value)}
        onKeyDown={handleKeyDown}
      />
      {value && (
        <button
          type="button"
          onClick={handleClear}
          className={styles.clearButton}
          data-button-height="auto"
          data-search-input-clear="true"
          aria-label="Очистить поиск"
          aria-controls={inputId}
          disabled={disabled || readOnly}
        >
          <X size={16} aria-hidden="true" />
        </button>
      )}
    </div>
  );
});

SearchInput.displayName = 'SearchInput';
