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

  const handleClick = () => {
    if (sortable && onSort) {
      onSort();
    }
  };

  return (
    <div
      className={`${styles.headerCell} ${sortable ? styles.sortable : ''} ${firstClass} ${className}`}
      role="columnheader"
      aria-sort={sortable && sorted ? (desc ? 'descending' : 'ascending') : undefined}
    >
      {sortable ? (
        <button
          type="button"
          className={styles.sortableHeader}
          onClick={handleClick}
        >
          {children}
          {!hideSortIcon && <TableSortIcon sorted={sorted} desc={desc} />}
        </button>
      ) : (
        children
      )}
    </div>
  );
};

export default TableHeaderCell;
