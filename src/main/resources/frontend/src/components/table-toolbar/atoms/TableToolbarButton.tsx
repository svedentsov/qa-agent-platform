import React, { forwardRef } from 'react';
import { Tooltip } from '../../Tooltip';
import styles from './TableToolbarButton.module.css';

export type TableToolbarButtonVariant = 'default' | 'primary' | 'danger' | 'warning' | 'success' | 'ai';

export interface TableToolbarButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
    /** Иконка кнопки */
    icon?: React.ReactNode;
    /** Текст подсказки */
    tooltip?: string;
    /** Позиция подсказки */
    tooltipPosition?: 'top' | 'bottom' | 'left' | 'right';
    /** Вариант кнопки */
    variant?: TableToolbarButtonVariant;
    /** Активное состояние */
    active?: boolean;
    /** Состояние загрузки (анимированный бордер для AI) */
    loading?: boolean;
    /** Только иконка (без текста) */
    iconOnly?: boolean;
    /** Текст кнопки (показывается если не iconOnly) */
    children?: React.ReactNode;
}

/**
 * TableToolbarButton - атомарная кнопка для панели инструментов над таблицей
 * 
 * Использование:
 * <TableToolbarButton icon={<Download size={18} />} tooltip="Скачать" />
 * <TableToolbarButton icon={<Settings size={18} />} variant="primary">Конфигурация</TableToolbarButton>
 */
export const TableToolbarButton = forwardRef<HTMLButtonElement, TableToolbarButtonProps>(({
    icon,
    tooltip,
    tooltipPosition = 'top',
    variant = 'default',
    active = false,
    loading = false,
    iconOnly = true,
    children,
    disabled,
    className = '',
    'aria-label': ariaLabel,
    ...props
}, ref) => {
    const buttonClass = [
        styles.button,
        styles[variant],
        active && styles.active,
        loading && variant === 'ai' ? styles.aiLoad : loading && styles.loading,
        iconOnly ? styles.iconOnly : styles.withText,
        className
    ].filter(Boolean).join(' ');

    const button = (
        <button
            ref={ref}
            className={buttonClass}
            disabled={disabled}
            aria-label={ariaLabel ?? (iconOnly ? tooltip : undefined)}
            {...props}
        >
            {icon}
            {!iconOnly && children && <span className={styles.text}>{children}</span>}
        </button>
    );

    if (tooltip) {
        return (
            <Tooltip content={tooltip} position={tooltipPosition}>
                {button}
            </Tooltip>
        );
    }

    return button;
});

TableToolbarButton.displayName = 'TableToolbarButton';
