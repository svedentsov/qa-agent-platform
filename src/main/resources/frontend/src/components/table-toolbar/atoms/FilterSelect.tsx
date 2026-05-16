import React, { forwardRef } from 'react';
import styles from './FilterSelect.module.css';

export interface FilterSelectProps extends React.SelectHTMLAttributes<HTMLSelectElement> {
    className?: string;
}

/**
 * FilterSelect - атомарный select для фильтров в панели инструментов.
 */
export const FilterSelect = forwardRef<HTMLSelectElement, FilterSelectProps>(({
    className = '',
    children,
    ...props
}, ref) => (
    <select
        ref={ref}
        className={`${styles.select} ${className}`}
        {...props}
    >
        {children}
    </select>
));

FilterSelect.displayName = 'FilterSelect';
