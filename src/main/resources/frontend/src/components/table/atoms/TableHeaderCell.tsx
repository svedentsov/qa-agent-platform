import React from 'react';
import { TableHeaderCellProps } from '../types';
import { TableSortIcon } from './TableSortIcon';
import styles from '../styles/Table.module.css';

export const TableHeaderCell: React.FC<TableHeaderCellProps> = ({
  children,
  width,
  align = 'left',
  sortable = false,
  sorted = false,
  desc = true,
  className = '',
  isFirst = false,
  onSort,
}) => {
  const alignClass = align === 'right' ? styles.headerCellRight : align === 'center' ? styles.headerCellCenter : '';
  const firstClass = isFirst ? styles.headerCellFirst : '';

  const handleClick = () => {
    if (sortable && onSort) {
      onSort();
    }
  };

  // Для правых и центральных колонок - шеврон слева, для левых - справа
  const isRightOrCenter = align === 'right' || align === 'center';

  return (
    <div
      className={`${styles.headerCell} ${sortable ? styles.sortable : ''} ${alignClass} ${firstClass} ${className}`}
      style={width ? { width } : undefined}
      onClick={handleClick}
    >
      {sortable ? (
        <span className={`${styles.sortableHeader} ${isRightOrCenter ? styles.sortableHeaderRight : ''}`}>
          {isRightOrCenter && <TableSortIcon sorted={sorted} desc={desc} />}
          {children}
          {!isRightOrCenter && <TableSortIcon sorted={sorted} desc={desc} />}
        </span>
      ) : (
        children
      )}
    </div>
  );
};

export default TableHeaderCell;