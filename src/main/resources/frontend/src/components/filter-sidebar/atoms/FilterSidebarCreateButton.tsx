import type { FC } from 'react';
import { Plus } from 'lucide-react';
import styles from '../styles/FilterSidebar.module.css';

export interface FilterSidebarCreateButtonProps {
    label: string;
    onClick: () => void;
}

export const FilterSidebarCreateButton: FC<FilterSidebarCreateButtonProps> = ({
    label,
    onClick,
}) => (
    <button
        type="button"
        className={styles.createButton}
        aria-label={label}
        title={label}
        onClick={onClick}
    >
        <Plus size={20} strokeWidth={2.5} aria-hidden="true" />
    </button>
);
