import React, { forwardRef } from 'react';
import styles from './FilterInput.module.css';

export interface FilterInputProps extends React.InputHTMLAttributes<HTMLInputElement> {
    className?: string;
}

/** Text and numeric input with the same visual language as table filters. */
export const FilterInput = forwardRef<HTMLInputElement, FilterInputProps>(({
    className = '',
    ...props
}, ref) => (
    <input
        ref={ref}
        className={`${styles.input} ${className}`}
        {...props}
    />
));

FilterInput.displayName = 'FilterInput';
