import React, { forwardRef } from 'react';
import { Search } from 'lucide-react';
import styles from './SearchInput.module.css';

export interface SearchInputProps extends Omit<React.InputHTMLAttributes<HTMLInputElement>, 'type'> {
    /** Placeholder текст */
    placeholder?: string;
    /** Значение поиска */
    value?: string;
    /** Callback при изменении */
    onChange?: (e: React.ChangeEvent<HTMLInputElement>) => void;
    /** Дополнительный класс */
    className?: string;
}

/**
 * SearchInput - атомарный компонент поля поиска для панели инструментов
 * 
 * Использование:
 * ```tsx
 * <SearchInput
 *     placeholder="Поиск тест-кейсов..."
 *     value={searchQuery}
 *     onChange={(e) => setSearchQuery(e.target.value)}
 * />
 * ```
 */
export const SearchInput = forwardRef<HTMLInputElement, SearchInputProps>(({
    placeholder = 'Поиск...',
    value,
    onChange,
    className = '',
    ...props
}, ref) => {
    return (
        <div className={`${styles.container} ${className}`}>
            <Search size={16} className={styles.icon} />
            <input
                ref={ref}
                type="search"
                className={styles.input}
                placeholder={placeholder}
                value={value}
                onChange={onChange}
                {...props}
            />
        </div>
    );
});

SearchInput.displayName = 'SearchInput';