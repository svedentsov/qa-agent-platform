import { create } from 'zustand';
import { persist } from 'zustand/middleware';

export interface Tab {
    id: string;
    content: string;
    originalContent: string;
    isDirty: boolean;
}

interface PromptState {
    tabs: Tab[];
    activeTabId: string | null;
    searchTerm: string;
    setSearchTerm: (term: string) => void;
    openTab: (id: string, content: string) => void;
    closeTab: (id: string) => void;
    setActiveTab: (id: string) => void;
    updateActiveTabContent: (content: string) => void;
    markActiveTabSaved: () => void;
}

export const usePromptStore = create<PromptState>()(
    persist(
        (set) => ({
            tabs: [],
            activeTabId: null,
            searchTerm: '',
            setSearchTerm: (term) => set({ searchTerm: term }),
            openTab: (id, content) => set((state) => {
                if (state.tabs.find(t => t.id === id)) return { activeTabId: id };
                const newTab = { id, content, originalContent: content, isDirty: false };
                return { tabs: [...state.tabs, newTab], activeTabId: id };
            }),
            closeTab: (id) => set((state) => {
                const newTabs = state.tabs.filter(t => t.id !== id);
                let nextId = state.activeTabId;
                if (id === state.activeTabId) nextId = newTabs.length > 0 ? newTabs[newTabs.length - 1].id : null;
                return { tabs: newTabs, activeTabId: nextId };
            }),
            setActiveTab: (id) => set({ activeTabId: id }),
            updateActiveTabContent: (newContent) => set((state) => ({
                tabs: state.tabs.map(t => t.id === state.activeTabId ? { ...t, content: newContent, isDirty: newContent !== t.originalContent } : t)
            })),
            markActiveTabSaved: () => set((state) => ({
                tabs: state.tabs.map(t => t.id === state.activeTabId ? { ...t, originalContent: t.content, isDirty: false } : t)
            })),
        }),
        { name: 'prompt-editor-storage' }
    )
);
