import React from 'react';
import { ChevronUp, ChevronDown, ChevronsUpDown } from 'lucide-react';
import { TableSortIconProps } from '../types';
import styles from '../styles/Table.module.css';

export const TableSortIcon: React.FC<TableSortIconProps> = ({
  sorted,
  desc,
  className = '',
}) => {
  if (!sorted) {
    return (
      <ChevronsUpDown
        aria-hidden="true"
        size={14}
        className={`${styles.sortIcon} ${styles.sortIconNeutral} ${className}`}
      />
    );
  }

  return desc ? (
    <ChevronDown aria-hidden="true" size={14} className={`${styles.sortIcon} ${className}`} />
  ) : (
    <ChevronUp aria-hidden="true" size={14} className={`${styles.sortIcon} ${className}`} />
  );
};

export default TableSortIcon;
