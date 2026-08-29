import React, { forwardRef } from 'react';
import { Tooltip } from '../../Tooltip';
import styles from './TableToolbarButton.module.css';

export type TableToolbarButtonVariant = 'default' | 'primary' | 'danger' | 'warning' | 'success' | 'ai';

export interface TableToolbarButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
    /** Рендерить кнопку как нативную ссылку для переходов (включая middle/Ctrl/Shift click). */
    as?: 'button' | 'a';
    href?: string;
    target?: React.HTMLAttributeAnchorTarget;
    rel?: string;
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
 * <TableToolbarButton icon={<Download size={16} />} tooltip="Скачать" />
 * <TableToolbarButton icon={<Settings size={16} />} variant="primary">Конфигурация</TableToolbarButton>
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
    as = 'button',
    href,
    target,
    rel,
    disabled,
    onClick,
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

    const content = (
        <>
            {icon}
            {!iconOnly && children && <span className={styles.text}>{children}</span>}
        </>
    );
    const button = as === 'a' ? (
        <a
            className={buttonClass}
            href={href}
            target={target}
            rel={rel}
            aria-disabled={disabled || loading || undefined}
            aria-label={ariaLabel ?? (iconOnly ? tooltip : undefined)}
            {...(props as unknown as Omit<React.AnchorHTMLAttributes<HTMLAnchorElement>, 'onClick'>)}
            data-table-toolbar-button="true"
            onClick={(event) => {
                if (disabled || loading) {
                    event.preventDefault();
                    return;
                }
                (onClick as unknown as React.MouseEventHandler<HTMLAnchorElement> | undefined)?.(event);
            }}
        >
            {content}
        </a>
    ) : (
        <button
            ref={ref}
            className={buttonClass}
            disabled={disabled}
            aria-label={ariaLabel ?? (iconOnly ? tooltip : undefined)}
            onClick={onClick}
            {...props}
            data-table-toolbar-button="true"
        >
            {content}
        </button>
    );

    if (tooltip) {
        return (
            <Tooltip
                content={tooltip}
                position={tooltipPosition}
                showOnFocus={false}
                dismissOnClick
            >
                {button}
            </Tooltip>
        );
    }

    return button;
});

TableToolbarButton.displayName = 'TableToolbarButton';
