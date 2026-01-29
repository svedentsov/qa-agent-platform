import { create } from 'zustand';
import { AgentDefinition, AgentLevel } from '../../types';
import { api } from '../../api';

interface AgentsPageState {
  searchTerm: string;
  levelFilter: AgentLevel | 'ALL';
  allAgents: AgentDefinition[];
  isLoading: boolean;
  error: Error | null;
  selectedAgent: AgentDefinition | null;

  // Actions
  setSearchTerm: (term: string) => void;
  setLevelFilter: (level: AgentLevel | 'ALL') => void;
  selectAgent: (agent: AgentDefinition | null) => void;
  fetchAgents: () => Promise<void>;
  resetFilters: () => void;
}

export const useAgentsPageStore = create<AgentsPageState>((set, get) => ({
  searchTerm: '',
  levelFilter: 'ALL',
  allAgents: [],
  isLoading: false,
  error: null,
  selectedAgent: null,

  setSearchTerm: (term) => set({ searchTerm: term }),
  setLevelFilter: (level) => set({ levelFilter: level }),
  selectAgent: (agent) => set({ selectedAgent: agent }),

  fetchAgents: async () => {
    if (get().allAgents.length > 0) return;

    set({ isLoading: true, error: null });
    try {
      const agents = await api.getAgents();
      set({ allAgents: agents, isLoading: false });
    } catch (error) {
      set({ error: error as Error, isLoading: false });
    }
  },

  resetFilters: () => set({ searchTerm: '', levelFilter: 'ALL', selectedAgent: null }),
}));

export const useFilteredAgents = () => {
    return useAgentsPageStore(state => {
        let filtered = state.allAgents;

        const isLevelFilterActive = state.levelFilter !== 'ALL';

        if (isLevelFilterActive) {
            filtered = filtered.filter(agent => agent.level === state.levelFilter);
        }

        if (state.searchTerm) {
            const lowercasedTerm = state.searchTerm.toLowerCase();
            filtered = filtered.filter(agent =>
                agent.name.toLowerCase().includes(lowercasedTerm) ||
                agent.description.toLowerCase().includes(lowercasedTerm)
            );
        }

        const sorted = [...filtered].sort((a, b) => a.name.localeCompare(b.name));

        return {
            filteredAgents: sorted,
            totalCount: state.allAgents.length,
            filteredCount: sorted.length,
            isLoading: state.isLoading,
            error: state.error,
            isLevelFilterActive: isLevelFilterActive,
        };
    });
};
