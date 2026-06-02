import type { FC } from 'react';
import styles from '../styles/FilterSidebar.module.css';

export interface FilterSidebarCountProps {
    count: number;
}

export const FilterSidebarCount: FC<FilterSidebarCountProps> = ({ count }) => (
    <span className={styles.itemCount} aria-hidden="true">
        {count}
    </span>
);
