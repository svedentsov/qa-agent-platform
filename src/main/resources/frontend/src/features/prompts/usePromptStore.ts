import { create } from 'zustand';
import { persist } from 'zustand/middleware';

export interface Tab {
    id: string;
    content: string;
    originalContent: string;
    isDirty: boolean;
    isPreview: boolean;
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
                const existingTab = state.tabs.find(t => t.id === id);
                if (existingTab) return { activeTabId: id };
                
                // Закрываем предыдущую preview вкладку
                const pinnedTabs = state.tabs.filter(t => !t.isPreview);
                const newTab: Tab = { id, content, originalContent: content, isDirty: false, isPreview: true };
                return { tabs: [...pinnedTabs, newTab], activeTabId: id };
            }),
            closeTab: (id) => set((state) => {
                const closedTab = state.tabs.find(t => t.id === id);
                const newTabs = state.tabs.filter(t => t.id !== id);
                let nextId = state.activeTabId;
                if (id === state.activeTabId) {
                    // Если закрыли preview вкладку, ищем последнюю закреплённую
                    if (closedTab?.isPreview) {
                        const pinnedTabs = newTabs.filter(t => !t.isPreview);
                        nextId = pinnedTabs.length > 0 ? pinnedTabs[pinnedTabs.length - 1].id : null;
                    } else {
                        nextId = newTabs.length > 0 ? newTabs[newTabs.length - 1].id : null;
                    }
                }
                return { tabs: newTabs, activeTabId: nextId };
            }),
            setActiveTab: (id) => set({ activeTabId: id }),
            updateActiveTabContent: (newContent) => set((state) => ({
                tabs: state.tabs.map(t => t.id === state.activeTabId ? { ...t, content: newContent, isDirty: newContent !== t.originalContent, isPreview: false } : t)
            })),
            markActiveTabSaved: () => set((state) => ({
                tabs: state.tabs.map(t => t.id === state.activeTabId ? { ...t, originalContent: t.content, isDirty: false } : t)
            })),
        }),
        { 
            name: 'prompt-editor-storage',
            partialize: (state) => ({
                tabs: state.tabs.filter(t => !t.isPreview),
                activeTabId: state.activeTabId,
                searchTerm: state.searchTerm,
            }),
        }
    )
);
