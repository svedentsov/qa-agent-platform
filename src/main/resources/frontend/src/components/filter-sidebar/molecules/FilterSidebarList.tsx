import type { FC } from 'react';
import { FilterSidebarItemButton } from './FilterSidebarItemButton';
import styles from '../styles/FilterSidebar.module.css';
import type { FilterSidebarItem, FilterSidebarSelectHandler } from '../types';

export interface FilterSidebarListProps {
    items: FilterSidebarItem[];
    activeId?: string | null;
    emptyText: string;
    onSelect: FilterSidebarSelectHandler;
}

export const FilterSidebarList: FC<FilterSidebarListProps> = ({
    items,
    activeId,
    emptyText,
    onSelect,
}) => {
    if (items.length === 0) {
        return (
            <div className={styles.empty}>
                {emptyText}
            </div>
        );
    }

    return (
        <ul className={styles.list}>
            {items.map((item) => (
                <FilterSidebarItemButton
                    key={item.id}
                    item={item}
                    active={activeId === item.id}
                    onSelect={onSelect}
                />
            ))}
        </ul>
    );
};
