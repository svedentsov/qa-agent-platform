/**
 * API слой для работы с базой знаний
 */
import { api as coreApi } from '../../../api';
import { KnowledgePage, FileDto, Page } from '../../../types';

/**
 * Получить список страниц базы знаний
 */
export const getKnowledgePages = (): Promise<KnowledgePage[]> => {
    return coreApi.getKnowledgePages();
};

/**
 * Получить список файлов
 */
export const getFiles = (params: {
    page: number;
    size: number;
    sort: string;
    direction: 'ASC' | 'DESC';
    query: string;
}): Promise<Page<FileDto>> => {
    return coreApi.getFiles(params);
};

/**
 * Получить содержимое файла
 */
export const getFileContent = (fileId: string): Promise<string> => {
    return coreApi.getFileContent(fileId);
};

/**
 * Сохранить страницу базы знаний
 */
export const saveKnowledgePage = (data: KnowledgePage): Promise<void> => {
    return coreApi.saveKnowledgePage(data);
};

/**
 * Обновить содержимое файла
 */
export const updateFileContent = (fileId: string, content: string): Promise<void> => {
    return coreApi.updateFileContent(fileId, content);
};

/**
 * Удалить страницу базы знаний
 */
export const deleteKnowledgePage = (id: string): Promise<void> => {
    return coreApi.deleteKnowledgePage(id);
};

/**
 * Удалить файлы
 */
export const deleteFiles = (fileIds: string[]): Promise<void> => {
    return coreApi.deleteFiles(fileIds);
};

/**
 * Переиндексировать страницы базы знаний
 */
export const reindexKnowledgePages = (ids: string[]): Promise<void> => {
    return coreApi.reindexKnowledgePages(ids);
};

/**
 * Переиндексировать файл
 */
export const reindexFile = (fileId: string): Promise<void> => {
    return coreApi.reindexFile(fileId);
};

/**
 * Загрузить файлы
 */
export const uploadFiles = (files: File[]): Promise<{ taskId: string; message: string }> => {
    return coreApi.uploadFiles(files);
};

/**
 * Отменить загрузку файлов
 */
export const cancelFileUpload = (taskId: string): Promise<void> => {
    return coreApi.cancelFileUpload(taskId);
};

/**
 * Получить статус загрузки файлов
 */
export function getFileUploadStatus(taskId: string): AsyncGenerator<{ type: string; data?: any; message?: string }> {
    return coreApi.getFileUploadStatus(taskId);
}
