import React from 'react';
import { TableCellProps } from '../types';
import { cspClassName } from '../../../security/cspDynamicStyles';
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
      className={cspClassName(
        width ? { width } : undefined,
        `${styles.cell} ${firstClass} ${className}`,
      )}
      onClick={onClick}
    >
      {children}
    </div>
  );
};

export default TableCell;
