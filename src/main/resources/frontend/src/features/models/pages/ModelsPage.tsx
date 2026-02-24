import React, { FC, useState, useEffect, useMemo } from 'react';
import { useQuery, useMutation } from '@tanstack/react-query';
import { Loader2 } from 'lucide-react';
import toast from 'react-hot-toast';
import { useModelsStore } from '../useModelsStore';
import { useThemeStore } from '../../../state/useThemeStore';
import { SearchInput, SectionHeader, Heading } from '../../../components';
import { ModelList } from '../components/ModelList';
import { ModelsPageToolbar } from '../components/ModelsPageToolbar';
import * as modelsApi from '../api/modelsApi';
import { OllamaModel } from '../../../types';
import { SortField, ModelWithRoles } from '../types';
import sharedStyles from '../styles/shared.module.css';
import styles from './ModelsPage.module.css';

const getModelRoles = (modelName: string, settings: Record<string, any> | undefined): string[] => {
    if (!settings) return [];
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
        if (assignedModel) {
            if (modelName === assignedModel || assignedModel === cleanName || modelName.startsWith(assignedModel + ':')) {
                roles.push(roleLabel);
            }
        }
    });

    return roles;
};

export const ModelsPage: FC = () => {
    const { models, setModels, searchTerm, setSearchTerm } = useModelsStore();

    const [sortField, setSortField] = useState<SortField>('modified_at');
    const [sortDesc, setSortDesc] = useState(true);

    const { contentLayout } = useThemeStore();

    const { data: loadedModels, isLoading, refetch } = useQuery({
        queryKey: ['models'],
        queryFn: modelsApi.getModels,
    });

    const { data: settings } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: modelsApi.getSystemSettings
    });

    useEffect(() => {
        if (loadedModels) setModels(loadedModels);
    }, [loadedModels, setModels]);

    const deleteMutation = useMutation({
        mutationFn: modelsApi.deleteModel,
        onSuccess: () => {
            toast.success('Модель удалена');
            refetch();
        },
        onError: (e: Error) => toast.error(e.message)
    });

    const processedModels = useMemo(() => {
        let result = models.filter(m => (m.name || '').toLowerCase().includes(searchTerm.toLowerCase()));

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

    const containerClass = `${sharedStyles.pageContainer} ${contentLayout === 'centered' ? sharedStyles.centered : ''}`;

    return (
        <div className={containerClass}>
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
            <div className={`${ sharedStyles.tableWrapper} customScrollbar`}>
                {isLoading ? (
                    <div className={sharedStyles.loadingState}><Loader2 className="animate-spin" size={32}/></div>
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
