import React from 'react';
import styles from '../styles/Table.module.css';

export const PaginationEllipsis: React.FC = () => {
  return <span className={styles.ellipsis}>...</span>;
};

export default PaginationEllipsis;