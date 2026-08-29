import React, { forwardRef, useCallback, useId, useLayoutEffect, useRef } from 'react';
import styles from './Checkbox.module.css';

export interface CheckboxProps extends Omit<React.InputHTMLAttributes<HTMLInputElement>, 'type'> {
  /** Декоративная иконка рядом с подписью. */
  icon?: React.ReactNode;
  /** Нативное промежуточное состояние для выбора части элементов. */
  indeterminate?: boolean;
  /** Помечает контрол как невалидный. */
  error?: boolean;
  /** Постоянная подсказка, автоматически связанная с контролом. */
  description?: React.ReactNode;
  /** Текст ошибки, автоматически связанный с контролом. */
  errorMessage?: React.ReactNode;
}

const mergeIds = (...values: Array<string | undefined>): string | undefined => {
  const ids = values.flatMap((value) => value?.split(/\s+/).filter(Boolean) ?? []);
  return ids.length > 0 ? Array.from(new Set(ids)).join(' ') : undefined;
};

/** Базовый Legacy-чекбокс с нативной form-семантикой. */
export const Checkbox = forwardRef<HTMLInputElement, CheckboxProps>(({
  children,
  icon,
  indeterminate = false,
  error = false,
  description,
  errorMessage,
  className = '',
  id,
  disabled,
  'aria-checked': ariaChecked,
  'aria-describedby': ariaDescribedBy,
  'aria-errormessage': ariaErrorMessage,
  'aria-invalid': ariaInvalid,
  ...props
}, forwardedRef) => {
  const generatedId = useId();
  const inputId = id ?? `checkbox-${generatedId.replace(/:/g, '')}`;
  const descriptionId = description ? `${inputId}-description` : undefined;
  const errorId = errorMessage ? `${inputId}-error` : undefined;
  const inputRef = useRef<HTMLInputElement | null>(null);

  const setInputRef = useCallback((node: HTMLInputElement | null) => {
    inputRef.current = node;
    if (typeof forwardedRef === 'function') forwardedRef(node);
    else if (forwardedRef) forwardedRef.current = node;
  }, [forwardedRef]);

  useLayoutEffect(() => {
    if (inputRef.current) inputRef.current.indeterminate = indeterminate;
  }, [indeterminate, props.checked]);

  const invalid = Boolean(error || errorMessage);
  const describedBy = mergeIds(ariaDescribedBy, descriptionId, errorId);

  return (
    <span
      className={styles.checkboxField}
      data-disabled={disabled || undefined}
      data-invalid={invalid || undefined}
    >
      <label className={`${styles.checkboxLabel} ${className}`.trim()} htmlFor={inputId}>
        <input
          {...props}
          ref={setInputRef}
          id={inputId}
          type="checkbox"
          className={styles.checkbox}
          disabled={disabled}
          aria-checked={indeterminate ? 'mixed' : ariaChecked}
          aria-describedby={describedBy}
          aria-errormessage={ariaErrorMessage ?? errorId}
          aria-invalid={ariaInvalid ?? (invalid || undefined)}
        />
        {icon && <span className={styles.checkboxIcon} aria-hidden="true">{icon}</span>}
        {children && <span className={styles.checkboxText}>{children}</span>}
      </label>
      {description && (
        <span id={descriptionId} className={styles.checkboxDescription}>
          {description}
        </span>
      )}
      {errorMessage && (
        <span id={errorId} className={styles.checkboxError} role="alert">
          {errorMessage}
        </span>
      )}
    </span>
  );
});

Checkbox.displayName = 'Checkbox';

export default Checkbox;
