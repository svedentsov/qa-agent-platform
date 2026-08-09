import React, { useState, useRef, useEffect } from 'react';
import { SlidersHorizontal, X } from 'lucide-react';
import { Tooltip } from '../../Tooltip';
import styles from './FilterButton.module.css';

export interface FilterButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
    /** Текст подсказки */
    tooltip?: string;
    /** Активное состояние (есть активные фильтры) */
    active?: boolean;
    /** Количество активных фильтров */
    count?: number;
    /** Callback для сброса активных фильтров через бейдж */
    onClearFilters?: (event: React.MouseEvent<HTMLButtonElement>) => void;
    /** Dropdown контент */
    dropdown?: React.ReactNode;
    /** Выравнивание выпадающей панели относительно кнопки */
    dropdownAlign?: 'left' | 'right';
    /** Callback при открытии/закрытии */
    onOpenChange?: (open: boolean) => void;
}

/**
 * FilterButton - атомарный компонент кнопки фильтрации для панели инструментов
 * 
 * Использование:
 * ```tsx
 * <FilterButton
 *     tooltip="Фильтры"
 *     active={hasActiveFilters}
 *     count={activeFiltersCount}
 *     dropdown={<FilterDropdown ... />}
 * />
 * ```
 */
export const FilterButton: React.FC<FilterButtonProps> = ({
    tooltip = 'Фильтры',
    active = false,
    count,
    onClearFilters,
    dropdown,
    dropdownAlign = 'right',
    onOpenChange,
    onClick,
    className = '',
    ...props
}) => {
    const [isOpen, setIsOpen] = useState(false);
    const containerRef = useRef<HTMLDivElement>(null);

    useEffect(() => {
        const handleClickOutside = (event: MouseEvent) => {
            if (containerRef.current && !containerRef.current.contains(event.target as Node)) {
                setIsOpen(false);
                onOpenChange?.(false);
            }
        };

        if (isOpen) {
            document.addEventListener('mousedown', handleClickOutside);
        }

        return () => {
            document.removeEventListener('mousedown', handleClickOutside);
        };
    }, [isOpen, onOpenChange]);

    const handleClick = (e: React.MouseEvent<HTMLButtonElement>) => {
        if (!dropdown) {
            onClick?.(e);
            return;
        }
        
        const newState = !isOpen;
        setIsOpen(newState);
        onOpenChange?.(newState);
        onClick?.(e);
    };

    const handleClearFilters = (e: React.MouseEvent<HTMLButtonElement>) => {
        e.preventDefault();
        e.stopPropagation();
        onClearFilters?.(e);
    };

    const hasBadge = count !== undefined && count > 0;

    const button = (
        <div ref={containerRef} className={styles.container}>
            <button
                className={`${styles.button} ${active ? styles.active : ''} ${isOpen ? styles.open : ''} ${className}`}
                onClick={handleClick}
                type="button"
                aria-label={tooltip}
                aria-pressed={active}
                aria-expanded={isOpen}
                {...props}
            >
                <SlidersHorizontal size={16} />
            </button>
            {hasBadge && (
                <button
                    type="button"
                    className={`${styles.badge} ${onClearFilters ? styles.clearableBadge : ''}`}
                    data-button-height="auto"
                    aria-label="Сбросить фильтры"
                    title="Сбросить фильтры"
                    onClick={handleClearFilters}
                >
                    <span className={styles.badgeCount}>{count}</span>
                    {onClearFilters && (
                        <X className={styles.badgeClearIcon} size={12} aria-hidden="true" />
                    )}
                </button>
            )}
            {isOpen && dropdown && (
                <div className={`${styles.dropdownWrapper} ${
                    dropdownAlign === 'left' ? styles.dropdownWrapperLeft : ''
                }`}>
                    {dropdown}
                </div>
            )}
        </div>
    );

    if (tooltip && !isOpen) {
        return (
            <Tooltip content={tooltip} position="top">
                {button}
            </Tooltip>
        );
    }

    return button;
};
