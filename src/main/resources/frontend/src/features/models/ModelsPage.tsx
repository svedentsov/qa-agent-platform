import React, { FC, useState, useEffect, useMemo } from 'react';
import { useQuery, useMutation } from '@tanstack/react-query';
import { Loader2 } from 'lucide-react';
import toast from 'react-hot-toast';
import { api } from '../../api';
import { useModelsStore } from './useModelsStore';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useThemeStore } from '../../state/useThemeStore';
import { ModelList, SortField } from './components/ModelList';
import styles from './ModelsPage.module.css';

/**
 * Страница управления моделями.
 * Удалена возможность тестирования и назначения модели по умолчанию.
 */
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

    useEffect(() => {
        if (loadedModels) setModels(loadedModels);
    }, [loadedModels, setModels]);

    const { data: settings } = useQuery({
        queryKey: ['systemSettings'],
        queryFn: api.getSystemSettings
    });
    const defaultModelName = settings?.['spring.ai.ollama.chat.options.model'];

    const deleteMutation = useMutation({
        mutationFn: api.deleteModel,
        onSuccess: () => {
            toast.success('Модель удалена');
            refetch();
        },
        onError: (e) => toast.error(e.message)
    });

    const processedModels = useMemo(() => {
        let result = models.filter(m => (m.name || '').toLowerCase().includes(searchTerm.toLowerCase()));

        return result.sort((a, b) => {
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
    }, [models, searchTerm, sortField, sortDesc]);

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
                        defaultModelName={defaultModelName}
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
