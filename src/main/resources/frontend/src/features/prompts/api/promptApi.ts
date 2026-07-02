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
import { buildIdentityHeaders } from '../../../api';

const API_BASE = '/api/v1';

function mergeHeaders(endpoint: string, headers?: HeadersInit): Headers {
    const merged = new Headers(headers);
    Object.entries(buildIdentityHeaders(endpoint)).forEach(([key, value]) => {
        merged.set(key, value);
    });
    return merged;
}

function apiFetch(endpoint: string, options?: RequestInit): Promise<Response> {
    const { headers, ...rest } = options ?? {};
    return fetch(`${API_BASE}${endpoint}`, {
        ...rest,
        headers: mergeHeaders(endpoint, headers),
    });
}

// === Prompts API ===

/**
 * Получить все промпты пользователя
 */
export async function getAllPrompts(categoryId?: string): Promise<UserPrompt[]> {
    const endpoint = categoryId
        ? `/prompts?categoryId=${categoryId}`
        : '/prompts';
    
    const response = await apiFetch(endpoint);
    if (!response.ok) {
        throw new Error('Не удалось загрузить промпты');
    }
    return response.json();
}

/**
 * Получить популярные промпты
 */
export async function getPopularPrompts(): Promise<UserPrompt[]> {
    const response = await apiFetch('/prompts/popular');
    if (!response.ok) {
        throw new Error('Не удалось загрузить популярные промпты');
    }
    return response.json();
}

/**
 * Поиск промптов по названию
 */
export async function searchPrompts(query: string): Promise<UserPrompt[]> {
    const response = await apiFetch(`/prompts/search?query=${encodeURIComponent(query)}`);
    if (!response.ok) {
        throw new Error('Не удалось выполнить поиск промптов');
    }
    return response.json();
}

/**
 * Получить промпт по ID
 */
export async function getPromptById(id: string): Promise<UserPrompt> {
    const response = await apiFetch(`/prompts/${id}`);
    if (!response.ok) {
        throw new Error('Не удалось загрузить промпт');
    }
    return response.json();
}

/**
 * Создать новый промпт
 */
export async function createPrompt(request: UserPromptCreateRequest): Promise<UserPrompt> {
    const response = await apiFetch('/prompts', {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify(request),
    });
    if (!response.ok) {
        throw new Error('Не удалось создать промпт');
    }
    return response.json();
}

/**
 * Обновить промпт
 */
export async function updatePrompt(id: string, request: UserPromptUpdateRequest): Promise<UserPrompt> {
    const response = await apiFetch(`/prompts/${id}`, {
        method: 'PUT',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify(request),
    });
    if (!response.ok) {
        throw new Error('Не удалось обновить промпт');
    }
    return response.json();
}

/**
 * Удалить промпт
 */
export async function deletePrompt(id: string): Promise<void> {
    const response = await apiFetch(`/prompts/${id}`, {
        method: 'DELETE',
    });
    if (!response.ok) {
        throw new Error('Не удалось удалить промпт');
    }
}

/**
 * Рендерить промпт с переменными
 */
export async function renderPrompt(id: string, variables?: Record<string, unknown>): Promise<string> {
    const response = await apiFetch(`/prompts/${id}/render`, {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify({ variables }),
    });
    if (!response.ok) {
        throw new Error('Не удалось отрендерить промпт');
    }
    return response.text();
}

/**
 * Увеличить счётчик использования
 */
export async function incrementUsage(id: string): Promise<void> {
    const response = await apiFetch(`/prompts/${id}/increment-usage`, {
        method: 'POST',
    });
    if (!response.ok) {
        throw new Error('Не удалось обновить счетчик использования');
    }
}

/**
 * Извлечь переменные из текста
 */
export async function extractVariables(content: string): Promise<string[]> {
    const response = await apiFetch('/prompts/extract-variables', {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: content,
    });
    if (!response.ok) {
        throw new Error('Не удалось извлечь переменные');
    }
    return response.json();
}

// === Categories API ===

/**
 * Получить все категории
 */
export async function getAllCategories(): Promise<PromptCategory[]> {
    const response = await apiFetch('/prompt-categories');
    if (!response.ok) {
        throw new Error('Не удалось загрузить категории');
    }
    return response.json();
}

/**
 * Получить категорию по ID
 */
export async function getCategoryById(id: string): Promise<PromptCategory> {
    const response = await apiFetch(`/prompt-categories/${id}`);
    if (!response.ok) {
        throw new Error('Не удалось загрузить категорию');
    }
    return response.json();
}

/**
 * Создать категорию
 */
export async function createCategory(request: PromptCategoryRequest): Promise<PromptCategory> {
    const response = await apiFetch('/prompt-categories', {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify(request),
    });
    if (!response.ok) {
        throw new Error('Не удалось создать категорию');
    }
    return response.json();
}

/**
 * Обновить категорию
 */
export async function updateCategory(id: string, request: PromptCategoryRequest): Promise<PromptCategory> {
    const response = await apiFetch(`/prompt-categories/${id}`, {
        method: 'PUT',
        headers: {
            'Content-Type': 'application/json',
        },
        body: JSON.stringify(request),
    });
    if (!response.ok) {
        throw new Error('Не удалось обновить категорию');
    }
    return response.json();
}

/**
 * Удалить категорию
 */
export async function deleteCategory(id: string): Promise<void> {
    const response = await apiFetch(`/prompt-categories/${id}`, {
        method: 'DELETE',
    });
    if (!response.ok) {
        throw new Error('Не удалось удалить категорию');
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
