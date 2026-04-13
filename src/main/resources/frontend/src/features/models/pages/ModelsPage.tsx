import React, { FC, useCallback, useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Cpu, HardDrive, Layers, Trash2 } from 'lucide-react';
import toast from 'react-hot-toast';
import { Heading, SearchInput, SectionHeader } from '../../../components';
import {
    CHECKBOX_COLUMN_WIDTH,
    ColumnDef,
    DataTable,
    SortState,
    useTableSelection,
    useTableSettings
} from '../../../components/table';
import { useThemeStore } from '../../../state/useThemeStore';
import { formatFileSize } from '../../../utils/formatters';
import { ModelWithRoles } from '../types';
import * as modelsApi from '../api/modelsApi';
import { ModelsPageToolbar } from '../components/ModelsPageToolbar';
import { useModelsStore } from '../useModelsStore';
import styles from './ModelsPage.module.css';
import sharedStyles from '../../knowledge/styles/shared.module.css';

const COLUMNS: ColumnDef<ModelWithRoles>[] = [
    { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
    { key: 'name', label: 'Модель', width: 'minmax(200px, 1fr)', sortable: true, visible: true, order: 1 },
    { key: 'roles', label: 'Роли', width: '360px', sortable: true, visible: true, order: 2 },
    { key: 'params', label: 'Параметры', width: '120px', sortable: true, visible: true, order: 3 },
    { key: 'quantization', label: 'Квантование', width: '130px', sortable: true, visible: true, order: 4 },
    { key: 'size', label: 'Размер', width: '120px', sortable: true, visible: true, order: 5, align: 'right' },
    { key: 'modified_at', label: 'Дата обновления', width: '170px', sortable: true, visible: true, order: 6 },
    { key: 'actions', label: '', width: '60px', sortable: false, visible: true, order: 7 }
];

const getModelRoles = (modelName: string, settings: Record<string, any> | undefined): string[] => {
    if (!settings) {
        return [];
    }

    const roles: string[] = [];
    const cleanName = modelName.split(':')[0];

    const capabilities: Record<string, string> = {
        'app.llm.models.FASTEST': 'FASTEST',
        'app.llm.models.FAST_RELIABLE': 'ROUTER',
        'app.llm.models.BALANCED': 'CHAT/RAG',
        'app.llm.models.VISION': 'VISION',
        'spring.ai.ollama.embedding.options.model': 'EMBEDDING'
    };

    Object.entries(capabilities).forEach(([settingKey, roleLabel]) => {
        const assignedModel = settings[settingKey];
        if (!assignedModel) {
            return;
        }
        if (modelName === assignedModel || assignedModel === cleanName || modelName.startsWith(`${assignedModel}:`)) {
            roles.push(roleLabel);
        }
    });

    return roles;
};

const formatModelDate = (value: string | number): string => {
    try {
        const date = new Date(value);
        if (Number.isNaN(date.getTime())) {
            return '—';
        }
        return new Intl.DateTimeFormat('ru-RU', {
            year: 'numeric',
            month: 'short',
            day: 'numeric'
        }).format(date);
    } catch {
        return '—';
    }
};

export const ModelsPage: FC = () => {
    const { models, setModels, searchTerm, setSearchTerm } = useModelsStore();
    const { contentLayout } = useThemeStore();
    const [sortState, setSortState] = useState<SortState>({ field: 'modified_at', desc: true });

    const { data: loadedModels, isLoading, refetch } = useQuery({
        queryKey: ['models'],
        queryFn: modelsApi.getModels
    });

    const { data: settings } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: modelsApi.getSystemSettings
    });

    useEffect(() => {
        if (loadedModels) {
            setModels(loadedModels);
        }
    }, [loadedModels, setModels]);

    const deleteMutation = useMutation({
        mutationFn: modelsApi.deleteModel,
        onSuccess: () => {
            toast.success('Модель удалена');
            refetch();
        },
        onError: (e: Error) => toast.error(e.message)
    });

    const processedModels = useMemo(
        () =>
            models
                .filter((m) => (m.name || '').toLowerCase().includes(searchTerm.toLowerCase()))
                .map((m) => ({
                    ...m,
                    activeRoles: getModelRoles(m.name, settings)
                })) as ModelWithRoles[],
        [models, searchTerm, settings]
    );

    const sortedModels = useMemo(() => {
        const sorted = [...processedModels];
        sorted.sort((a, b) => {
            if (sortState.field === 'size') {
                return sortState.desc ? b.size - a.size : a.size - b.size;
            }
            if (sortState.field === 'modified_at') {
                const aDate = new Date(a.modified_at).getTime();
                const bDate = new Date(b.modified_at).getTime();
                return sortState.desc ? bDate - aDate : aDate - bDate;
            }
            if (sortState.field === 'params') {
                const aVal = a.details?.parameter_size || '';
                const bVal = b.details?.parameter_size || '';
                const cmp = aVal.localeCompare(bVal, 'ru');
                return sortState.desc ? -cmp : cmp;
            }
            if (sortState.field === 'quantization') {
                const aVal = a.details?.quantization_level || '';
                const bVal = b.details?.quantization_level || '';
                const cmp = aVal.localeCompare(bVal, 'ru');
                return sortState.desc ? -cmp : cmp;
            }
            if (sortState.field === 'roles') {
                const aVal = a.activeRoles.length;
                const bVal = b.activeRoles.length;
                return sortState.desc ? bVal - aVal : aVal - bVal;
            }

            const aName = a.name || '';
            const bName = b.name || '';
            const cmp = aName.localeCompare(bName, 'ru');
            return sortState.desc ? -cmp : cmp;
        });
        return sorted;
    }, [processedModels, sortState]);

    const {
        columns: configuredColumns,
        isLoaded: isColumnsLoaded,
        toggleColumnVisibility,
        moveColumn,
        resetSettings
    } = useTableSettings<ModelWithRoles>('models-table', COLUMNS);

    const columns = useMemo(
        (): ColumnDef<ModelWithRoles>[] =>
            configuredColumns.map((col) => {
                if (col.key === 'checkbox' || col.key === 'actions') {
                    return col;
                }

                return {
                    ...col,
                    render: (model) => {
                        const [shortName] = (model.name || 'Unknown').split(':');
                        switch (col.key) {
                            case 'name':
                                return (
                                    <div className={styles.mainInfo}>
                                        <div className={styles.iconWrapper}>
                                            <Cpu size={16} />
                                        </div>
                                        <div className={styles.nameContent}>
                                            <span className={styles.modelName} title={model.name}>
                                                {shortName}
                                            </span>
                                        </div>
                                    </div>
                                );
                            case 'roles':
                                return model.activeRoles.length > 0 ? (
                                    <div className={styles.roles}>
                                        {model.activeRoles.map((role) => (
                                            <span key={role} className={styles.roleBadge}>
                                                {role}
                                            </span>
                                        ))}
                                    </div>
                                ) : null;
                            case 'params':
                                return (
                                    <span className={styles.metricPill}>
                                        {model.details?.parameter_size || '—'}
                                    </span>
                                );
                            case 'quantization':
                                return (
                                    <span className={styles.metricText}>
                                        <Layers size={12} className={styles.metricIcon} />
                                        {model.details?.quantization_level || '—'}
                                    </span>
                                );
                            case 'size':
                                return (
                                    <span className={styles.metricText}>
                                        <HardDrive size={12} className={styles.metricIcon} />
                                        {formatFileSize(model.size || 0)}
                                    </span>
                                );
                            case 'modified_at':
                                return <span className={styles.metricText}>{formatModelDate(model.modified_at)}</span>;
                            default:
                                return null;
                        }
                    }
                };
            }),
        [configuredColumns]
    );

    const modelIds = useMemo(() => sortedModels.map((m) => m.digest || m.name), [sortedModels]);
    const {
        selectedIds,
        isAllSelected,
        isIndeterminate,
        selectAll,
        selectRow,
        setSelectedIds
    } = useTableSelection(modelIds);

    const handleSort = useCallback((field: string) => {
        setSortState((prev) => ({
            field,
            desc: prev.field === field ? !prev.desc : false
        }));
    }, []);

    const handleDelete = useCallback(
        (model: ModelWithRoles) => {
            if (model.activeRoles.length > 0) {
                alert(
                    `Невозможно удалить модель "${model.name}", так как она используется в ролях: ${model.activeRoles.join(', ')}.`
                );
                return;
            }
            if (confirm(`Удалить ${model.name}?`)) {
                deleteMutation.mutate(model.name);
            }
        },
        [deleteMutation]
    );

    const renderActions = useCallback(
        (model: ModelWithRoles) => {
            const isLocked = model.activeRoles.length > 0;
            return (
                <button
                    className={`${styles.actionBtn} ${styles.deleteBtn}`}
                    onClick={(e) => {
                        e.stopPropagation();
                        handleDelete(model);
                    }}
                    title={isLocked ? 'Модель используется системой' : 'Удалить модель'}
                    disabled={isLocked}
                >
                    <Trash2 size={14} />
                </button>
            );
        },
        [handleDelete]
    );

    const columnSettings = useMemo(
        () => ({
            allColumns: configuredColumns,
            onToggleVisibility: toggleColumnVisibility,
            onMoveColumn: moveColumn,
            onReset: resetSettings
        }),
        [configuredColumns, moveColumn, resetSettings, toggleColumnVisibility]
    );

    const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centeredLayout : ''}`;

    return (
        <div className={containerClass}>
            <div className={sharedStyles.layout}>
                <div className={sharedStyles.content}>
                    <SectionHeader
                        isPageHeader
                        title={<Heading level={2}>Модели</Heading>}
                        actions={
                            <>
                                <SearchInput
                                    value={searchTerm}
                                    onChange={setSearchTerm}
                                    placeholder="Найти модель..."
                                    isAlwaysHighlighted={!!searchTerm}
                                />
                                <ModelsPageToolbar />
                            </>
                        }
                    />

                    <div className={sharedStyles.contentInner}>
                        <DataTable<ModelWithRoles>
                            className={styles.tableWrapper}
                            data={sortedModels}
                            columns={columns}
                            getItemId={(model) => model.digest || model.name}
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                            onSelectAll={selectAll}
                            onSelectIds={setSelectedIds}
                            isAllSelected={isAllSelected}
                            isIndeterminate={isIndeterminate}
                            sortState={sortState}
                            onSort={handleSort}
                            onDelete={handleDelete}
                            renderActions={renderActions}
                            columnSettings={columnSettings}
                            isLoading={isLoading || !isColumnsLoaded}
                            emptyMessage="Модели не найдены"
                        />
                    </div>
                </div>
            </div>
        </div>
    );
};
