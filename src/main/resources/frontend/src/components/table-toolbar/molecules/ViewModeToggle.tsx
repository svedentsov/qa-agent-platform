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
    /** Explicit opt-out for a composite touch target; the default platform height is unchanged. */
    'data-button-height'?: '32' | 'auto';
}

export const ViewModeToggle: React.FC<ViewModeToggleProps> = ({
    value,
    onChange,
    className = '',
    listLabel = 'таблица',
    gridLabel = 'карточки',
    listActionLabel = 'таблицу',
    gridActionLabel = 'карточки',
    'data-button-height': buttonHeight,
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
            data-button-height={buttonHeight}
            onClick={() => onChange(nextMode)}
        >
            {isListView ? <LayoutList size={16} /> : <LayoutGrid size={16} />}
        </button>
    );
};
