import { useEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { api } from '../api';
import { useAgentsPageStore } from '../features/agents/useAgentsPageStore';
import type { IntegrationDto } from '../features/integrations/integrationApiTypes';
import type { KnowledgePage } from '../features/knowledge/types/knowledgeApiTypes';
import type { PipelineDefinition } from '../features/pipelines/types/pipelineApiTypes';
import type { TestCaseProject } from '../features/tms/types';
import { can } from '../features/iam/permissions/permissionSelectors';
import { useAuthStore } from '../state/useUserStore';

export const usePrefetchPages = () => {
    const queryClient = useQueryClient();
    const fetchAgents = useAgentsPageStore((state) => state.fetchAgents);
    const fetchCategories = useAgentsPageStore((state) => state.fetchCategories);
    const user = useAuthStore((state) => state.user);
    const canPrefetchIntegrations = can(user, 'INTEGRATION_VIEW');
    const hasPrefetched = useRef(false);

    useEffect(() => {
        if (hasPrefetched.current) return;
        hasPrefetched.current = true;

        const prefetchData = async () => {
            try {
                await Promise.allSettled([
                    queryClient.prefetchQuery({
                        queryKey: ['testCaseProjects'],
                        queryFn: async () => (await api.get<TestCaseProject[]>('/tms/projects')).data,
                    }),
                    ...(canPrefetchIntegrations ? [
                        queryClient.prefetchQuery({
                            queryKey: ['integrations'],
                            queryFn: async () => (
                                await api.get<IntegrationDto[]>('/integrations-config')
                            ).data,
                        }),
                    ] : []),
                    queryClient.prefetchQuery({
                        queryKey: ['pipelines'],
                        queryFn: async () => (await api.get<PipelineDefinition[]>('/pipelines')).data,
                    }),
                    queryClient.prefetchQuery({
                        queryKey: ['knowledgePages'],
                        queryFn: async () => (await api.get<KnowledgePage[]>('/knowledge-base')).data,
                    }),
                    fetchAgents(),
                    fetchCategories(),
                ]);
            } catch (e) {
                // Ignore errors
            }
        };

        setTimeout(prefetchData, 100);
    }, [
        canPrefetchIntegrations,
        queryClient,
        fetchAgents,
        fetchCategories,
    ]);
};
