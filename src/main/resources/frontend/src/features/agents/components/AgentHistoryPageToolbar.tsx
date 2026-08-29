import React, { FC } from 'react';
import { X } from 'lucide-react';
import { Button, SearchInput } from '../../../components';
import styles from './AgentHistoryPageToolbar.module.css';

interface AgentHistoryPageToolbarProps {
    testCaseIdParam: string | null;
    localSearch: string;
    onSearchChange: (value: string) => void;
    onClearFilter: () => void;
}

export const AgentHistoryPageToolbar: FC<AgentHistoryPageToolbarProps> = ({
    testCaseIdParam,
    localSearch,
    onSearchChange,
    onClearFilter
}) => {
    return (
        <div className={styles.toolbar}>
            {testCaseIdParam && (
                <Button
                    variant="secondary"
                    className={styles.clearFilterButton}
                    onClick={onClearFilter}
                    title="Сбросить фильтр"
                    icon={<X size={14} />}
                >
                    Сбросить фильтр
                </Button>
            )}
            <div className={styles.searchSlot}>
                <SearchInput
                    value={localSearch}
                    onChange={onSearchChange}
                    placeholder="Поиск по имени агента..."
                    aria-label="Поиск по имени агента"
                    size="small"
                />
            </div>
        </div>
    );
};
