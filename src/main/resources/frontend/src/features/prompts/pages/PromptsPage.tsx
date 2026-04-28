/**
 * Страница управления промптами
 */

import React, { useEffect, useCallback, useMemo, useState } from 'react';
import { Plus, FileText, RotateCcw, AlertCircle, Clock, Flame, Braces, ListFilter, Layers } from 'lucide-react';
import { usePromptStore } from '../store/usePromptStore';
import { UserPrompt } from '../types';
import { CategoryEditorModal, PromptEditorModal, PromptDataTable, PromptDetailPanel } from '../components';
import { Button, Heading } from '../../../components/elements';
import { SectionHeader, Content } from '../../../components/containers';
import { FilterSidebar, SearchInput } from '../../../components';
import { useRouter } from '../../../hooks/useRouter';
import { useThemeStore } from '../../../state/useThemeStore';
import sharedStyles from '../../knowledge/styles/shared.module.css';
import styles from './PromptsPage.module.css';

export const PromptsPage: React.FC = () => {
    const { search } = useRouter();
    const [quickFilter, setQuickFilter] = useState<'all' | 'popular' | 'recent' | 'withVariables' | 'withoutVariables'>('all');
    const [isCategoryModalOpen, setIsCategoryModalOpen] = useState(false);
    const contentLayout = useThemeStore((state) => state.contentLayout);
    const {
        prompts,
        isLoading,
        isModalOpen,
        modalMode,
        selectedPrompt,
        detailedPrompt,
        sortedPrompts,
        error,
        fetchPrompts,
        fetchCategories,
        openModal,
        closeModal,
        setFilter,
        setSort,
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
        const normalizedSearch = searchTerm.trim().toLowerCase();

        const matchesQuickFilter = (prompt: UserPrompt) => {
            const variableCount = prompt.variables?.length ?? 0;
            switch (quickFilter) {
                case 'withVariables':
                    return variableCount > 0;
                case 'withoutVariables':
                    return variableCount === 0;
                default:
                    return true;
            }
        };

        const result = prompts.filter((prompt) => {
            const matchesCategory = categoryFilter === 'ALL' || prompt.categoryId === categoryFilter;
            if (!matchesCategory) {
                return false;
            }

            if (!matchesQuickFilter(prompt)) {
                return false;
            }

            if (!normalizedSearch) {
                return true;
            }

            return [
                prompt.name,
                prompt.description,
                prompt.content,
                prompt.categoryName,
            ]
                .filter(Boolean)
                .some(value => value!.toLowerCase().includes(normalizedSearch));
        });

        if (quickFilter === 'popular') {
            return [...result].sort((a, b) => (b.usageCount ?? 0) - (a.usageCount ?? 0));
        }
        if (quickFilter === 'recent') {
            return [...result].sort((a, b) => new Date(b.updatedAt || b.createdAt).getTime() - new Date(a.updatedAt || a.createdAt).getTime());
        }
        return result;
    }, [prompts, categoryFilter, quickFilter, searchTerm]);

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

    const handleResetFilters = useCallback(() => {
        setFilter({ categoryId: 'ALL', searchTerm: undefined });
        setQuickFilter('all');
    }, [setFilter]);

    const handleQuickFilterChange = useCallback((filter: typeof quickFilter) => {
        setQuickFilter(filter);
        if (filter === 'popular') {
            setSort('usageCount', 'desc');
        } else if (filter === 'recent') {
            setSort('updatedAt', 'desc');
        }
    }, [setSort]);

    const handleRetryLoad = useCallback(() => {
        fetchPrompts();
        fetchCategories();
    }, [fetchCategories, fetchPrompts]);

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
    const handleEdit = useCallback((prompt: UserPrompt) => {
        openModal('edit', prompt);
    }, [openModal]);

    // Обработчик создания
    const handleCreate = useCallback(() => {
        openModal('create');
    }, [openModal]);

    const handleCreateCategory = useCallback(() => {
        setIsCategoryModalOpen(true);
    }, []);

    const categorySidebarItems = useMemo(() => [
        {
            id: 'ALL',
            label: 'Все промпты',
            count: prompts.length,
            icon: <Layers size={16} />,
        },
        ...categories.map(category => ({
            id: category.id,
            label: category.name,
            count: typeof category.promptCount === 'number'
                ? category.promptCount
                : prompts.filter(prompt => prompt.categoryId === category.id).length,
        })),
    ], [categories, prompts]);

    // Проверяем, есть ли промпты вообще (до фильтрации)
    const showEmptyState = !isLoading && filteredPrompts.length === 0;
    const hasActiveFilters = Boolean(searchTerm.trim()) || categoryFilter !== 'ALL' || quickFilter !== 'all';
    const emptyTitle = prompts.length === 0
        ? 'Нет промптов'
        : 'Ничего не найдено';
    const emptyText = prompts.length === 0
        ? 'Нажмите кнопку "Новый промпт" выше'
        : 'Измените поисковый запрос или сбросьте фильтры';
    const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

    return (
        <div className={containerClass}>
            <div className={sharedStyles.layout}>
                <FilterSidebar
                    title="Категории"
                    items={categorySidebarItems}
                    activeId={categoryFilter}
                    onSelect={handleCategorySelect}
                    onCreate={handleCreateCategory}
                    createActionLabel="Создать категорию"
                />

                <Content className={sharedStyles.content}>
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

                    <div className={sharedStyles.contentInner}>
                        {error && (
                            <div className={styles.errorBanner} role="alert">
                                <AlertCircle size={18} />
                                <span>{error}</span>
                                <Button variant="outline" size="small" onClick={handleRetryLoad}>
                                    Повторить
                                </Button>
                            </div>
                        )}

                        <div className={styles.quickFilters} aria-label="Быстрые фильтры промптов">
                            <Button
                                variant={quickFilter === 'all' ? 'primary' : 'outline'}
                                size="small"
                                onClick={() => handleQuickFilterChange('all')}
                            >
                                <ListFilter size={14} />
                                Все
                            </Button>
                            <Button
                                variant={quickFilter === 'popular' ? 'primary' : 'outline'}
                                size="small"
                                onClick={() => handleQuickFilterChange('popular')}
                            >
                                <Flame size={14} />
                                Популярные
                            </Button>
                            <Button
                                variant={quickFilter === 'recent' ? 'primary' : 'outline'}
                                size="small"
                                onClick={() => handleQuickFilterChange('recent')}
                            >
                                <Clock size={14} />
                                Недавние
                            </Button>
                            <Button
                                variant={quickFilter === 'withVariables' ? 'primary' : 'outline'}
                                size="small"
                                onClick={() => handleQuickFilterChange('withVariables')}
                            >
                                <Braces size={14} />
                                С переменными
                            </Button>
                            <Button
                                variant={quickFilter === 'withoutVariables' ? 'primary' : 'outline'}
                                size="small"
                                onClick={() => handleQuickFilterChange('withoutVariables')}
                            >
                                <Braces size={14} />
                                Без переменных
                            </Button>
                        </div>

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
                                <p className={styles.emptyTitle}>{emptyTitle}</p>
                                <p className={styles.emptyText}>{emptyText}</p>
                                {hasActiveFilters && (
                                    <Button variant="outline" size="small" onClick={handleResetFilters}>
                                        <RotateCcw size={14} />
                                        Сбросить фильтры
                                    </Button>
                                )}
                            </div>
                        )}
                    </div>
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

            <CategoryEditorModal
                isOpen={isCategoryModalOpen}
                mode="create"
                category={null}
                onClose={() => setIsCategoryModalOpen(false)}
            />
        </div>
    );
};
