import React, { forwardRef } from 'react';
import styles from '../styles/ToggleGroup.module.css';

export interface ToggleButtonProps {
    /** Уникальный идентификатор кнопки */
    id: string;
    /** DOM id for accessibility relationships. */
    elementId?: string;
    /** ID of the region controlled by this option. */
    ariaControls?: string;
    /** Semantic role of the option. */
    semanticRole?: 'radio' | 'tab';
    /** Текст кнопки */
    label: string;
    /** Иконка (опционально) */
    icon?: React.ReactNode;
    /** Показывать только иконку (без текста) */
    iconOnly?: boolean;
    /** Активна ли кнопка */
    isActive?: boolean;
    /** Обработчик клика */
    onClick?: () => void;
    /** Отключена ли кнопка */
    disabled?: boolean;
    /** Дополнительный className */
    className?: string;
    /** Позиция кнопки в последовательности фокуса */
    tabIndex?: number;
}

/**
 * Атом: Кнопка-переключатель
 * 
 * Базовый элемент для ToggleGroup. Может использоваться самостоятельно
 * для создания кастомных переключателей.
 * 
 * @example
 * <ToggleButton
 *   id="tab-1"
 *   label="Тест-кейсы"
 *   isActive={activeTab === 'tab-1'}
 *   onClick={() => setActiveTab('tab-1')}
 * />
 */
export const ToggleButton = forwardRef<HTMLButtonElement, ToggleButtonProps>(({
    id,
    elementId,
    ariaControls,
    semanticRole = 'radio',
    label,
    icon,
    iconOnly = false,
    isActive = false,
    onClick,
    disabled = false,
    className,
    tabIndex,
}, ref) => {
    return (
        <button
            ref={ref}
            id={elementId}
            data-highlight-id={id}
            data-state={isActive ? 'active' : 'inactive'}
            role={semanticRole}
            aria-checked={semanticRole === 'radio' ? isActive : undefined}
            aria-selected={semanticRole === 'tab' ? isActive : undefined}
            aria-controls={ariaControls}
            disabled={disabled}
            tabIndex={tabIndex}
            title={iconOnly ? label : undefined}
            className={`${styles.toggleButton} ${isActive ? styles.toggleButtonActive : ''} ${iconOnly ? styles.toggleButtonIconOnly : ''} ${className || ''}`}
            onClick={onClick}
            type="button"
        >
            {icon && (
                <span className={styles.toggleButtonIcon}>
                    {icon}
                </span>
            )}
            {!iconOnly && (
                <span className={styles.toggleButtonLabel}>
                    {label}
                </span>
            )}
        </button>
    );
});

ToggleButton.displayName = 'ToggleButton';

export default ToggleButton;
