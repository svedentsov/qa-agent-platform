import React, { ReactNode } from 'react';
import { ListTree, Rows3 } from 'lucide-react';
import { ToggleGroupNav } from '../../toggle-group';
import { TableToolbarButton } from '../atoms';
import styles from './DataTableToolbar.module.css';

export type DataTableToolbarLayout = 'default' | 'table';
export type DataTableToolbarGroupingIcon = 'tree' | 'rows';

export interface DataTableToolbarGroupingControl {
    enabled: boolean;
    onChange: (enabled: boolean) => void;
    label?: string;
    /** Показывать компактную кнопку только с иконкой. */
    iconOnly?: boolean;
    icon?: DataTableToolbarGroupingIcon;
    enableTooltip?: string;
    disableTooltip?: string;
}

export interface DataTableToolbarProps {
    /** Левая часть панели (кнопки массовых действий, фильтры) */
    left?: ReactNode;
    /** Настройка сортировки в правой группе панели. */
    sorting?: ReactNode;
    /** Настройка фильтрации в левой группе панели. */
    filtering?: ReactNode;
    /** Правая часть панели (переключатели вида и дополнительные действия) */
    right?: ReactNode;
    /** Управляемые кнопки включения/выключения режимов группировки. */
    grouping?: DataTableToolbarGroupingControl
        | DataTableToolbarGroupingControl[];
    /** Общая раскладка панели; table предназначена для панели внутри таблицы. */
    layout?: DataTableToolbarLayout;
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
    sorting,
    filtering,
    right,
    grouping,
    layout = 'default',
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

    const groupingControls = grouping == null
        ? []
        : Array.isArray(grouping) ? grouping : [grouping];
    const hasPrimaryControls = Boolean(left || filtering);
    const hasTrailingActions = Boolean(
        sorting || right || groupingControls.length > 0,
    );

    return (
        <div 
            className={`${styles.toolbar} ${className}`}
            data-table-toolbar="true"
            data-table-toolbar-layout={layout}
            style={containerStyle}
        >
            {hasPrimaryControls && (
                <div
                    className={styles.left}
                    data-table-toolbar-primary-controls="true"
                >
                    {left}
                    {filtering && (
                        <div
                            className={styles.filterRegion}
                            data-table-toolbar-filter-region="true"
                        >
                            <ToggleGroupNav
                                activeItemId={null}
                                as="div"
                                indicator={false}
                                inset="none"
                                variant="plain"
                            >
                                {filtering}
                            </ToggleGroupNav>
                        </div>
                    )}
                </div>
            )}
            {hasTrailingActions && (
                <div
                    className={styles.right}
                    data-table-toolbar-actions="true"
                >
                    {sorting}
                    {groupingControls.map((control, index) => {
                        const label = control.label ?? 'Группировка';
                        const Icon = control.icon === 'rows' ? Rows3 : ListTree;
                        return (
                            <TableToolbarButton
                                key={`${label}-${index}`}
                                type="button"
                                icon={<Icon size={16} aria-hidden="true" />}
                                iconOnly={control.iconOnly ?? false}
                                variant={control.enabled ? 'primary' : 'default'}
                                tooltip={control.enabled
                                    ? control.disableTooltip
                                        ?? 'Отключить группировку строк'
                                    : control.enableTooltip
                                        ?? 'Включить группировку строк'}
                                aria-label={`${label}: ${
                                    control.enabled ? 'включена' : 'выключена'
                                }`}
                                aria-pressed={control.enabled}
                                onClick={() => control.onChange(!control.enabled)}
                            >
                                {label}
                            </TableToolbarButton>
                        );
                    })}
                    {right}
                </div>
            )}
        </div>
    );
};
