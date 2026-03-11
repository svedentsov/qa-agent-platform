import React, { useState, useMemo, useEffect, useCallback } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus, Copy, Trash2, Wand2 } from 'lucide-react';
import * as api from '../api/testCaseApi';
import toast from 'react-hot-toast';
import { TestCase } from '../types';
import { useRouter } from '../../../hooks/useRouter';
import { TestCasesTableNew } from './TestCasesTable';
import { TestCasesGrid } from './TestCasesGrid';
import { useTableSelection } from '../../../components/table';
import { useTestCasesStore } from '../useTestCasesStore';
import { 
    BulkActionButton, 
    DataTableToolbar, 
    ViewModeToggle,
    SearchInput,
    FilterButton,
    FilterDropdown,
    FilterConfig
} from '../../../components/table-toolbar';
import styles from './ProjectTestCasesContent.module.css';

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
    const [viewMode, setViewMode] = useState<'list' | 'grid'>(() => {
        const saved = localStorage.getItem('testCasesViewMode');
        return (saved === 'grid' || saved === 'list') ? saved : 'list';
    });

    useEffect(() => {
        localStorage.setItem('testCasesViewMode', viewMode);
    }, [viewMode]);

    // Состояние поиска
    const [searchQuery, setSearchQuery] = useState('');

    // Состояние фильтров
    const [filters, setFilters] = useState<{
        type: string | null;
        priority: string | null;
        status: string | null;
    }>({
        type: null,
        priority: null,
        status: null,
    });

    const hasActiveFilters = filters.type !== null || filters.priority !== null || filters.status !== null;
    const activeFiltersCount = [filters.type, filters.priority, filters.status].filter(Boolean).length;

    const clearFilters = useCallback(() => {
        setFilters({ type: null, priority: null, status: null });
    }, []);

    const handleFilterChange = useCallback((key: string, value: string | null) => {
        setFilters(prev => ({
            ...prev,
            [key]: value,
        }));
    }, []);

    // Конфигурация фильтров для dropdown
    const filterConfigs: FilterConfig[] = useMemo(() => [
        {
            key: 'type',
            label: 'Тип',
            options: [
                { value: 'POSITIVE', label: 'Позитивный' },
                { value: 'NEGATIVE', label: 'Негативный' },
                { value: 'EDGE_CASE', label: 'Граничный' },
            ],
        },
        {
            key: 'priority',
            label: 'Приоритет',
            options: [
                { value: 'HIGH', label: 'Высокий' },
                { value: 'MEDIUM', label: 'Средний' },
                { value: 'LOW', label: 'Низкий' },
            ],
        },
        {
            key: 'status',
            label: 'Статус',
            options: [
                { value: 'DRAFT', label: 'Черновик' },
                { value: 'DETAILING', label: 'Детализация' },
                { value: 'EDITING', label: 'В работе' },
                { value: 'PENDING_APPROVAL', label: 'На ревью' },
                { value: 'APPROVED', label: 'Одобрен' },
                { value: 'ACTIVE', label: 'Активен' },
                { value: 'ARCHIVED', label: 'Архивирован' },
            ],
        },
    ], []);

    const sortField = useTestCasesStore((state) => state.sortField);
    const sortDesc = useTestCasesStore((state) => state.sortDesc);
    const [detailingIds, setDetailingIds] = useState<Set<string>>(new Set());

    const { data: testCases = [], isLoading: isTestCasesLoading } = useQuery({
        queryKey: ['testCases', projectId],
        queryFn: () => api.getTestCasesByProject(projectId),
        enabled: !!projectId,
    });

    // Фильтрация и сортировка
    const filteredAndSortedTestCases = useMemo(() => {
        let result = [...testCases];

        if (searchQuery.trim()) {
            const query = searchQuery.toLowerCase().trim();
            result = result.filter(tc => 
                tc.title.toLowerCase().includes(query) ||
                tc.description?.toLowerCase().includes(query) ||
                tc.tags?.some(tag => tag.toLowerCase().includes(query))
            );
        }

        if (filters.type) {
            result = result.filter(tc => tc.type === filters.type);
        }
        if (filters.priority) {
            result = result.filter(tc => tc.priority === filters.priority);
        }
        if (filters.status) {
            result = result.filter(tc => tc.status === filters.status);
        }

        result.sort((a, b) => {
            let comparison = 0;
            switch (sortField) {
                case 'title':
                    comparison = a.title.localeCompare(b.title, 'ru');
                    break;
                case 'type':
                    comparison = a.type.localeCompare(b.type);
                    break;
                case 'priority':
                    const priorityOrder = { 'HIGH': 0, 'MEDIUM': 1, 'LOW': 2 };
                    comparison = (priorityOrder[a.priority] ?? 2) - (priorityOrder[b.priority] ?? 2);
                    break;
                case 'status':
                    comparison = a.status.localeCompare(b.status);
                    break;
                case 'createdAt':
                    comparison = new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime();
                    break;
                case 'createdBy':
                    comparison = a.createdBy.localeCompare(b.createdBy, 'ru');
                    break;
                default:
                    comparison = 0;
            }
            return sortDesc ? -comparison : comparison;
        });

        return result;
    }, [testCases, searchQuery, filters, sortField, sortDesc]);

    const testCaseIds = testCases.map(tc => tc.id);
    const {
        selectedIds,
        clearSelection,
        isAllSelected,
        isIndeterminate,
        selectAll,
        selectRow,
        setSelectedIds,
    } = useTableSelection(testCaseIds);

    const selectedCount = selectedIds.size;

    const enrichMutation = useMutation({
        mutationFn: (ids: string[]) => api.enrichTestCases(ids),
        onSuccess: (result, ids) => {
            toast.success(`Обогащение запущено для ${ids.length} тест-кейсов`);
            setDetailingIds(prev => {
                const newSet = new Set(prev);
                ids.forEach(id => newSet.add(id));
                return newSet;
            });
            clearSelection();
            setTimeout(() => {
                queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
                setDetailingIds(prev => {
                    const newSet = new Set(prev);
                    ids.forEach(id => newSet.delete(id));
                    return newSet;
                });
            }, 5000);
        },
        onError: (error: Error) => {
            toast.error(`Ошибка обогащения: ${error.message}`);
        },
    });

    const handleEnrichSelected = async () => {
        if (selectedCount === 0) return;
        enrichMutation.mutate(Array.from(selectedIds));
    };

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

    const cloneMutation = useMutation({
        mutationFn: (id: string) => api.cloneTestCase({ sourceTestCaseId: id }),
        onSuccess: () => {
            toast.success('Тест-кейс скопирован');
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
        },
        onError: (error: Error) => {
            toast.error(`Ошибка копирования: ${error.message}`);
        },
    });

    const bulkCloneMutation = useMutation({
        mutationFn: async (ids: string[]) => {
            await Promise.all(ids.map(id => api.cloneTestCase({ sourceTestCaseId: id })));
        },
        onSuccess: () => {
            toast.success(`Скопировано ${selectedCount} тест-кейсов`);
            queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
            clearSelection();
        },
        onError: (error: Error) => {
            toast.error(`Ошибка копирования: ${error.message}`);
        },
    });

    const handleCloneSelected = async () => {
        if (selectedCount === 0) return;
        bulkCloneMutation.mutate(Array.from(selectedIds));
    };

    const handleClone = async (tc: TestCase) => {
        cloneMutation.mutate(tc.id);
    };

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

    const isLoading = isTestCasesLoading || deleteMutation.isPending || bulkDeleteMutation.isPending;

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
            <section className={styles.section}>
                <DataTableToolbar
                    visible={totalTestCases > 0}
                    left={
                        <>
                            <BulkActionButton
                                icon={<Copy size={18} />}
                                selectedCount={selectedCount}
                                tooltipWithSelection="Клонировать {count} выбранных"
                                tooltipWithoutSelection="Выберите тест-кейсы для клонирования"
                                onClick={handleCloneSelected}
                                disabled={bulkCloneMutation.isPending}
                            />
                            <BulkActionButton
                                icon={<Wand2 size={18} />}
                                selectedCount={selectedCount}
                                tooltipWithSelection="Детализировать {count} выбранных"
                                tooltipWithoutSelection="Выберите тест-кейсы для детализации"
                                onClick={handleEnrichSelected}
                                disabled={enrichMutation.isPending}
                            />
                            <BulkActionButton
                                icon={<Trash2 size={18} />}
                                variant="danger"
                                selectedCount={selectedCount}
                                tooltipWithSelection="Удалить {count} выбранных"
                                tooltipWithoutSelection="Выберите тест-кейсы для удаления"
                                onClick={handleDeleteSelected}
                                disabled={bulkDeleteMutation.isPending}
                            />
                        </>
                    }
                    right={
                        <>
                            <SearchInput
                                placeholder="Поиск тест-кейсов..."
                                value={searchQuery}
                                onChange={(e) => setSearchQuery(e.target.value)}
                            />
                            <FilterButton
                                tooltip="Фильтры"
                                active={hasActiveFilters}
                                count={activeFiltersCount}
                                dropdown={
                                    <FilterDropdown
                                        configs={filterConfigs}
                                        values={filters}
                                        onChange={handleFilterChange}
                                        onClear={hasActiveFilters ? clearFilters : undefined}
                                    />
                                }
                            />
                            <ViewModeToggle
                                value={viewMode}
                                onChange={setViewMode}
                            />
                        </>
                    }
                />

                {testCases.length === 0 ? (
                    <div className={styles.emptySection}>
                        <p>У вас пока нет тест-кейсов. Создайте первый тест-кейс, чтобы начать работу.</p>
                        <button
                            className={styles.primaryBtn}
                            onClick={() => onCreateTestCase ? onCreateTestCase() : navigate(`/tms/new?projectId=${projectId}`)}
                            style={{ marginTop: '1rem' }}
                        >
                            <Plus size={16} />
                            Создать тест-кейс
                        </button>
                    </div>
                ) : viewMode === 'grid' ? (
                    <div className={styles.gridWrapper}>
                        <TestCasesGrid
                            testCases={filteredAndSortedTestCases}
                            onEdit={(tc) => navigate(`/tms/${tc.id}/edit`)}
                            onClone={handleClone}
                            onDelete={handleDelete}
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                            detailingIds={detailingIds}
                            onFieldUpdateSuccess={() => queryClient.invalidateQueries({ queryKey: ['testCases', projectId] })}
                        />
                    </div>
                ) : (
                    <div className={styles.tableWrapper}>
                        <TestCasesTableNew
                            testCases={filteredAndSortedTestCases}
                            onEdit={(tc) => navigate(`/tms/${tc.id}/edit`)}
                            onClone={handleClone}
                            onDelete={handleDelete}
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                            onSelectAll={selectAll}
                            onSelectIds={setSelectedIds}
                            isAllSelected={isAllSelected}
                            isIndeterminate={isIndeterminate}
                            detailingIds={detailingIds}
                            onFieldUpdateSuccess={() => queryClient.invalidateQueries({ queryKey: ['testCases', projectId] })}
                        />
                    </div>
                )}
            </section>
        </div>
    );
};