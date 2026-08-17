import React, { ReactNode } from 'react';
import { ListTree } from 'lucide-react';
import { TableToolbarButton } from '../atoms';
import styles from './DataTableToolbar.module.css';

export interface DataTableToolbarGroupingControl {
    enabled: boolean;
    onChange: (enabled: boolean) => void;
    label?: string;
    /** Показывать компактную кнопку только с иконкой. */
    iconOnly?: boolean;
}

export interface DataTableToolbarProps {
    /** Левая часть панели (кнопки массовых действий, фильтры) */
    left?: ReactNode;
    /** Правая часть панели (переключатели вида, поиск, доп. действия) */
    right?: ReactNode;
    /** Управляемая кнопка включения/выключения группировки строк. */
    grouping?: DataTableToolbarGroupingControl;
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
    grouping,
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
            {(right || grouping) && (
                <div className={styles.right}>
                    {grouping && (
                        <TableToolbarButton
                            type="button"
                            icon={<ListTree size={16} aria-hidden="true" />}
                            iconOnly={grouping.iconOnly ?? false}
                            variant={grouping.enabled ? 'primary' : 'default'}
                            tooltip={grouping.enabled
                                ? 'Отключить группировку строк'
                                : 'Включить группировку строк'}
                            aria-label={`${grouping.label ?? 'Группировка'}: ${
                                grouping.enabled ? 'включена' : 'выключена'
                            }`}
                            aria-pressed={grouping.enabled}
                            onClick={() => grouping.onChange(!grouping.enabled)}
                        >
                            {grouping.label ?? 'Группировка'}
                        </TableToolbarButton>
                    )}
                    {right}
                </div>
            )}
        </div>
    );
};
