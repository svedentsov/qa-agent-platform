import { create } from 'zustand';

interface TestCasesState {
  searchTerm: string;
  setSearchTerm: (term: string) => void;
}

export const useTestCasesStore = create<TestCasesState>((set) => ({
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
}));
