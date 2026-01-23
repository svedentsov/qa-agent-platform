import React, { FC, useEffect, useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plug, Github, Trello, Server, MessageSquare, CheckCircle2, Share2, Trash2, Pencil, Code2, Box, Play } from 'lucide-react';
import toast from 'react-hot-toast';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useThemeStore } from '../../state/useThemeStore';
import { api, IntegrationDto } from '../../api';
import { IntegrationTypeModal } from './components/IntegrationTypeModal';
import { IntegrationConfigPanel } from './components/IntegrationConfigPanel';
import { IntegrationTypeId } from './IntegrationsConfig';
import { useRouter } from '../../hooks/useRouter';
import styles from './IntegrationsPage.module.css';
import { formatDateTimeFull } from '../../utils/formatters';

const ICONS: Record<string, any> = {
    JIRA: Trello, GITHUB: Github, CONFLUENCE: MessageSquare, JENKINS: Server,
    ACCESSIBILITY: Plug, NEO4J: Share2, SONARQUBE: Code2, CUSTOM: Box
};

interface IntegrationRowProps {
    integration: IntegrationDto;
    onEdit: () => void;
    onDelete: () => void;
}

const IntegrationRow: FC<IntegrationRowProps> = ({ integration, onEdit, onDelete }) => {
    const typeKey = integration.type?.toUpperCase() || 'CUSTOM';
    const Icon = ICONS[typeKey] || Box;
    const mockLastSync = formatDateTimeFull(new Date().toISOString());

    const handleSync = async (e: React.MouseEvent) => {
        e.stopPropagation();
        if (integration.type === 'CONFLUENCE') {
            let spaceKey = '';
            try {
                const params = JSON.parse(integration.customParams || '{}');
                spaceKey = params.spaceKey || params.spaces || '';
            } catch(e) {}

            if (spaceKey.includes(',')) spaceKey = spaceKey.split(',')[0].trim();
            if (!spaceKey) spaceKey = prompt("Ключ пространства (Space Key) не найден. Введите его вручную:", "DS") || '';

            if (spaceKey) {
                const toastId = toast.loading(`Запуск индексации ${spaceKey}...`);
                try {
                    await api.triggerConfluenceSync(spaceKey, integration.id);
                    toast.success(`Индексация ${spaceKey} запущена`, { id: toastId });
                } catch (e: any) {
                    toast.error(`Ошибка: ${e.message}`, { id: toastId });
                }
            }
        } else {
            toast('Синхронизация пока недоступна', { icon: 'ℹ️' });
        }
    };

    return (
        <div role="row" className={styles.row} onClick={onEdit}>
            <div role="gridcell">
                <div className={styles.integrationCell}>
                    <div className={`${styles.iconWrapper} ${styles.activeIcon}`}><Icon size={18} /></div>
                    <div className={styles.info}>
                        <span className={styles.title} title={integration.name}>{integration.name}</span>
                        <span className={styles.desc} title={integration.description || integration.baseUrl}>{integration.description || integration.baseUrl}</span>
                    </div>
                </div>
            </div>
            <div role="gridcell" className={styles.metricCell}>{integration.type}</div>
            <div role="gridcell" className={styles.metricCell}>{mockLastSync}</div>
            <div role="gridcell">
                <div className={`${styles.statusBadge} ${styles.activeStatus}`}>
                    <CheckCircle2 size={12}/> Активно
                </div>
            </div>
            <div role="gridcell" className={styles.metricCell}>—</div>
            <div role="gridcell" className={styles.metricCell}>0</div>
            <div role="gridcell" className={styles.cellActions}>
                 <button className={`${styles.actionBtn} ${styles.primaryAction}`} onClick={handleSync} title="Запустить синхронизацию">
                    <Play size={16} />
                 </button>
                 <button className={styles.actionBtn} onClick={(e) => { e.stopPropagation(); onEdit(); }} title="Редактировать">
                    <Pencil size={16} />
                 </button>
                 <button className={`${styles.actionBtn} ${styles.deleteBtn}`} onClick={(e) => { e.stopPropagation(); onDelete(); }} title="Удалить">
                    <Trash2 size={16} />
                 </button>
            </div>
        </div>
    );
};

export const IntegrationsPage: FC = () => {
    const { pathname, navigate } = useRouter();
    const [isTypeModalOpen, setIsTypeModalOpen] = useState(false);
    const [panelState, setPanelState] = useState<{ isOpen: boolean; integrationId?: string | null; initialType?: IntegrationTypeId | null; }>({ isOpen: false });

    useEffect(() => {
        if (pathname === '/integrations/add') setIsTypeModalOpen(true);
    }, [pathname]);

    const setTitle = usePageTitleStore(state => state.setTitle);
    useEffect(() => { setTitle('Внешние интеграции'); return () => setTitle(null); }, [setTitle]);

    const { data: integrations, isLoading, refetch } = useQuery({ queryKey: ['integrations'], queryFn: api.getIntegrations });
    const queryClient = useQueryClient();
    const contentLayout = useThemeStore(state => state.contentLayout);

    const deleteMutation = useMutation({
        mutationFn: api.deleteIntegration,
        onSuccess: () => {
            toast.success('Интеграция удалена');
            queryClient.invalidateQueries({ queryKey: ['integrations'] });
        }
    });

    const handleEdit = (id: string) => setPanelState({ isOpen: true, integrationId: id });
    const handleClosePanel = () => { setPanelState({ isOpen: false, integrationId: null, initialType: null }); if (pathname === '/integrations/add') navigate('/integrations'); };
    const containerClass = `${styles.container} ${contentLayout === 'centered' ? styles.centered : ''}`;

    return (
        <div className={styles.pageWrapper}>
            <div className={containerClass}>
                <div role="grid" className={styles.grid}>
                    <div role="row" className={styles.headerRow}>
                        <div role="columnheader" className={styles.headerCell}>Интеграция</div>
                        <div role="columnheader" className={styles.headerCell}>Тип</div>
                        <div role="columnheader" className={styles.headerCell}>Посл. синх.</div>
                        <div role="columnheader" className={styles.headerCell}>Статус</div>
                        <div role="columnheader" className={styles.headerCell}>Артефакты</div>
                        <div role="columnheader" className={styles.headerCell}>Ошибки</div>
                        <div role="columnheader" className={`${styles.headerCell} ${styles.actionsHeader}`}>Действия</div>
                    </div>

                    {isLoading && <div className={styles.loading}>Загрузка...</div>}

                    {!isLoading && integrations?.map(integration => (
                        <IntegrationRow
                            key={integration.id}
                            integration={integration}
                            onEdit={() => handleEdit(integration.id!)}
                            onDelete={() => { if(confirm('Удалить?')) deleteMutation.mutate(integration.id!); }}
                        />
                    ))}

                    {!isLoading && (!integrations || integrations.length === 0) && (
                        <div className={styles.empty}>Нет активных интеграций</div>
                    )}
                </div>
            </div>

            <IntegrationTypeModal isOpen={isTypeModalOpen} onClose={() => { setIsTypeModalOpen(false); navigate('/integrations'); }} onSelect={(typeId) => { setIsTypeModalOpen(false); setPanelState({ isOpen: true, initialType: typeId as IntegrationTypeId }); }} />
            <IntegrationConfigPanel isOpen={panelState.isOpen} onClose={handleClosePanel} integrationId={panelState.integrationId} initialType={panelState.initialType} onSuccess={refetch} />
        </div>
    );
};
