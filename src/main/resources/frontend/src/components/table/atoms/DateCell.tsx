import React from 'react';
import styles from '../styles/Table.module.css';

export interface DateCellProps {
  date: string | Date;
  format?: 'short' | 'long';
  className?: string;
}

const formatDate = (date: string | Date, format: 'short' | 'long'): string => {
  const d = typeof date === 'string' ? new Date(date) : date;
  
  const options: Intl.DateTimeFormatOptions = format === 'long'
    ? { day: '2-digit', month: 'long', year: 'numeric' }
    : { day: '2-digit', month: '2-digit', year: 'numeric' };
  
  return d.toLocaleDateString('ru-RU', options);
};

export const DateCell: React.FC<DateCellProps> = ({
  date,
  format = 'short',
  className = '',
}) => {
  return (
    <span className={`${styles.dateCell} ${className}`}>
      {formatDate(date, format)}
    </span>
  );
};

export default DateCell;