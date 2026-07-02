import { create } from 'zustand';
import type { AgentExecutionHistoryDto, AgentExecutionStats } from './types';
import { api } from '../../api';
import { SortState } from '../../components/table/types';

interface AgentHistoryState {
    executions: AgentExecutionHistoryDto[];
    selectedExecution: AgentExecutionHistoryDto | null;
    stats: AgentExecutionStats | null;
    isLoading: boolean;
    error: Error | null;
    page: number;
    pageSize: number;
    hasMore: boolean;
    searchTerm: string;
    selectedAgentName: string | null;
    testCaseId: string | null;
    sortState: SortState;

    fetchExecutions: (page?: number, size?: number) => Promise<void>;
    fetchExecutionsByTestCase: (testCaseId: string, page?: number, size?: number) => Promise<void>;
    fetchAgentHistory: (agentName: string, limit?: number) => Promise<void>;
    fetchAgentStats: (agentName: string) => Promise<void>;
    selectExecution: (execution: AgentExecutionHistoryDto | null) => void;
    setSearchTerm: (term: string) => void;
    setSelectedAgentName: (name: string | null) => void;
    setTestCaseId: (testCaseId: string | null) => void;
    setSortState: (sort: SortState) => void;
    applySort: (executions: AgentExecutionHistoryDto[], sortState: SortState) => AgentExecutionHistoryDto[];
    sortExecutions: (executions: AgentExecutionHistoryDto[]) => AgentExecutionHistoryDto[];
    searchExecutions: (query: string) => Promise<void>;
    reset: () => void;
}

export const useAgentHistoryStore = create<AgentHistoryState>((set, get) => ({
    executions: [],
    selectedExecution: null,
    stats: null,
    isLoading: false,
    error: null,
    page: 0,
    pageSize: 100,
    hasMore: true,
    searchTerm: '',
    selectedAgentName: null,
    testCaseId: null,
    sortState: { field: 'startedAt', desc: true },

    fetchExecutions: async (page = 0, size = 100) => {
        set({ isLoading: true, error: null, page, pageSize: size });
        try {
            const executions = await api.getAgentExecutions({ page, size });
            const sorted = get().sortExecutions(executions);
            set({
                executions: sorted,
                hasMore: executions.length === size,
                isLoading: false
            });
        } catch (error) {
            set({ error: error as Error, isLoading: false });
        }
    },

    fetchAgentHistory: async (agentName: string, limit = 50) => {
        set({ isLoading: true, error: null, selectedAgentName: agentName });
        try {
            const executions = await api.getAgentExecutionHistory(agentName, limit);
            set({ executions, isLoading: false, hasMore: false });
        } catch (error) {
            set({ error: error as Error, isLoading: false });
        }
    },

    fetchAgentStats: async (agentName: string) => {
        try {
            const stats = await api.getAgentExecutionStats(agentName);
            set({ stats });
        } catch (error) {
            console.error('Не удалось загрузить статистику агента:', error);
        }
    },

    selectExecution: (execution) => set({ selectedExecution: execution }),

    setSearchTerm: (term) => set({ searchTerm: term }),

    setSelectedAgentName: (name) => set({ selectedAgentName: name }),

    setTestCaseId: (testCaseId) => set({ testCaseId }),

    setSortState: (sort: SortState) => {
        const sorted = get().applySort(get().executions, sort);
        set({ sortState: sort, executions: sorted });
    },

    applySort: (executions: AgentExecutionHistoryDto[], sortState: SortState): AgentExecutionHistoryDto[] => {
        const sorted = [...executions];
        sorted.sort((a, b) => {
            const field = sortState.field as keyof AgentExecutionHistoryDto;
            let av = a[field as keyof AgentExecutionHistoryDto];
            let bv = b[field as keyof AgentExecutionHistoryDto];

            if (field === 'durationMs') {
                av = av ?? 0;
                bv = bv ?? 0;
                return sortState.desc ? (bv as number) - (av as number) : (av as number) - (bv as number);
            }

            if (field === 'startedAt' || field === 'completedAt') {
                const dateA = av ? new Date(av as string).getTime() : 0;
                const dateB = bv ? new Date(bv as string).getTime() : 0;
                return sortState.desc ? dateB - dateA : dateA - dateB;
            }

            if (typeof av === 'string' && typeof bv === 'string') {
                const cmp = av.localeCompare(bv, 'ru');
                return sortState.desc ? -cmp : cmp;
            }

            return 0;
        });
        return sorted;
    },

    sortExecutions: (executions: AgentExecutionHistoryDto[]): AgentExecutionHistoryDto[] => {
        return get().applySort(executions, get().sortState);
    },

    fetchExecutionsByTestCase: async (testCaseId: string, page = 0, size = 100) => {
        set({ isLoading: true, error: null, testCaseId, page, pageSize: size });
        try {
            const executions = await api.getAgentExecutionsByTestCase(testCaseId, { page, size });
            const sorted = get().sortExecutions(executions);
            set({
                executions: sorted,
                hasMore: executions.length === size,
                isLoading: false
            });
        } catch (error) {
            set({ error: error as Error, isLoading: false });
        }
    },

    searchExecutions: async (query: string) => {
        if (!query.trim()) {
            get().fetchExecutions(0);
            return;
        }
        set({ isLoading: true, error: null, searchTerm: query });
        try {
            const executions = await api.searchAgentExecutions(query);
            set({ executions, isLoading: false, hasMore: false });
        } catch (error) {
            set({ error: error as Error, isLoading: false });
        }
    },

    reset: () => set({
        executions: [],
        selectedExecution: null,
        stats: null,
        isLoading: false,
        error: null,
        page: 0,
        pageSize: 100,
        hasMore: true,
        searchTerm: '',
        selectedAgentName: null,
        testCaseId: null,
        sortState: { field: 'startedAt', desc: true }
    })
}));
