import React from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import { TablePaginationProps } from '../types';
import styles from '../styles/Table.module.css';

// Atoms
import { PaginationButton } from '../atoms/PaginationButton';
import { PaginationEllipsis } from '../atoms/PaginationEllipsis';
import { PaginationInfoDropdown } from '../atoms/PaginationInfoDropdown';

export const TablePagination: React.FC<TablePaginationProps> = ({
  currentPage,
  totalPages,
  pageSize,
  totalItems,
  pageSizeOptions,
  onPageChange,
  onPageSizeChange,
}) => {
  const startItem = (currentPage - 1) * pageSize + 1;
  const endItem = Math.min(currentPage * pageSize, totalItems);

  const getPageNumbers = (): (number | string)[] => {
    const pages: (number | string)[] = [];
    const maxVisiblePages = 5;

    if (totalPages <= maxVisiblePages) {
      for (let i = 1; i <= totalPages; i++) {
        pages.push(i);
      }
    } else {
      pages.push(1);

      if (currentPage > 3) {
        pages.push('...');
      }

      const start = Math.max(2, currentPage - 1);
      const end = Math.min(totalPages - 1, currentPage + 1);

      for (let i = start; i <= end; i++) {
        if (!pages.includes(i)) {
          pages.push(i);
        }
      }

      if (currentPage < totalPages - 2) {
        pages.push('...');
      }

      if (!pages.includes(totalPages)) {
        pages.push(totalPages);
      }
    }

    return pages;
  };

  return (
    <div className={styles.pagination}>
      <div className={styles.paginationInfo}>
        <PaginationInfoDropdown
          startItem={startItem}
          endItem={endItem}
          totalItems={totalItems}
          pageSize={pageSize}
          pageSizeOptions={pageSizeOptions}
          onPageSizeChange={onPageSizeChange}
        />
      </div>

      <div className={styles.paginationControls}>
        <PaginationButton
          onClick={() => onPageChange(currentPage - 1)}
          disabled={currentPage === 1}
          title="Предыдущая страница"
        >
          <ChevronLeft size={16} />
        </PaginationButton>

        {getPageNumbers().map((page, index) => (
          <React.Fragment key={index}>
            {page === '...' ? (
              <PaginationEllipsis />
            ) : (
              <PaginationButton
                active={currentPage === page}
                onClick={() => onPageChange(page as number)}
              >
                {page}
              </PaginationButton>
            )}
          </React.Fragment>
        ))}

        <PaginationButton
          onClick={() => onPageChange(currentPage + 1)}
          disabled={currentPage === totalPages}
          title="Следующая страница"
        >
          <ChevronRight size={16} />
        </PaginationButton>
      </div>
    </div>
  );
};

export default TablePagination;