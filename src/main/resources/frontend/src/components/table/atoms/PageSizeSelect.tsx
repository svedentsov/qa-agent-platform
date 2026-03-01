import React from 'react';
import styles from '../styles/Table.module.css';

export interface PageSizeSelectProps {
  value: number;
  options: number[];
  onChange: (size: number) => void;
}

export const PageSizeSelect: React.FC<PageSizeSelectProps> = ({
  value,
  options,
  onChange,
}) => {
  return (
    <select
      className={styles.pageSizeSelect}
      value={value}
      onChange={(e) => onChange(Number(e.target.value))}
    >
      {options.map((size) => (
        <option key={size} value={size}>
          {size} / стр
        </option>
      ))}
    </select>
  );
};

export default PageSizeSelect;