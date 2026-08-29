import type { HTMLAttributes } from 'react';

import type { TableCellScalarValue } from '../types';
import styles from '../styles/Table.module.css';

export interface TableCellValueProps
  extends Omit<HTMLAttributes<HTMLSpanElement>, 'children'> {
  /** One semantic scalar value. Independent values belong in separate columns. */
  children: TableCellScalarValue;
}

/**
 * Atomic renderer for an ordinary table value.
 *
 * It keeps the value on one line and applies the shared overflow contract.
 * Rich single-value presentations (badges, progress, links) may compose this
 * atom, but independent fields must be represented by separate columns.
 */
export const TableCellValue = ({
  children,
  className = '',
  ...spanProps
}: TableCellValueProps) => (
  <span
    {...spanProps}
    className={`${styles.cellValue} ${className}`}
    data-table-cell-value="true"
  >
    {children}
  </span>
);

export default TableCellValue;
