import React from 'react';
import { ChevronUp, ChevronDown } from 'lucide-react';
import { TableSortIconProps } from '../types';
import styles from '../styles/Table.module.css';

export const TableSortIcon: React.FC<TableSortIconProps> = ({
  sorted,
  desc,
  className = '',
}) => {
  if (!sorted) return null;

  return desc ? (
    <ChevronDown aria-hidden="true" size={16} className={`${styles.sortIcon} ${className}`} />
  ) : (
    <ChevronUp aria-hidden="true" size={16} className={`${styles.sortIcon} ${className}`} />
  );
};

export default TableSortIcon;
