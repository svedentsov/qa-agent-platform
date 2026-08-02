import React, { FC, useCallback, useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
    CheckCircle2,
    Layers,
    Play,
} from 'lucide-react';
import toast from 'react-hot-toast';
import { api, IntegrationDto } from '../../api';
import {
    confirmAction,
    promptAction,
} from '@/components/confirmation/confirmAction';
import {
    Button,
    FilterSidebar,
    Heading,
    SearchInput,
    SectionHeader,
    SidebarToggleButton,
} from '../../components';
import { SidebarLayoutShell } from '../../components/containers';
import {
    CHECKBOX_COLUMN_WIDTH,
    ColumnDef,
    DataTable,
    SortState,
    useTableSelection,
    useTableSettings
} from '../../components/table';
import { RowActionItem, RowActionsMenu } from '../../components/menu';
import { useRouter } from '../../hooks/useRouter';
import { formatDateTimeFull } from '../../utils/formatters';
import { IntegrationTypeId } from './IntegrationsConfig';
import { IntegrationConfigPanel } from './components/IntegrationConfigPanel';
import { IntegrationTypeModal } from './components/IntegrationTypeModal';
import { integrationErrorMessage, parseIntegrationCustomParams } from './integrationFormUtils';
import styles from './IntegrationsPage.module.css';
import { useIntegrationsStore } from './useIntegrationsStore';
import sharedStyles from '../knowledge/styles/shared.module.css';
import tableStyles from '../../components/table/styles/Table.module.css';

const COLUMNS: ColumnDef<IntegrationDto>[] = [
    { key: 'checkbox', label: '', width: CHECKBOX_COLUMN_WIDTH, sortable: false, visible: true, order: 0 },
    { key: 'name', label: 'Название', width: 'minmax(220px, 1fr)', sortable: true, visible: true, order: 1 },
    { key: 'description', label: 'Описание', width: 'minmax(280px, 2fr)', sortable: true, visible: true, order: 2 },
    { key: 'type', label: 'Тип', width: '110px', sortable: true, visible: true, order: 3 },
    { key: 'lastSync', label: 'Посл. синх.', width: '170px', sortable: true, visible: true, order: 4 },
    { key: 'status', label: 'Статус', width: '120px', sortable: true, visible: true, order: 5 },
    { key: 'artifacts', label: 'Артефакты', width: '110px', sortable: false, visible: true, order: 6, align: 'right' },
    { key: 'errors', label: 'Ошибки', width: '90px', sortable: false, visible: true, order: 7, align: 'right' },
    { key: 'actions', label: '', width: '50px', sortable: false, visible: true, order: 8 }
];

const getIntegrationSortText = (integration: IntegrationDto, field: string): string => {
    switch (field) {
        case 'name':
            return integration.name;
        case 'description':
            return integration.description;
        case 'type':
            return integration.type;
        default:
            return '';
    }
};

export const IntegrationsPage: FC = () => {
    const { pathname, navigate } = useRouter();
    const { searchTerm, setSearchTerm } = useIntegrationsStore();
    const [typeFilter, setTypeFilter] = useState('ALL');
    const [sortState, setSortState] = useState<SortState>({ field: 'name', desc: false });
    const [isTypeModalOpen, setIsTypeModalOpen] = useState(false);
    const [panelState, setPanelState] = useState<{
        isOpen: boolean;
        integrationId?: string | null;
        initialType?: IntegrationTypeId | null;
    }>({ isOpen: false });

    useEffect(() => {
        if (pathname === '/integrations/add') {
            setIsTypeModalOpen(true);
        }
    }, [pathname]);

    const { data: integrations = [], isLoading, refetch } = useQuery({
        queryKey: ['integrations'],
        queryFn: api.getIntegrations
    });

    const queryClient = useQueryClient();

    const integrationTypes = useMemo(() => {
        const unique = Array.from(new Set(integrations.map((i) => i.type).filter(Boolean))).sort((a, b) => a.localeCompare(b, 'ru'));
        return ['ALL', ...unique];
    }, [integrations]);

    const typeCounts = useMemo(() => {
        const counts = new Map<string, number>();
        integrations.forEach((integration) => {
            if (!integration.type) {
                return;
            }
            counts.set(integration.type, (counts.get(integration.type) ?? 0) + 1);
        });
        return counts;
    }, [integrations]);
    const sidebarItems = useMemo(
        () => [
            {
                id: 'ALL',
                label: 'Все типы',
                icon: <Layers size={16} />,
                count: integrations.length
            },
            ...integrationTypes
                .filter((type) => type !== 'ALL')
                .map((type) => ({
                    id: type,
                    label: type,
                    count: typeCounts.get(type) ?? 0
                }))
        ],
        [integrationTypes, integrations.length, typeCounts]
    );

    const deleteMutation = useMutation({
        mutationFn: api.deleteIntegration,
        onSuccess: () => {
            toast.success('Интеграция удалена');
            queryClient.invalidateQueries({ queryKey: ['integrations'] });
        }
    });

    const filteredIntegrations = useMemo(() => {
        const lowTerm = searchTerm.toLowerCase().trim();

        let result = integrations;
        if (typeFilter !== 'ALL') {
            result = result.filter((item) => item.type === typeFilter);
        }

        if (!lowTerm) {
            return result;
        }

        return result.filter((item) =>
            item.name.toLowerCase().includes(lowTerm) ||
            item.type.toLowerCase().includes(lowTerm) ||
            (item.description && item.description.toLowerCase().includes(lowTerm))
        );
    }, [integrations, searchTerm, typeFilter]);

    const sortedIntegrations = useMemo(() => {
        const sorted = [...filteredIntegrations];
        sorted.sort((a, b) => {
            if (sortState.field === 'lastSync') {
                const aDate = new Date(a.syncStartDate || '').getTime() || 0;
                const bDate = new Date(b.syncStartDate || '').getTime() || 0;
                return sortState.desc ? bDate - aDate : aDate - bDate;
            }

            if (sortState.field === 'status') {
                const aStatus = a.isActive !== false ? 'Активно' : 'Выключено';
                const bStatus = b.isActive !== false ? 'Активно' : 'Выключено';
                const cmp = aStatus.localeCompare(bStatus, 'ru');
                return sortState.desc ? -cmp : cmp;
            }

            const aVal = getIntegrationSortText(a, sortState.field);
            const bVal = getIntegrationSortText(b, sortState.field);
            const cmp = aVal.localeCompare(bVal, 'ru');
            return sortState.desc ? -cmp : cmp;
        });
        return sorted;
    }, [filteredIntegrations, sortState]);

    const {
        columns: configuredColumns,
        isLoaded: isColumnsLoaded,
        toggleColumnVisibility,
        moveColumn,
        resetSettings
    } = useTableSettings<IntegrationDto>('integrations-table', COLUMNS);

    const columns = useMemo(
        (): ColumnDef<IntegrationDto>[] =>
            configuredColumns.map((col) => {
                if (col.key === 'checkbox' || col.key === 'actions') {
                    return col;
                }

                return {
                    ...col,
                    render: (integration) => {
                        switch (col.key) {
                            case 'name':
                                return (
                                    <span className={tableStyles.tableText} title={integration.name}>
                                        {integration.name}
                                    </span>
                                );
                            case 'description':
                                return (
                                    <span className={tableStyles.tableTextMuted} title={integration.description || integration.baseUrl}>
                                        {integration.description || integration.baseUrl || '—'}
                                    </span>
                                );
                            case 'type':
                                return <span className={tableStyles.tableText}>{integration.type || '—'}</span>;
                            case 'lastSync':
                                return (
                                    <span className={tableStyles.tableTextMuted}>
                                        {integration.syncStartDate
                                            ? formatDateTimeFull(integration.syncStartDate)
                                            : '—'}
                                    </span>
                                );
                            case 'status':
                                return (
                                    <span className={`${styles.statusBadge} ${integration.isActive !== false ? styles.statusActive : styles.statusInactive}`}>
                                        <CheckCircle2 size={12} />
                                        {integration.isActive !== false ? 'Активно' : 'Выключено'}
                                    </span>
                                );
                            case 'artifacts':
                                return <span className={tableStyles.tableTextMuted}>—</span>;
                            case 'errors':
                                return <span className={`${tableStyles.tableText} ${tableStyles.tableNumeric}`}>0</span>;
                            default:
                                return null;
                        }
                    }
                };
            }),
        [configuredColumns]
    );

    const integrationIds = useMemo(
        () => sortedIntegrations.map((integration) => integration.id || integration.name),
        [sortedIntegrations]
    );
    const {
        selectedIds,
        isAllSelected,
        isIndeterminate,
        selectAll,
        selectRow,
        setSelectedIds
    } = useTableSelection(integrationIds);

    const handleSort = useCallback((field: string) => {
        setSortState((prev) => ({
            field,
            desc: prev.field === field ? !prev.desc : false
        }));
    }, []);

    const handleEdit = useCallback((integration: IntegrationDto) => {
        if (!integration.id) {
            return;
        }
        setPanelState({ isOpen: true, integrationId: integration.id });
    }, []);

    const handleDelete = useCallback(async (integration: IntegrationDto) => {
        if (!integration.id) {
            return;
        }
        if (await confirmAction('Удалить интеграцию?')) {
            deleteMutation.mutate(integration.id);
        }
    }, [deleteMutation]);

    const handleSync = useCallback(async (integration: IntegrationDto) => {
        if (integration.type !== 'CONFLUENCE') {
            toast('Синхронизация доступна только для Confluence', { icon: 'ℹ️' });
            return;
        }

        const params = parseIntegrationCustomParams(integration.customParams);
        let spaceKey = params.spaceKey || params.spaces || '';

        if (spaceKey.includes(',')) {
            spaceKey = spaceKey.split(',')[0].trim();
        }
        if (!spaceKey) {
            spaceKey = await promptAction({
                title: 'Space Key для синхронизации',
                inputLabel: 'Space Key',
                defaultValue: 'DS',
                confirmLabel: 'Запустить',
            }) || '';
        }

        if (!spaceKey || !integration.id) {
            return;
        }

        toast.promise(api.triggerConfluenceSync(spaceKey, integration.id), {
            loading: `Запуск индексации ${spaceKey}...`,
            success: `Индексация ${spaceKey} запущена`,
            error: (error: unknown) => `Ошибка: ${integrationErrorMessage(error)}`
        });
    }, []);

    const renderActions = useCallback(
        (integration: IntegrationDto) => (
            <RowActionsMenu
                items={[
                    {
                        label: 'Запустить синхронизацию',
                        icon: <Play size={14} />,
                        onClick: () => handleSync(integration),
                        disabled: integration.type !== 'CONFLUENCE'
                    } as RowActionItem,
                    {
                        label: 'Редактировать',
                        onClick: () => handleEdit(integration),
                        disabled: !integration.id
                    } as RowActionItem,
                    {
                        label: 'Удалить',
                        onClick: () => handleDelete(integration),
                        variant: 'danger',
                        disabled: !integration.id
                    } as RowActionItem
                ]}
            />
        ),
        [handleDelete, handleEdit, handleSync]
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

    const handleClosePanel = () => {
        setPanelState({ isOpen: false, integrationId: null, initialType: null });
        if (pathname === '/integrations/add') {
            navigate('/integrations');
        }
    };

    const containerClass = sharedStyles.pageContainer;

    return (
        <div className={containerClass}>
            <SidebarLayoutShell
                header={(
                    <SectionHeader
                        className={styles.pageHeader}
                        isPageHeader
                        icon={<SidebarToggleButton sidebarLabel="фильтры интеграций" />}
                        title={<Heading level={2}>Интеграции</Heading>}
                        actions={
                            <>
                                <SearchInput
                                    wrapperClassName={styles.searchFilter}
                                    value={searchTerm}
                                    onChange={setSearchTerm}
                                    placeholder="Найти интеграцию..."
                                    isAlwaysHighlighted={!!searchTerm}
                                />
                                <Button
                                    variant="primary"
                                    icon={<Play size={16} />}
                                    onClick={() => navigate('/integrations/add')}
                                >
                                    Добавить интеграцию
                                </Button>
                            </>
                        }
                    />
                )}
                sidebar={(
                    <FilterSidebar
                        className={styles.filterSidebar}
                        title="Тип интеграции"
                        items={sidebarItems}
                        activeId={typeFilter}
                        onSelect={setTypeFilter}
                    />
                )}
                persistenceKey="integrations-filter-list"
                workspaceClassName={`${sharedStyles.layout} ${styles.pageLayout}`}
                contentClassName={sharedStyles.content}
            >
                    <div className={sharedStyles.contentInner}>
                        <DataTable<IntegrationDto>
                            className={styles.tableWrapper}
                            data={sortedIntegrations}
                            columns={columns}
                            getItemId={(integration) => integration.id || integration.name}
                            selectedIds={selectedIds}
                            onSelectRow={selectRow}
                            onSelectAll={selectAll}
                            onSelectIds={setSelectedIds}
                            isAllSelected={isAllSelected}
                            isIndeterminate={isIndeterminate}
                            sortState={sortState}
                            onSort={handleSort}
                            onEdit={handleEdit}
                            onDelete={handleDelete}
                            renderActions={renderActions}
                            columnSettings={columnSettings}
                            isLoading={isLoading || !isColumnsLoaded}
                            emptyMessage={searchTerm ? 'Интеграции не найдены' : 'Нет активных интеграций'}
                        />
                    </div>
            </SidebarLayoutShell>

            <IntegrationTypeModal
                isOpen={isTypeModalOpen}
                onClose={() => {
                    setIsTypeModalOpen(false);
                    navigate('/integrations');
                }}
                onSelect={(typeId) => {
                    setIsTypeModalOpen(false);
                    setPanelState({ isOpen: true, initialType: typeId as IntegrationTypeId });
                }}
            />
            <IntegrationConfigPanel
                isOpen={panelState.isOpen}
                onClose={handleClosePanel}
                integrationId={panelState.integrationId}
                initialType={panelState.initialType}
                onSuccess={refetch}
            />
        </div>
    );
};
