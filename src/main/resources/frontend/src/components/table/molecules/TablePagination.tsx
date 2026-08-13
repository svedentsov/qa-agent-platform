import React, { useCallback, useEffect, useId, useRef, useState } from 'react';
import {
  ChevronFirst,
  ChevronLast,
  ChevronLeft,
  ChevronRight,
} from 'lucide-react';
import { Menu, MenuDivider, MenuItem } from '../../menu';
import { TABLE_PAGE_SIZE_OPTIONS } from '../types';
import styles from './TablePagination.module.css';

export interface TablePaginationProps {
  currentPage: number;
  totalPages: number;
  pageSize: number;
  pageSizeOptions?: number[];
  showAllRowsOption?: boolean;
  selectedRowCount: number;
  selectedCurrentPageRowCount?: number;
  currentPageRowCount?: number;
  totalRowCount: number;
  className?: string;
  onPageChange: (page: number) => void;
  onPageSizeChange: (pageSize: number) => void;
  onSelectCurrentPage?: () => void;
  onSelectAllRows?: () => void;
  onClearSelection?: () => void;
}

export const TablePagination: React.FC<TablePaginationProps> = ({
  currentPage,
  totalPages,
  pageSize,
  pageSizeOptions = TABLE_PAGE_SIZE_OPTIONS,
  showAllRowsOption = true,
  selectedRowCount,
  selectedCurrentPageRowCount,
  currentPageRowCount,
  totalRowCount,
  className = '',
  onPageChange,
  onPageSizeChange,
  onSelectCurrentPage,
  onSelectAllRows,
  onClearSelection,
}) => {
  const id = useId();
  const summaryMenuId = `${id}-summary-menu`;
  const summaryButtonRef = useRef<HTMLButtonElement>(null);
  const [isSummaryMenuOpen, setIsSummaryMenuOpen] = useState(false);
  const [summaryMenuPosition, setSummaryMenuPosition] = useState({ top: 0, left: 0 });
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
  const defaultCurrentPageRowCount = Math.max(0, lastShownRow - firstShownRow + 1);
  const safeCurrentPageRowCount = Math.min(
    Math.max(0, currentPageRowCount ?? defaultCurrentPageRowCount),
    safeTotalRowCount,
  );
  const safeSelectedCurrentPageRowCount = Math.min(
    Math.max(0, selectedCurrentPageRowCount ?? safeSelectedRowCount),
    safeCurrentPageRowCount,
  );
  const shownRowsRange = safeTotalRowCount === 0
    ? '0'
    : `${firstShownRow}–${lastShownRow}`;
  const hasSelection = safeSelectedRowCount > 0;
  const selectionSummary = `${safeSelectedRowCount} из ${safeTotalRowCount} строк выбрано`;
  const shownRowsSummary = `${shownRowsRange} из ${safeTotalRowCount} строк показано`;
  const summaryText = hasSelection ? selectionSummary : shownRowsSummary;
  const selectionActionCount = Number(Boolean(onSelectCurrentPage))
    + Number(Boolean(onSelectAllRows))
    + Number(Boolean(onClearSelection));
  const hasSelectionDivider = Boolean(
    onClearSelection && (onSelectCurrentPage || onSelectAllRows),
  );
  const hasSummaryMenu = !hasSelection || selectionActionCount > 0;
  const isAllRowsShown = !pageSizeOptions.includes(pageSize)
    && pageSize >= Math.max(1, safeTotalRowCount);

  const goToPage = useCallback((page: number) => {
    onPageChange(Math.min(Math.max(1, page), safeTotalPages));
  }, [onPageChange, safeTotalPages]);

  const handleRangePageSize = useCallback((nextPageSize: number) => {
    onPageSizeChange(nextPageSize);
    setIsSummaryMenuOpen(false);
  }, [onPageSizeChange]);

  const handleSelectionAction = useCallback((action: () => void) => {
    action();
    setIsSummaryMenuOpen(false);
  }, []);

  const toggleSummaryMenu = useCallback(() => {
    if (!hasSummaryMenu) return;
    if (isSummaryMenuOpen) {
      setIsSummaryMenuOpen(false);
      return;
    }

    const rect = summaryButtonRef.current?.getBoundingClientRect();
    if (rect) {
      const menuHeight = hasSelection
        ? (selectionActionCount * 32) + (hasSelectionDivider ? 9 : 0)
        : (pageSizeOptions.length + Number(showAllRowsOption)) * 32;
      setSummaryMenuPosition({
        top: rect.top - menuHeight - 6,
        left: rect.left,
      });
    }
    setIsSummaryMenuOpen(true);
  }, [
    hasSelection,
    hasSelectionDivider,
    hasSummaryMenu,
    isSummaryMenuOpen,
    pageSizeOptions.length,
    selectionActionCount,
    showAllRowsOption,
  ]);

  useEffect(() => {
    setIsSummaryMenuOpen(false);
  }, [hasSelection]);

  const isFirstPage = safeCurrentPage === 1;
  const isLastPage = safeCurrentPage === safeTotalPages;

  return (
    <nav className={`${styles.pagination} ${className}`} aria-label="Навигация по страницам таблицы">
      <div
        className={styles.selectionSummary}
        data-table-pagination-summary="true"
      >
        {hasSummaryMenu ? (
          <button
            ref={summaryButtonRef}
            type="button"
            className={styles.summaryButton}
            aria-label={hasSelection
              ? `Управление выбором: ${selectionSummary}`
              : `Изменить количество отображаемых строк: ${shownRowsSummary}`}
            aria-haspopup="menu"
            aria-expanded={isSummaryMenuOpen}
            aria-controls={summaryMenuId}
            data-selection-active={hasSelection ? 'true' : undefined}
            onClick={toggleSummaryMenu}
          >
            <span aria-live="polite">{summaryText}</span>
          </button>
        ) : (
          <span className={styles.summaryText} aria-live="polite">
            {summaryText}
          </span>
        )}
        <Menu
          isOpen={isSummaryMenuOpen}
          position={summaryMenuPosition}
          onClose={() => setIsSummaryMenuOpen(false)}
          minWidth={hasSelection ? 280 : 140}
        >
          <div
            id={summaryMenuId}
            aria-label={hasSelection
              ? 'Действия с выбранными строками'
              : 'Выберите количество строк на странице'}
          >
            {hasSelection ? (
              <>
                {onSelectCurrentPage && (
                  <MenuItem
                    label={`Выбрать все на текущей странице (${safeCurrentPageRowCount})`}
                    disabled={safeCurrentPageRowCount === 0
                      || safeSelectedCurrentPageRowCount === safeCurrentPageRowCount}
                    onClick={() => handleSelectionAction(onSelectCurrentPage)}
                  />
                )}
                {onSelectAllRows && (
                  <MenuItem
                    label={`Выбрать все строки (${safeTotalRowCount})`}
                    disabled={safeTotalRowCount === 0
                      || safeSelectedRowCount === safeTotalRowCount}
                    onClick={() => handleSelectionAction(onSelectAllRows)}
                  />
                )}
                {hasSelectionDivider && <MenuDivider />}
                {onClearSelection && (
                  <MenuItem
                    label="Снять выбор"
                    onClick={() => handleSelectionAction(onClearSelection)}
                  />
                )}
              </>
            ) : (
              <>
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
              </>
            )}
          </div>
        </Menu>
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
