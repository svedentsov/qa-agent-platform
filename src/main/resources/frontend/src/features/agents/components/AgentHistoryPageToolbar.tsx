import React, { FC } from 'react';
import { Button } from '@fluentui/react-components';
import { X } from 'lucide-react';
import { SearchInput } from '../../../components';
import styles from '../AgentHistoryPage.module.css';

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
        <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', width: '100%' }}>
            {testCaseIdParam && (
                <Button
                    appearance="secondary"
                    className={styles.clearFilterButton}
                    onClick={onClearFilter}
                    title="Сбросить фильтр"
                    icon={<X size={14} />}
                >
                    Сбросить фильтр
                </Button>
            )}
            <div style={{ marginLeft: 'auto' }}>
                <SearchInput
                    value={localSearch}
                    onChange={onSearchChange}
                    placeholder="Поиск по имени агента..."
                    size="small"
                />
            </div>
        </div>
    );
};
