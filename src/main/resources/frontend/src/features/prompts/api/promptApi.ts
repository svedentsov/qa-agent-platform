/**
 * API слой для работы с шаблонами промптов
 */
import { api as coreApi } from '../../../api';
import { PromptSummary } from '../../../types';

/**
 * Получить список всех шаблонов
 */
export const getPromptsList = (): Promise<PromptSummary[]> => {
    return coreApi.getPromptsList();
};

/**
 * Получить содержимое шаблона по имени
 */
export const getPromptContent = (name: string): Promise<string> => {
    return coreApi.getPromptContent(name);
};

/**
 * Сохранить шаблон
 */
export const savePrompt = (name: string, content: string): Promise<void> => {
    return coreApi.savePrompt(name, content);
};

/**
 * Сбросить шаблон к исходному состоянию
 */
export const resetPrompt = (name: string): Promise<void> => {
    return coreApi.resetPrompt(name);
};
