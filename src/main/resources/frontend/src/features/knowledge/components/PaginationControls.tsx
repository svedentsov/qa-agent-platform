import React, { FC } from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import styles from './PaginationControls.module.css';

interface PaginationControlsProps {
  page: number;
  pageSize: number;
  totalPages: number;
  pageSizeOptions?: number[];
  onPageChange: (page: number) => void;
  onPageSizeChange: (pageSize: number) => void;
}

export const PaginationControls: FC<PaginationControlsProps> = ({
  page,
  pageSize,
  totalPages,
  pageSizeOptions = [10, 20, 50, 100],
  onPageChange,
  onPageSizeChange
}) => {
  const isFirstPage = page === 0;
  const isLastPage = page >= totalPages - 1;

  return (
    <div className={styles.paginationContainer}>
      <div className={styles.rowsPerPage}>
        <span className={styles.rowsPerPageLabel}>Строк на странице</span>
        <select
          className={styles.pageSizeSelect}
          value={pageSize}
          aria-label="Строк на странице"
          onChange={(event) => onPageSizeChange(Number(event.target.value))}
        >
          {pageSizeOptions.map((option) => (
            <option key={option} value={option}>
              {option}
            </option>
          ))}
        </select>
      </div>

      <span className={styles.pageInfo}>Страница {page + 1}</span>

      <div className={styles.navigationGroup}>
        <button
          className={styles.pageButton}
          type="button"
          aria-label="Перейти на предыдущую страницу"
          title="Перейти на предыдущую страницу"
          onClick={() => onPageChange(page - 1)}
          disabled={isFirstPage}
        >
          <ChevronLeft size={16} />
        </button>

        <button
          className={styles.pageButton}
          type="button"
          aria-label="Перейти на следующую страницу"
          title="Перейти на следующую страницу"
          onClick={() => onPageChange(page + 1)}
          disabled={isLastPage}
        >
          <ChevronRight size={16} />
        </button>
      </div>
    </div>
  );
};
