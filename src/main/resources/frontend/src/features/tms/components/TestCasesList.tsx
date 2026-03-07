import React, { useState, useMemo, useEffect } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus, Copy, Trash2, LayoutList, LayoutGrid, Wand2 } from 'lucide-react';
import * as api from '../api/testCaseApi';
import toast from 'react-hot-toast';
import { TestCase } from '../types';
import { useRouter } from '../../../hooks/useRouter';
import { TestCasesTableNew } from './TestCasesTable';
import { TestCasesGrid } from './TestCasesGrid';
import { useTableSelection } from '../../../components/table';
import { useTestCasesStore } from '../useTestCasesStore';
import { BulkActionButton, TableToolbarButton } from '../../../components/table-toolbar';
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
        // Восстанавливаем режим из localStorage
        const saved = localStorage.getItem('testCasesViewMode');
        return (saved === 'grid' || saved === 'list') ? saved : 'list';
    });

    // Сохраняем режим отображения при его изменении
    useEffect(() => {
        localStorage.setItem('testCasesViewMode', viewMode);
    }, [viewMode]);

    // Получаем настройки сортировки из store
    const sortField = useTestCasesStore((state) => state.sortField);
    const sortDesc = useTestCasesStore((state) => state.sortDesc);

    // Состояние для отслеживания обогащаемых тест-кейсов
    const [detailingIds, setDetailingIds] = useState<Set<string>>(new Set());

    // Fetch test cases
    const { data: testCases = [], isLoading: isTestCasesLoading } = useQuery({
        queryKey: ['testCases', projectId],
        queryFn: () => api.getTestCasesByProject(projectId),
        enabled: !!projectId,
    });

    // Сортируем тест-кейсы (используется в обоих режимах)
    const sortedTestCases = useMemo(() => {
        const sorted = [...testCases].sort((a, b) => {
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
        return sorted;
    }, [testCases, sortField, sortDesc]);

    // Table selection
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
    const hasSelected = selectedCount > 0;

    // Enrich mutation
    const enrichMutation = useMutation({
        mutationFn: (ids: string[]) => api.enrichTestCases(ids),
        onSuccess: (result, ids) => {
            toast.success(`Обогащение запущено для ${ids.length} тест-кейсов`);
            // Добавляем все выбранные в detailingIds
            setDetailingIds(prev => {
                const newSet = new Set(prev);
                ids.forEach(id => newSet.add(id));
                return newSet;
            });
            clearSelection();
            // Обновляем список через 5 секунд
            setTimeout(() => {
                queryClient.invalidateQueries({ queryKey: ['testCases', projectId] });
                // Убираем из detailingIds после обновления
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

    // Clone mutation for single test case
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

    // Bulk clone mutation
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
                {/* Test Cases Section */}
                <section className={styles.section}>
                    {/* Header with actions */}
                    {totalTestCases > 0 && (
                    <div className={styles.testCasesHeader}>
                        <div className={styles.headerActionsLeft}>
                            {/* Bulk Actions - using atomic design components */}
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
                        </div>

                        <div className={styles.searchFilterContainer}>
                            {/* View Mode Toggle */}
                            <div 
                                className={styles.viewModeToggle}
                                onClick={() => setViewMode(prev => prev === 'list' ? 'grid' : 'list')}
                                title={viewMode === 'list' ? 'Переключить на карточки' : 'Переключить на список'}
                            >
                                <button
                                    className={`${styles.viewModeBtn} ${viewMode === 'list' ? styles.viewModeBtnActive : ''}`}
                                    tabIndex={-1}
                                >
                                    <LayoutList size={16} />
                                </button>
                                <button
                                    className={`${styles.viewModeBtn} ${viewMode === 'grid' ? styles.viewModeBtnActive : ''}`}
                                    tabIndex={-1}
                                >
                                    <LayoutGrid size={16} />
                                </button>
                            </div>
                        </div>
                    </div>
                    )}

                    {/* Test Cases Table or Grid */}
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
                            testCases={sortedTestCases}
                            onEdit={(tc) => navigate(`/tms/${tc.id}/edit`)}
                            onClone={handleClone}
                            onDelete={handleDelete}
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                            detailingIds={detailingIds}
                        />
                    </div>
                ) : (
                    <div className={styles.tableWrapper}>
                        <TestCasesTableNew
                            testCases={testCases}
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
                        />
                    </div>
                )}
            </section>
        </div>
    );
};