import React, { forwardRef, useId } from 'react';
import { hasAccessibleContent, mergeDescriptionIds, toDomId } from '../controlA11y';
import styles from './Switch.module.css';

export interface SwitchProps extends Omit<
  React.InputHTMLAttributes<HTMLInputElement>,
  'checked' | 'children' | 'className' | 'defaultChecked' | 'onChange' | 'type' | 'value'
> {
  /** Видимая и доступная подпись переключателя. */
  label: React.ReactNode;
  /** Управляемое состояние. */
  checked: boolean;
  /** Единственная точка изменения управляемого состояния. */
  onCheckedChange: (checked: boolean, event: React.ChangeEvent<HTMLInputElement>) => void;
  /** Постоянная подсказка. */
  hint?: React.ReactNode;
  /** Сообщение валидации. */
  error?: React.ReactNode;
  /** Класс корневого поля, а не нативного input. */
  className?: string;
}

/** Canonical platform switch на базе нативного checkbox. */
export const Switch = forwardRef<HTMLInputElement, SwitchProps>(({
  label,
  checked,
  onCheckedChange,
  hint,
  error,
  className = '',
  id,
  required = false,
  disabled = false,
  'aria-describedby': ariaDescribedBy,
  'aria-errormessage': ariaErrorMessage,
  'aria-invalid': ariaInvalid,
  'aria-required': ariaRequired,
  ...inputProps
}, ref) => {
  const generatedId = toDomId(useId());
  const inputId = id ?? `switch-${generatedId}`;
  const hasHint = hasAccessibleContent(hint);
  const hasError = hasAccessibleContent(error);
  const hintId = hasHint ? `${inputId}-hint` : undefined;
  const errorId = hasError ? `${inputId}-error` : undefined;
  const describedBy = mergeDescriptionIds(ariaDescribedBy, hintId, errorId);
  const rootClassName = [styles.field, className].filter(Boolean).join(' ');

  return (
    <div
      className={rootClassName}
      data-checked={checked || undefined}
      data-disabled={disabled || undefined}
      data-invalid={hasError || undefined}
    >
      <label className={styles.label} htmlFor={inputId}>
        <input
          {...inputProps}
          ref={ref}
          id={inputId}
          className={styles.input}
          type="checkbox"
          role="switch"
          checked={checked}
          required={required}
          disabled={disabled}
          aria-checked={checked}
          aria-describedby={describedBy}
          aria-errormessage={ariaErrorMessage ?? errorId}
          aria-invalid={ariaInvalid ?? (hasError || undefined)}
          aria-required={ariaRequired ?? (required || undefined)}
          onChange={(event) => onCheckedChange(event.currentTarget.checked, event)}
        />
        <span className={styles.track} aria-hidden="true">
          <span className={styles.thumb} />
        </span>
        <span className={styles.labelText}>
          {label}
          {required && <span className={styles.requiredIndicator} aria-hidden="true">*</span>}
        </span>
      </label>

      {hasHint && <div id={hintId} className={styles.hint}>{hint}</div>}
      {hasError && <div id={errorId} className={styles.error} role="alert">{error}</div>}
    </div>
  );
});

Switch.displayName = 'Switch';

export default Switch;
