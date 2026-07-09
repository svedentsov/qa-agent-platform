import React from 'react';
import { LayoutList, LayoutGrid } from 'lucide-react';
import { ToggleGroup, ToggleOption } from '../../toggle-group/molecules';

export type ViewMode = 'list' | 'grid';

export interface ViewModeToggleProps {
    value: ViewMode;
    onChange: (mode: ViewMode) => void;
    className?: string;
}

export const ViewModeToggle: React.FC<ViewModeToggleProps> = ({
    value,
    onChange,
    className = '',
}) => {
    const options: ToggleOption[] = [
        { id: 'list', label: 'Вид списком', icon: <LayoutList size={16} />, iconOnly: true },
        { id: 'grid', label: 'Вид карточками', icon: <LayoutGrid size={16} />, iconOnly: true },
    ];

    const handleChange = (id: string) => {
        onChange(id as ViewMode);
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
