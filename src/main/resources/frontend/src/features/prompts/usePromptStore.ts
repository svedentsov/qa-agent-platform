import { create } from 'zustand';

interface PromptState {
    selectedPrompt: string | null;
    content: string;
    isDirty: boolean;
    searchTerm: string; // Добавлено поле поиска

    setSelectedPrompt: (name: string | null) => void;
    setContent: (content: string) => void;
    setIsDirty: (isDirty: boolean) => void;
    setSearchTerm: (term: string) => void; // Добавлен экшен
    resetState: () => void;
}

export const usePromptStore = create<PromptState>((set) => ({
    selectedPrompt: null,
    content: '',
    isDirty: false,
    searchTerm: '',

    setSelectedPrompt: (name) => set({ selectedPrompt: name, isDirty: false }),
    setContent: (content) => set({ content }),
    setIsDirty: (isDirty) => set({ isDirty }),
    setSearchTerm: (term) => set({ searchTerm: term }),

    resetState: () => set({
        selectedPrompt: null,
        content: '',
        isDirty: false,
        searchTerm: ''
    }),
}));
