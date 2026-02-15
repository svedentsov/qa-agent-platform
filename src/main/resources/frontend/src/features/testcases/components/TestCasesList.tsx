import React, { useState, useMemo, useRef } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus, Edit3, Play, Search, Filter, X, ExternalLink, RefreshCw, Settings, Copy, Trash2 } from 'lucide-react';
import * as api from '../api/testCaseApi';
import toast from 'react-hot-toast';
import { StatusBadge } from './StatusBadge';
import { TestCase, TestCaseTypeType, PriorityType, TestCaseStatusType } from '../types';
import { useRouter } from '../../../hooks/useRouter';
import { TestCasesTable } from './TestCasesTable';
import { ColumnSettings } from './TestCasesTable/ColumnSettings';
import { useTableSettings } from './TestCasesTable/useTableSettings';
import styles from './ProjectTestCasesContent.module.css';

interface Filters {
  search: string;
  types: TestCaseTypeType[];
  priorities: PriorityType[];
  statuses: TestCaseStatusType[];
}

const initialFilters: Filters = {
  search: '',
  types: [],
  priorities: [],
  statuses: [],
};

interface TestCasesListProps {
  projectId: string;
  onCreateTestCase?: () => void;
}

export const TestCasesList: React.FC<TestCasesListProps> = ({
    projectId,
    onCreateTestCase
}) => {
    const { navigate } = useRouter();
    const queryClient = useQueryClient();
    const [showFilters, setShowFilters] = useState(false);
    const [filters, setFilters] = useState<Filters>(initialFilters);
    const carouselRef = useRef<HTMLDivElement>(null);

    // Handle horizontal scroll with mouse wheel
    const handleWheel = (e: React.WheelEvent<HTMLDivElement>) => {
        if (carouselRef.current) {
            e.preventDefault();
            carouselRef.current.scrollLeft += e.deltaY;
        }
    };

    // Toggle filter value
    const toggleFilter = (category: keyof Omit<Filters, 'search'>, value: string) => {
        setFilters(prev => ({
            ...prev,
            [category]: prev[category].includes(value as any)
                ? prev[category].filter(v => v !== value)
                : [...prev[category], value as any]
        }));
    };

    // Clear all filters
    const clearFilters = () => {
        setFilters(initialFilters);
    };

    // Check if any filter is active
    const hasActiveFilters = filters.types.length > 0 || filters.priorities.length > 0 || filters.statuses.length > 0 || filters.search;

    // Fetch test cases
    const { data: testCases = [], isLoading: isTestCasesLoading } = useQuery({
        queryKey: ['testCases', projectId],
        queryFn: () => api.getTestCasesByProject(projectId),
        enabled: !!projectId,
    });

    // Fetch drafts
    const { data: drafts = [], isLoading: isDraftsLoading } = useQuery({
        queryKey: ['checklistDrafts', projectId],
        queryFn: () => api.getDraftsByProject(projectId),
        enabled: !!projectId,
    });

    // Fetch sources
    const { data: sources = [], isLoading: isSourcesLoading } = useQuery({
        queryKey: ['testCaseSources', projectId],
        queryFn: () => api.getSourcesByProject(projectId),
        enabled: !!projectId,
    });

    const handleGenerateDraft = async (sourceId: string) => {
        try {
            await api.generateDraft(sourceId, {});
            setTimeout(() => {
                // Refresh will happen through query invalidation in parent or manually
                window.location.reload();
            }, 2000);
        } catch (error) {
            console.error('Failed to generate draft:', error);
        }
    };

    // Filter test cases
    const filteredTestCases = useMemo(() => {
        return testCases.filter(tc => {
            // Search filter
            if (filters.search) {
                const searchLower = filters.search.toLowerCase();
                const matchesSearch =
                    tc.title.toLowerCase().includes(searchLower) ||
                    (tc.description && tc.description.toLowerCase().includes(searchLower)) ||
                    tc.steps.some(step => step.toLowerCase().includes(searchLower));
                if (!matchesSearch) return false;
            }

            // Type filter
            if (filters.types.length > 0 && !filters.types.includes(tc.type)) {
                return false;
            }

            // Priority filter
            if (filters.priorities.length > 0 && !filters.priorities.includes(tc.priority)) {
                return false;
            }

            // Status filter
            if (filters.statuses.length > 0 && !filters.statuses.includes(tc.status)) {
                return false;
            }

            return true;
        });
    }, [testCases, filters]);

    // Table settings - moved after filteredTestCases declaration
    const testCaseIds = filteredTestCases.map(tc => tc.id);
    const {
        visibleColumns,
        toggleColumnVisibility,
        moveColumn,
        resetSettings,
        allColumns,
        selectedIds,
        clearSelection,
        isAllSelected,
        isIndeterminate,
        selectAll,
        selectRow,
    } = useTableSettings(testCaseIds);

    const selectedCount = selectedIds.size;
    const hasSelected = selectedCount > 0;

    // Delete mutation for single test case
    const deleteMutation = useMutation({
        mutationFn: (id: string) => api.deleteTestCase(id),
        onSuccess: () => {
            toast.success('Тест-кейс удален');
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка удаления: ${error.message}`);
        },
    });

    // Bulk delete mutation
    const bulkDeleteMutation = useMutation({
        mutationFn: async (ids: string[]) => {
            await Promise.all(ids.map(id => api.deleteTestCase(id)));
        },
        onSuccess: () => {
            toast.success(`Удалено ${selectedCount} тест-кейсов`);
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            clearSelection();
        },
        onError: (error: Error) => {
            toast.error(`Ошибка удаления: ${error.message}`);
        },
    });

    const handleDelete = async (tc: TestCase) => {
        if (confirm(`Удалить тест-кейс "${tc.title}"? Это действие нельзя отменить.`)) {
            deleteMutation.mutate(tc.id);
        }
    };

    const handleDeleteSelected = async () => {
        if (selectedCount === 0) return;
        if (confirm(`Удалить ${selectedCount} выбранных тест-кейсов? Это действие нельзя отменить.`)) {
            bulkDeleteMutation.mutate(Array.from(selectedIds));
        }
    };

    const isLoading = isTestCasesLoading || isDraftsLoading || isSourcesLoading || deleteMutation.isPending || bulkDeleteMutation.isPending;

    if (isLoading) {
        return (
            <div className={styles.loadingState}>
                <span>Загрузка...</span>
            </div>
        );
    }

    const totalTestCases = testCases.length;

    return (
        <div className={styles.testCasesListContainer}>
                {/* Test Cases Section */}
                <section className={styles.section}>
                    {/* Search and Filters */}
                    {totalTestCases > 0 && (
                    <div className={styles.testCasesHeader}>
                        <div className={styles.headerActionsLeft}>
                            <button
                                className={styles.filterToggle}
                            onClick={() => onCreateTestCase ? onCreateTestCase() : navigate(`/test-cases/new?projectId=${projectId}`)}
                            >
                                Новый тест-кейс
                            </button>
                            
                            {/* Bulk Actions */}
                            <button
                                type="button"
                                className={`${styles.iconBtn} ${hasSelected ? styles.iconBtnActive : ''}`}
                                onClick={() => { /* TODO: Clone selected */ }}
                                disabled={!hasSelected}
                                title={hasSelected ? `Клонировать ${selectedCount} выбранных` : 'Выберите тест-кейсы для клонирования'}
                            >
                                <Copy size={18} />
                            </button>
                            <button
                                type="button"
                                className={`${styles.iconBtn} ${styles.iconBtnDanger} ${hasSelected ? styles.iconBtnDangerActive : ''}`}
                                onClick={handleDeleteSelected}
                                disabled={!hasSelected || bulkDeleteMutation.isPending}
                                title={hasSelected ? `Удалить ${selectedCount} выбранных` : 'Выберите тест-кейсы для удаления'}
                            >
                                <Trash2 size={18} />
                            </button>
                        </div>

                        {/* Active Filters Display */}
                        {hasActiveFilters && (
                            <div className={styles.activeFiltersWrapper}>
                                <div
                                    ref={carouselRef}
                                    className={styles.activeFiltersCarousel}
                                    onWheel={handleWheel}
                                >
                                    {filters.search && (
                                        <span className={styles.activeFilterChip}>
                                            Поиск: "{filters.search}"
                                            <button onClick={() => setFilters(prev => ({ ...prev, search: '' }))}><X size={12} /></button>
                                        </span>
                                    )}
                                    {filters.types.map(type => (
                                        <span key={type} className={styles.activeFilterChip}>
                                            {type === 'POSITIVE' && 'Позитивный'}
                                            {type === 'NEGATIVE' && 'Негативный'}
                                            {type === 'EDGE_CASE' && 'Граничный'}
                                            <button onClick={() => toggleFilter('types', type)}><X size={12} /></button>
                                        </span>
                                    ))}
                                    {filters.priorities.map(priority => (
                                        <span key={priority} className={styles.activeFilterChip}>
                                            {priority === 'HIGH' && 'Высокий'}
                                            {priority === 'MEDIUM' && 'Средний'}
                                            {priority === 'LOW' && 'Низкий'}
                                            <button onClick={() => toggleFilter('priorities', priority)}><X size={12} /></button>
                                        </span>
                                    ))}
                                    {filters.statuses.map(status => (
                                        <span key={status} className={styles.activeFilterChip}>
                                            {status === 'DRAFT' && 'Черновик'}
                                            {status === 'ACTIVE' && 'Активен'}
                                            {status === 'PENDING_APPROVAL' && 'На ревью'}
                                            {status === 'APPROVED' && 'Одобрен'}
                                            {status === 'ARCHIVED' && 'Архивирован'}
                                            <button onClick={() => toggleFilter('statuses', status)}><X size={12} /></button>
                                        </span>
                                    ))}
                                </div>
                                <button
                                    className={styles.clearAllFiltersBtn}
                                    onClick={clearFilters}
                                    title="Очистить все фильтры"
                                >
                                    <X size={14} />
                                </button>
                            </div>
                        )}

                        <div className={styles.searchFilterContainer}>
                            {/* Search Input */}
                            <div className={styles.searchWrapper}>
                                <Search size={16} className={styles.searchIcon} />
                                <input
                                    type="text"
                                    className={styles.searchInput}
                                    placeholder="Поиск тест-кейсов..."
                                    value={filters.search}
                                    onChange={(e) => setFilters(prev => ({ ...prev, search: e.target.value }))}
                                    onKeyDown={(e) => {
                                        if (e.key === 'Escape') {
                                            setFilters(prev => ({ ...prev, search: '' }));
                                        }
                                    }}
                                />
                                {filters.search && (
                                    <button
                                        className={styles.clearSearch}
                                        onClick={() => setFilters(prev => ({ ...prev, search: '' }))}
                                    >
                                        <X size={14} />
                                    </button>
                                )}
                            </div>

                            {/* Filter Toggle Button */}
                            <button
                                className={`${styles.filterToggle} ${showFilters || hasActiveFilters ? styles.active : ''}`}
                                onClick={() => setShowFilters(!showFilters)}
                                title="Фильтры"
                            >
                                <Filter size={18} />
                                {hasActiveFilters && <span className={styles.filterBadge}>!</span>}
                            </button>
                            
                            {/* Column Settings */}
                            <ColumnSettings
                                columns={allColumns}
                                onToggleVisibility={toggleColumnVisibility}
                                onMoveColumn={moveColumn}
                                onReset={resetSettings}
                                trigger={
                                    <button className={styles.filterToggle} title="Настройка колонок">
                                        <Settings size={18} />
                                    </button>
                                }
                            />
                        </div>
                    </div>
                    )}

                    {/* Filters Panel */}
                {showFilters && (
                    <div className={styles.filtersPanel}>
                        {/* Type Filters */}
                        <div className={styles.filterGroup}>
                            <label className={styles.filterLabel}>Тип</label>
                            <div className={styles.filterOptions}>
                                {['POSITIVE', 'NEGATIVE', 'EDGE_CASE'].map(type => (
                                    <button
                                        key={type}
                                        className={`${styles.filterChip} ${filters.types.includes(type as TestCaseTypeType) ? styles.active : ''}`}
                                        onClick={() => toggleFilter('types', type)}
                                    >
                                        {type === 'POSITIVE' && 'Позитивный'}
                                        {type === 'NEGATIVE' && 'Негативный'}
                                        {type === 'EDGE_CASE' && 'Граничный'}
                                    </button>
                                ))}
                            </div>
                        </div>

                        {/* Priority Filters */}
                        <div className={styles.filterGroup}>
                            <label className={styles.filterLabel}>Приоритет</label>
                            <div className={styles.filterOptions}>
                                {['HIGH', 'MEDIUM', 'LOW'].map(priority => (
                                    <button
                                        key={priority}
                                        className={`${styles.filterChip} ${filters.priorities.includes(priority as PriorityType) ? styles.active : ''}`}
                                        onClick={() => toggleFilter('priorities', priority)}
                                    >
                                        {priority === 'HIGH' && 'Высокий'}
                                        {priority === 'MEDIUM' && 'Средний'}
                                        {priority === 'LOW' && 'Низкий'}
                                    </button>
                                ))}
                            </div>
                        </div>

                        {/* Status Filters */}
                        <div className={styles.filterGroup}>
                            <label className={styles.filterLabel}>Статус</label>
                            <div className={styles.filterOptions}>
                                {['DRAFT', 'ACTIVE', 'PENDING_APPROVAL', 'APPROVED', 'ARCHIVED'].map(status => (
                                    <button
                                        key={status}
                                        className={`${styles.filterChip} ${filters.statuses.includes(status as TestCaseStatusType) ? styles.active : ''}`}
                                        onClick={() => toggleFilter('statuses', status)}
                                    >
                                        {status === 'DRAFT' && 'Черновик'}
                                        {status === 'ACTIVE' && 'Активен'}
                                        {status === 'PENDING_APPROVAL' && 'На ревью'}
                                        {status === 'APPROVED' && 'Одобрен'}
                                        {status === 'ARCHIVED' && 'Архивирован'}
                                    </button>
                                ))}
                            </div>
                        </div>

                        {/* Clear Filters */}
                        {hasActiveFilters && (
                            <button className={styles.clearFilters} onClick={clearFilters}>
                                <X size={14} />
                                Сбросить фильтры
                            </button>
                        )}
                    </div>
                )}

                {/* Test Cases Table */}
                {filteredTestCases.length === 0 && !hasActiveFilters ? (
                    <div className={styles.emptySection}>
                        <p>У вас пока нет тест-кейсов. Создайте первый тест-кейс, чтобы начать работу.</p>
                        <button
                            className={styles.primaryBtn}
                            onClick={() => onCreateTestCase ? onCreateTestCase() : navigate(`/test-cases/new?projectId=${projectId}`)}
                            style={{ marginTop: '1rem' }}
                        >
                            <Plus size={16} />
                            Создать тест-кейс
                        </button>
                    </div>
                ) : filteredTestCases.length === 0 && hasActiveFilters ? (
                    <div className={styles.emptySection}>
                        <p>Нет тест-кейсов, соответствующих фильтрам</p>
                    </div>
                ) : (
                    <div className={styles.tableWrapper}>
                        <TestCasesTable
                            testCases={filteredTestCases}
                            onEdit={(tc) => navigate(`/test-cases/${tc.id}/edit`)}
                            onDelete={handleDelete}
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                            onSelectAll={selectAll}
                            isAllSelected={isAllSelected}
                            isIndeterminate={isIndeterminate}
                        />
                    </div>
                )}
            </section>

            {/* Drafts Section */}
            {drafts.length > 0 && (
                <section className={styles.section}>
                    <h3 className={styles.sectionTitle}>Черновики ({drafts.length})</h3>
                    <div className={styles.draftsList}>
                        {drafts.map(draft => (
                            <div
                                key={draft.id}
                                className={styles.draftCard}
                                onClick={() => navigate(`/test-cases/drafts/${draft.id}`)}
                            >
                                <div className={styles.draftHeader}>
                                    <span className={styles.draftId}>Черновик #{draft.id.slice(0, 8)}</span>
                                    <StatusBadge status={draft.status} />
                                </div>
                                <div className={styles.draftStats}>
                                    <span>{draft.draftItems.length} пунктов</span>
                                    {draft.humanReviewed && <span>✓ Проверено</span>}
                                </div>
                                <div className={styles.draftActions}>
                                    {draft.status === 'DRAFT' && (
                                        <button
                                            className={styles.smallBtn}
                                            onClick={(e) => {
                                                e.stopPropagation();
                                                navigate(`/test-cases/drafts/${draft.id}/edit`);
                                            }}
                                        >
                                            <Edit3 size={14} />
                                            Редактировать
                                        </button>
                                    )}
                                    {draft.status === 'APPROVED' && (
                                        <button
                                            className={`${styles.smallBtn} ${styles.primaryBtn}`}
                                            onClick={(e) => {
                                                e.stopPropagation();
                                                handleGenerateDraft(draft.sourceId);
                                            }}
                                        >
                                            <Play size={14} />
                                            Сгенерировать
                                        </button>
                                    )}
                                </div>
                            </div>
                        ))}
                    </div>
                </section>
            )}

            {/* Sources Section */}
            {sources.length > 0 && (
                <section className={styles.section}>
                    <h3 className={styles.sectionTitle}>Источники ({sources.length})</h3>
                    <div className={styles.sourcesList}>
                        {sources.map(source => (
                            <div key={source.id} className={styles.sourceCard}>
                                <div className={styles.sourceHeader}>
                                    <h4>{source.title}</h4>
                                    <span className={styles.sourceType}>{source.sourceType}</span>
                                </div>
                                {source.confluenceUrl && (
                                    <a
                                        href={source.confluenceUrl}
                                        target="_blank"
                                        rel="noopener noreferrer"
                                        className={styles.sourceLink}
                                    >
                                        <ExternalLink size={14} />
                                        Открыть в Confluence
                                    </a>
                                )}
                                <button
                                    className={styles.smallBtn}
                                    onClick={() => handleGenerateDraft(source.id)}
                                >
                                    <RefreshCw size={14} />
                                    Перегенерировать
                                </button>
                            </div>
                        ))}
                    </div>
                </section>
            )}
        </div>
    );
};
