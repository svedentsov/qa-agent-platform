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
}

/**
 * ViewModeToggle - молекулярный компонент переключателя режима отображения
 * Используется для переключения между списком и сеткой (карточками)
 * Отображает только иконки в стиле toggle-group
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
}) => {
    // Toggle между режимами при нажатии на любую кнопку
    const handleToggle = () => {
        onChange(value === 'list' ? 'grid' : 'list');
    };

    return (
        <div
            className={`${styles.toggleGroup} ${className}`}
            role="group"
            aria-label="Режим отображения"
        >
            <button
                className={`${styles.toggleBtn} ${value === 'list' ? styles.toggleBtnActive : ''}`}
                onClick={handleToggle}
                type="button"
                aria-label="Вид списком"
                aria-pressed={value === 'list'}
                title="Вид списком"
            >
                <LayoutList size={16} />
            </button>
            <button
                className={`${styles.toggleBtn} ${value === 'grid' ? styles.toggleBtnActive : ''}`}
                onClick={handleToggle}
                type="button"
                aria-label="Вид карточками"
                aria-pressed={value === 'grid'}
                title="Вид карточками"
            >
                <LayoutGrid size={16} />
            </button>
        </div>
    );
};
