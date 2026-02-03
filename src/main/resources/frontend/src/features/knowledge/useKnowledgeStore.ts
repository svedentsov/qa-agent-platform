import { create } from 'zustand';

interface KnowledgeState {
  searchTerm: string;
  setSearchTerm: (term: string) => void;
}

export const useKnowledgeStore = create<KnowledgeState>((set) => ({
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
}));
