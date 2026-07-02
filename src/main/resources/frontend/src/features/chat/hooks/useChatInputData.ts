import { useEffect, useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import type { AgentDefinition } from '@/types';
import {
    CUSTOM_AGENTS_CHANGED_EVENT,
    customAgentToDefinition,
    isCustomAgentDefinition,
    readCustomAgents,
} from '@/features/agents/customAgents';
import type { UserPrompt } from '@/features/prompts/types';
import * as promptApi from '@/features/prompts/api/promptApi';
import type { PromptQuickFilter } from './chatInputTypes';
import { getPromptVariables } from './chatInputPromptUtils';

interface UseChatInputDataProps {
    pendingPrompt: UserPrompt | null;
    promptQuickFilter: PromptQuickFilter;
    promptPickerSearch: string;
}

export const useChatInputData = ({
    pendingPrompt,
    promptQuickFilter,
    promptPickerSearch,
}: UseChatInputDataProps) => {
    const [customAgents, setCustomAgents] = useState(() => readCustomAgents());

    const { data: registryAgents = [] } = useQuery({
        queryKey: ['agents-list'],
        queryFn: () => api.getAgents()
    });

    const { data: pages = [] } = useQuery({
        queryKey: ['knowledge-pages-list'],
        queryFn: () => api.getKnowledgePages()
    });

    const { data: prompts = [] } = useQuery({
        queryKey: ['chat-prompts'],
        queryFn: () => promptApi.getAllPrompts()
    });

    useEffect(() => {
        const refreshCustomAgents = () => setCustomAgents(readCustomAgents());

        window.addEventListener(CUSTOM_AGENTS_CHANGED_EVENT, refreshCustomAgents);
        window.addEventListener('storage', refreshCustomAgents);
        return () => {
            window.removeEventListener(CUSTOM_AGENTS_CHANGED_EVENT, refreshCustomAgents);
            window.removeEventListener('storage', refreshCustomAgents);
        };
    }, []);

    const pendingPromptVariables = useMemo(
        () => pendingPrompt ? getPromptVariables(pendingPrompt) : [],
        [pendingPrompt]
    );

    const promptItems = useMemo(() => {
        const sorted = [...prompts];
        switch (promptQuickFilter) {
            case 'popular':
                return sorted.sort((a, b) => (b.usageCount ?? 0) - (a.usageCount ?? 0));
            case 'recent':
                return sorted.sort((a, b) => new Date(b.updatedAt || b.createdAt).getTime() - new Date(a.updatedAt || a.createdAt).getTime());
            case 'category':
                return sorted.filter(prompt => Boolean(prompt.categoryId || prompt.categoryName));
            case 'withoutVariables':
                return sorted.filter(prompt => getPromptVariables(prompt).length === 0);
            default:
                return sorted;
        }
    }, [promptQuickFilter, prompts]);

    const promptPickerItems = useMemo(() => {
        const normalizedSearch = promptPickerSearch.trim().toLowerCase();
        if (!normalizedSearch) {
            return promptItems;
        }

        return promptItems.filter(prompt => [
            prompt.name,
            prompt.description,
            prompt.categoryName,
            prompt.content,
        ].some(value => value?.toLowerCase().includes(normalizedSearch)));
    }, [promptItems, promptPickerSearch]);

    const agents = useMemo<AgentDefinition[]>(() => {
        const customDefinitions = customAgents.map(customAgentToDefinition);
        const customNames = new Set(customDefinitions.map((agent) => agent.name));
        return [
            ...customDefinitions,
            ...registryAgents.filter((agent) => !customNames.has(agent.name)),
        ];
    }, [customAgents, registryAgents]);

    return {
        agents,
        pages,
        prompts,
        pendingPromptVariables,
        promptItems,
        promptPickerItems,
    };
};
