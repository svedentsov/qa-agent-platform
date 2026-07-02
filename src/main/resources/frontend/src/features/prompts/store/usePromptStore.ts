/**
 * Zustand store для управления состоянием промптов
 */

import { create } from 'zustand';
import { UserPrompt, PromptCategory, SortBy, SortDirection, PromptFilters, PromptCategoryRequest } from '../types';
import * as promptApi from '../api/promptApi';

interface PromptState {
    // Data
    prompts: UserPrompt[];
    categories: PromptCategory[];
    selectedPrompt: UserPrompt | null;
    
    // Selection
    selectedIds: Set<string>;
    
    // Filters & Sorting
    filters: PromptFilters;
    sortBy: SortBy;
    sortDirection: SortDirection;
    
    // UI State
    isLoading: boolean;
    isModalOpen: boolean;
    modalMode: 'create' | 'edit';
    error: string | null;
    
    // Detail Panel
    detailedPrompt: UserPrompt | null;
    sortedPrompts: UserPrompt[];
    
    // Actions - Data
    fetchPrompts: () => Promise<void>;
    fetchCategories: () => Promise<void>;
    createPrompt: (name: string, content: string, categoryId?: string, description?: string) => Promise<UserPrompt>;
    updatePrompt: (id: string, updates: Partial<UserPrompt> & { clearCategory?: boolean }) => Promise<void>;
    deletePrompt: (id: string) => Promise<void>;
    deleteSelected: () => Promise<void>;
    createCategory: (request: PromptCategoryRequest) => Promise<PromptCategory>;
    updateCategory: (id: string, request: PromptCategoryRequest) => Promise<PromptCategory>;
    deleteCategory: (id: string) => Promise<void>;
    
    // Actions - Selection
    toggleSelect: (id: string) => void;
    setSelectedIds: (ids: Set<string>) => void;
    toggleSelectAll: () => void;
    clearSelection: () => void;
    
    // Actions - Filters
    setFilter: (filter: Partial<PromptFilters>) => void;
    setSort: (sortBy: SortBy, direction?: SortDirection) => void;
    
    // Actions - UI
    openModal: (mode: 'create' | 'edit', prompt?: UserPrompt) => void;
    closeModal: () => void;
    setError: (error: string | null) => void;
    
    // Actions - Detail Panel
    setDetailedPrompt: (prompt: UserPrompt | null) => void;
    setSortedPrompts: (prompts: UserPrompt[]) => void;
    navigatePrev: () => void;
    navigateNext: () => void;
}

export const usePromptStore = create<PromptState>((set, get) => ({
    // Initial state
    prompts: [],
    categories: [],
    selectedPrompt: null,
    selectedIds: new Set<string>(),
    filters: {},
    sortBy: 'name',
    sortDirection: 'asc',
    isLoading: false,
    isModalOpen: false,
    modalMode: 'create',
    error: null,
    detailedPrompt: null,
    sortedPrompts: [],
    
    // Actions - Data
    fetchPrompts: async () => {
        set({ isLoading: true, error: null });
        try {
            // Всегда получаем ВСЕ промпты для правильного подсчёта в sidebar
            const prompts = await promptApi.getAllPrompts();
            set({ prompts, isLoading: false });
        } catch (error) {
            set({ error: (error as Error).message, isLoading: false });
        }
    },
    
    fetchCategories: async () => {
        try {
            const categories = await promptApi.getAllCategories();
            set({ categories, error: null });
        } catch (error) {
            console.error('Не удалось загрузить категории:', error);
            set({ error: (error as Error).message });
        }
    },
    
    createPrompt: async (name, content, categoryId, description) => {
        const prompt = await promptApi.createPrompt({
            name,
            content,
            categoryId,
            description,
        });
        await get().fetchPrompts();
        return prompt;
    },
    
    updatePrompt: async (id, updates) => {
        await promptApi.updatePrompt(id, {
            name: updates.name,
            description: updates.description,
            categoryId: updates.categoryId,
            clearCategory: updates.clearCategory,
            content: updates.content,
            variables: updates.variables,
        });
        await get().fetchPrompts();
    },
    
    deletePrompt: async (id) => {
        await promptApi.deletePrompt(id);
        const { selectedIds } = get();
        const newSelectedIds = new Set(selectedIds);
        newSelectedIds.delete(id);
        set({ selectedIds: newSelectedIds });
        await get().fetchPrompts();
    },
    
    deleteSelected: async () => {
        const { selectedIds } = get();
        await Promise.all(Array.from(selectedIds).map(id => promptApi.deletePrompt(id)));
        set({ selectedIds: new Set<string>() });
        await get().fetchPrompts();
    },

    createCategory: async (request) => {
        const category = await promptApi.createCategory(request);
        await get().fetchCategories();
        return category;
    },

    updateCategory: async (id, request) => {
        const category = await promptApi.updateCategory(id, request);
        await get().fetchCategories();
        return category;
    },

    deleteCategory: async (id) => {
        await promptApi.deleteCategory(id);
        const { filters } = get();
        if (filters.categoryId === id) {
            set(state => ({ filters: { ...state.filters, categoryId: 'ALL' } }));
        }
        await Promise.all([get().fetchCategories(), get().fetchPrompts()]);
    },
    
    // Actions - Selection
    toggleSelect: (id) => {
        const { selectedIds } = get();
        const newSelectedIds = new Set(selectedIds);
        if (newSelectedIds.has(id)) {
            newSelectedIds.delete(id);
        } else {
            newSelectedIds.add(id);
        }
        set({ selectedIds: newSelectedIds });
    },

    setSelectedIds: (ids) => {
        set({ selectedIds: new Set(ids) });
    },
    
    toggleSelectAll: () => {
        const { prompts, selectedIds } = get();
        if (selectedIds.size === prompts.length) {
            set({ selectedIds: new Set<string>() });
        } else {
            set({ selectedIds: new Set(prompts.map(p => p.id)) });
        }
    },
    
    clearSelection: () => {
        set({ selectedIds: new Set<string>() });
    },
    
    // Actions - Filters
    setFilter: (filter) => {
        set(state => ({ 
            filters: { ...state.filters, ...filter },
            selectedIds: new Set<string>(),
        }));
    },
    
    setSort: (sortBy, direction) => {
        set(state => ({
            sortBy,
            sortDirection: direction ?? (state.sortBy === sortBy && state.sortDirection === 'asc' ? 'desc' : 'asc'),
        }));
    },
    
    // Actions - UI
    openModal: (mode, prompt) => {
        set({ isModalOpen: true, modalMode: mode, selectedPrompt: prompt || null });
    },
    
    closeModal: () => {
        set({ isModalOpen: false, selectedPrompt: null });
    },
    
    setError: (error) => {
        set({ error });
    },
    
    // Actions - Detail Panel
    setDetailedPrompt: (prompt) => {
        set({ detailedPrompt: prompt });
    },
    
    setSortedPrompts: (prompts) => {
        set({ sortedPrompts: prompts });
    },
    
    navigatePrev: () => {
        const { detailedPrompt, sortedPrompts } = get();
        if (!detailedPrompt || sortedPrompts.length === 0) return;
        
        const currentIndex = sortedPrompts.findIndex(p => p.id === detailedPrompt.id);
        if (currentIndex > 0) {
            set({ detailedPrompt: sortedPrompts[currentIndex - 1] });
        }
    },
    
    navigateNext: () => {
        const { detailedPrompt, sortedPrompts } = get();
        if (!detailedPrompt || sortedPrompts.length === 0) return;
        
        const currentIndex = sortedPrompts.findIndex(p => p.id === detailedPrompt.id);
        if (currentIndex < sortedPrompts.length - 1) {
            set({ detailedPrompt: sortedPrompts[currentIndex + 1] });
        }
    },
}));
