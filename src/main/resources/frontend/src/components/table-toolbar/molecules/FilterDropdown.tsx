import React from 'react';
import { X } from 'lucide-react';
import styles from './FilterDropdown.module.css';

export interface FilterOption {
    value: string;
    label: string;
}

export interface FilterConfig {
    key: string;
    label: string;
    options: FilterOption[];
}

export interface FilterDropdownProps {
    /** Конфигурация фильтров */
    configs: FilterConfig[];
    /** Активные значения фильтров { [key]: value } */
    values: Record<string, string | null>;
    /** Callback при изменении фильтра */
    onChange: (key: string, value: string | null) => void;
    /** Callback при очистке всех фильтров */
    onClear?: () => void;
    /** Дополнительный класс */
    className?: string;
}

/**
 * FilterDropdown - выпадающее меню с фильтрами
 * 
 * Использование:
 * ```tsx
 * <FilterDropdown
 *     filters={[
 *         { key: 'type', label: 'Тип', options: [...] },
 *         { key: 'priority', label: 'Приоритет', options: [...] },
 *     ]}
 *     activeFilters={{ type: 'functional', priority: null }}
 *     onChange={(key, value) => ...}
 *     onClear={() => ...}
 * />
 * ```
 */
export const FilterDropdown: React.FC<FilterDropdownProps> = ({
    configs,
    values,
    onChange,
    onClear,
    className = '',
}) => {
    const safeValues = values || {};
    const hasActiveFilters = Object.values(safeValues).some(v => v !== null);

    return (
        <div className={`${styles.dropdown} ${className}`}>
            <div className={styles.header}>
                <span className={styles.title}>Фильтры</span>
                {hasActiveFilters && onClear && (
                    <button
                        className={styles.clearBtn}
                        onClick={onClear}
                        type="button"
                    >
                        <X size={16} />
                        Сбросить
                    </button>
                )}
            </div>

            <div className={styles.content}>
                {(configs || []).map((config) => (
                    <div key={config.key} className={styles.filterGroup}>
                        <label className={styles.label}>{config.label}</label>
                        <div className={styles.options}>
                            {config.options.map((option) => (
                                <button
                                    key={option.value}
                                    className={`${styles.option} ${safeValues[config.key] === option.value ? styles.optionActive : ''}`}
                                    onClick={() => onChange(config.key, safeValues[config.key] === option.value ? null : option.value)}
                                    type="button"
                                >
                                    {option.label}
                                </button>
                            ))}
                        </div>
                    </div>
                ))}
            </div>
        </div>
    );
};
