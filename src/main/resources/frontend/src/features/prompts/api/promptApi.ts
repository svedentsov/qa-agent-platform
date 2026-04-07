/**
 * API клиент для работы с промптами
 */

import { 
    UserPrompt, 
    PromptCategory, 
    UserPromptCreateRequest, 
    UserPromptUpdateRequest,
    PromptCategoryRequest 
} from '../types';

const API_BASE = '/api/v1';

// === Prompts API ===

/**
 * Получить все промпты пользователя
 */
export async function getAllPrompts(categoryId?: string): Promise<UserPrompt[]> {
    const url = categoryId 
        ? `${API_BASE}/prompts?categoryId=${categoryId}`
        : `${API_BASE}/prompts`;
    
    const response = await fetch(url);
    if (!response.ok) {
        throw new Error('Failed to fetch prompts');
    }
    return response.json();
}

/**
 * Получить популярные промпты
 */
export async function getPopularPrompts(): Promise<UserPrompt[]> {
    const response = await fetch(`${API_BASE}/prompts/popular`);
    if (!response.ok) {
        throw new Error('Failed to fetch popular prompts');
    }
    return response.json();
}

/**
 * Поиск промптов по названию
 */
export async function searchPrompts(query: string): Promise<UserPrompt[]> {
    const response = await fetch(`${API_BASE}/prompts/search?query=${encodeURIComponent(query)}`);
    if (!response.ok) {
        throw new Error('Failed to search prompts');
    }
    return response.json();
}

/**
 * Получить промпт по ID
 */
export async function getPromptById(id: string): Promise<UserPrompt> {
    const response = await fetch(`${API_BASE}/prompts/${id}`);
    if (!response.ok) {
        throw new Error('Failed to fetch prompt');
    }
    return response.json();
}

/**
 * Создать новый промпт
 */
export async function createPrompt(request: UserPromptCreateRequest): Promise<UserPrompt> {
    const response = await fetch(`${API_BASE}/prompts`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify(request),
    });
    if (!response.ok) {
        throw new Error('Failed to create prompt');
    }
    return response.json();
}

/**
 * Обновить промпт
 */
export async function updatePrompt(id: string, request: UserPromptUpdateRequest): Promise<UserPrompt> {
    const response = await fetch(`${API_BASE}/prompts/${id}`, {
        method: 'PUT',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify(request),
    });
    if (!response.ok) {
        throw new Error('Failed to update prompt');
    }
    return response.json();
}

/**
 * Удалить промпт
 */
export async function deletePrompt(id: string): Promise<void> {
    const response = await fetch(`${API_BASE}/prompts/${id}`, {
        method: 'DELETE',
    });
    if (!response.ok) {
        throw new Error('Failed to delete prompt');
    }
}

/**
 * Рендерить промпт с переменными
 */
export async function renderPrompt(id: string, variables?: Record<string, unknown>): Promise<string> {
    const response = await fetch(`${API_BASE}/prompts/${id}/render`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify({ variables }),
    });
    if (!response.ok) {
        throw new Error('Failed to render prompt');
    }
    return response.text();
}

/**
 * Увеличить счётчик использования
 */
export async function incrementUsage(id: string): Promise<void> {
    const response = await fetch(`${API_BASE}/prompts/${id}/increment-usage`, {
        method: 'POST',
    });
    if (!response.ok) {
        throw new Error('Failed to increment usage');
    }
}

/**
 * Извлечь переменные из текста
 */
export async function extractVariables(content: string): Promise<string[]> {
    const response = await fetch(`${API_BASE}/prompts/extract-variables`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: content,
    });
    if (!response.ok) {
        throw new Error('Failed to extract variables');
    }
    return response.json();
}

// === Categories API ===

/**
 * Получить все категории
 */
export async function getAllCategories(): Promise<PromptCategory[]> {
    const response = await fetch(`${API_BASE}/prompt-categories`);
    if (!response.ok) {
        throw new Error('Failed to fetch categories');
    }
    return response.json();
}

/**
 * Получить категорию по ID
 */
export async function getCategoryById(id: string): Promise<PromptCategory> {
    const response = await fetch(`${API_BASE}/prompt-categories/${id}`);
    if (!response.ok) {
        throw new Error('Failed to fetch category');
    }
    return response.json();
}

/**
 * Создать категорию
 */
export async function createCategory(request: PromptCategoryRequest): Promise<PromptCategory> {
    const response = await fetch(`${API_BASE}/prompt-categories`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify(request),
    });
    if (!response.ok) {
        throw new Error('Failed to create category');
    }
    return response.json();
}

/**
 * Обновить категорию
 */
export async function updateCategory(id: string, request: PromptCategoryRequest): Promise<PromptCategory> {
    const response = await fetch(`${API_BASE}/prompt-categories/${id}`, {
        method: 'PUT',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify(request),
    });
    if (!response.ok) {
        throw new Error('Failed to update category');
    }
    return response.json();
}

/**
 * Удалить категорию
 */
export async function deleteCategory(id: string): Promise<void> {
    const response = await fetch(`${API_BASE}/prompt-categories/${id}`, {
        method: 'DELETE',
    });
    if (!response.ok) {
        throw new Error('Failed to delete category');
    }
}

export const promptApi = {
    // Prompts
    getAllPrompts,
    getPopularPrompts,
    searchPrompts,
    getPromptById,
    createPrompt,
    updatePrompt,
    deletePrompt,
    renderPrompt,
    incrementUsage,
    extractVariables,
    // Categories
    getAllCategories,
    getCategoryById,
    createCategory,
    updateCategory,
    deleteCategory,
};