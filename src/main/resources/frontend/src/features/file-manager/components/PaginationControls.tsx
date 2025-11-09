import React, { FC } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import styles from './PaginationControls.module.css';

interface PaginationControlsProps {
  page: number;
  totalPages: number;
  onPageChange: (page: number) => void;
}

/**
 * @description Компонент для управления пагинацией.
 * @param {PaginationControlsProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const PaginationControls: FC<PaginationControlsProps> = ({ page, totalPages, onPageChange }) => {
  return (
    <div className={styles.paginationContainer}>
      <button className={styles.pageButton} onClick={() => onPageChange(page - 1)} disabled={page === 0}>
        <ChevronLeft size={16} />
        <span>Назад</span>
      </button>
      <span className={styles.pageInfo}>
        Страница {page + 1} из {totalPages}
      </span>
      <button className={styles.pageButton} onClick={() => onPageChange(page + 1)} disabled={page >= totalPages - 1}>
        <span>Вперед</span>
        <ChevronRight size={16} />
      </button>
    </div>
  );
};
