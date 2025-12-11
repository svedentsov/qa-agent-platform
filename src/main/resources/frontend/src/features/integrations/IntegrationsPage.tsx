import React, { FC, useEffect, useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Plug, Github, Trello, Server, MessageSquare, CheckCircle2, Share2, Trash2, Pencil } from 'lucide-react';
import toast from 'react-hot-toast';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useThemeStore } from '../../state/useThemeStore';
import { api, IntegrationDto } from '../../api';
import { AddIntegrationPage } from './AddIntegrationPage';
import { IntegrationTypeModal } from './components/IntegrationTypeModal';
import { useRouter } from '../../hooks/useRouter';
import styles from './IntegrationsPage.module.css';
import { formatDateTimeFull } from '../../utils/formatters';

const ICONS: Record<string, any> = {
    JIRA: Trello,
    GITHUB: Github,
    CONFLUENCE: MessageSquare,
    JENKINS: Server,
    CUSTOM: Plug,
    NEO4J: Share2
};

interface IntegrationRowProps {
    integration: IntegrationDto;
    onEdit: () => void;
    onDelete: () => void;
}

const IntegrationRow: FC<IntegrationRowProps> = ({ integration, onEdit, onDelete }) => {
    // Безопасное получение иконки
    const Icon = ICONS[integration.type?.toUpperCase()] || Plug;

    // В реальной системе нужно поле lastSyncAt в DTO
    const mockLastSync = formatDateTimeFull(new Date().toISOString());

    return (
        <tr className={styles.row} onClick={onEdit}>
            <td className={styles.cell}>
                <div className={styles.integrationCell}>
                    <div className={`${styles.iconWrapper} ${styles.activeIcon}`}>
                        <Icon size={20} />
                    </div>
                    <div className={styles.info}>
                        <div className={styles.title}>{integration.name}</div>
                        <div className={styles.desc}>{integration.description || integration.baseUrl}</div>
                    </div>
                </div>
            </td>
            <td className={styles.cell}>{integration.type}</td>
            <td className={`${styles.cell} ${styles.metricCell}`}>{mockLastSync}</td>
            <td className={styles.cell}>
                <div className={`${styles.statusBadge} ${styles.activeStatus}`}>
                   <CheckCircle2 size={12}/> Активно
                </div>
            </td>
            <td className={`${styles.cell} ${styles.metricCell}`}>—</td>
            <td className={`${styles.cell} ${styles.metricCell}`}>0</td>
            <td className={styles.cell}>
                 <div style={{display:'flex', gap:'0.5rem'}}>
                     <button
                        className={styles.expandButton}
                        onClick={(e) => { e.stopPropagation(); onEdit(); }}
                        title="Редактировать"
                     >
                        <Pencil size={16} />
                     </button>
                     <button
                        className={styles.expandButton}
                        onClick={(e) => { e.stopPropagation(); onDelete(); }}
                        title="Удалить"
                        style={{color:'hsl(var(--destructive))'}}
                     >
                        <Trash2 size={16} />
                     </button>
                 </div>
            </td>
        </tr>
    );
};

// Пропсы для таблицы
interface IntegrationsTableProps {
    isModalOpen: boolean; // Проп для блокировки скролла
}

const IntegrationsTable: FC<IntegrationsTableProps> = ({ isModalOpen }) => {
    const { data: integrations, isLoading } = useQuery({
        queryKey: ['integrations'],
        queryFn: api.getIntegrations
    });
    const queryClient = useQueryClient();
    const contentLayout = useThemeStore(state => state.contentLayout);
    const { navigate } = useRouter();

    const deleteMutation = useMutation({
        mutationFn: api.deleteIntegration,
        onSuccess: () => {
            toast.success('Интеграция удалена');
            queryClient.invalidateQueries({ queryKey: ['integrations'] });
        },
        onError: (e) => toast.error(`Ошибка: ${e.message}`)
    });

    const containerClass = `${styles.container} ${contentLayout === 'centered' ? styles.centered : ''} ${isModalOpen ? styles.noScroll : ''}`;

    if (isLoading) return <div className={styles.loading}>Загрузка...</div>;

    return (
        <div className={containerClass}>
            {/* Header removed from here */}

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
                        {integrations?.map(integration => (
                            <IntegrationRow
                                key={integration.id}
                                integration={integration}
                                onEdit={() => navigate(`/integrations/edit/${integration.id}`)}
                                onDelete={() => {
                                    if(confirm(`Удалить интеграцию "${integration.name}"?`)) {
                                        deleteMutation.mutate(integration.id!);
                                    }
                                }}
                            />
                        ))}
                        {(!integrations || integrations.length === 0) && (
                            <tr><td colSpan={7} className={styles.cell} style={{textAlign:'center', padding: '3rem', color: 'hsl(var(--muted-foreground))'}}>Нет активных интеграций</td></tr>
                        )}
                    </tbody>
                </table>
            </div>
        </div>
    );
};

export const IntegrationsPage: FC = () => {
    const setTitle = usePageTitleStore(state => state.setTitle);
    const { pathname, navigate } = useRouter();

    // Парсим ID для режима редактирования
    const isEditMode = pathname.startsWith('/integrations/edit/');
    const editId = isEditMode ? pathname.split('/').pop() : null;

    // Режим добавления
    const isAddMode = pathname === '/integrations/add';

    // Проверяем, выбран ли уже тип интеграции через query param
    const queryParams = new URLSearchParams(window.location.search);
    const hasTypeSelected = !!queryParams.get('type');

    // Модальное окно должно быть открыто, если мы на /integrations/add, но тип еще не выбран
    const showTypeModal = isAddMode && !hasTypeSelected;

    useEffect(() => {
        if (isAddMode) {
             setTitle('Новая интеграция');
        } else if (isEditMode) {
             setTitle('Редактирование интеграции');
        } else {
             setTitle('Внешние интеграции');
        }
        return () => setTitle(null);
    }, [setTitle, pathname, isAddMode, isEditMode]);

    // Обработчик выбора типа интеграции в модальном окне
    const handleTypeSelect = (typeId: string) => {
        const url = `/integrations/add?type=${typeId}`;
        window.history.pushState({}, '', url);
        navigate('/integrations/add'); // Trigger re-render with new params
    };

    const handleCloseModal = () => {
        navigate('/integrations');
    };

    // Сценарий 1: Редактирование существующей
    if (isEditMode && editId) {
        return (
             <div className={styles.pageWrapper}>
                <AddIntegrationPage integrationId={editId} />
             </div>
        );
    }

    // Сценарий 2: Создание новой (Тип уже выбран)
    if (isAddMode && hasTypeSelected) {
        return (
             <div className={styles.pageWrapper}>
                <AddIntegrationPage />
             </div>
        );
    }

    // Сценарий 3: Список интеграций + Модальное окно выбора типа (если нажали "Добавить", но еще не выбрали)
    return (
        <div className={styles.pageWrapper}>
            <IntegrationsTable isModalOpen={showTypeModal} />

            {showTypeModal && (
                <IntegrationTypeModal
                    isOpen={true}
                    onClose={handleCloseModal}
                    onSelect={handleTypeSelect}
                />
            )}
        </div>
    );
};
