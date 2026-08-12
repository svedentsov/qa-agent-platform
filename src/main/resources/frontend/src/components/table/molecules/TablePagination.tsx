import React, { useCallback, useEffect, useId, useRef, useState } from 'react';
import {
  ChevronFirst,
  ChevronLast,
  ChevronLeft,
  ChevronRight,
} from 'lucide-react';
import { Menu, MenuItem } from '../../menu';
import { TABLE_PAGE_SIZE_OPTIONS } from '../types';
import styles from './TablePagination.module.css';

export interface TablePaginationProps {
  currentPage: number;
  totalPages: number;
  pageSize: number;
  pageSizeOptions?: number[];
  showAllRowsOption?: boolean;
  selectedRowCount: number;
  totalRowCount: number;
  className?: string;
  onPageChange: (page: number) => void;
  onPageSizeChange: (pageSize: number) => void;
}

export const TablePagination: React.FC<TablePaginationProps> = ({
  currentPage,
  totalPages,
  pageSize,
  pageSizeOptions = TABLE_PAGE_SIZE_OPTIONS,
  showAllRowsOption = true,
  selectedRowCount,
  totalRowCount,
  className = '',
  onPageChange,
  onPageSizeChange,
}) => {
  const id = useId();
  const rangeMenuId = `${id}-range-menu`;
  const rangeButtonRef = useRef<HTMLButtonElement>(null);
  const [isRangeMenuOpen, setIsRangeMenuOpen] = useState(false);
  const [rangeMenuPosition, setRangeMenuPosition] = useState({ top: 0, left: 0 });
  const safeTotalPages = Math.max(1, totalPages);
  const safeCurrentPage = Math.min(Math.max(1, currentPage), safeTotalPages);
  const safeTotalRowCount = Math.max(0, totalRowCount);
  const safeSelectedRowCount = Math.min(
    Math.max(0, selectedRowCount),
    safeTotalRowCount,
  );
  const firstShownRow = safeTotalRowCount === 0
    ? 0
    : Math.min(((safeCurrentPage - 1) * pageSize) + 1, safeTotalRowCount);
  const lastShownRow = Math.min(safeCurrentPage * pageSize, safeTotalRowCount);
  const shownRowsRange = safeTotalRowCount === 0
    ? '0'
    : `${firstShownRow}–${lastShownRow}`;
  const isAllRowsShown = !pageSizeOptions.includes(pageSize)
    && pageSize >= Math.max(1, safeTotalRowCount);

  const goToPage = useCallback((page: number) => {
    onPageChange(Math.min(Math.max(1, page), safeTotalPages));
  }, [onPageChange, safeTotalPages]);

  const handleRangePageSize = useCallback((nextPageSize: number) => {
    onPageSizeChange(nextPageSize);
    setIsRangeMenuOpen(false);
  }, [onPageSizeChange]);

  const toggleRangeMenu = useCallback(() => {
    if (isRangeMenuOpen) {
      setIsRangeMenuOpen(false);
      return;
    }

    const rect = rangeButtonRef.current?.getBoundingClientRect();
    if (rect) {
      const menuHeight = (
        pageSizeOptions.length + Number(showAllRowsOption)
      ) * 32;
      setRangeMenuPosition({
        top: rect.top - menuHeight - 6,
        left: rect.left,
      });
    }
    setIsRangeMenuOpen(true);
  }, [isRangeMenuOpen, pageSizeOptions.length, showAllRowsOption]);

  useEffect(() => {
    if (safeSelectedRowCount > 0) {
      setIsRangeMenuOpen(false);
    }
  }, [safeSelectedRowCount]);

  const isFirstPage = safeCurrentPage === 1;
  const isLastPage = safeCurrentPage === safeTotalPages;

  return (
    <nav className={`${styles.pagination} ${className}`} aria-label="Навигация по страницам таблицы">
      <div className={styles.selectionSummary}>
        {safeSelectedRowCount > 0
          ? (
            <span aria-live="polite">
              {safeSelectedRowCount} из {safeTotalRowCount} строк выбрано
            </span>
          )
          : (
            <>
              <button
                ref={rangeButtonRef}
                type="button"
                className={styles.shownRangeButton}
                aria-label={`Изменить количество отображаемых строк: ${shownRowsRange} из ${safeTotalRowCount} строк показано`}
                aria-haspopup="menu"
                aria-expanded={isRangeMenuOpen}
                aria-controls={rangeMenuId}
                onClick={toggleRangeMenu}
              >
                {shownRowsRange} из {safeTotalRowCount} строк показано
              </button>
              <Menu
                isOpen={isRangeMenuOpen}
                position={rangeMenuPosition}
                onClose={() => setIsRangeMenuOpen(false)}
                minWidth={140}
              >
                <div id={rangeMenuId} aria-label="Выберите количество строк на странице">
                  {pageSizeOptions.map(option => (
                    <MenuItem
                      key={option}
                      label={`${option} строк`}
                      className={!isAllRowsShown && option === pageSize
                        ? styles.rangeMenuItemSelected
                        : undefined}
                      onClick={() => handleRangePageSize(option)}
                    />
                  ))}
                  {showAllRowsOption && (
                    <MenuItem
                      label="Все строки"
                      className={isAllRowsShown ? styles.rangeMenuItemSelected : undefined}
                      onClick={() => handleRangePageSize(Math.max(1, safeTotalRowCount))}
                    />
                  )}
                </div>
              </Menu>
            </>
          )}
      </div>

      <div className={styles.paginationControls}>
        <div className={styles.pageNumber} aria-live="polite">
          Страница {safeCurrentPage} из {safeTotalPages}
        </div>

        <div className={styles.navigationButtons}>
          <button
            type="button"
            onClick={() => goToPage(1)}
            disabled={isFirstPage}
            aria-label="Перейти на первую страницу"
            title="Первая страница"
          >
            <ChevronFirst size={16} aria-hidden="true" />
          </button>
          <button
            type="button"
            onClick={() => goToPage(safeCurrentPage - 1)}
            disabled={isFirstPage}
            aria-label="Перейти на предыдущую страницу"
            title="Предыдущая страница"
          >
            <ChevronLeft size={16} aria-hidden="true" />
          </button>
          <button
            type="button"
            onClick={() => goToPage(safeCurrentPage + 1)}
            disabled={isLastPage}
            aria-label="Перейти на следующую страницу"
            title="Следующая страница"
          >
            <ChevronRight size={16} aria-hidden="true" />
          </button>
          <button
            type="button"
            onClick={() => goToPage(safeTotalPages)}
            disabled={isLastPage}
            aria-label="Перейти на последнюю страницу"
            title="Последняя страница"
          >
            <ChevronLast size={16} aria-hidden="true" />
          </button>
        </div>
      </div>
    </nav>
  );
};
