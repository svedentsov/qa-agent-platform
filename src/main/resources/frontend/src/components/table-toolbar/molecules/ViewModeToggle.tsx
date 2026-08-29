import React from 'react';
import { LayoutList, LayoutGrid } from 'lucide-react';
import styles from './ViewModeToggle.module.css';

export type ViewMode = 'list' | 'grid';

export interface ViewModeToggleProps {
    value: ViewMode;
    onChange: (mode: ViewMode) => void;
    className?: string;
    listLabel?: string;
    gridLabel?: string;
    listActionLabel?: string;
    gridActionLabel?: string;
}

export const ViewModeToggle: React.FC<ViewModeToggleProps> = ({
    value,
    onChange,
    className = '',
    listLabel = 'таблица',
    gridLabel = 'карточки',
    listActionLabel = 'таблицу',
    gridActionLabel = 'карточки',
}) => {
    const isListView = value === 'list';
    const nextMode: ViewMode = isListView ? 'grid' : 'list';
    const currentLabel = isListView ? listLabel : gridLabel;
    const nextLabel = isListView ? gridActionLabel : listActionLabel;

    return (
        <button
            type="button"
            className={`${styles.viewModeButton} ${className}`.trim()}
            aria-label={`Текущий вид: ${currentLabel}. Переключить на ${nextLabel}`}
            title={`Переключить на ${nextLabel}`}
            data-view-mode={value}
            data-table-toolbar-button="true"
            onClick={() => onChange(nextMode)}
        >
            {isListView ? <LayoutList size={16} /> : <LayoutGrid size={16} />}
        </button>
    );
};
