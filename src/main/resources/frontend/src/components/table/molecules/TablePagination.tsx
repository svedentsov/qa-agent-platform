import React, { useCallback, useEffect, useId, useRef, useState } from 'react';
import {
  ChevronDown,
  ChevronFirst,
  ChevronLast,
  ChevronLeft,
  ChevronRight,
} from 'lucide-react';
import { Menu, MenuDivider, MenuItem } from '../../menu';
import {
  TABLE_PAGE_SIZE_OPTIONS,
  type TablePaginationPlacement,
  type TablePaginationVariant,
} from '../types';
import {
  formatTableRange,
  TableRange,
} from '../atoms/TableRange';
import styles from './TablePagination.module.css';

type NumberedPageItem = number | 'ellipsis';

const numberedPageItems = (
  currentPage: number,
  totalPages: number,
): NumberedPageItem[] => {
  if (totalPages <= 5) {
    return Array.from({ length: totalPages }, (_, index) => index + 1);
  }

  const visiblePages = new Set([
    1,
    totalPages,
    currentPage,
    currentPage - 1,
    currentPage + 1,
  ].filter(page => page >= 1 && page <= totalPages));
  const sortedPages = [...visiblePages].sort((left, right) => left - right);
  const items: NumberedPageItem[] = [];

  sortedPages.forEach((page, index) => {
    const previousPage = sortedPages[index - 1];
    if (previousPage !== undefined && page - previousPage > 1) {
      items.push('ellipsis');
    }
    items.push(page);
  });

  return items;
};

const compactNumberedPageItems = (
  currentPage: number,
  totalPages: number,
): NumberedPageItem[] => {
  if (totalPages <= 5) return numberedPageItems(currentPage, totalPages);
  if (currentPage <= 3) return [1, 2, 3, 'ellipsis', totalPages];
  if (currentPage >= totalPages - 2) {
    return [1, 'ellipsis', totalPages - 2, totalPages - 1, totalPages];
  }
  return [1, 'ellipsis', currentPage, 'ellipsis', totalPages];
};

export interface TablePaginationProps {
  currentPage: number;
  totalPages: number;
  pageSize: number;
  pageSizeOptions?: number[];
  showAllRowsOption?: boolean;
  showSummary?: boolean;
  showSummaryLabel?: boolean;
  showNavigation?: boolean;
  showPageSizeSelector?: boolean;
  variant?: TablePaginationVariant;
  placement?: TablePaginationPlacement;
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
  showSummary = true,
  showSummaryLabel = true,
  showNavigation = true,
  showPageSizeSelector = true,
  variant = 'default',
  placement = 'footer',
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
  const pageSizeMenuId = `${id}-page-size-menu`;
  const summaryButtonRef = useRef<HTMLButtonElement>(null);
  const pageSizeButtonRef = useRef<HTMLButtonElement>(null);
  const [isSummaryMenuOpen, setIsSummaryMenuOpen] = useState(false);
  const [isPageSizeMenuOpen, setIsPageSizeMenuOpen] = useState(false);
  const [summaryMenuPosition, setSummaryMenuPosition] = useState({ top: 0, left: 0 });
  const [pageSizeMenuPosition, setPageSizeMenuPosition] = useState({
    top: 0,
    left: 0,
  });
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
  const tableRangeValues = {
    from: firstShownRow,
    to: lastShownRow,
    total: safeTotalRowCount,
  };
  const shownRowsRange = formatTableRange(tableRangeValues);
  const hasSelection = safeSelectedRowCount > 0;
  const selectionSummary = `Выбрано ${safeSelectedRowCount} из ${safeTotalRowCount}`;
  const shownRowsSummary = showSummaryLabel
    ? `Показано ${shownRowsRange}`
    : shownRowsRange;
  const tableRangeElement = (
    <TableRange
      {...tableRangeValues}
      label={showSummaryLabel ? 'Показано' : undefined}
    />
  );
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
    setIsPageSizeMenuOpen(false);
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
        top: placement === 'header'
          ? rect.bottom + 6
          : rect.top - menuHeight - 6,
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
    placement,
    selectionActionCount,
    showAllRowsOption,
  ]);

  const togglePageSizeMenu = useCallback(() => {
    if (isPageSizeMenuOpen) {
      setIsPageSizeMenuOpen(false);
      return;
    }

    const rect = pageSizeButtonRef.current?.getBoundingClientRect();
    if (rect) {
      const menuHeight = (
        pageSizeOptions.length + Number(showAllRowsOption)
      ) * 32;
      setPageSizeMenuPosition({
        top: rect.top - menuHeight - 6,
        left: rect.left,
      });
    }
    setIsPageSizeMenuOpen(true);
  }, [isPageSizeMenuOpen, pageSizeOptions.length, showAllRowsOption]);

  useEffect(() => {
    setIsSummaryMenuOpen(false);
    setIsPageSizeMenuOpen(false);
  }, [hasSelection]);

  const isFirstPage = safeCurrentPage === 1;
  const isLastPage = safeCurrentPage === safeTotalPages;
  const pageItems = numberedPageItems(safeCurrentPage, safeTotalPages);
  const displayedPageSize = isAllRowsShown ? 'Все' : String(pageSize);
  const compactControlHeight = variant === 'compact' ? 'auto' : undefined;

  if (variant === 'numbered' && placement === 'header') {
    const headerPageItems = compactNumberedPageItems(
      safeCurrentPage,
      safeTotalPages,
    );

    return (
      <div
        className={`${styles.numberedPagination} ${!showNavigation
          ? styles.numberedSummaryOnly
          : ''} ${className}`}
        data-table-pagination="true"
        data-table-pagination-variant="numbered"
        data-table-pagination-placement="header"
        data-table-pagination-summary-only={!showNavigation ? 'true' : undefined}
      >
        <div
          className={styles.numberedHeaderLayout}
          data-table-pagination-layout="header"
        >
          {showSummary && (
            <div
              className={styles.numberedSummary}
              data-table-pagination-summary="true"
              data-table-pagination-summary-placement="header"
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
                  aria-controls={isSummaryMenuOpen ? summaryMenuId : undefined}
                  data-selection-active={hasSelection ? 'true' : undefined}
                  onClick={toggleSummaryMenu}
                >
                  <sup
                    className={styles.numberedHeaderSummaryText}
                    data-table-pagination-summary-text="true"
                    aria-live="polite"
                  >
                    {hasSelection ? selectionSummary : tableRangeElement}
                  </sup>
                </button>
              ) : (
                <sup
                  className={`${styles.summaryText} ${styles.numberedHeaderSummaryText}`}
                  data-table-pagination-summary-text="true"
                  aria-live="polite"
                >
                  {hasSelection ? selectionSummary : tableRangeElement}
                </sup>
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
                            || safeSelectedCurrentPageRowCount
                              === safeCurrentPageRowCount}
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
                          className={isAllRowsShown
                            ? styles.rangeMenuItemSelected
                            : undefined}
                          onClick={() => handleRangePageSize(
                            Math.max(1, safeTotalRowCount),
                          )}
                        />
                      )}
                    </>
                  )}
                </div>
              </Menu>
            </div>
          )}

          {showNavigation && <nav
            className={styles.numberedNavigation}
            data-table-pagination-navigation="true"
            aria-label="Навигация по страницам таблицы"
          >
            <button
              type="button"
              className={styles.numberedArrowButton}
              onClick={() => goToPage(safeCurrentPage - 1)}
              disabled={isFirstPage}
              aria-label="Перейти на предыдущую страницу"
              title="Предыдущая страница"
            >
              <ChevronLeft size={16} aria-hidden="true" />
            </button>

            <div
              className={styles.numberedPages}
              data-table-pagination-pages="true"
            >
              {headerPageItems.map((item, index) => item === 'ellipsis' ? (
                <span
                  key={`ellipsis-${index}`}
                  className={styles.numberedEllipsis}
                  aria-hidden="true"
                >
                  …
                </span>
              ) : (
                <button
                  key={item}
                  type="button"
                  className={styles.numberedPageButton}
                  data-active={item === safeCurrentPage ? 'true' : undefined}
                  aria-current={item === safeCurrentPage ? 'page' : undefined}
                  aria-label={`Страница ${item}`}
                  onClick={() => goToPage(item)}
                >
                  {item}
                </button>
              ))}
            </div>

            <button
              type="button"
              className={styles.numberedArrowButton}
              onClick={() => goToPage(safeCurrentPage + 1)}
              disabled={isLastPage}
              aria-label="Перейти на следующую страницу"
              title="Следующая страница"
            >
              <ChevronRight size={16} aria-hidden="true" />
            </button>
          </nav>}
        </div>
      </div>
    );
  }

  if (variant === 'numbered') {
    const hasSelectionActions = hasSelection && selectionActionCount > 0;

    return (
      <div
        className={`${styles.numberedPagination} ${className}`}
        data-table-pagination="true"
        data-table-pagination-variant="numbered"
        data-table-pagination-placement="footer"
      >
        <div className={styles.numberedPaginationLayout}>
          {showNavigation && <nav
            className={styles.numberedNavigation}
            data-table-pagination-navigation="true"
            aria-label="Навигация по страницам таблицы"
          >
            <button
              type="button"
              className={styles.numberedArrowButton}
              onClick={() => goToPage(safeCurrentPage - 1)}
              disabled={isFirstPage}
              aria-label="Перейти на предыдущую страницу"
              title="Предыдущая страница"
            >
              <ChevronLeft size={16} aria-hidden="true" />
            </button>

            <div
              className={styles.numberedPages}
              data-table-pagination-pages="true"
            >
              {pageItems.map((item, index) => item === 'ellipsis' ? (
                <span
                  key={`ellipsis-${index}`}
                  className={styles.numberedEllipsis}
                  aria-hidden="true"
                >
                  …
                </span>
              ) : (
                <button
                  key={item}
                  type="button"
                  className={styles.numberedPageButton}
                  data-active={item === safeCurrentPage ? 'true' : undefined}
                  aria-current={item === safeCurrentPage ? 'page' : undefined}
                  aria-label={`Страница ${item}`}
                  onClick={() => goToPage(item)}
                >
                  {item}
                </button>
              ))}
            </div>

            <button
              type="button"
              className={styles.numberedArrowButton}
              onClick={() => goToPage(safeCurrentPage + 1)}
              disabled={isLastPage}
              aria-label="Перейти на следующую страницу"
              title="Следующая страница"
            >
              <ChevronRight size={16} aria-hidden="true" />
            </button>
          </nav>}

          <div
            className={styles.numberedSummary}
            data-table-pagination-summary="true"
            aria-live="polite"
          >
            {hasSelectionActions ? (
              <button
                ref={summaryButtonRef}
                type="button"
                className={styles.summaryButton}
                aria-label={`Управление выбором: ${selectionSummary}`}
                aria-haspopup="menu"
                aria-expanded={isSummaryMenuOpen}
                aria-controls={isSummaryMenuOpen ? summaryMenuId : undefined}
                data-selection-active="true"
                onClick={toggleSummaryMenu}
              >
                {selectionSummary}
              </button>
            ) : (
              <span>{hasSelection ? selectionSummary : tableRangeElement}</span>
            )}
            <Menu
              isOpen={isSummaryMenuOpen && hasSelectionActions}
              position={summaryMenuPosition}
              onClose={() => setIsSummaryMenuOpen(false)}
              minWidth={280}
            >
              <div id={summaryMenuId} aria-label="Действия с выбранными строками">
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
              </div>
            </Menu>
          </div>

          {showNavigation && showPageSizeSelector && <div className={styles.numberedPageSize}>
            <span>Строк на странице</span>
            <button
              ref={pageSizeButtonRef}
              type="button"
              className={styles.numberedPageSizeButton}
              aria-label={`Изменить количество строк на странице: ${displayedPageSize}`}
              aria-haspopup="menu"
              aria-expanded={isPageSizeMenuOpen}
              aria-controls={isPageSizeMenuOpen ? pageSizeMenuId : undefined}
              onClick={togglePageSizeMenu}
            >
              <span>{displayedPageSize}</span>
              <ChevronDown size={16} aria-hidden="true" />
            </button>
            <Menu
              isOpen={isPageSizeMenuOpen}
              position={pageSizeMenuPosition}
              onClose={() => setIsPageSizeMenuOpen(false)}
              minWidth={72}
            >
              <div
                id={pageSizeMenuId}
                aria-label="Выберите количество строк на странице"
              >
                {pageSizeOptions.map(option => (
                  <MenuItem
                    key={option}
                    label={String(option)}
                    className={!isAllRowsShown && option === pageSize
                      ? styles.rangeMenuItemSelected
                      : undefined}
                    onClick={() => handleRangePageSize(option)}
                  />
                ))}
                {showAllRowsOption && (
                  <MenuItem
                    label="Все"
                    className={isAllRowsShown
                      ? styles.rangeMenuItemSelected
                      : undefined}
                    onClick={() => handleRangePageSize(
                      Math.max(1, safeTotalRowCount),
                    )}
                  />
                )}
              </div>
            </Menu>
          </div>}
        </div>
      </div>
    );
  }

  const PaginationRoot = showNavigation ? 'nav' : 'div';

  return (
    <PaginationRoot
      className={`${styles.pagination} ${className}`}
      aria-label={showNavigation ? 'Навигация по страницам таблицы' : undefined}
      data-table-pagination="true"
      data-table-pagination-variant={variant}
      data-table-pagination-placement={placement}
      data-table-pagination-summary-only={!showNavigation && showSummary
        ? 'true'
        : undefined}
    >
      {showSummary && <div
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
            aria-controls={isSummaryMenuOpen ? summaryMenuId : undefined}
            data-selection-active={hasSelection ? 'true' : undefined}
            onClick={toggleSummaryMenu}
          >
            <span aria-live="polite">
              {hasSelection ? selectionSummary : tableRangeElement}
            </span>
          </button>
        ) : (
          <span className={styles.summaryText} aria-live="polite">
            {hasSelection ? selectionSummary : tableRangeElement}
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
      </div>}

      {showNavigation && <div
        className={styles.paginationControls}
        data-table-pagination-controls="true"
      >
        <div
          className={styles.pageNumber}
          data-table-pagination-page-number="true"
          aria-live="polite"
        >
          Страница {safeCurrentPage} из {safeTotalPages}
        </div>

        <div
          className={styles.navigationButtons}
          data-table-pagination-navigation="true"
        >
          <button
            type="button"
            data-button-height={compactControlHeight}
            onClick={() => goToPage(1)}
            disabled={isFirstPage}
            aria-label="Перейти на первую страницу"
            title="Первая страница"
          >
            <ChevronFirst size={16} aria-hidden="true" />
          </button>
          <button
            type="button"
            data-button-height={compactControlHeight}
            onClick={() => goToPage(safeCurrentPage - 1)}
            disabled={isFirstPage}
            aria-label="Перейти на предыдущую страницу"
            title="Предыдущая страница"
          >
            <ChevronLeft size={16} aria-hidden="true" />
          </button>
          <button
            type="button"
            data-button-height={compactControlHeight}
            onClick={() => goToPage(safeCurrentPage + 1)}
            disabled={isLastPage}
            aria-label="Перейти на следующую страницу"
            title="Следующая страница"
          >
            <ChevronRight size={16} aria-hidden="true" />
          </button>
          <button
            type="button"
            data-button-height={compactControlHeight}
            onClick={() => goToPage(safeTotalPages)}
            disabled={isLastPage}
            aria-label="Перейти на последнюю страницу"
            title="Последняя страница"
          >
            <ChevronLast size={16} aria-hidden="true" />
          </button>
        </div>
      </div>}
    </PaginationRoot>
  );
};
