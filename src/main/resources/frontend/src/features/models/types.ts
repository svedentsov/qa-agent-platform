/**
 * Типы для Models feature
 */
import { OllamaModel } from '../../types';

/**
 * Модель с ролями
 */
export interface ModelWithRoles extends OllamaModel {
    activeRoles: string[];
}

/**
 * Поля для сортировки
 */
export type SortField = 'name' | 'size' | 'modified_at';

/**
 * Состояние Models
 */
export interface ModelsState {
    models: OllamaModel[];
    isPulling: boolean;
    pullProgress: string | null;
    searchTerm: string;
    activePullTaskId: string | null;
}

/**
 * Действия Models
 */
export interface ModelsActions {
    setModels: (models: OllamaModel[]) => void;
    setPullState: (isPulling: boolean, progress: string | null) => void;
    setSearchTerm: (term: string) => void;
    setActivePullTaskId: (taskId: string | null) => void;
}
