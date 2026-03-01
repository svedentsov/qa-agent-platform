import React from 'react';
import styles from '../styles/Table.module.css';

export interface PaginationInfoProps {
  startItem: number;
  endItem: number;
  totalItems: number;
}

export const PaginationInfo: React.FC<PaginationInfoProps> = ({
  startItem,
  endItem,
  totalItems,
}) => {
  return (
    <span className={styles.paginationInfoText}>
      {startItem}-{endItem} из {totalItems}
    </span>
  );
};

export default PaginationInfo;