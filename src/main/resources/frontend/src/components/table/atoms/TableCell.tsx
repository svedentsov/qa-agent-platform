import React from 'react';
import { TableCellProps } from '../types';
import styles from '../styles/Table.module.css';

export const TableCell: React.FC<TableCellProps> = ({
  children,
  width,
  className = '',
  isFirst = false,
  onClick,
}) => {
  const firstClass = isFirst ? styles.cellFirst : '';

  return (
    <div
      className={`${styles.cell} ${firstClass} ${className}`}
      style={width ? { width } : undefined}
      onClick={onClick}
    >
      {children}
    </div>
  );
};

export default TableCell;
