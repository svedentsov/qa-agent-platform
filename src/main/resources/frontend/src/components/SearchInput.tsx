import { forwardRef } from 'react';
import type { CSSProperties, InputHTMLAttributes, KeyboardEvent } from 'react';
import { Search, X } from 'lucide-react';
import styles from './SearchInput.module.css';

export type SearchInputSize = 'default' | 'small';

export interface SearchInputProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'value' | 'size'> {
  value: string;
  onChange: (newValue: string) => void;
  isAlwaysHighlighted?: boolean;
  size?: SearchInputSize;
}

export const SearchInput = forwardRef<HTMLInputElement, SearchInputProps>(({
  value,
  onChange,
  placeholder = "Поиск...",
  isAlwaysHighlighted = false,
  size = 'small',
  ...props
}, ref) => {
  const handleKeyDown = (e: KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      onChange('');
    }
  };

  const wrapperClasses = [
      styles.searchWrapper,
      size === 'small' ? styles.searchWrapperSmall : '',
      isAlwaysHighlighted && value ? styles.wrapperHighlighted : ''
  ].filter(Boolean).join(' ');

  const inputStyle: CSSProperties = size === 'small' ? { height: '36px' } : {};

  return (
    <div className={wrapperClasses}>
      <Search className={styles.searchIcon} size={16} aria-hidden="true" />
      <input
        ref={ref}
        type="text"
        placeholder={placeholder}
        className={styles.searchInput}
        style={inputStyle}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        onKeyDown={handleKeyDown}
        {...props}
      />
      {value && (
        <button
          type="button"
          onClick={() => onChange('')}
          className={styles.clearButton}
          aria-label="Очистить поиск"
        >
          <X size={16} />
        </button>
      )}
    </div>
  );
});
