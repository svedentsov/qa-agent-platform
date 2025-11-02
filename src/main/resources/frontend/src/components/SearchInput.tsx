import React, { forwardRef, InputHTMLAttributes, useRef } from 'react';
import { Search, X } from 'lucide-react';
import { useSuperellipse } from '../hooks/useSuperellipse';
import containerStyles from './SuperellipseContainer.module.css';
import styles from './SearchInput.module.css';

/**
 * @interface SearchInputProps
 * @description Пропсы для компонента SearchInput. Наследует стандартные атрибуты HTML-инпута.
 */
interface SearchInputProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'onChange' | 'value'> {
  /** @param {string} value - Текущее значение поля ввода. */
  value: string;
  /** @param {(newValue: string) => void} onChange - Колбэк, вызываемый при изменении значения. */
  onChange: (newValue: string) => void;
  /** @param {boolean} [isAlwaysHighlighted] - Если true, инпут будет визуально выделен, когда в нем есть значение, независимо от фокуса. */
  isAlwaysHighlighted?: boolean;
}

/**
 * Переиспользуемый компонент поля поиска с иконками и кнопкой очистки.
 * Поддерживает очистку по нажатию Escape и постоянную подсветку.
 * Форма скругления управляется хуком `useSuperellipse`.
 * @param {SearchInputProps} props - Пропсы компонента.
 * @param {React.Ref<HTMLInputElement>} ref - Ref, который будет перенаправлен на нативный input-элемент.
 * @returns {React.ReactElement} Отрендеренный компонент.
 */
export const SearchInput = forwardRef<HTMLInputElement, SearchInputProps>(({
  value,
  onChange,
  placeholder = "Поиск...",
  isAlwaysHighlighted = false,
  ...props
}, ref) => {
  const wrapperRef = useRef<HTMLDivElement>(null);
  useSuperellipse(wrapperRef);

  const handleKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      onChange('');
    }
  };

  const wrapperClasses = [
      styles.searchWrapper,
      containerStyles.container,
      isAlwaysHighlighted && value ? styles.wrapperHighlighted : ''
  ].join(' ');

  return (
    <div ref={wrapperRef} className={wrapperClasses}>
      <Search className={styles.searchIcon} size={16} aria-hidden="true" />
      <input
        ref={ref}
        type="text"
        placeholder={placeholder}
        className={styles.searchInput}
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
