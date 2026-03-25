import React from 'react';
import { LayoutList, LayoutGrid } from 'lucide-react';
import { ToggleGroup, ToggleOption } from '../../toggle-group/molecules';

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
 * Использует атомарный ToggleGroup для переключения между списком и сеткой (карточками)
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
    const options: ToggleOption[] = [
        { id: 'list', label: 'Вид списком', icon: <LayoutList size={16} />, iconOnly: true },
        { id: 'grid', label: 'Вид карточками', icon: <LayoutGrid size={16} />, iconOnly: true },
    ];

    // Toggle логика: при клике на активный элемент переключаемся на другой
    const handleChange = (id: string) => {
        if (id === value) {
            // Если нажали на уже активный элемент, переключаемся
            onChange(value === 'list' ? 'grid' : 'list');
        } else {
            onChange(id as ViewMode);
        }
    };

    return (
        <ToggleGroup
            options={options}
            activeOption={value}
            onChange={handleChange}
            className={className}
            size="md"
            noHover
        />
    );
};