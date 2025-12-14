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

// Маппинг иконок для таблицы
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

            // 1. Пытаемся извлечь Space Key из сохраненных настроек
            try {
                const params = JSON.parse(integration.customParams || '{}');
                // Проверяем приоритетные поля: spaceKey (новое), spaces (старое), или просто первый ключ
                spaceKey = params.spaceKey || params.spaces || '';
            } catch(e) {
                console.error("Ошибка парсинга параметров интеграции", e);
            }

            // Если в поле несколько ключей через запятую (например "DS, ENG"), берем первый
            if (spaceKey.includes(',')) {
                spaceKey = spaceKey.split(',')[0].trim();
            }

            // 2. Если в настройках пусто, запрашиваем у пользователя
            if (!spaceKey) {
                spaceKey = prompt("Ключ пространства (Space Key) не найден в настройках. Введите его вручную для запуска:", "DS") || '';
            }

            // 3. Если ключ есть (из настроек или от пользователя), запускаем
            if (spaceKey) {
                const toastId = toast.loading(`Запуск индексации пространства ${spaceKey}...`);
                try {
                    await api.triggerConfluenceSync(spaceKey, integration.id);
                    toast.success(`Индексация ${spaceKey} успешно запущена`, { id: toastId });
                } catch (e: any) {
                    toast.error(`Ошибка запуска: ${e.message}`, { id: toastId });
                }
            }
        } else {
            toast('Синхронизация для этого типа пока не реализована', { icon: 'ℹ️' });
        }
    };

    return (
        <tr className={styles.row} onClick={onEdit}>
            <td className={styles.cell}>
                <div className={styles.integrationCell}>
                    <div className={`${styles.iconWrapper} ${styles.activeIcon}`}><Icon size={20} /></div>
                    <div className={styles.info}>
                        <div className={styles.title}>{integration.name}</div>
                        <div className={styles.desc}>{integration.description || integration.baseUrl}</div>
                    </div>
                </div>
            </td>
            <td className={styles.cell}>{integration.type}</td>
            <td className={`${styles.cell} ${styles.metricCell}`}>{mockLastSync}</td>
            <td className={styles.cell}><div className={`${styles.statusBadge} ${styles.activeStatus}`}><CheckCircle2 size={12}/> Активно</div></td>
            <td className={`${styles.cell} ${styles.metricCell}`}>—</td>
            <td className={`${styles.cell} ${styles.metricCell}`}>0</td>
            <td className={styles.cell}>
                 <div style={{display:'flex', gap:'0.5rem'}}>
                     <button className={styles.expandButton} onClick={handleSync} title="Запустить синхронизацию" style={{color: 'hsl(var(--primary))'}}><Play size={16} /></button>
                     <button className={styles.expandButton} onClick={(e) => { e.stopPropagation(); onEdit(); }}><Pencil size={16} /></button>
                     <button className={styles.expandButton} onClick={(e) => { e.stopPropagation(); onDelete(); }} style={{color:'hsl(var(--destructive))'}}><Trash2 size={16} /></button>
                 </div>
            </td>
        </tr>
    );
};

export const IntegrationsPage: FC = () => {
    const { pathname, navigate } = useRouter();
    const [isTypeModalOpen, setIsTypeModalOpen] = useState(false);

    // Состояние для панели редактирования
    const [panelState, setPanelState] = useState<{
        isOpen: boolean;
        integrationId?: string | null;
        initialType?: IntegrationTypeId | null;
    }>({ isOpen: false });

    React.useEffect(() => {
        if (pathname === '/integrations/add') {
            setIsTypeModalOpen(true);
        }
    }, [pathname]);

    const setTitle = usePageTitleStore(state => state.setTitle);

    // Установка фиксированного заголовка страницы
    useEffect(() => {
        setTitle('Внешние интеграции');
        return () => setTitle(null);
    }, [setTitle]);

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

    const handleTypeSelect = (typeId: string) => {
        setIsTypeModalOpen(false);
        setPanelState({ isOpen: true, initialType: typeId as IntegrationTypeId });
    };

    const handleEdit = (id: string) => {
        setPanelState({ isOpen: true, integrationId: id });
    };

    const handleClosePanel = () => {
        setPanelState({ isOpen: false, integrationId: null, initialType: null });
        if (pathname === '/integrations/add') navigate('/integrations');
    };

    const containerClass = `${styles.container} ${contentLayout === 'centered' ? styles.centered : ''}`;

    return (
        <div className={styles.pageWrapper}>
            <div className={containerClass}>
                <div className={styles.tableContainer}>
                    <table className={styles.table}>
                        <thead>
                            <tr>
                                <th style={{ width: '35%' }}>Интеграция</th>
                                <th style={{ width: '15%' }}>Тип</th>
                                <th style={{ width: '20%' }}>Посл. синх.</th>
                                <th style={{ width: '15%' }}>Статус</th>
                                <th style={{ width: '10%' }}>Артефакты</th>
                                <th style={{ width: '5%' }}>Ошибки</th>
                                <th style={{ width: '80px' }}></th>
                            </tr>
                        </thead>
                        <tbody>
                            {isLoading ? <tr><td colSpan={7} className={styles.loading}>Загрузка...</td></tr> :
                             integrations?.map(integration => (
                                <IntegrationRow
                                    key={integration.id}
                                    integration={integration}
                                    onEdit={() => handleEdit(integration.id!)}
                                    onDelete={() => { if(confirm('Удалить?')) deleteMutation.mutate(integration.id!); }}
                                />
                            ))}
                            {!isLoading && (!integrations || integrations.length === 0) && (
                                <tr><td colSpan={7} className={styles.cell} style={{textAlign:'center', padding: '3rem', color: 'hsl(var(--muted-foreground))'}}>Нет активных интеграций</td></tr>
                            )}
                        </tbody>
                    </table>
                </div>
            </div>

            <IntegrationTypeModal
                isOpen={isTypeModalOpen}
                onClose={() => { setIsTypeModalOpen(false); navigate('/integrations'); }}
                onSelect={handleTypeSelect}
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
