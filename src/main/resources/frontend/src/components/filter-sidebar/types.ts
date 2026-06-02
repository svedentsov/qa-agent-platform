import type { ReactNode } from 'react';

export interface FilterSidebarItem {
    id: string;
    label: string;
    count?: number;
    icon?: ReactNode;
    disabled?: boolean;
    ariaLabel?: string;
}

export type FilterSidebarSelectHandler = (id: string) => void;

export interface FilterSidebarProps {
    title: ReactNode;
    items: FilterSidebarItem[];
    activeId?: string | null;
    onSelect: FilterSidebarSelectHandler;
    headerAction?: ReactNode;
    onCreate?: () => void;
    createActionLabel?: string;
    ariaLabel?: string;
    emptyText?: string;
    className?: string;
}
