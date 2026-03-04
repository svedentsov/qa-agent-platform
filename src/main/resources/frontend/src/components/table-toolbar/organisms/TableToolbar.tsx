import React, { ReactNode } from 'react';
import styles from './TableToolbar.module.css';

export interface TableToolbarProps {
    /** Левая часть панели (фильтры, кнопки массовых действий) */
    left?: ReactNode;
    /** Правая часть панели (дополнительные действия) */
    right?: ReactNode;
    /** Дополнительный класс для контейнера */
    className?: string;
}

/**
 * TableToolbar - организм, панель инструментов над таблицей
 * 
 * Использование:
 * <TableToolbar
 *     left={
 *         <>
 *             <FilterSelect ... />
 *             <BulkActionButton ... />
 *         </>
 *     }
 *     right={
 *         <TableToolbarButton icon={<Settings />} ... />
 *     }
 * />
 */
export const TableToolbar: React.FC<TableToolbarProps> = ({
    left,
    right,
    className = '',
}) => {
    return (
        <div className={`${styles.toolbar} ${className}`}>
            {left && <div className={styles.left}>{left}</div>}
            {right && <div className={styles.right}>{right}</div>}
        </div>
    );
};