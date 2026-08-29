import React, { useState, useRef, useEffect } from 'react';
import { SlidersHorizontal } from 'lucide-react';
import { Tooltip } from '../../Tooltip';
import { FilterActiveBadge } from './FilterActiveBadge';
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
                data-table-toolbar-button="true"
            >
                <SlidersHorizontal size={16} />
            </button>
            {hasBadge && (
                <FilterActiveBadge
                    count={count}
                    ariaLabel={onClearFilters
                        ? 'Сбросить фильтры'
                        : `Активных фильтров: ${count}`}
                    onClear={onClearFilters}
                />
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
            <Tooltip
                content={tooltip}
                position="top"
                showOnFocus={false}
                dismissOnClick
            >
                {button}
            </Tooltip>
        );
    }

    return button;
};
