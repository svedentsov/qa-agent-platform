/**
 * Бейдж категории промпта
 */

import React from 'react';

interface CategoryBadgeProps {
    name?: string;
    icon?: string;
    color?: string;
}

export const CategoryBadge: React.FC<CategoryBadgeProps> = ({ name, icon, color }) => {
    if (!name) {
        return (
            <span className="text-[var(--text-tertiary)] text-sm">
                Без категории
            </span>
        );
    }

    return (
        <span 
            className="inline-flex items-center px-2 py-0.5 rounded text-xs font-medium border"
            style={color ? { 
                borderColor: color,
                color: color,
                backgroundColor: `${color}15`,
            } : {
                borderColor: 'var(--border-color)',
                color: 'var(--text-secondary)',
            }}
        >
            {icon && <span className="mr-1">{icon}</span>}
            {name}
        </span>
    );
};
