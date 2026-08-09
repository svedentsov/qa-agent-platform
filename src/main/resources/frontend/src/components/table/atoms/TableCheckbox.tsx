import React from 'react';
import { TableCheckboxProps } from '../types';
import styles from '../styles/Table.module.css';

export const TableCheckbox: React.FC<TableCheckboxProps> = ({
  checked = false,
  indeterminate = false,
  disabled = false,
  ariaLabel,
  onChange,
  onClick,
  className = '',
}) => {
  const checkboxRef = React.useCallback(
    (node: HTMLInputElement | null) => {
      if (node) node.indeterminate = indeterminate;
    },
    [indeterminate]
  );

  return (
    <input
      ref={checkboxRef}
      type="checkbox"
      aria-label={ariaLabel}
      className={`${styles.checkbox} ${className}`}
      checked={checked}
      disabled={disabled}
      onChange={onChange}
      onClick={onClick}
      readOnly={!onChange}
    />
  );
};

export default TableCheckbox;
