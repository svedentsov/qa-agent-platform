import React from 'react';
import styles from './Select.module.css';

export type SelectSize = 'small' | 'medium' | 'large';

export interface SelectOption {
  value: string;
  label: string;
}

export interface SelectProps extends React.SelectHTMLAttributes<HTMLSelectElement> {
  /** Опции */
  options: SelectOption[];
  /** Placeholder */
  placeholder?: string;
  /** Размер */
  selectSize?: SelectSize;
  /** Ошибка */
  error?: boolean;
}

/**
 * Элемент Select - базовый выпадающий список
 */
export const Select: React.FC<SelectProps> = ({
  options,
  placeholder,
  selectSize = 'medium',
  error = false,
  className = '',
  ...props
}) => {
  const classNames = [
    styles.select,
    styles[`select${selectSize.charAt(0).toUpperCase() + selectSize.slice(1)}`],
    error && styles.selectError,
    className,
  ].filter(Boolean).join(' ');

  return (
    <select className={classNames} {...props}>
      {placeholder && <option value="">{placeholder}</option>}
      {options.map(option => (
        <option key={option.value} value={option.value}>
          {option.label}
        </option>
      ))}
    </select>
  );
};

export default Select;