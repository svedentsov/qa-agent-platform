/**
 * Страница управления промптами
 */

import React, { useEffect, useCallback, useMemo, useState } from 'react';
import { Plus, FileText, RotateCcw, AlertCircle, Layers } from 'lucide-react';
import { usePromptStore } from '../store/usePromptStore';
import { SortBy, UserPrompt } from '../types';
import { CategoryEditorModal, PromptEditorModal, PromptDataTable, PromptDetailPanel } from '../components';
import { PROMPT_COLUMNS } from '../components/PromptDataTable';
import { Button } from '../../../components/elements';
import { Content } from '../../../components/containers';
import { Heading, SectionHeader } from '../../../components';
import { TableColumnSettings, useTableSettings } from '../../../components/table';
import { DataTableToolbar, FilterButton, SearchInput, TableToolbarButton } from '../../../components/table-toolbar';
import { useRouter } from '../../../hooks/useRouter';
import { naturalSortCompare } from '../../../utils/formatters';
import sharedStyles from '../../knowledge/styles/shared.module.css';
import { PromptFilterPanel, PromptQuickFilter } from '../components/PromptFilterPanel';
import styles from './PromptsPage.module.css';

const isTypingTarget = (target: EventTarget | null) => {
    if (!(target instanceof HTMLElement)) return false;
    const tag = target.tagName.toLowerCase();
    return tag === 'input' || tag === 'textarea' || tag === 'select' || target.isContentEditable;
};

const blurActiveElement = () => {
    if (document.activeElement instanceof HTMLElement) {
        document.activeElement.blur();
    }
};

const promptSortValue = (prompt: UserPrompt, sortBy: SortBy): string | number | undefined => {
    switch (sortBy) {
        case 'category':
            return prompt.categoryName ?? '';
        case 'usageCount':
            return prompt.usageCount;
        case 'updatedAt':
            return prompt.updatedAt;
        case 'name':
        default:
            return prompt.name;
    }
};

export const PromptsPage: React.FC = () => {
    const { search } = useRouter();
    const [quickFilter, setQuickFilter] = useState<PromptQuickFilter>('all');
    const [showFilters, setShowFilters] = useState(false);
    const [isCategoryModalOpen, setIsCategoryModalOpen] = useState(false);
    const {
        columns: promptColumns,
        isLoaded: arePromptColumnsLoaded,
        toggleColumnVisibility,
        moveColumn,
        resetSettings,
    } = useTableSettings<UserPrompt>('prompts-table', PROMPT_COLUMNS);
    const {
        prompts,
        isLoading,
        isModalOpen,
        modalMode,
        selectedPrompt,
        detailedPrompt,
        error,
        sortBy,
        sortDirection,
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

    const displayedPrompts = useMemo(() => {
        return [...filteredPrompts].sort((a, b) => {
            const valA = promptSortValue(a, sortBy);
            const valB = promptSortValue(b, sortBy);

            if (typeof valA === 'string' && typeof valB === 'string') {
                const dateA = Date.parse(valA);
                const dateB = Date.parse(valB);
                if (!isNaN(dateA) && !isNaN(dateB)) {
                    return sortDirection === 'desc' ? dateB - dateA : dateA - dateB;
                }
            }

            if (typeof valA === 'string' && typeof valB === 'string') {
                const comparison = naturalSortCompare(valA, valB);
                return sortDirection === 'desc' ? -comparison : comparison;
            }

            if (typeof valA === 'number' && typeof valB === 'number') {
                return sortDirection === 'desc' ? valB - valA : valA - valB;
            }

            return 0;
        });
    }, [filteredPrompts, sortBy, sortDirection]);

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

    const handleQuickFilterChange = useCallback((filter: PromptQuickFilter) => {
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
        setSortedPrompts(displayedPrompts);
    }, [displayedPrompts, setSortedPrompts]);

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
    const handleRowClick = useCallback((prompt: UserPrompt) => {
        setDetailedPrompt(detailedPrompt?.id === prompt.id ? null : prompt);
    }, [detailedPrompt?.id, setDetailedPrompt]);

    useEffect(() => {
        if (!detailedPrompt) return;

        const rowElement = document.querySelector<HTMLElement>(`[data-row-id="${CSS.escape(detailedPrompt.id)}"]`);
        rowElement?.scrollIntoView({ block: 'nearest' });
    }, [detailedPrompt]);

    useEffect(() => {
        const handleKeyDown = (event: KeyboardEvent) => {
            if (isModalOpen || isCategoryModalOpen || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) {
                return;
            }

            if (event.key === 'Escape') {
                if (!detailedPrompt) return;
                event.preventDefault();
                setDetailedPrompt(null);
                return;
            }

            if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') {
                return;
            }

            if (isTypingTarget(event.target) || displayedPrompts.length === 0) {
                return;
            }

            event.preventDefault();
            blurActiveElement();

            const currentIndex = detailedPrompt
                ? displayedPrompts.findIndex(prompt => prompt.id === detailedPrompt.id)
                : -1;

            if (event.key === 'ArrowDown') {
                const nextIndex = currentIndex < displayedPrompts.length - 1 ? currentIndex + 1 : 0;
                setDetailedPrompt(displayedPrompts[nextIndex]);
                return;
            }

            const previousIndex = currentIndex > 0 ? currentIndex - 1 : displayedPrompts.length - 1;
            setDetailedPrompt(displayedPrompts[previousIndex]);
        };

        window.addEventListener('keydown', handleKeyDown);
        return () => window.removeEventListener('keydown', handleKeyDown);
    }, [detailedPrompt, displayedPrompts, isCategoryModalOpen, isModalOpen, setDetailedPrompt]);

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

    // Проверяем, есть ли промпты вообще (до фильтрации)
    const showEmptyState = !isLoading && filteredPrompts.length === 0;
    const hasActiveFilters = Boolean(searchTerm.trim()) || categoryFilter !== 'ALL' || quickFilter !== 'all';
    const activePromptFilterCount = [
        categoryFilter !== 'ALL',
        quickFilter !== 'all',
    ].filter(Boolean).length;
    const configurableColumns = useMemo(
        () => promptColumns.filter(column => column.key !== 'checkbox' && column.key !== 'actions'),
        [promptColumns]
    );
    const visibleConfigurableColumnsCount = useMemo(
        () => configurableColumns.filter(column => column.visible).length,
        [configurableColumns]
    );
    const emptyTitle = prompts.length === 0
        ? 'Нет промптов'
        : 'Ничего не найдено';
    const emptyText = prompts.length === 0
        ? 'Нажмите кнопку "Новый промпт" выше'
        : 'Измените поисковый запрос или сбросьте фильтры';
    const containerClass = sharedStyles.pageContainer;

    return (
        <div className={containerClass}>
            <div className={sharedStyles.layout}>
                <Content className={sharedStyles.content}>
                    <SectionHeader
                        isPageHeader
                        title={<Heading level={2}>Промпты</Heading>}
                        actions={(
                            <>
                                <Button variant="primary" onClick={handleCreate}>
                                    <Plus size={16} />
                                    Новый промпт
                                </Button>
                                <Button variant="secondary" onClick={handleCreateCategory}>
                                    <Layers size={16} />
                                    Создать категорию
                                </Button>
                            </>
                        )}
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

                        <DataTableToolbar
                            visible
                            className={styles.filterToolbar}
                            left={
                                <>
                                    <SearchInput
                                        placeholder="Поиск промптов..."
                                        value={searchTerm}
                                        onChange={(e) => handleSearch(e.target.value)}
                                    />
                                    <FilterButton
                                        tooltip={activePromptFilterCount > 0 ? `Фильтры: ${activePromptFilterCount}` : 'Фильтры'}
                                        active={showFilters || activePromptFilterCount > 0}
                                        count={activePromptFilterCount}
                                        onClearFilters={handleResetFilters}
                                        onClick={() => setShowFilters(prev => !prev)}
                                    />
                                </>
                            }
                            right={arePromptColumnsLoaded ? (
                                <TableColumnSettings
                                    columns={promptColumns}
                                    onToggleVisibility={toggleColumnVisibility}
                                    onMoveColumn={moveColumn}
                                    onReset={resetSettings}
                                    trigger={(
                                        <TableToolbarButton
                                            type="button"
                                            iconOnly={false}
                                            tooltip="Настройка колонок"
                                            aria-label={`Настройка колонок: ${visibleConfigurableColumnsCount} из ${configurableColumns.length}`}
                                        >
                                            Колонки {visibleConfigurableColumnsCount}/{configurableColumns.length}
                                        </TableToolbarButton>
                                    )}
                                />
                            ) : undefined}
                        />

                        {showFilters && (
                            <PromptFilterPanel
                                categories={categories}
                                categoryFilter={categoryFilter}
                                quickFilter={quickFilter}
                                onCategoryChange={handleCategorySelect}
                                onQuickFilterChange={handleQuickFilterChange}
                            />
                        )}

                        {/* Таблица */}
                        {!showEmptyState && (
                            isLoading ? (
                                <div className={styles.loading}>
                                    <div className={styles.spinner} />
                                    <span>Загрузка...</span>
                                </div>
                            ) : (
                                <PromptDataTable
                                    className={styles.tableWrapper}
                                    onEdit={handleEdit}
                                    onRowClick={handleRowClick}
                                    prompts={displayedPrompts}
                                    onCategoryClick={handleCategoryClick}
                                    columns={promptColumns}
                                    isColumnsLoaded={arePromptColumnsLoaded}
                                    onMoveColumn={moveColumn}
                                />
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
