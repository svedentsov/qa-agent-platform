import React, { forwardRef, useId } from 'react';
import styles from './Select.module.css';

export type SelectSize = 'small' | 'medium' | 'large';

export interface SelectOption {
  value: string;
  label: string;
  disabled?: boolean;
}

export interface SelectProps extends React.SelectHTMLAttributes<HTMLSelectElement> {
  /** Опции. */
  options: SelectOption[];
  /** Placeholder. */
  placeholder?: string;
  /** Запрещает повторный выбор placeholder после выбора значения. */
  placeholderDisabled?: boolean;
  /** Размер. */
  selectSize?: SelectSize;
  /** Ошибка валидации. */
  error?: boolean;
  /** Постоянная подсказка, автоматически связанная с select. */
  description?: React.ReactNode;
  /** Текст ошибки, автоматически связанный с select. */
  errorMessage?: React.ReactNode;
}

const mergeIds = (...values: Array<string | undefined>): string | undefined => {
  const ids = values.flatMap((value) => value?.split(/\s+/).filter(Boolean) ?? []);
  return ids.length > 0 ? Array.from(new Set(ids)).join(' ') : undefined;
};

/** Базовый Legacy-select с нативной keyboard и form-семантикой. */
export const Select = forwardRef<HTMLSelectElement, SelectProps>(({
  options,
  placeholder,
  placeholderDisabled = false,
  selectSize = 'medium',
  error = false,
  description,
  errorMessage,
  className = '',
  id,
  'aria-describedby': ariaDescribedBy,
  'aria-errormessage': ariaErrorMessage,
  'aria-invalid': ariaInvalid,
  ...props
}, forwardedRef) => {
  const generatedId = useId();
  const selectId = id ?? `select-${generatedId.replace(/:/g, '')}`;
  const descriptionId = description ? `${selectId}-description` : undefined;
  const errorId = errorMessage ? `${selectId}-error` : undefined;
  const invalid = Boolean(error || errorMessage);
  const describedBy = mergeIds(ariaDescribedBy, descriptionId, errorId);
  const sizeClassName = styles[`select${selectSize.charAt(0).toUpperCase() + selectSize.slice(1)}`];
  const classNames = [
    styles.select,
    sizeClassName,
    invalid && styles.selectError,
    className,
  ].filter(Boolean).join(' ');

  return (
    <span className={styles.selectField} data-invalid={invalid || undefined}>
      <select
        {...props}
        ref={forwardedRef}
        id={selectId}
        className={classNames}
        aria-describedby={describedBy}
        aria-errormessage={ariaErrorMessage ?? errorId}
        aria-invalid={ariaInvalid ?? (invalid || undefined)}
      >
        {placeholder && (
          <option value="" disabled={placeholderDisabled}>
            {placeholder}
          </option>
        )}
        {options.map((option) => (
          <option key={option.value} value={option.value} disabled={option.disabled}>
            {option.label}
          </option>
        ))}
      </select>
      {description && (
        <span id={descriptionId} className={styles.selectDescription}>
          {description}
        </span>
      )}
      {errorMessage && (
        <span id={errorId} className={styles.selectErrorMessage} role="alert">
          {errorMessage}
        </span>
      )}
    </span>
  );
});

Select.displayName = 'Select';

export default Select;
