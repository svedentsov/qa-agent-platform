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
    previewTabId: string | null;
    searchTerm: string;

    setSearchTerm: (term: string) => void;

    openTab: (id: string, content: string) => void;
    closeTab: (id: string) => void;
    setActiveTab: (id: string) => void;

    // Новое действие для перемещения вкладки
    moveTab: (fromIndex: number, toIndex: number) => void;

    updateActiveTabContent: (content: string) => void;
    markActiveTabSaved: () => void;
    resetActiveTab: () => void;
}

export const usePromptStore = create<PromptState>()(
    persist(
        (set, get) => ({
            tabs: [],
            activeTabId: null,
            previewTabId: null,
            searchTerm: '',

            setSearchTerm: (term) => set({ searchTerm: term }),

            openTab: (id, content) => set((state) => {
                const existingTab = state.tabs.find(t => t.id === id);
                if (existingTab) {
                    return { activeTabId: id };
                }

                let newTabs = [...state.tabs];
                let newPreviewId = id;

                if (state.previewTabId) {
                    const previewTab = newTabs.find(t => t.id === state.previewTabId);
                    if (previewTab && !previewTab.isDirty) {
                        newTabs = newTabs.filter(t => t.id !== state.previewTabId);
                    } else {
                        newPreviewId = id;
                    }
                }

                const newTab: Tab = {
                    id,
                    content,
                    originalContent: content,
                    isDirty: false
                };

                return {
                    tabs: [...newTabs, newTab],
                    activeTabId: id,
                    previewTabId: newPreviewId
                };
            }),

            closeTab: (id) => set((state) => {
                const newTabs = state.tabs.filter(t => t.id !== id);
                let newActiveId = state.activeTabId;
                let newPreviewId = state.previewTabId;

                if (id === state.previewTabId) {
                    newPreviewId = null;
                }

                if (id === state.activeTabId) {
                    if (newTabs.length > 0) {
                        const closedIndex = state.tabs.findIndex(t => t.id === id);
                        const nextTab = newTabs[closedIndex - 1] || newTabs[0];
                        newActiveId = nextTab.id;
                    } else {
                        newActiveId = null;
                    }
                }

                return { tabs: newTabs, activeTabId: newActiveId, previewTabId: newPreviewId };
            }),

            setActiveTab: (id) => set({ activeTabId: id }),

            // Реализация перемещения
            moveTab: (fromIndex, toIndex) => set((state) => {
                if (fromIndex === toIndex) return {};
                const newTabs = [...state.tabs];
                const [movedTab] = newTabs.splice(fromIndex, 1);
                newTabs.splice(toIndex, 0, movedTab);
                return { tabs: newTabs };
            }),

            updateActiveTabContent: (newContent) => set((state) => {
                if (!state.activeTabId) return state;

                let newPreviewId = state.previewTabId;

                const newTabs = state.tabs.map(tab => {
                    if (tab.id === state.activeTabId) {
                        const isDirty = newContent !== tab.originalContent;
                        if (isDirty && state.previewTabId === tab.id) {
                            newPreviewId = null;
                        }
                        return { ...tab, content: newContent, isDirty };
                    }
                    return tab;
                });

                return { tabs: newTabs, previewTabId: newPreviewId };
            }),

            markActiveTabSaved: () => set((state) => {
                if (!state.activeTabId) return state;
                const newTabs = state.tabs.map(tab => {
                    if (tab.id === state.activeTabId) {
                        return { ...tab, originalContent: tab.content, isDirty: false };
                    }
                    return tab;
                });
                return { tabs: newTabs };
            }),

            resetActiveTab: () => set((state) => {
                if (!state.activeTabId) return state;
                const newTabs = state.tabs.map(tab => {
                    if (tab.id === state.activeTabId) {
                        return { ...tab, content: tab.originalContent, isDirty: false };
                    }
                    return tab;
                });
                return { tabs: newTabs };
            }),
        }),
        {
            name: 'prompt-editor-tabs',
            partialize: (state) => ({
                tabs: state.tabs,
                activeTabId: state.activeTabId,
                previewTabId: state.previewTabId,
                searchTerm: state.searchTerm
            }),
        }
    )
);
