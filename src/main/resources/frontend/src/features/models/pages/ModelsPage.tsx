import { FC, useCallback, useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Trash2, X } from 'lucide-react';
import toast from 'react-hot-toast';
import { Heading, SectionHeader } from '../../../components';
import {
    alertAction,
    confirmAction,
} from '@/components/confirmation/confirmAction';
import {
    CHECKBOX_COLUMN_WIDTH,
    ColumnDef,
    DataTable,
    SortState,
    TableColumnSettings,
    useTableSelection,
    useTableSettings
} from '../../../components/table';
import {
    DataTableToolbar,
    SearchInput,
    TableToolbarButton,
} from '../../../components/table-toolbar';
import type { ContextMenuItem } from '../../../components/menu';
import { formatFileSize } from '../../../utils/formatters';
import { ModelWithRoles, PullProgress } from '../types';
import * as modelsApi from '../api/modelsApi';
import { ModelsPageToolbar } from '../components/ModelsPageToolbar';
import { useModelsStore } from '../useModelsStore';
import type { SystemSettingsMap } from '../../settings/settingsApiTypes';
import styles from './ModelsPage.module.css';
import sharedStyles from '../../knowledge/styles/shared.module.css';
import tableStyles from '../../../components/table/styles/Table.module.css';

export const MODEL_COLUMNS: ColumnDef<ModelWithRoles>[] = [
    { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
    { key: 'name', label: 'Модель', width: 'minmax(200px, 1fr)', sortable: true, visible: true, order: 1, hideSortIcon: true },
    { key: 'roles', label: 'Роли', width: '300px', sortable: true, visible: true, order: 2, hideSortIcon: true },
    { key: 'status', label: 'Статус', width: '240px', sortable: false, visible: true, order: 3 },
    { key: 'params', label: 'Параметры', width: '120px', sortable: true, visible: true, order: 4, hideSortIcon: true },
    { key: 'quantization', label: 'Квантование', width: '130px', sortable: true, visible: true, order: 5, hideSortIcon: true },
    { key: 'size', label: 'Размер', width: '120px', sortable: true, visible: true, order: 6, align: 'right', hideSortIcon: true },
    { key: 'modified_at', label: 'Дата обновления', width: '170px', sortable: true, visible: true, order: 7, hideSortIcon: true },
];

const getModelRoles = (modelName: string, settings: SystemSettingsMap | undefined): string[] => {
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

const isPullProgress = (value: unknown): value is PullProgress =>
    typeof value === 'object' && value !== null && 'modelName' in value;

const formatSizeInUnit = (bytes: number, unitIndex: number): string => {
    const value = bytes / Math.pow(1024, unitIndex);
    return parseFloat(value.toFixed(2)).toString();
};

const formatPullSize = (progress?: PullProgress): string => {
    if (progress?.downloadedBytes === null || progress?.downloadedBytes === undefined) {
        return '—';
    }
    if (progress.totalBytes === null || progress.totalBytes === undefined) {
        return formatFileSize(progress.downloadedBytes);
    }

    const units = ['B', 'KB', 'MB', 'GB'];
    const total = progress.totalBytes;
    const unitIndex = total > 0 ? Math.min(Math.floor(Math.log(total) / Math.log(1024)), units.length - 1) : 0;
    return `${formatSizeInUnit(progress.downloadedBytes, unitIndex)}/${formatSizeInUnit(total, unitIndex)} ${units[unitIndex]}`;
};

const createPullingRow = (progress: PullProgress, taskId: string | null): ModelWithRoles => ({
    name: progress.modelName,
    model: progress.modelName,
    modified_at: progress.updatedAt,
    size: 0,
    digest: `pulling-${taskId || progress.modelName}`,
    details: {
        parent_model: '',
        format: '',
        family: '',
        families: [],
        parameter_size: '—',
        quantization_level: '—'
    },
    activeRoles: [],
    isPulling: true,
    pullProgress: progress
});

export const ModelsPage: FC = () => {
    const {
        models,
        setModels,
        searchTerm,
        setSearchTerm,
        isPulling,
        pullProgress,
        activePullTaskId,
        setPullState,
        setActivePullTaskId
    } = useModelsStore();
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

    const normalizedPullProgress = useMemo(
        () => (isPullProgress(pullProgress) ? pullProgress : null),
        [pullProgress]
    );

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

    const displayedModels = useMemo(() => {
        if (!isPulling || !normalizedPullProgress) {
            return sortedModels;
        }

        const pullingRow = createPullingRow(normalizedPullProgress, activePullTaskId);
        return [
            pullingRow,
            ...sortedModels.filter((model) => model.name !== normalizedPullProgress.modelName)
        ];
    }, [activePullTaskId, isPulling, normalizedPullProgress, sortedModels]);

    const finishPull = useCallback(() => {
        setPullState(false, null);
        setActivePullTaskId(null);
        refetch();
    }, [refetch, setActivePullTaskId, setPullState]);

    const handleCancelPull = useCallback(async () => {
        if (!activePullTaskId) {
            return;
        }
        if (!await confirmAction('Прервать загрузку модели?')) {
            return;
        }

        try {
            await modelsApi.cancelPullTask(activePullTaskId);
            toast.success('Загрузка отменена');
        } finally {
            finishPull();
        }
    }, [activePullTaskId, finishPull]);

    const {
        columns: configuredColumns,
        isLoaded: isColumnsLoaded,
        toggleColumnVisibility,
        moveColumn,
        resetSettings
    } = useTableSettings<ModelWithRoles>('models-table', MODEL_COLUMNS);

    const columns = useMemo(
        (): ColumnDef<ModelWithRoles>[] =>
            configuredColumns.map((col) => {
                if (col.key === 'checkbox') {
                    return col;
                }

                return {
                    ...col,
                    render: (model) => {
                        const displayName = model.name || 'Неизвестно';
                        switch (col.key) {
                            case 'name':
                                return (
                                    <div className={styles.mainInfo}>
                                        <div className={styles.nameContent}>
                                            <span className={tableStyles.tableText} title={model.name}>
                                                {displayName}
                                            </span>
                                        </div>
                                    </div>
                                );
                            case 'roles':
                                return (
                                    <span className={tableStyles.tableText}>
                                        {model.isPulling ? 'Загрузка' : model.activeRoles.length > 0 ? model.activeRoles.join(', ') : '—'}
                                    </span>
                                );
                            case 'status': {
                                if (!model.isPulling) {
                                    return <span className={tableStyles.tableTextMuted}>Готово</span>;
                                }

                                const progress = model.pullProgress;
                                const percent = progress?.percent;
                                const statusText = progress?.statusText || 'Загрузка...';
                                const speedText = progress?.speed;
                                const title = [progress?.rawText, speedText].filter(Boolean).join(' | ');
                                return (
                                    <div className={styles.downloadStatus} title={title}>
                                        <div className={styles.progressTrack}>
                                            <div
                                                className={`${styles.progressFill} ${percent === null ? styles.progressIndeterminate : ''}`}
                                                style={{ width: `${percent ?? 100}%` }}
                                            />
                                        </div>
                                        <span className={styles.progressText}>
                                            {speedText ? `${statusText} · ${speedText}` : statusText}
                                        </span>
                                    </div>
                                );
                            }
                            case 'params':
                                return (
                                    <span className={tableStyles.tableText}>
                                        {model.details?.parameter_size || '—'}
                                    </span>
                                );
                            case 'quantization':
                                return (
                                    <span className={tableStyles.tableText}>
                                        {model.details?.quantization_level || '—'}
                                    </span>
                                );
                            case 'size':
                                return (
                                    <span className={`${tableStyles.tableText} ${tableStyles.tableNumeric}`}>
                                        {model.isPulling ? formatPullSize(model.pullProgress) : formatFileSize(model.size || 0)}
                                    </span>
                                );
                            case 'modified_at':
                                return (
                                    <span className={tableStyles.tableTextMuted}>
                                        {model.isPulling ? '—' : formatModelDate(model.modified_at)}
                                    </span>
                                );
                            default:
                                return null;
                        }
                    }
                };
            }),
        [configuredColumns]
    );

    const modelIds = useMemo(() => displayedModels.map((m) => m.digest || m.name), [displayedModels]);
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
        async (model: ModelWithRoles) => {
            if (model.isPulling) {
                return;
            }
            if (model.activeRoles.length > 0) {
                await alertAction({
                    title: 'Удаление модели недоступно',
                    message: `Модель «${model.name}» используется в ролях: ${model.activeRoles.join(', ')}.`,
                });
                return;
            }
            if (await confirmAction(`Удалить ${model.name}?`)) {
                deleteMutation.mutate(model.name);
            }
        },
        [deleteMutation]
    );

    const handleBulkDelete = useCallback(
        async (actionModels: ModelWithRoles[]) => {
            const readyModels = actionModels.filter((model) => !model.isPulling);
            const lockedModels = readyModels.filter((model) => model.activeRoles.length > 0);
            if (lockedModels.length > 0) {
                await alertAction({
                    title: 'Удаление моделей недоступно',
                    message: `Эти модели используются системой: ${lockedModels.map((model) => model.name).join(', ')}.`,
                });
                return;
            }
            if (readyModels.length === 0 || !await confirmAction(`Удалить ${readyModels.length} моделей?`)) {
                return;
            }

            try {
                await Promise.all(readyModels.map((model) => modelsApi.deleteModel(model.name)));
                toast.success(`${readyModels.length} моделей удалено`);
                refetch();
            } catch (error) {
                toast.error(error instanceof Error ? error.message : 'Не удалось удалить модели');
            }
        },
        [refetch]
    );
    const getAdditionalContextMenuItems = useCallback((
        model: ModelWithRoles,
        actionModels: ModelWithRoles[],
    ): ContextMenuItem[] => {
        if (actionModels.length === 1 && model.isPulling) {
            return [{
                key: 'cancel-pull',
                label: 'Отменить загрузку',
                icon: <X size={14} />,
                onClick: handleCancelPull,
                variant: 'danger',
            }];
        }

        const hasLockedModels = actionModels.some((currentModel) => currentModel.activeRoles.length > 0);
        const countSuffix = actionModels.length > 1 ? ` (${actionModels.length})` : '';
        return [{
            key: 'delete-model',
            label: hasLockedModels && actionModels.length === 1
                ? 'Модель используется системой'
                : `Удалить${countSuffix}`,
            icon: <Trash2 size={14} />,
            onClick: () => actionModels.length === 1
                ? handleDelete(model)
                : handleBulkDelete(actionModels),
            variant: 'danger',
            disabled: hasLockedModels || actionModels.some((currentModel) => currentModel.isPulling),
        }];
    }, [handleBulkDelete, handleCancelPull, handleDelete]);
    const configurableColumns = useMemo(
        () => configuredColumns.filter((column) => column.key !== 'checkbox' && column.key !== 'actions'),
        [configuredColumns]
    );
    const visibleConfigurableColumnsCount = useMemo(
        () => configurableColumns.filter((column) => column.visible).length,
        [configurableColumns]
    );

    const containerClass = sharedStyles.pageContainer;

    return (
        <div className={containerClass}>
            <div className={sharedStyles.layout}>
                <div className={sharedStyles.content}>
                    <SectionHeader
                        isPageHeader
                        title={<Heading level={2}>Модели</Heading>}
                        actions={<ModelsPageToolbar />}
                    />

                    <div className={sharedStyles.contentInner}>
                        <DataTableToolbar
                            left={(
                                <SearchInput
                                    value={searchTerm}
                                    onChange={(event) => setSearchTerm(event.target.value)}
                                    placeholder="Поиск моделей..."
                                />
                            )}
                            right={isColumnsLoaded ? (
                                <TableColumnSettings
                                    columns={configuredColumns}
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
                        <DataTable<ModelWithRoles>
                            className={styles.tableWrapper}
                            data={displayedModels}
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
                            onMoveColumn={moveColumn}
                            getAdditionalContextMenuItems={getAdditionalContextMenuItems}
                            onBulkDelete={handleBulkDelete}
                            isLoading={isLoading || !isColumnsLoaded}
                            emptyMessage="Модели не найдены"
                        />
                    </div>
                </div>
            </div>
        </div>
    );
};
