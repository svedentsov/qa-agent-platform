import type { FC } from 'react';
import { FilterSidebarCount } from '../atoms';
import styles from '../styles/FilterSidebar.module.css';
import type { FilterSidebarItem, FilterSidebarSelectHandler } from '../types';

export interface FilterSidebarItemButtonProps {
    item: FilterSidebarItem;
    active: boolean;
    onSelect: FilterSidebarSelectHandler;
}

const getItemAriaLabel = (item: FilterSidebarItem): string => {
    if (item.ariaLabel) {
        return item.ariaLabel;
    }

    return typeof item.count === 'number'
        ? `${item.label}, ${item.count}`
        : item.label;
};

export const FilterSidebarItemButton: FC<FilterSidebarItemButtonProps> = ({
    item,
    active,
    onSelect,
}) => (
    <li className={styles.listItem}>
        <button
            type="button"
            className={`${styles.item} ${active ? styles.itemActive : ''}`}
            aria-label={getItemAriaLabel(item)}
            aria-pressed={active}
            disabled={item.disabled}
            title={item.label}
            onClick={() => onSelect(item.id)}
        >
            <span className={styles.itemLabel}>
                {item.icon && (
                    <span className={styles.itemIcon} aria-hidden="true">
                        {item.icon}
                    </span>
                )}
                <span className={styles.itemText}>{item.label}</span>
            </span>
            {typeof item.count === 'number' && (
                <FilterSidebarCount count={item.count} />
            )}
        </button>
    </li>
);
