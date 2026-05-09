import { useEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api } from '../api';
import { useAgentsPageStore } from '../features/agents/useAgentsPageStore';

export const usePrefetchPages = () => {
    const queryClient = useQueryClient();
    const fetchAgents = useAgentsPageStore((state) => state.fetchAgents);
    const fetchCategories = useAgentsPageStore((state) => state.fetchCategories);
    const hasPrefetched = useRef(false);

    useEffect(() => {
        if (hasPrefetched.current) return;
        hasPrefetched.current = true;

        const prefetchData = async () => {
            try {
                await Promise.allSettled([
                    queryClient.prefetchQuery({
                        queryKey: ['testCaseProjects'],
                        queryFn: async () => (await api.get('/tms/projects')).data,
                    }),
                    queryClient.prefetchQuery({
                        queryKey: ['integrations'],
                        queryFn: async () => (await api.get('/integrations-config')).data,
                    }),
                    queryClient.prefetchQuery({
                        queryKey: ['pipelines'],
                        queryFn: async () => (await api.get('/pipelines')).data,
                    }),
                    queryClient.prefetchQuery({
                        queryKey: ['knowledgePages'],
                        queryFn: async () => (await api.get('/knowledge-base')).data,
                    }),
                    fetchAgents(),
                    fetchCategories(),
                ]);
            } catch (e) {
                // Ignore errors
            }
        };

        setTimeout(prefetchData, 100);
    }, [queryClient, fetchAgents, fetchCategories]);
};
