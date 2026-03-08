import React, { ReactNode } from 'react';
import styles from './DataTableToolbar.module.css';

export interface DataTableToolbarProps {
    /** Левая часть панели (кнопки массовых действий, фильтры) */
    left?: ReactNode;
    /** Правая часть панели (переключатели вида, поиск, доп. действия) */
    right?: ReactNode;
    /** Показывать ли панель (условие для рендера) */
    visible?: boolean;
    /** Дополнительный класс для контейнера */
    className?: string;
    /** Отступ снизу (по умолчанию 1rem) */
    marginBottom?: string | number;
}

/**
 * DataTableToolbar - организм, универсальная панель инструментов над таблицей с данными
 * 
 * Применяется для:
 * - Таблиц тест-кейсов
 * - Таблиц планов тестирования
 * - Таблиц прогонов
 * - Любых других таблиц с массовыми действиями
 * 
 * Использование:
 * ```tsx
 * <DataTableToolbar
 *     visible={items.length > 0}
 *     left={
 *         <>
 *             <BulkActionButton icon={<Copy />} selectedCount={selectedIds.size} ... />
 *             <BulkActionButton icon={<Trash2 />} variant="danger" ... />
 *         </>
 *     }
 *     right={
 *         <ViewModeToggle value={viewMode} onChange={setViewMode} />
 *     }
 * />
 * ```
 */
export const DataTableToolbar: React.FC<DataTableToolbarProps> = ({
    left,
    right,
    visible = true,
    className = '',
    marginBottom,
}) => {
    if (!visible) {
        return null;
    }

    const containerStyle = marginBottom !== undefined 
        ? { marginBottom: typeof marginBottom === 'number' ? `${marginBottom}rem` : marginBottom }
        : undefined;

    return (
        <div 
            className={`${styles.toolbar} ${className}`} 
            style={containerStyle}
        >
            {left && <div className={styles.left}>{left}</div>}
            {right && <div className={styles.right}>{right}</div>}
        </div>
    );
};