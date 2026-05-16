import React from 'react';
import styles from './FilterField.module.css';

export interface FilterFieldProps {
    label: string;
    children: React.ReactNode;
    className?: string;
    wide?: boolean;
}

/**
 * FilterField - молекула "label + control" для фильтров toolbar.
 */
export const FilterField: React.FC<FilterFieldProps> = ({
    label,
    children,
    className = '',
    wide = false,
}) => (
    <div className={`${styles.field} ${wide ? styles.wide : ''} ${className}`}>
        <label className={styles.label}>{label}</label>
        {children}
    </div>
);
