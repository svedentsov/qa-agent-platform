import React from 'react';
import { ChevronUp, ChevronDown } from 'lucide-react';
import { TableSortIconProps } from '../types';
import styles from '../styles/Table.module.css';

export const TableSortIcon: React.FC<TableSortIconProps> = ({
  sorted,
  desc,
  className = '',
}) => {
  if (!sorted) {
    return <span className={`${styles.sortIconPlaceholder} ${className}`} />;
  }

  return desc ? (
    <ChevronDown size={14} className={`${styles.sortIcon} ${className}`} />
  ) : (
    <ChevronUp size={14} className={`${styles.sortIcon} ${className}`} />
  );
};

export default TableSortIcon;