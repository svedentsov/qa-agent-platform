import React from 'react';
import { TableToolbarButton, TableToolbarButtonVariant } from '../atoms/TableToolbarButton';

export interface BulkActionButtonProps extends Omit<React.ButtonHTMLAttributes<HTMLButtonElement>, 'children'> {
    /** Иконка кнопки */
    icon: React.ReactNode;
    /** Количество выбранных элементов */
    selectedCount: number;
    /** Текст для tooltip когда есть выбор (подставится число) */
    tooltipWithSelection?: string;
    /** Текст для tooltip когда нет выбора */
    tooltipWithoutSelection?: string;
    /** Вариант кнопки */
    variant?: TableToolbarButtonVariant;
    /** Состояние загрузки (анимированный бордер для AI) */
    loading?: boolean;
    /** Кастомный tooltip (переопределяет автоматический) */
    tooltip?: string;
    /** Дополнительный класс */
    className?: string;
    /** Принудительно активное состояние (независимо от selectedCount) */
    forceActive?: boolean;
}

/**
 * BulkActionButton - молекулярный компонент кнопки массового действия
 * Автоматически управляет состоянием active и tooltip на основе selectedCount
 * 
 * Использование:
 * <BulkActionButton
 *     icon={<Download size={18} />}
 *     selectedCount={selectedIds.size}
 *     tooltipWithSelection="Скачать {count} выбранных"
 *     tooltipWithoutSelection="Выберите элементы для скачивания"
 *     onClick={handleBulkDownload}
 * />
 */
export const BulkActionButton: React.FC<BulkActionButtonProps> = ({
    icon,
    selectedCount,
    tooltipWithSelection,
    tooltipWithoutSelection,
    variant = 'default',
    loading = false,
    tooltip,
    className,
    disabled,
    forceActive = false,
    ...props
}) => {
    const hasSelection = selectedCount > 0;
    // Активное состояние: либо forceActive, либо есть выбор
    const isActive = forceActive || hasSelection;
    
    // Формируем tooltip
    const computedTooltip = tooltip ?? (
        hasSelection && tooltipWithSelection
            ? tooltipWithSelection.replace('{count}', String(selectedCount))
            : tooltipWithoutSelection
    );
    
    // Кнопка отключена если не forceActive и нет выбора, или передан disabled
    const isDisabled = (!forceActive && !hasSelection) || disabled;

    return (
        <TableToolbarButton
            icon={icon}
            variant={variant}
            active={isActive}
            loading={loading}
            tooltip={computedTooltip}
            className={className}
            disabled={isDisabled}
            {...props}
        />
    );
};
