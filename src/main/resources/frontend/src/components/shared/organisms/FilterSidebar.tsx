import React from 'react';
import styles from './FilterSidebar.module.css';

export interface FilterSidebarItem {
    id: string;
    label: string;
    count?: number;
    icon?: React.ReactNode;
}

export interface FilterSidebarProps {
    title: string;
    items: FilterSidebarItem[];
    activeId: string;
    onSelect: (id: string) => void;
    className?: string;
}

export const FilterSidebar: React.FC<FilterSidebarProps> = ({
    title,
    items,
    activeId,
    onSelect,
    className
}) => {
    return (
        <aside className={`${styles.sidebar} ${className || ''}`}>
            <div className={styles.top}>
                <h3 className={styles.title}>{title}</h3>
            </div>
            <div className={styles.content}>
                {items.map((item) => (
                    <button
                        key={item.id}
                        type="button"
                        className={`${styles.item} ${activeId === item.id ? styles.itemActive : ''}`}
                        onClick={() => onSelect(item.id)}
                    >
                        <span className={styles.itemLabel}>
                            {item.icon}
                            {item.label}
                        </span>
                        {typeof item.count === 'number' && (
                            <span className={styles.itemCount}>{item.count}</span>
                        )}
                    </button>
                ))}
            </div>
        </aside>
    );
};
