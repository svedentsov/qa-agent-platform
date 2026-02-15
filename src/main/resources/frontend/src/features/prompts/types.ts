/**
 * Типы для Prompt Editor feature
 */

/**
 * Интерфейс вкладки редактора шаблонов
 */
export interface Tab {
    id: string;
    content: string;
    originalContent: string;
    isDirty: boolean;
    isPreview: boolean;
}

/**
 * Состояние Prompt редактора
 */
export interface PromptState {
    tabs: Tab[];
    activeTabId: string | null;
    searchTerm: string;
}

/**
 * Действия Prompt редактора
 */
export interface PromptActions {
    setSearchTerm: (term: string) => void;
    openTab: (id: string, content: string) => void;
    closeTab: (id: string) => void;
    setActiveTab: (id: string) => void;
    updateActiveTabContent: (content: string) => void;
    markActiveTabSaved: () => void;
}
