import React, { FC, useState, useEffect, useMemo } from 'react';
import { useQuery, useMutation } from '@tanstack/react-query';
import { Loader2 } from 'lucide-react';
import toast from 'react-hot-toast';
import { api } from '../../api';
import { useModelsStore } from './useModelsStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useThemeStore } from '../../state/useThemeStore';
import { ModelList, SortField } from './components/ModelList';
import { OllamaModel } from '../../types';
import styles from './ModelsPage.module.css';

// Расширяем тип модели для UI
export type ModelWithRoles = OllamaModel & { activeRoles: string[] };

/**
 * Вспомогательная функция для определения ролей модели на основе настроек.
 */
const getModelRoles = (modelName: string, settings: Record<string, any> | undefined): string[] => {
    if (!settings) return [];
    const roles: string[] = [];
    const cleanName = modelName.split(':')[0]; // "llama3:latest" -> "llama3"

    // Маппинг ключей настроек на отображаемые названия ролей
    const capabilities: Record<string, string> = {
        'app.llm.models.FASTEST': 'FASTEST',
        'app.llm.models.FAST_RELIABLE': 'ROUTER',
        'app.llm.models.BALANCED': 'CHAT/RAG',
        'app.llm.models.VISION': 'VISION',
        'spring.ai.ollama.embedding.options.model': 'EMBEDDING'
    };

    Object.entries(capabilities).forEach(([settingKey, roleLabel]) => {
        const assignedModel = settings[settingKey];
        if (assignedModel) {
            // Проверяем, совпадает ли имя модели (с тегом или без)
            // Настройки могут содержать "llama3", а список "llama3:latest"
            if (modelName === assignedModel || assignedModel === cleanName || modelName.startsWith(assignedModel + ':')) {
                roles.push(roleLabel);
            }
        }
    });

    return roles;
};

export const ModelsPage: FC = () => {
    const { models, setModels, searchTerm } = useModelsStore();

    const [sortField, setSortField] = useState<SortField>('modified_at');
    const [sortDesc, setSortDesc] = useState(true);

    const { contentLayout } = useThemeStore();
    const setTitle = usePageTitleStore(state => state.setTitle);

    useEffect(() => {
        setTitle('Модели LLM');
        return () => setTitle(null);
    }, [setTitle]);

    const { data: loadedModels, isLoading, refetch } = useQuery({
        queryKey: ['models'],
        queryFn: api.getModels,
    });

    const { data: settings } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: api.getSystemSettings
    });

    useEffect(() => {
        if (loadedModels) setModels(loadedModels);
    }, [loadedModels, setModels]);

    const deleteMutation = useMutation({
        mutationFn: api.deleteModel,
        onSuccess: () => {
            toast.success('Модель удалена');
            refetch();
        },
        onError: (e) => toast.error(e.message)
    });

    // Фильтрация, сортировка и обогащение ролями
    const processedModels = useMemo(() => {
        // 1. Фильтрация
        let result = models.filter(m => (m.name || '').toLowerCase().includes(searchTerm.toLowerCase()));

        // 2. Сортировка
        result = result.sort((a, b) => {
            let valA: any = a[sortField];
            let valB: any = b[sortField];

            if (sortField === 'modified_at') {
                valA = new Date(a.modified_at).getTime();
                valB = new Date(b.modified_at).getTime();
            }

            if (valA < valB) return sortDesc ? 1 : -1;
            if (valA > valB) return sortDesc ? -1 : 1;
            return 0;
        });

        // 3. Обогащение ролями
        return result.map(m => ({
            ...m,
            activeRoles: getModelRoles(m.name, settings)
        })) as ModelWithRoles[];

    }, [models, searchTerm, sortField, sortDesc, settings]);

    const handleSort = (field: SortField) => {
        if (sortField === field) {
            setSortDesc(!sortDesc);
        } else {
            setSortField(field);
            setSortDesc(true);
        }
    };

    const containerClass = `${styles.container} ${contentLayout === 'centered' ? styles.centered : ''}`;

    return (
        <div className={containerClass}>
            <div className={`${styles.tableWrapper} customScrollbar`}>
                {isLoading ? (
                    <div className={styles.loadingState}><Loader2 className="animate-spin" size={32}/></div>
                ) : (
                    <ModelList
                        models={processedModels}
                        sortField={sortField}
                        sortDesc={sortDesc}
                        onSort={handleSort}
                        onDelete={(m) => { if(confirm(`Удалить ${m.name}?`)) deleteMutation.mutate(m.name); }}
                    />
                )}
            </div>
        </div>
    );
};
