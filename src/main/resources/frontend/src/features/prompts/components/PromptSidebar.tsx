import React, { FC, useMemo } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { AlertCircle } from 'lucide-react';
import { api } from '../../../api';
import { SearchInput } from '../../../components/SearchInput';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { usePromptStore } from '../usePromptStore';
import { PromptSummary } from '../../../types';
import { useDebounce } from '../../../hooks/useDebounce';
import styles from './PromptSidebar.module.css';

/**
 * Организм: Сайдбар для выбора промптов.
 * Отвечает за загрузку списка, фильтрацию и навигацию.
 */
export const PromptSidebar: FC = () => {
    const { activeTabId, searchTerm, setSearchTerm, openTab, setActiveTab, tabs } = usePromptStore();
    const queryClient = useQueryClient();

    const { data: prompts = [], isLoading, error } = useQuery<PromptSummary[]>({
        queryKey: ['prompts'],
        queryFn: api.getPromptsList
    });

    const debouncedSearchTerm = useDebounce(searchTerm, 300);

    const filteredPrompts = useMemo(() => {
        if (!debouncedSearchTerm.trim()) return prompts;
        const term = debouncedSearchTerm.toLowerCase();
        return prompts.filter(p => p.name.toLowerCase().includes(term));
    }, [prompts, debouncedSearchTerm]);

    const handleSelect = async (name: string) => {
        const existingTab = tabs.find(t => t.id === name);
        if (existingTab) {
            setActiveTab(name);
        } else {
            try {
                const content = await queryClient.fetchQuery({
                    queryKey: ['prompt', name],
                    queryFn: () => api.getPromptContent(name),
                    staleTime: 1000 * 60 * 5
                });
                openTab(name, content);
            } catch (e) {
                console.error(e);
            }
        }
    };

    return (
        <aside className={styles.sidebar}>
            <div className={styles.header}>
                <SearchInput
                    value={searchTerm}
                    onChange={setSearchTerm}
                    placeholder="Поиск шаблонов..."
                />
            </div>
            <div className={`${styles.list} customScrollbar`}>
                {isLoading && <div className={styles.state}>Загрузка...</div>}
                {error && <div className={styles.error}><AlertCircle size={16}/> Ошибка</div>}

                <ul className={styles.ul}>
                    {filteredPrompts.map(p => (
                        <li key={p.name}>
                            <button
                                className={`${styles.item} ${activeTabId === p.name ? styles.active : ''}`}
                                onClick={() => handleSelect(p.name)}
                                title={p.name} // Добавляем title, чтобы полное имя было видно при наведении
                            >
                                <span className={styles.itemName}>
                                    <TextHighlighter highlight={debouncedSearchTerm}>{p.name}</TextHighlighter>
                                </span>
                            </button>
                        </li>
                    ))}
                </ul>
            </div>
        </aside>
    );
};
