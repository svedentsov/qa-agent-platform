import { create } from 'zustand';
import type { AgentCategory, AgentDefinition, AgentLevel, AgentStats, CategoryInfo } from './types';
import { api } from '../../api';

interface AgentsPageState {
  searchTerm: string;
  levelFilter: AgentLevel | 'ALL';
  categoryFilter: AgentCategory | 'ALL';
  allAgents: AgentDefinition[];
  categories: CategoryInfo[];
  stats: AgentStats | null;
  isLoading: boolean;
  error: Error | null;
  selectedAgent: AgentDefinition | null;

  setSearchTerm: (term: string) => void;
  setLevelFilter: (level: AgentLevel | 'ALL') => void;
  setCategoryFilter: (category: AgentCategory | 'ALL') => void;
  selectAgent: (agent: AgentDefinition | null) => void;
  fetchAgents: () => Promise<void>;
  fetchCategories: () => Promise<void>;
  fetchStats: () => Promise<void>;
  resetFilters: () => void;
}

export const useAgentsPageStore = create<AgentsPageState>((set, get) => ({
  searchTerm: '',
  levelFilter: 'ALL',
  categoryFilter: 'ALL',
  allAgents: [],
  categories: [],
  stats: null,
  isLoading: false,
  error: null,
  selectedAgent: null,

  setSearchTerm: (term) => set({ searchTerm: term }),
  setLevelFilter: (level) => set({ levelFilter: level }),
  setCategoryFilter: (category) => set({ categoryFilter: category }),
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

  fetchCategories: async () => {
    if (get().categories.length > 0) return;
    
    try {
      const categories = await api.getAgentCategories();
      set({ categories });
    } catch (error) {
      console.error('Не удалось загрузить категории:', error);
    }
  },

  fetchStats: async () => {
    if (get().stats) return;
    
    try {
      const stats = await api.getAgentStats();
      set({ stats });
    } catch (error) {
      console.error('Не удалось загрузить статистику:', error);
    }
  },

  resetFilters: () => set({ searchTerm: '', levelFilter: 'ALL', categoryFilter: 'ALL', selectedAgent: null }),
}));

export const useFilteredAgents = () => {
    return useAgentsPageStore(state => {
        let filtered = state.allAgents;

        const isLevelFilterActive = state.levelFilter !== 'ALL';
        const isCategoryFilterActive = state.categoryFilter !== 'ALL';

        if (isLevelFilterActive) {
            filtered = filtered.filter(agent => agent.level === state.levelFilter);
        }

        if (isCategoryFilterActive) {
            filtered = filtered.filter(agent => agent.category === state.categoryFilter);
        }

        if (state.searchTerm) {
            const lowercasedTerm = state.searchTerm.toLowerCase();
            filtered = filtered.filter(agent =>
                agent.name.toLowerCase().includes(lowercasedTerm) ||
                agent.description.toLowerCase().includes(lowercasedTerm) ||
                (agent.tags && agent.tags.some(tag => tag.toLowerCase().includes(lowercasedTerm)))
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
            isCategoryFilterActive: isCategoryFilterActive,
            isAnyFilterActive: isLevelFilterActive || isCategoryFilterActive || !!state.searchTerm,
        };
    });
};
