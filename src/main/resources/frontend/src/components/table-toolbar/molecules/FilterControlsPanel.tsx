import React from 'react';
import styles from './FilterControlsPanel.module.css';

export interface FilterControlsPanelProps {
    children: React.ReactNode;
    className?: string;
}

/**
 * FilterControlsPanel - молекулярная раскладка inline-фильтров под toolbar.
 */
export const FilterControlsPanel: React.FC<FilterControlsPanelProps> = ({
    children,
    className = '',
}) => (
    <div className={`${styles.panel} ${className}`}>
        {children}
    </div>
);
