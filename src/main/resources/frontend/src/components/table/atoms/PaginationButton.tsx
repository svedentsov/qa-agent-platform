import React from 'react';
import styles from '../styles/Table.module.css';

export interface PaginationButtonProps {
  children: React.ReactNode;
  onClick?: () => void;
  disabled?: boolean;
  active?: boolean;
  title?: string;
}

export const PaginationButton: React.FC<PaginationButtonProps> = ({
  children,
  onClick,
  disabled = false,
  active = false,
  title,
}) => {
  return (
    <button
      className={`${styles.pageBtn} ${active ? styles.active : ''}`}
      onClick={onClick}
      disabled={disabled}
      title={title}
    >
      {children}
    </button>
  );
};

export default PaginationButton;