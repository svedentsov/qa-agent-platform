import { useEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';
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
                        queryFn: async () => {
                            const res = await fetch('/api/v1/tms/projects');
                            if (!res.ok) throw new Error('Failed to fetch projects');
                            return res.json();
                        },
                    }),
                    queryClient.prefetchQuery({
                        queryKey: ['integrations'],
                        queryFn: async () => {
                            const res = await fetch('/api/v1/integrations-config');
                            if (!res.ok) throw new Error('Failed to fetch integrations');
                            return res.json();
                        },
                    }),
                    queryClient.prefetchQuery({
                        queryKey: ['pipelines'],
                        queryFn: async () => {
                            const res = await fetch('/api/v1/pipelines');
                            if (!res.ok) throw new Error('Failed to fetch pipelines');
                            return res.json();
                        },
                    }),
                    queryClient.prefetchQuery({
                        queryKey: ['knowledgePages'],
                        queryFn: async () => {
                            const res = await fetch('/api/v1/knowledge-base');
                            if (!res.ok) throw new Error('Failed to fetch knowledge pages');
                            return res.json();
                        },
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
