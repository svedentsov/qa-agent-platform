import { create } from 'zustand';

interface IntegrationsState {
  searchTerm: string;
  setSearchTerm: (term: string) => void;
}

export const useIntegrationsStore = create<IntegrationsState>((set) => ({
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
}));
