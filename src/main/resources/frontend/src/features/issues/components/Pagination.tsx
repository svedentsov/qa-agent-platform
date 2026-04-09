import React from 'react';
import { ChevronLeft, ChevronRight, ChevronsLeft, ChevronsRight } from 'lucide-react';
import styles from './Pagination.module.css';

interface PaginationProps {
    currentPage: number;
    totalPages: number;
    totalElements: number;
    pageSize: number;
    onPageChange: (page: number) => void;
}

/**
 * Компонент пагинации для списка задач
 */
export const Pagination: React.FC<PaginationProps> = ({
    currentPage,
    totalPages,
    totalElements,
    pageSize,
    onPageChange
}) => {
    const startItem = currentPage * pageSize + 1;
    const endItem = Math.min((currentPage + 1) * pageSize, totalElements);

    const getVisiblePages = () => {
        const pages: number[] = [];
        const maxVisible = 5;
        
        let start = Math.max(0, currentPage - Math.floor(maxVisible / 2));
        let end = Math.min(totalPages, start + maxVisible);
        
        if (end - start < maxVisible) {
            start = Math.max(0, end - maxVisible);
        }

        for (let i = start; i < end; i++) {
            pages.push(i);
        }
        
        return pages;
    };

    if (totalPages <= 1) return null;

    return (
        <div className={styles.container}>
            <div className={styles.info}>
                <span className={styles.infoText}>
                    Показано {startItem} - {endItem} из {totalElements} задач
                </span>
            </div>

            <div className={styles.controls}>
                <button
                    className={styles.button}
                    onClick={() => onPageChange(0)}
                    disabled={currentPage === 0}
                    title="Первая страница"
                >
                    <ChevronsLeft size={16} />
                </button>

                <button
                    className={styles.button}
                    onClick={() => onPageChange(currentPage - 1)}
                    disabled={currentPage === 0}
                    title="Предыдущая страница"
                >
                    <ChevronLeft size={16} />
                </button>

                <div className={styles.pages}>
                    {getVisiblePages().map(page => (
                        <button
                            key={page}
                            className={`${styles.pageButton} ${page === currentPage ? styles.active : ''}`}
                            onClick={() => onPageChange(page)}
                        >
                            {page + 1}
                        </button>
                    ))}
                </div>

                <button
                    className={styles.button}
                    onClick={() => onPageChange(currentPage + 1)}
                    disabled={currentPage >= totalPages - 1}
                    title="Следующая страница"
                >
                    <ChevronRight size={16} />
                </button>

                <button
                    className={styles.button}
                    onClick={() => onPageChange(totalPages - 1)}
                    disabled={currentPage >= totalPages - 1}
                    title="Последняя страница"
                >
                    <ChevronsRight size={16} />
                </button>
            </div>
        </div>
    );
};
