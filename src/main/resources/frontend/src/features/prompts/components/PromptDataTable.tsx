/**
 * Таблица промптов с использованием атомного дизайна
 */

import React, { useMemo, useCallback } from 'react';
import { FileText, Trash2, Edit, Copy } from 'lucide-react';
import toast from 'react-hot-toast';
import { UserPrompt, SortBy, SortDirection } from '../types';
import { usePromptStore } from '../store/usePromptStore';
import { PromptTitleCell } from './PromptTitleCell';
import { CategoryCell } from '../../agents/components/CategoryCell';
import { VariablesCell } from './VariablesCell';

// Импорт компонентов атомного дизайна
import {
    DataTable,
    ColumnDef,
    CHECKBOX_COLUMN_WIDTH,
    useTableSettings,
} from '../../../components/table';
import { RowActionsMenu, RowActionItem } from '../../../components/menu';
import tableStyles from '../../../components/table/styles/Table.module.css';

interface PromptDataTableProps {
    onEdit: (prompt: UserPrompt) => void;
    onRowClick?: (prompt: UserPrompt) => void;
    prompts?: UserPrompt[];
    onCategoryClick?: (categoryId: string) => void;
}

// Столбец "Переменные" скрыт по умолчанию (visible: false)
const DEFAULT_COLUMNS: ColumnDef<UserPrompt>[] = [
    { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
    { key: 'name', label: 'Название', width: '200px', sortable: true, visible: true, order: 1 },
    { key: 'description', label: 'Описание', width: '1fr', sortable: false, visible: true, order: 2 },
    { key: 'category', label: 'Категория', width: '150px', sortable: true, visible: true, order: 3 },
    { key: 'variables', label: 'Переменные', width: '200px', sortable: false, visible: false, order: 4 },
    { key: 'usageCount', label: 'Исп.', width: '80px', sortable: true, visible: true, order: 5, align: 'right' },
    { key: 'updatedAt', label: 'Изменен', width: '140px', sortable: true, visible: true, order: 6, align: 'right' },
    { key: 'actions', label: '', width: '60px', sortable: false, visible: true, order: 7 },
];

export const PromptDataTable: React.FC<PromptDataTableProps> = ({ onEdit, onRowClick, prompts: externalPrompts, onCategoryClick }) => {
    const storePrompts = usePromptStore((state) => state.prompts);
    const prompts = externalPrompts ?? storePrompts;

    const {
        selectedIds = new Set(),
        sortBy = 'name',
        sortDirection = 'asc',
        detailedPrompt,
        toggleSelect,
        setSelectedIds,
        toggleSelectAll,
        deletePrompt,
    } = usePromptStore();

    // Table settings hook for column visibility and order
    const {
        columns,
        isLoaded,
        toggleColumnVisibility,
        moveColumn,
        resetSettings,
    } = useTableSettings<UserPrompt>('prompts-table', DEFAULT_COLUMNS);

    const handleCopyContent = useCallback(async (prompt: UserPrompt) => {
        try {
            await navigator.clipboard.writeText(prompt.content);
            toast.success('Содержимое промпта скопировано');
        } catch (err) {
            console.error('Не удалось скопировать:', err);
            toast.error('Не удалось скопировать промпт');
        }
    }, []);

    const formatDate = (dateStr: string) => {
        const date = new Date(dateStr);
        return date.toLocaleDateString('ru-RU', {
            day: '2-digit',
            month: '2-digit',
            year: 'numeric',
            hour: '2-digit',
            minute: '2-digit',
        });
    };

    // Column renderers
    const columnsWithRenderers = useMemo((): ColumnDef<UserPrompt>[] => {
        return columns.map(col => {
            if (col.key === 'checkbox') return col;
            if (col.key === 'actions') return col;

            return {
                ...col,
                render: (prompt: UserPrompt) => {
                    switch (col.key) {
                        case 'name':
                            return (
                                <PromptTitleCell 
                                    prompt={prompt}
                                    onClick={() => onRowClick?.(prompt)}
                                    isDetailing={detailedPrompt?.id === prompt.id}
                                />
                            );

                        case 'description':
                            return <span className={tableStyles.tableTextMuted}>{prompt.description || '—'}</span>;

                        case 'category':
                            return (
                                <CategoryCell 
                                    category={prompt.categoryName}
                                    onClick={prompt.categoryId ? () => onCategoryClick?.(prompt.categoryId!) : undefined}
                                    size="lg"
                                />
                            );

                        case 'variables':
                            return <VariablesCell variables={prompt.variables} />;

                        case 'usageCount':
                            return <span className={`${tableStyles.tableText} ${tableStyles.tableNumeric}`}>{prompt.usageCount}</span>;

                        case 'updatedAt':
                            return <span className={tableStyles.tableTextMuted}>{formatDate(prompt.updatedAt)}</span>;

                        default:
                            return null;
                    }
                },
            };
        });
    }, [columns, detailedPrompt?.id, onRowClick, onCategoryClick]);

    // Render actions menu for each row
    const renderActions = useCallback((prompt: UserPrompt) => {
        const isSystemTemplate = Boolean(prompt.isSystemTemplate);
        const menuItems: RowActionItem[] = [
            ...(!isSystemTemplate ? [{
                key: 'edit',
                label: 'Редактировать',
                icon: <Edit size={14} />,
                onClick: () => onEdit(prompt),
            } as RowActionItem] : []),
            {
                key: 'copy',
                label: 'Копировать содержимое',
                icon: <Copy size={14} />,
                onClick: () => handleCopyContent(prompt),
            },
            ...(!isSystemTemplate ? [
            { key: 'divider', label: '-', type: 'divider' } as RowActionItem,
            {
                key: 'delete',
                label: 'Удалить',
                icon: <Trash2 size={14} />,
                onClick: () => {
                    if (confirm(`Удалить промпт "${prompt.name}"?`)) {
                        deletePrompt(prompt.id);
                    }
                },
                variant: 'danger',
            } as RowActionItem,
            ] : []),
        ];

        return <RowActionsMenu items={menuItems} />;
    }, [deletePrompt, handleCopyContent, onEdit]);

    const handleSort = useCallback((field: string) => {
        const state = usePromptStore.getState();
        const newDirection = state.sortBy === field && state.sortDirection === 'asc' ? 'desc' : 'asc';
        state.setSort(field as SortBy, newDirection as SortDirection);
    }, []);

    const sortState = useMemo(() => ({
        field: sortBy,
        desc: sortDirection === 'desc',
    }), [sortBy, sortDirection]);

    const getItemId = useCallback((prompt: UserPrompt) => prompt.id, []);

    // Selection handlers
    const isAllSelected = prompts.length > 0 && selectedIds.size === prompts.length;
    const isIndeterminate = selectedIds.size > 0 && selectedIds.size < prompts.length;

    // Column settings for DataTable
    const columnSettings = {
        allColumns: columns,
        onToggleVisibility: toggleColumnVisibility,
        onMoveColumn: moveColumn,
        onReset: resetSettings,
    };

    if (!isLoaded) {
        return <div className="text-center py-8">Загрузка...</div>;
    }

    if (prompts.length === 0) {
        return (
            <div className="flex flex-col items-center justify-center py-16 text-[var(--text-tertiary)]">
                <FileText size={48} className="mb-4 opacity-50" />
                <p className="text-lg font-medium">Нет промптов</p>
                <p className="text-sm">Создайте первый промпт, нажав кнопку выше</p>
            </div>
        );
    }

    return (
        <DataTable<UserPrompt>
            data={prompts}
            columns={columnsWithRenderers}
            getItemId={getItemId}
            selectedIds={selectedIds}
            onSelectRow={toggleSelect}
            onSelectIds={setSelectedIds}
            onSelectAll={toggleSelectAll}
            isAllSelected={isAllSelected}
            isIndeterminate={isIndeterminate}
            sortState={sortState}
            onSort={handleSort}
            columnSettings={columnSettings}
            emptyMessage="Нет промптов"
            onEdit={(prompt) => {
                if (!prompt.isSystemTemplate) {
                    onEdit(prompt);
                }
            }}
            onDelete={(prompt) => {
                if (prompt.isSystemTemplate) {
                    return;
                }
                if (confirm(`Удалить промпт "${prompt.name}"?`)) {
                    deletePrompt(prompt.id);
                }
            }}
            renderActions={renderActions}
            detailingIds={detailedPrompt ? new Set([detailedPrompt.id]) : undefined}
        />
    );
};
