import React from 'react';
import styles from '../styles/Table.module.css';

export interface DateCellProps {
  date: string | Date | null | undefined;
  format?: 'short' | 'long';
  includeTime?: boolean;
  emptyValue?: React.ReactNode;
  className?: string;
}

const parseDate = (date: string | Date | null | undefined): Date | null => {
  if (date == null || date === '') return null;
  const parsed = typeof date === 'string' ? new Date(date) : date;
  return Number.isNaN(parsed.getTime()) ? null : parsed;
};

const formatDate = (date: Date, format: 'short' | 'long'): string => {
  const options: Intl.DateTimeFormatOptions = format === 'long'
    ? { day: '2-digit', month: 'long', year: 'numeric' }
    : { day: '2-digit', month: '2-digit', year: 'numeric' };

  return date.toLocaleDateString('ru-RU', options);
};

const formatTime = (date: Date): string => {
  const options: Intl.DateTimeFormatOptions = {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  };
  return date.toLocaleTimeString('ru-RU', options);
};

export const DateCell: React.FC<DateCellProps> = ({
  date,
  format = 'short',
  includeTime = true,
  emptyValue = '—',
  className = '',
}) => {
  const parsed = parseDate(date);
  if (!parsed) {
    return (
      <span className={`${styles.dateCell} ${styles.dateCellEmpty} ${className}`}>
        {emptyValue}
      </span>
    );
  }

  const dateLabel = formatDate(parsed, includeTime ? 'short' : format);
  const displayLabel = includeTime
    ? `${dateLabel} ${formatTime(parsed)}`
    : dateLabel;

  return (
    <time
      className={`${styles.dateCell} ${includeTime ? styles.dateTimeCell : ''} ${className}`}
      dateTime={parsed.toISOString()}
      aria-label={displayLabel}
    >
      {displayLabel}
    </time>
  );
};

export default DateCell;
