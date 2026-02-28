import React from 'react';
import { TableCellProps } from '../types';
import styles from '../styles/Table.module.css';

export const TableCell: React.FC<TableCellProps> = ({
  children,
  width,
  align = 'left',
  className = '',
  isFirst = false,
  onClick,
}) => {
  const alignClass = align === 'right' ? styles.cellRight : align === 'center' ? styles.cellCenter : '';
  const firstClass = isFirst ? styles.cellFirst : '';

  return (
    <div
      className={`${styles.cell} ${alignClass} ${firstClass} ${className}`}
      style={width ? { width } : undefined}
      onClick={onClick}
    >
      {children}
    </div>
  );
};

export default TableCell;