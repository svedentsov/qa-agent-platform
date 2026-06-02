/**
 * Ячейка названия промпта (использует общий TitleCell)
 */

import React from 'react';
import { UserPrompt } from '../types';
import { TitleCell } from '../../../components/table';

interface PromptTitleCellProps {
    prompt: UserPrompt;
    onClick?: () => void;
    isDetailing?: boolean;
}

export const PromptTitleCell: React.FC<PromptTitleCellProps> = ({ 
    prompt, 
    onClick,
    isDetailing = false 
}) => {
    const handleClick = (e: React.MouseEvent) => {
        // Ctrl+ЛКМ - браузер сам откроет в новой вкладке
        if (e.shiftKey || e.ctrlKey || e.metaKey) {
            return;
        }
        e.preventDefault();
        onClick?.();
    };

    return (
        <TitleCell
            title={prompt.name}
            onClick={handleClick}
            isDetailing={isDetailing}
        />
    );
};
