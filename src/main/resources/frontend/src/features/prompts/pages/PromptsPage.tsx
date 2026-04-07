/**
 * Страница управления промптами
 */

import React, { useEffect, useCallback, useMemo } from 'react';
import { Plus, FileText } from 'lucide-react';
import { usePromptStore } from '../store/usePromptStore';
import { PromptEditorModal, PromptDataTable, PromptDetailPanel } from '../components';
import { Button, Heading } from '../../../components/elements';
import { SectionHeader, Content } from '../../../components/containers';
import { SearchInput } from '../../../components/table-toolbar';
import styles from './PromptsPage.module.css';

export const PromptsPage: React.FC = () => {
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
    } = usePromptStore();

    // Загрузка данных при монтировании
    useEffect(() => {
        fetchPrompts();
        fetchCategories();
    }, []);
    
    // Обновляем sortedPrompts при изменении prompts
    useEffect(() => {
        setSortedPrompts(prompts);
    }, [prompts, setSortedPrompts]);
    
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

    // Обработчик поиска
    const handleSearch = useCallback((value: string) => {
        setFilter({ searchTerm: value || undefined });
    }, [setFilter]);

    // Проверяем, есть ли промпты вообще (до фильтрации)
    const showEmptyState = !isLoading && prompts.length === 0;

    return (
        <div className={styles.page}>
            {/* Заголовок страницы - сверху на всю ширину */}
            <SectionHeader
                isPageHeader
                title={<Heading level={2}>Промпты</Heading>}
                actions={
                    <>
                        <SearchInput
                            placeholder="Поиск промптов..."
                            onChange={handleSearch}
                        />
                        <Button variant="primary" onClick={handleCreate}>
                            <Plus size={16} />
                            Новый промпт
                        </Button>
                    </>
                }
            />

            <div className={styles.mainContent}>
                <Content>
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
