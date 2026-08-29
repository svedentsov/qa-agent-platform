import { useId, useState, type FocusEvent, type InputHTMLAttributes, type InvalidEvent } from 'react';
import { Input } from './elements';
import { Field } from './FormFields';

export type IsoDate = `${number}-${number}-${number}`;

export interface DateFieldProps extends Omit<
  InputHTMLAttributes<HTMLInputElement>,
  'type' | 'value' | 'defaultValue' | 'onChange' | 'min' | 'max'
> {
  label: string;
  value: IsoDate | null;
  onChange: (value: IsoDate | null) => void;
  min?: IsoDate;
  max?: IsoDate;
  hint?: string;
  error?: string;
}

const isLeapYear = (year: number): boolean => (
  year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0)
);

export const isIsoDate = (value: string): value is IsoDate => {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) return false;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  if (year < 1 || month < 1 || month > 12 || day < 1) return false;
  const daysInMonth = [31, isLeapYear(year) ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];
  return day <= daysInMonth[month - 1];
};

const valueError = (value: string | null, min?: string, max?: string): string | undefined => {
  if (value && !isIsoDate(value)) return 'Дата должна быть календарной датой в формате ГГГГ-ММ-ДД.';
  if (value && min && isIsoDate(min) && value < min) return `Укажите дату не ранее ${min}.`;
  if (value && max && isIsoDate(max) && value > max) return `Укажите дату не позднее ${max}.`;
  return undefined;
};

/** Native, locale-aware date control with an explicit ISO calendar-date contract. */
export const DateField = ({
  label,
  value,
  onChange,
  min,
  max,
  hint = 'Дата хранится без времени и часового пояса.',
  error,
  id,
  required,
  disabled,
  onBlur,
  onInvalid,
  ...props
}: DateFieldProps) => {
  const generatedId = `date-field-${useId().replace(/:/g, '')}`;
  const inputId = id ?? generatedId;
  const [internalError, setInternalError] = useState<string>();
  const contractError = valueError(value, min, max);
  const effectiveError = error ?? contractError ?? internalError;
  const safeValue = value && isIsoDate(value) ? value : '';

  const handleBlur = (event: FocusEvent<HTMLInputElement>) => {
    if (required && !event.currentTarget.value) setInternalError('Укажите дату.');
    onBlur?.(event);
  };

  const handleInvalid = (event: InvalidEvent<HTMLInputElement>) => {
    event.preventDefault();
    setInternalError(event.currentTarget.validity.valueMissing
      ? 'Укажите дату.'
      : 'Укажите допустимую календарную дату.');
    onInvalid?.(event);
  };

  return (
    <Field
      label={label}
      controlId={inputId}
      required={required}
      disabled={disabled}
      hint={effectiveError ? undefined : hint}
      error={effectiveError}
    >
      <Input
        {...props}
        id={inputId}
        type="date"
        lang="ru"
        value={safeValue}
        min={min}
        max={max}
        required={required}
        disabled={disabled}
        error={Boolean(effectiveError)}
        onChange={(event) => {
          setInternalError(undefined);
          const nextValue = event.currentTarget.value;
          onChange(nextValue && isIsoDate(nextValue) ? nextValue : null);
        }}
        onBlur={handleBlur}
        onInvalid={handleInvalid}
      />
    </Field>
  );
};

export default DateField;
