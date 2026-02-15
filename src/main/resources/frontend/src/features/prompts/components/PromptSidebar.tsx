import React, { FC, useMemo } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { SearchInput } from '../../../components/SearchInput';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { usePromptStore } from '../usePromptStore';
import { PromptSummary } from '../../../types';
import { useDebounce } from '../../../hooks/useDebounce';
import * as promptApi from '../api/promptApi';
import styles from './PromptSidebar.module.css';

export const PromptSidebar: FC = () => {
    const { activeTabId, searchTerm, setSearchTerm, openTab, tabs } = usePromptStore();
    const queryClient = useQueryClient();
    const debouncedSearch = useDebounce(searchTerm, 300);

    const { data: prompts = [], isLoading } = useQuery<PromptSummary[]>({
        queryKey: ['prompts'],
        queryFn: promptApi.getPromptsList
    });

    const filteredPrompts = useMemo(() => {
        const term = debouncedSearch.toLowerCase();
        return prompts.filter(p => p.name.toLowerCase().includes(term));
    }, [prompts, debouncedSearch]);

    const handleSelect = async (name: string) => {
        if (tabs.find(t => t.id === name)) {
            usePromptStore.getState().setActiveTab(name);
            return;
        }
        const content = await queryClient.fetchQuery({
            queryKey: ['prompt', name],
            queryFn: () => promptApi.getPromptContent(name)
        });
        openTab(name, content);
    };

    return (
        <aside className={styles.sidebar}>
            <div className={styles.header}>
                <SearchInput value={searchTerm} onChange={setSearchTerm} placeholder="Поиск шаблонов..." />
            </div>
            <div className={`${styles.list} customScrollbar`}>
                {isLoading ? <div className={styles.state}>Загрузка...</div> : (
                    <ul className={styles.ul}>
                        {filteredPrompts.map(p => (
                            <li key={p.name}>
                                <button className={`${styles.item} ${activeTabId === p.name ? styles.active : ''}`} onClick={() => handleSelect(p.name)}>
                                    <span className={styles.itemName}>
                                        <TextHighlighter highlight={debouncedSearch}>{p.name}</TextHighlighter>
                                    </span>
                                </button>
                            </li>
                        ))}
                    </ul>
                )}
            </div>
        </aside>
    );
};
