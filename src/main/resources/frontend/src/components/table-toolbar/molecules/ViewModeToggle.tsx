import React from 'react';
import { LayoutList, LayoutGrid } from 'lucide-react';
import styles from './ViewModeToggle.module.css';

export type ViewMode = 'list' | 'grid';

export interface ViewModeToggleProps {
    /** Текущий режим отображения */
    value: ViewMode;
    /** Callback при изменении режима */
    onChange: (mode: ViewMode) => void;
    /** Дополнительный класс */
    className?: string;
    /** Показывать ли подписи (по умолчанию true - иконки с текстом) */
    showLabels?: boolean;
}

/**
 * ViewModeToggle - молекулярный компонент переключателя режима отображения
 * Используется для переключения между списком и сеткой (карточками)
 * 
 * Использование:
 * ```tsx
 * <ViewModeToggle
 *     value={viewMode}
 *     onChange={setViewMode}
 * />
 * ```
 */
export const ViewModeToggle: React.FC<ViewModeToggleProps> = ({
    value,
    onChange,
    className = '',
    showLabels = true,
}) => {
    const handleClick = () => {
        onChange(value === 'list' ? 'grid' : 'list');
    };

    return (
        <div
            className={`${styles.toggle} ${className}`}
            onClick={handleClick}
            title={value === 'list' ? 'Переключить на карточки' : 'Переключить на список'}
            role="button"
            tabIndex={0}
            onKeyDown={(e) => {
                if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    handleClick();
                }
            }}
        >
            <button
                className={`${styles.btn} ${value === 'list' ? styles.btnActive : ''}`}
                tabIndex={-1}
                type="button"
            >
                <LayoutList size={16} />
                {showLabels && <span>Список</span>}
            </button>
            <button
                className={`${styles.btn} ${value === 'grid' ? styles.btnActive : ''}`}
                tabIndex={-1}
                type="button"
            >
                <LayoutGrid size={16} />
                {showLabels && <span>Карточки</span>}
            </button>
        </div>
    );
};