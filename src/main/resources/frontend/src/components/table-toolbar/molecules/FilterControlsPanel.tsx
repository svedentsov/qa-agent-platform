import React from 'react';
import styles from './FilterControlsPanel.module.css';

export interface FilterControlsPanelProps
    extends React.HTMLAttributes<HTMLDivElement> {
    children: React.ReactNode;
    className?: string;
}

/**
 * FilterControlsPanel - молекулярная раскладка inline-фильтров под toolbar.
 */
export const FilterControlsPanel: React.FC<FilterControlsPanelProps> = ({
    children,
    className = '',
    ...props
}) => (
    <div className={`${styles.panel} ${className}`} {...props}>
        {children}
    </div>
);
