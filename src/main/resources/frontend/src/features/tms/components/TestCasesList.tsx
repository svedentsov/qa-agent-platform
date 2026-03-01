import React, { useState, useMemo, useEffect } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plus, Copy, Trash2, LayoutList, LayoutGrid } from 'lucide-react';
import * as api from '../api/testCaseApi';
import toast from 'react-hot-toast';
import { TestCase } from '../types';
import { useRouter } from '../../../hooks/useRouter';
import { TestCasesTableNew } from './TestCasesTable';
import { TestCasesGrid } from './TestCasesGrid';
import { useTableSettings } from './TestCasesTable/useTableSettings';
import { useTestCasesStore } from '../useTestCasesStore';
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
    const { sortField, sortDesc } = useTestCasesStore();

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

    // Table settings
    const testCaseIds = testCases.map(tc => tc.id);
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
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                        />
                    </div>
                ) : (
                    <div className={styles.tableWrapper}>
                        <TestCasesTableNew
                            testCases={testCases}
                            onEdit={(tc) => navigate(`/tms/${tc.id}/edit`)}
                            onDelete={handleDelete}
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                            onSelectAll={selectAll}
                            isAllSelected={isAllSelected}
                            isIndeterminate={isIndeterminate}
                            allColumns={allColumns}
                            onToggleColumnVisibility={toggleColumnVisibility}
                            onMoveColumn={moveColumn}
                            onResetSettings={resetSettings}
                        />
                    </div>
                )}
            </section>
        </div>
    );
};