import React, { FC, useRef } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './PaginationControls.module.css';

interface PaginationControlsProps {
  page: number;
  totalPages: number;
  onPageChange: (page: number) => void;
}

/**
 * @description Внутренний компонент кнопки с применением суперэллипса.
 * Это позволяет избежать дублирования логики хука.
 */
const PageButton: FC<React.ButtonHTMLAttributes<HTMLButtonElement>> = ({ children, ...props }) => {
    const buttonRef = useRef<HTMLButtonElement>(null);
    useSuperellipse(buttonRef);
    return (
        <button ref={buttonRef} className={`${styles.pageButton} ${containerStyles.container}`} {...props}>
            {children}
        </button>
    );
}

/**
 * @description Компонент для управления пагинацией, кнопки которого
 * теперь используют суперэллипс.
 * @param {PaginationControlsProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const PaginationControls: FC<PaginationControlsProps> = ({ page, totalPages, onPageChange }) => {
  return (
    <div className={styles.paginationContainer}>
      <PageButton onClick={() => onPageChange(page - 1)} disabled={page === 0}>
        <ChevronLeft size={16} />
        <span>Назад</span>
      </PageButton>
      <span className={styles.pageInfo}>
        Страница {page + 1} из {totalPages}
      </span>
      <PageButton onClick={() => onPageChange(page + 1)} disabled={page >= totalPages - 1}>
        <span>Вперед</span>
        <ChevronRight size={16} />
      </PageButton>
    </div>
  );
};
