import { create } from 'zustand';

// Тип поля сортировки (синхронизирован с SortField в TestCasesTable/types.ts)
export type SortField = 'title' | 'steps' | 'type' | 'priority' | 'status' | 'progress' | 'tokens' | 'generationDuration' | 'createdAt' | 'updatedAt' | 'createdBy';

interface PendingNavigation {
  path: string;
  resolve: (shouldNavigate: boolean) => void;
}

interface GenerationState {
  isGenerating: boolean;
  sourceId: string | null;
  sourceTitle: string | null;
  startedAt: number | null;
}

interface TestCasesState {
  searchTerm: string;
  setSearchTerm: (term: string) => void;
  projectSearchTerm: string;
  setProjectSearchTerm: (term: string) => void;
  selectedProjectId: string | null;
  setSelectedProjectId: (id: string | null) => void;
  // Timestamp последнего выбора проекта (для триггера ре-рендера при выборе того же проекта)
  projectSelectTimestamp: number;
  // Состояние для отслеживания несохраненных изменений в форме тест-кейса
  isTestCaseFormDirty: boolean;
  setTestCaseFormDirty: (isDirty: boolean) => void;
  // Ожидающая навигация (для подтверждения при несохраненных изменениях)
  pendingNavigation: PendingNavigation | null;
  setPendingNavigation: (navigation: PendingNavigation | null) => void;
  // Глобальное состояние сортировки для навигации между тест-кейсами
  sortField: SortField;
  sortDesc: boolean;
  setSortSettings: (field: SortField, desc: boolean) => void;
  // Упорядоченный список ID тест-кейсов (для навигации)
  sortedTestCaseIds: string[];
  setSortedTestCaseIds: (ids: string[]) => void;
  // Состояние генерации тест-кейсов
  generation: GenerationState;
  startGeneration: (sourceId: string, sourceTitle: string | null) => void;
  stopGeneration: () => void;
}

export const useTestCasesStore = create<TestCasesState>((set) => ({
  searchTerm: '',
  setSearchTerm: (term) => set({ searchTerm: term }),
  projectSearchTerm: '',
  setProjectSearchTerm: (term) => set({ projectSearchTerm: term }),
  selectedProjectId: null,
  setSelectedProjectId: (id) => set({ 
    selectedProjectId: id,
    projectSelectTimestamp: Date.now() // Обновляем timestamp при каждом выборе
  }),
  projectSelectTimestamp: 0,
  isTestCaseFormDirty: false,
  setTestCaseFormDirty: (isDirty) => set({ isTestCaseFormDirty: isDirty }),
  pendingNavigation: null,
  setPendingNavigation: (navigation) => set({ pendingNavigation: navigation }),
  // Сортировка по умолчанию
  sortField: 'title',
  sortDesc: false,
  setSortSettings: (field, desc) => set({ sortField: field, sortDesc: desc }),
  sortedTestCaseIds: [],
  setSortedTestCaseIds: (ids) => set({ sortedTestCaseIds: ids }),
  // Состояние генерации
  generation: {
    isGenerating: false,
    sourceId: null,
    sourceTitle: null,
    startedAt: null,
  },
  startGeneration: (sourceId, sourceTitle) => set({
    generation: {
      isGenerating: true,
      sourceId,
      sourceTitle,
      startedAt: Date.now(),
    },
  }),
  stopGeneration: () => set({
    generation: {
      isGenerating: false,
      sourceId: null,
      sourceTitle: null,
      startedAt: null,
    },
  }),
}));
