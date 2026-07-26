import { useId, useMemo, useState } from 'react';
import { Field } from '@fluentui/react-components';
import {
  DatePicker,
  type CalendarStrings,
  type DatePickerErrorType,
} from '@fluentui/react-datepicker-compat';

const RU_CALENDAR_STRINGS: CalendarStrings = {
  months: ['Январь', 'Февраль', 'Март', 'Апрель', 'Май', 'Июнь', 'Июль', 'Август', 'Сентябрь', 'Октябрь', 'Ноябрь', 'Декабрь'],
  shortMonths: ['янв.', 'февр.', 'март', 'апр.', 'май', 'июнь', 'июль', 'авг.', 'сент.', 'окт.', 'нояб.', 'дек.'],
  days: ['Воскресенье', 'Понедельник', 'Вторник', 'Среда', 'Четверг', 'Пятница', 'Суббота'],
  shortDays: ['Вс', 'Пн', 'Вт', 'Ср', 'Чт', 'Пт', 'Сб'],
  goToToday: 'Сегодня',
  prevMonthAriaLabel: 'Предыдущий месяц',
  nextMonthAriaLabel: 'Следующий месяц',
  prevYearAriaLabel: 'Предыдущий год',
  nextYearAriaLabel: 'Следующий год',
  prevYearRangeAriaLabel: 'Предыдущий диапазон лет',
  nextYearRangeAriaLabel: 'Следующий диапазон лет',
  monthPickerHeaderAriaLabel: '{0}: выбрать год',
  yearPickerHeaderAriaLabel: '{0}: выбрать месяц',
  closeButtonAriaLabel: 'Закрыть календарь',
};

const validationMessages: Record<DatePickerErrorType, string> = {
  'invalid-input': 'Введите дату в формате ДД.ММ.ГГГГ.',
  'out-of-bounds': 'Дата находится вне допустимого диапазона.',
  'required-input': 'Укажите дату.',
};

const parseRussianDate = (value: string): Date | null => {
  const match = value.trim().match(/^(\d{1,2})[./-](\d{1,2})[./-](\d{4})$/);
  if (!match) return null;

  const day = Number(match[1]);
  const month = Number(match[2]) - 1;
  const year = Number(match[3]);
  const date = new Date(year, month, day);
  return date.getFullYear() === year && date.getMonth() === month && date.getDate() === day ? date : null;
};

export interface AppDateFieldProps {
  label: string;
  value: Date | null;
  onChange: (value: Date | null) => void;
  id?: string;
  name?: string;
  required?: boolean;
  disabled?: boolean;
  minDate?: Date;
  maxDate?: Date;
  hint?: string;
  validationMessage?: string;
  timezone?: string;
  showTimezoneHint?: boolean;
  placeholder?: string;
}

export const AppDateField = ({
  label,
  value,
  onChange,
  id,
  name,
  required,
  disabled,
  minDate,
  maxDate,
  hint,
  validationMessage,
  timezone = 'Europe/Moscow',
  showTimezoneHint = true,
  placeholder = 'ДД.ММ.ГГГГ',
}: AppDateFieldProps) => {
  const generatedId = useId();
  const inputId = id ?? `app-date-field-${generatedId}`;
  const labelId = `${inputId}-label`;
  const [internalValidationMessage, setInternalValidationMessage] = useState<string>();
  const formatter = useMemo(
    () => new Intl.DateTimeFormat('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric', timeZone: timezone }),
    [timezone],
  );
  const effectiveValidationMessage = validationMessage ?? internalValidationMessage;

  return (
    <Field
      label={{ children: label, id: labelId }}
      required={required}
      hint={effectiveValidationMessage
        ? undefined
        : (hint ?? (showTimezoneHint ? `Часовой пояс: ${timezone}` : undefined))}
      validationMessage={effectiveValidationMessage}
      validationState={effectiveValidationMessage ? 'error' : 'none'}
    >
      <DatePicker
        id={inputId}
        aria-labelledby={labelId}
        name={name}
        value={value}
        required={required}
        disabled={disabled}
        minDate={minDate}
        maxDate={maxDate}
        placeholder={placeholder}
        allowTextInput
        showGoToToday
        firstDayOfWeek={1}
        strings={RU_CALENDAR_STRINGS}
        formatDate={(date) => date ? formatter.format(date) : ''}
        parseDateFromString={parseRussianDate}
        onSelectDate={(date) => {
          setInternalValidationMessage(undefined);
          onChange(date ?? null);
        }}
        onValidationResult={({ error }) => setInternalValidationMessage(error ? validationMessages[error] : undefined)}
      />
    </Field>
  );
};
