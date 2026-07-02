/**
 * Типы для модуля Prompts
 */

export interface PromptSummary {
    name: string;
    content: string;
}

// Тип переменной промпта
export interface PromptVariable {
    name: string;
    description?: string;
    type: 'STRING' | 'NUMBER' | 'BOOLEAN' | 'LIST' | 'JSON';
    required?: boolean;
    defaultValue?: string;
    example?: string;
}

// Промпт пользователя
export interface UserPrompt {
    id: string;
    userId: string;
    name: string;
    description?: string;
    categoryId?: string;
    categoryName?: string;
    content: string;
    variables?: PromptVariable[];
    usageCount: number;
    isSystemTemplate?: boolean;
    createdAt: string;
    updatedAt: string;
}

// Категория промпта
export interface PromptCategory {
    id: string;
    userId?: string;
    name: string;
    description?: string;
    code?: string;
    sortOrder?: number;
    isSystem?: boolean;
    promptCount?: number;
    createdAt: string;
    updatedAt?: string;
}

// Запрос на создание промпта
export interface UserPromptCreateRequest {
    name: string;
    description?: string;
    categoryId?: string;
    content: string;
    variables?: PromptVariable[];
}

// Запрос на обновление промпта
export interface UserPromptUpdateRequest {
    name?: string;
    description?: string;
    categoryId?: string;
    clearCategory?: boolean;
    content?: string;
    variables?: PromptVariable[];
}

// Запрос на создание категории
export interface PromptCategoryRequest {
    name: string;
    description?: string;
    sortOrder?: number;
}

// Сортировка
export type SortBy = 'name' | 'usageCount' | 'updatedAt' | 'category';
export type SortDirection = 'asc' | 'desc';

// Пагинация
export interface Pagination {
    page: number;
    size: number;
}

// Фильтры
export interface PromptFilters {
    categoryId?: string | null;
    searchTerm?: string;
}
