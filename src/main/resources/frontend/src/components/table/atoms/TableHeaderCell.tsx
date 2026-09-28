import React from 'react';
import { TableHeaderCellProps } from '../types';
import { TableSortIcon } from './TableSortIcon';
import styles from '../styles/Table.module.css';

export const TableHeaderCell: React.FC<TableHeaderCellProps> = ({
  children,
  sortable = false,
  sorted = false,
  desc = true,
  className = '',
  isFirst = false,
  hideSortIcon = false,
  onSort,
}) => {
  const firstClass = isFirst ? styles.headerCellFirst : '';
  const label = (
    <span
      className={styles.headerLabel}
      title={typeof children === 'string' || typeof children === 'number'
        ? String(children)
        : undefined}
    >
      {children}
    </span>
  );

  const handleClick = () => {
    if (sortable && onSort) {
      onSort();
    }
  };

  return (
    <div
      className={`${styles.headerCell} ${sortable ? styles.sortable : ''} ${firstClass} ${className}`}
    >
      {sortable ? (
        <button
          type="button"
          className={styles.sortableHeader}
          onClick={handleClick}
        >
          {label}
          {!hideSortIcon && <TableSortIcon sorted={sorted} desc={desc} />}
        </button>
      ) : (
        label
      )}
    </div>
  );
};

export default TableHeaderCell;
