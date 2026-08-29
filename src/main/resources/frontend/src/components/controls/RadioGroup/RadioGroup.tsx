import React, { useId } from 'react';
import { hasAccessibleContent, mergeDescriptionIds, toDomId } from '../controlA11y';
import styles from './RadioGroup.module.css';

export interface RadioOption<Value extends string = string> {
  /** Значение, которое будет передано обработчику и нативной форме. */
  value: Value;
  /** Видимая подпись варианта. */
  label: React.ReactNode;
  /** Дополнительное пояснение конкретного варианта. */
  description?: React.ReactNode;
  /** Отключает только этот вариант. */
  disabled?: boolean;
}

export interface RadioGroupProps<Value extends string = string>
  extends Omit<React.FieldsetHTMLAttributes<HTMLFieldSetElement>, 'children' | 'onChange'> {
  /** Доступное имя всей группы. */
  label: React.ReactNode;
  /** Текущее значение. `null` означает, что ничего не выбрано. */
  value: Value | null;
  /** Единственная точка изменения управляемого значения. */
  onValueChange: (value: Value, event: React.ChangeEvent<HTMLInputElement>) => void;
  /** Варианты сохраняют нативную radio-семантику и общее имя. */
  options: ReadonlyArray<RadioOption<Value>>;
  /** Постоянная подсказка для группы. */
  hint?: React.ReactNode;
  /** Сообщение валидации для группы. */
  error?: React.ReactNode;
  /** Отмечает обязательность выбора и нативно валидирует radios. */
  required?: boolean;
  /** Компоновка вариантов без изменения клавиатурной семантики. */
  orientation?: 'vertical' | 'horizontal';
}

/**
 * Canonical platform radio group. Нативные inputs с одинаковым `name` оставляют
 * браузеру выбор стрелками, form submission и проверку required.
 */
export function RadioGroup<Value extends string = string>({
  label,
  value,
  onValueChange,
  options,
  hint,
  error,
  required = false,
  orientation = 'vertical',
  id,
  name,
  className = '',
  disabled = false,
  'aria-describedby': ariaDescribedBy,
  'aria-errormessage': ariaErrorMessage,
  'aria-invalid': ariaInvalid,
  'aria-labelledby': ariaLabelledBy,
  ...fieldsetProps
}: RadioGroupProps<Value>) {
  const generatedId = toDomId(useId());
  const groupId = id ?? `radio-group-${generatedId}`;
  const groupName = name ?? `${groupId}-choice`;
  const legendId = `${groupId}-legend`;
  const hasHint = hasAccessibleContent(hint);
  const hasError = hasAccessibleContent(error);
  const hintId = hasHint ? `${groupId}-hint` : undefined;
  const errorId = hasError ? `${groupId}-error` : undefined;
  const groupDescribedBy = mergeDescriptionIds(ariaDescribedBy, hintId, errorId);
  const rootClassName = [styles.group, className].filter(Boolean).join(' ');

  return (
    <fieldset
      {...fieldsetProps}
      id={groupId}
      name={groupName}
      className={rootClassName}
      disabled={disabled}
      role="radiogroup"
      aria-labelledby={ariaLabelledBy ?? legendId}
      aria-describedby={groupDescribedBy}
      aria-errormessage={ariaErrorMessage ?? errorId}
      aria-invalid={ariaInvalid ?? (hasError || undefined)}
      aria-required={required || undefined}
      aria-disabled={disabled || undefined}
      data-disabled={disabled || undefined}
      data-invalid={hasError || undefined}
      data-orientation={orientation}
    >
      <legend id={legendId} className={styles.legend}>
        <span className={styles.legendContent}>
          <span className={styles.legendText}>{label}</span>
          {required && <span className={styles.requiredIndicator} aria-hidden="true">*</span>}
        </span>
      </legend>

      {hasHint && <div id={hintId} className={styles.hint}>{hint}</div>}

      <div className={styles.options}>
        {options.map((option, index) => {
          const optionId = `${groupId}-option-${index}`;
          const optionDescriptionId = hasAccessibleContent(option.description)
            ? `${optionId}-description`
            : undefined;
          const optionDisabled = disabled || Boolean(option.disabled);
          const optionDescribedBy = mergeDescriptionIds(
            hintId,
            errorId,
            optionDescriptionId,
          );

          return (
            <label
              key={option.value}
              className={styles.option}
              htmlFor={optionId}
              data-selected={value === option.value || undefined}
              data-disabled={optionDisabled || undefined}
            >
              <input
                id={optionId}
                className={styles.radio}
                type="radio"
                name={groupName}
                value={option.value}
                checked={value === option.value}
                required={required}
                disabled={optionDisabled}
                aria-describedby={optionDescribedBy}
                aria-errormessage={ariaErrorMessage ?? errorId}
                aria-invalid={ariaInvalid ?? (hasError || undefined)}
                onChange={(event) => {
                  if (event.currentTarget.checked) {
                    onValueChange(event.currentTarget.value as Value, event);
                  }
                }}
              />
              <span className={styles.optionContent}>
                <span className={styles.optionLabel}>{option.label}</span>
                {optionDescriptionId && (
                  <span id={optionDescriptionId} className={styles.optionDescription}>
                    {option.description}
                  </span>
                )}
              </span>
            </label>
          );
        })}
      </div>

      {hasError && <div id={errorId} className={styles.error} role="alert">{error}</div>}
    </fieldset>
  );
}

export default RadioGroup;
