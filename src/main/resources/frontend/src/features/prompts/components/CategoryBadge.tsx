/**
 * Бейдж категории промпта
 */

import React from 'react';

interface CategoryBadgeProps {
    name?: string;
}

export const CategoryBadge: React.FC<CategoryBadgeProps> = ({ name }) => {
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
            style={{
                borderColor: 'var(--border-color)',
                color: 'var(--text-secondary)',
            }}
        >
            {name}
        </span>
    );
};
