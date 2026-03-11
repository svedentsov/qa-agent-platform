import React, { useState, useRef, useEffect } from 'react';
import { SlidersHorizontal } from 'lucide-react';
import { Tooltip } from '../../Tooltip';
import styles from './FilterButton.module.css';

export interface FilterButtonProps extends React.ButtonHTMLAttributes<HTMLButtonElement> {
    /** Текст подсказки */
    tooltip?: string;
    /** Активное состояние (есть активные фильтры) */
    active?: boolean;
    /** Количество активных фильтров */
    count?: number;
    /** Dropdown контент */
    dropdown?: React.ReactNode;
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
    dropdown,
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
                {count !== undefined && count > 0 && (
                    <span className={styles.badge}>{count}</span>
                )}
            </button>
            {isOpen && dropdown && (
                <div className={styles.dropdownWrapper}>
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