/**
 * Ячейка переменных промпта
 */

import React from 'react';
import { PromptVariable } from '../types';
import tableStyles from '../../../components/table/styles/Table.module.css';

interface VariablesCellProps {
    variables?: PromptVariable[];
}

export const VariablesCell: React.FC<VariablesCellProps> = ({ variables }) => {
    if (!variables || variables.length === 0) {
        return (
            <span className={tableStyles.tableTextMuted}>
                —
            </span>
        );
    }

    return (
        <div className="flex flex-wrap gap-1">
            {variables.slice(0, 3).map((variable, index) => (
                <code 
                    key={index}
                    className="px-1.5 py-0.5 bg-[var(--surface-secondary)] rounded text-xs font-mono text-[var(--text-secondary)]"
                >
                    {`{{${variable.name}}}`}
                </code>
            ))}
            {variables.length > 3 && (
                <span className="text-xs text-[var(--text-tertiary)]">
                    +{variables.length - 3}
                </span>
            )}
        </div>
    );
};
