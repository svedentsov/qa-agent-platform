import type { FC, ReactNode } from 'react';
import styles from '../styles/FilterSidebar.module.css';

export interface FilterSidebarTitleProps {
    id: string;
    children: ReactNode;
}

export const FilterSidebarTitle: FC<FilterSidebarTitleProps> = ({ id, children }) => (
    <h3 id={id} className={styles.title}>
        {children}
    </h3>
);
