import { create } from 'zustand';

interface PendingNavigation {
  path: string;
  resolve: (shouldNavigate: boolean) => void;
}

interface TestCasesState {
  searchTerm: string;
  setSearchTerm: (term: string) => void;
  selectedProjectId: string | null;
  setSelectedProjectId: (id: string | null) => void;
  // Состояние для отслеживания несохраненных изменений в форме тест-кейса
  isTestCaseFormDirty: boolean;
  setTestCaseFormDirty: (isDirty: boolean) => void;
  // Ожидающая навигация (для подтверждения при несохраненных изменениях)
  pendingNavigation: PendingNavigation | null;
  setPendingNavigation: (navigation: PendingNavigation | null) => void;
}

export const useTestCasesStore = create<TestCasesState>((set) => ({
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
  selectedProjectId: null,
  setSelectedProjectId: (id) => set({ selectedProjectId: id }),
  isTestCaseFormDirty: false,
  setTestCaseFormDirty: (isDirty) => set({ isTestCaseFormDirty: isDirty }),
  pendingNavigation: null,
  setPendingNavigation: (navigation) => set({ pendingNavigation: navigation }),
}));
