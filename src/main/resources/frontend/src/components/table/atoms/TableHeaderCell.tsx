import React from 'react';
import { TableHeaderCellProps } from '../types';
import { TableSortIcon } from './TableSortIcon';
import styles from '../styles/Table.module.css';

export const TableHeaderCell: React.FC<TableHeaderCellProps> = ({
  children,
  align = 'left',
  sortable = false,
  sorted = false,
  desc = true,
  className = '',
  isFirst = false,
  hideSortIcon = false,
  onSort,
}) => {
  const alignClass = align === 'right' ? styles.headerCellRight : align === 'center' ? styles.headerCellCenter : '';
  const sortableAlignClass = align === 'right'
    ? styles.sortableHeaderRight
    : align === 'center' ? styles.sortableHeaderCenter : '';
  const firstClass = isFirst ? styles.headerCellFirst : '';

  const handleClick = () => {
    if (sortable && onSort) {
      onSort();
    }
  };

  return (
    <div
      className={`${styles.headerCell} ${sortable ? styles.sortable : ''} ${alignClass} ${firstClass} ${className}`}
      role="columnheader"
      aria-sort={sortable && sorted ? (desc ? 'descending' : 'ascending') : undefined}
    >
      {sortable ? (
        <button
          type="button"
          className={`${styles.sortableHeader} ${sortableAlignClass}`}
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
