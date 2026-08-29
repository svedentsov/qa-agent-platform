import React, { forwardRef, useId } from 'react';
import { hasAccessibleContent, mergeDescriptionIds, toDomId } from '../controlA11y';
import styles from './Slider.module.css';

export interface SliderProps extends Omit<
  React.InputHTMLAttributes<HTMLInputElement>,
  | 'children'
  | 'className'
  | 'defaultValue'
  | 'max'
  | 'min'
  | 'onChange'
  | 'step'
  | 'type'
  | 'value'
> {
  /** Видимая и доступная подпись диапазона. */
  label: React.ReactNode;
  /** Управляемое числовое значение. */
  value: number;
  /** Нижняя граница диапазона. */
  min: number;
  /** Верхняя граница диапазона. */
  max: number;
  /** Нативный шаг изменения. */
  step?: number;
  /** Единственная точка изменения управляемого значения. */
  onValueChange: (value: number, event: React.ChangeEvent<HTMLInputElement>) => void;
  /** Локализованный текст значения для output и assistive technologies. */
  valueText?: string;
  /** Постоянная подсказка. */
  hint?: React.ReactNode;
  /** Сообщение валидации. */
  error?: React.ReactNode;
  /** Класс корневого поля, а не нативного input. */
  className?: string;
}

/** Canonical platform slider на базе нативного input[type=range]. */
export const Slider = forwardRef<HTMLInputElement, SliderProps>(({
  label,
  value,
  min,
  max,
  step = 1,
  onValueChange,
  valueText,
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
  'aria-valuetext': ariaValueText,
  ...inputProps
}, ref) => {
  const generatedId = toDomId(useId());
  const inputId = id ?? `slider-${generatedId}`;
  const hasHint = hasAccessibleContent(hint);
  const hasError = hasAccessibleContent(error);
  const hintId = hasHint ? `${inputId}-hint` : undefined;
  const errorId = hasError ? `${inputId}-error` : undefined;
  const describedBy = mergeDescriptionIds(ariaDescribedBy, hintId, errorId);
  const displayValue = valueText ?? String(value);
  const rootClassName = [styles.field, className].filter(Boolean).join(' ');

  return (
    <div
      className={rootClassName}
      data-disabled={disabled || undefined}
      data-invalid={hasError || undefined}
    >
      <label className={styles.label} htmlFor={inputId}>
        <span className={styles.labelText}>
          {label}
          {required && <span className={styles.requiredIndicator} aria-hidden="true">*</span>}
        </span>
        <output className={styles.value} htmlFor={inputId} aria-hidden="true">
          {displayValue}
        </output>
      </label>

      <input
        {...inputProps}
        ref={ref}
        id={inputId}
        className={styles.slider}
        type="range"
        value={value}
        min={min}
        max={max}
        step={step}
        required={required}
        disabled={disabled}
        aria-valuetext={ariaValueText ?? displayValue}
        aria-describedby={describedBy}
        aria-errormessage={ariaErrorMessage ?? errorId}
        aria-invalid={ariaInvalid ?? (hasError || undefined)}
        aria-required={ariaRequired ?? (required || undefined)}
        onChange={(event) => {
          if (!disabled) {
            onValueChange(event.currentTarget.valueAsNumber, event);
          }
        }}
      />

      <div className={styles.limits} aria-hidden="true">
        <span>{min}</span>
        <span>{max}</span>
      </div>

      {hasHint && <div id={hintId} className={styles.hint}>{hint}</div>}
      {hasError && <div id={errorId} className={styles.error} role="alert">{error}</div>}
    </div>
  );
});

Slider.displayName = 'Slider';

export default Slider;
