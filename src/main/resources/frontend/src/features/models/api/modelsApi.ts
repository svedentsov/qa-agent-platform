/**
 * API слой для работы с моделями
 */
import { api as coreApi } from '../../../api';
import type { UniversalStreamResponse } from '../../../types';
import type { SystemSettingsMap } from '../../settings/settingsApiTypes';
import type { OllamaModel } from '../types';

/**
 * Получить список моделей
 */
export const getModels = (): Promise<OllamaModel[]> => {
    return coreApi.getModels();
};

/**
 * Получить системные настройки
 */
export const getSystemSettings = (): Promise<SystemSettingsMap> => {
    return coreApi.getSystemSettings();
};

/**
 * Удалить модель
 */
export const deleteModel = (modelName: string): Promise<void> => {
    return coreApi.deleteModel(modelName);
};

/**
 * Запустить загрузку модели
 */
export const pullModel = (modelName: string): Promise<{ taskId: string }> => {
    return coreApi.pullModel(modelName);
};

/**
 * Отменить загрузку модели
 */
export const cancelPullTask = (taskId: string): Promise<void> => {
    return coreApi.cancelPullTask(taskId);
};

/**
 * Подписаться на прогресс задачи
 */
export function trackTaskStream(taskId: string): AsyncGenerator<UniversalStreamResponse> {
    return coreApi.trackTaskStream(taskId);
}
