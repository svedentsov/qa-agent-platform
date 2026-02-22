import { create } from 'zustand';
import { AgentExecutionHistoryDto, AgentExecutionStats } from '../../types';
import { api } from '../../api';

interface AgentHistoryState {
    executions: AgentExecutionHistoryDto[];
    selectedExecution: AgentExecutionHistoryDto | null;
    stats: AgentExecutionStats | null;
    isLoading: boolean;
    error: Error | null;
    page: number;
    hasMore: boolean;
    searchTerm: string;
    selectedAgentName: string | null;
    testCaseId: string | null;

    fetchExecutions: (page?: number, size?: number) => Promise<void>;
    fetchExecutionsByTestCase: (testCaseId: string, page?: number, size?: number) => Promise<void>;
    fetchAgentHistory: (agentName: string, limit?: number) => Promise<void>;
    fetchAgentStats: (agentName: string) => Promise<void>;
    selectExecution: (execution: AgentExecutionHistoryDto | null) => void;
    setSearchTerm: (term: string) => void;
    setSelectedAgentName: (name: string | null) => void;
    setTestCaseId: (testCaseId: string | null) => void;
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
    hasMore: true,
    searchTerm: '',
    selectedAgentName: null,
    testCaseId: null,

    fetchExecutions: async (page = 0, size = 20) => {
        set({ isLoading: true, error: null });
        try {
            const executions = await api.getAgentExecutions({ page, size });
            set({
                executions: page === 0 ? executions : [...get().executions, ...executions],
                page,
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
            console.error('Failed to fetch agent stats:', error);
        }
    },

    selectExecution: (execution) => set({ selectedExecution: execution }),

    setSearchTerm: (term) => set({ searchTerm: term }),

    setSelectedAgentName: (name) => set({ selectedAgentName: name }),

    setTestCaseId: (testCaseId) => set({ testCaseId }),

    fetchExecutionsByTestCase: async (testCaseId: string, page = 0, size = 20) => {
        set({ isLoading: true, error: null, testCaseId });
        try {
            const executions = await api.getAgentExecutionsByTestCase(testCaseId, { page, size });
            set({
                executions: page === 0 ? executions : [...get().executions, ...executions],
                page,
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
        hasMore: true,
        searchTerm: '',
        selectedAgentName: null
    })
}));