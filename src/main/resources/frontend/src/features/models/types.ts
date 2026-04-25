/**
 * Типы для Models feature
 */
import { OllamaModel } from '../../types';

/**
 * Модель с ролями
 */
export interface ModelWithRoles extends OllamaModel {
    activeRoles: string[];
    isPulling?: boolean;
    pullProgress?: PullProgress;
}

export interface PullProgress {
    modelName: string;
    statusText: string;
    percent: number | null;
    speed: string | null;
    speedBytesPerSecond?: number | null;
    speedSampleStartedAt?: number;
    speedSampleDownloadedBytes?: number | null;
    downloadedBytes: number | null;
    totalBytes: number | null;
    rawText: string;
    updatedAt: number;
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
    pullProgress: PullProgress | null;
    searchTerm: string;
    activePullTaskId: string | null;
}

/**
 * Действия Models
 */
export interface ModelsActions {
    setModels: (models: OllamaModel[]) => void;
    setPullState: (isPulling: boolean, progress: PullProgress | null) => void;
    setSearchTerm: (term: string) => void;
    setActivePullTaskId: (taskId: string | null) => void;
}
