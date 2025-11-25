import { create } from 'zustand';
import { persist } from 'zustand/middleware';

interface PromptState {
    selectedPrompt: string | null;
    content: string;
    isDirty: boolean;
    searchTerm: string;

    setSelectedPrompt: (name: string | null) => void;
    setContent: (content: string) => void;
    setIsDirty: (isDirty: boolean) => void;
    setSearchTerm: (term: string) => void;
    resetState: () => void;
}

export const usePromptStore = create<PromptState>()(
    persist(
        (set) => ({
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
        }),
        {
            name: 'prompt-editor-storage', // Уникальное имя ключа в localStorage
            // Сохраняем только выбранный промпт и поисковый запрос.
            // Контент не сохраняем, чтобы при F5 подтянулась актуальная версия с сервера.
            // Флаг isDirty не сохраняем, чтобы не блокировать навигацию после релоада ложными срабатываниями.
            partialize: (state) => ({
                selectedPrompt: state.selectedPrompt,
                searchTerm: state.searchTerm
            }),
        }
    )
);
