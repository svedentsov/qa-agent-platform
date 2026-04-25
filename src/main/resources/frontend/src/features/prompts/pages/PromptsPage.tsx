/**
 * Страница управления промптами
 */

import React, { useEffect, useCallback, useMemo } from 'react';
import { Plus, FileText, Layers } from 'lucide-react';
import { usePromptStore } from '../store/usePromptStore';
import { PromptEditorModal, PromptDataTable, PromptDetailPanel } from '../components';
import { Button, Heading } from '../../../components/elements';
import { SectionHeader, Content } from '../../../components/containers';
import { SearchInput, FilterSidebar } from '../../../components';
import { useRouter } from '../../../hooks/useRouter';
import styles from './PromptsPage.module.css';

export const PromptsPage: React.FC = () => {
    const { search } = useRouter();
    const {
        prompts,
        isLoading,
        isModalOpen,
        modalMode,
        selectedPrompt,
        detailedPrompt,
        sortedPrompts,
        fetchPrompts,
        fetchCategories,
        openModal,
        closeModal,
        setFilter,
        setDetailedPrompt,
        setSortedPrompts,
        categories,
    } = usePromptStore();

    // Filter state
    const filters = usePromptStore((state) => state.filters);
    const searchTerm = filters?.searchTerm ?? '';
    const categoryFilter = filters?.categoryId ?? 'ALL';

    // Фильтруем промпты для отображения в таблице
    const filteredPrompts = useMemo(() => {
        if (categoryFilter === 'ALL') return prompts;
        return prompts.filter(p => p.categoryId === categoryFilter);
    }, [prompts, categoryFilter]);

    // Build sidebar items - используем ВСЕ промпты для подсчёта (не фильтрованные)
    const sidebarItems = useMemo(() => {
        const items = [
            { id: 'ALL', label: 'Все промпты', icon: <Layers size={16} />, count: prompts.length },
            ...categories.map((cat) => ({
                id: cat.id,
                label: cat.name,
                count: prompts.filter(p => p.categoryId === cat.id).length,
            })),
        ];
        return items;
    }, [categories, prompts]);

    // Handlers
    const handleCategorySelect = useCallback((id: string) => {
        setFilter({ categoryId: id === 'ALL' ? 'ALL' : id });
    }, [setFilter]);

    const handleCategoryClick = useCallback((categoryId: string) => {
        setFilter({ categoryId });
    }, [setFilter]);

    const handleSearch = useCallback((value: string) => {
        setFilter({ searchTerm: value || undefined });
    }, [setFilter]);

    // Загрузка данных при монтировании
    useEffect(() => {
        fetchPrompts();
        fetchCategories();
    }, []);
    
    // Обновляем sortedPrompts при изменении prompts
    useEffect(() => {
        setSortedPrompts(prompts);
    }, [prompts, setSortedPrompts]);

    useEffect(() => {
        const promptId = new URLSearchParams(search).get('promptId');
        if (!promptId || prompts.length === 0) return;

        const prompt = prompts.find(item => item.id === promptId);
        if (prompt) {
            setDetailedPrompt(prompt);
            if (prompt.categoryId) {
                setFilter({ categoryId: prompt.categoryId });
            }
        }
    }, [prompts, search, setDetailedPrompt, setFilter]);
    
    // Обработчик клика по строке (открытие detail panel)
    const handleRowClick = useCallback((prompt: typeof prompts[0]) => {
        setDetailedPrompt(prompt);
    }, [setDetailedPrompt]);

    // Обработчик редактирования
    const handleEdit = useCallback((prompt: { id: string; name: string; description?: string; content: string; category?: string; variables?: { name: string; description?: string }[]; usageCount?: number; createdAt: string; updatedAt: string }) => {
        openModal('edit', prompt);
    }, [openModal]);

    // Обработчик создания
    const handleCreate = useCallback(() => {
        openModal('create');
    }, [openModal]);

    // Проверяем, есть ли промпты вообще (до фильтрации)
    const showEmptyState = !isLoading && filteredPrompts.length === 0;

    return (
        <div className={styles.page}>
            <div className={styles.mainContent}>
                {/* Sidebar */}
                <FilterSidebar
                    title="Категории"
                    items={sidebarItems}
                    activeId={categoryFilter}
                    onSelect={handleCategorySelect}
                />

                <Content>
                    {/* Header внутри контента */}
                    <SectionHeader
                        isPageHeader
                        title={<Heading level={2}>Промпты</Heading>}
                        actions={
                            <>
                                <SearchInput value={searchTerm} onChange={handleSearch} placeholder="Поиск промптов..." />
                                <Button variant="primary" onClick={handleCreate}>
                                    <Plus size={16} />
                                    Новый промпт
                                </Button>
                            </>
                        }
                    />

                    {/* Таблица */}
                    {!showEmptyState && (
                        isLoading ? (
                            <div className={styles.loading}>
                                <div className={styles.spinner} />
                                <span>Загрузка...</span>
                            </div>
                        ) : (
                            <div className={styles.tableWrapper}>
                                <PromptDataTable 
                                    onEdit={handleEdit}
                                    onRowClick={handleRowClick}
                                    prompts={filteredPrompts}
                                    onCategoryClick={handleCategoryClick}
                                />
                            </div>
                        )
                    )}

                    {/* Empty State */}
                    {showEmptyState && (
                        <div className={styles.emptyState}>
                            <FileText size={48} className={styles.emptyIcon} />
                            <p className={styles.emptyTitle}>Нет промптов</p>
                            <p className={styles.emptyText}>Нажмите кнопку "Новый промпт" выше</p>
                        </div>
                    )}
                </Content>
                
                {/* Detail Panel */}
                {detailedPrompt && (
                    <PromptDetailPanel prompt={detailedPrompt} />
                )}
            </div>

            {/* Модальное окно редактора */}
            <PromptEditorModal
                isOpen={isModalOpen}
                mode={modalMode}
                prompt={selectedPrompt}
                onClose={closeModal}
            />
        </div>
    );
};
