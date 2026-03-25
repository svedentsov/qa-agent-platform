import React, { forwardRef } from 'react';
import styles from '../styles/ToggleGroup.module.css';

export interface ToggleButtonProps {
    /** Уникальный идентификатор кнопки */
    id: string;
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
    label,
    icon,
    iconOnly = false,
    isActive = false,
    onClick,
    disabled = false,
    className,
}, ref) => {
    return (
        <button
            ref={ref}
            data-highlight-id={id}
            role="radio"
            aria-checked={isActive}
            disabled={disabled}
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