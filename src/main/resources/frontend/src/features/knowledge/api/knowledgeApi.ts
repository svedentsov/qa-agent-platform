/**
 * API слой для работы с базой знаний
 */
import { api as coreApi } from '../../../api';
import type {
    CreatePageTreeNodeRequest,
    KnowledgePage,
    KnowledgePageTreeNode,
    MovePageTreeNodeRequest,
    UpdateKnowledgePageTitleRequest,
    UpdateKnowledgePageSpaceRequest,
} from '../types/knowledgeApiTypes';
import type {
    FileDto,
    UpdateFileMimeTypeRequest,
    UpdateFileSpaceRequest,
} from '../types/fileApiTypes';
import type { Page } from '../../../types';

/**
 * Получить список страниц базы знаний
 */
export const getKnowledgePages = (): Promise<KnowledgePage[]> => {
    return coreApi.getKnowledgePages();
};

export const getKnowledgePageById = (id: string): Promise<KnowledgePage> => {
    return coreApi.getKnowledgePageById(id);
};

export const getKnowledgePageTree = (spaceId?: string | null): Promise<KnowledgePageTreeNode[]> => {
    return coreApi.getKnowledgePageTree(spaceId);
};

export const createKnowledgePageTreeNode = (data: CreatePageTreeNodeRequest): Promise<KnowledgePageTreeNode> => {
    return coreApi.createKnowledgePageTreeNode(data);
};

export const moveKnowledgePageTreeNode = (id: string, data: MovePageTreeNodeRequest): Promise<void> => {
    return coreApi.moveKnowledgePageTreeNode(id, data);
};

export const reorderKnowledgePageTree = (nodeIds: string[]): Promise<void> => {
    return coreApi.reorderKnowledgePageTree(nodeIds);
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
export const saveKnowledgePage = (data: KnowledgePage): Promise<KnowledgePage> => {
    return coreApi.saveKnowledgePage(data);
};

export const updateKnowledgePageTitle = (id: string, data: UpdateKnowledgePageTitleRequest): Promise<KnowledgePage> => {
    return coreApi.updateKnowledgePageTitle(id, data);
};

export const updateKnowledgePageSpace = (id: string, data: UpdateKnowledgePageSpaceRequest): Promise<KnowledgePage> => {
    return coreApi.updateKnowledgePageSpace(id, data);
};

/**
 * Обновить содержимое файла
 */
export const updateFileContent = (fileId: string, content: string): Promise<void> => {
    return coreApi.updateFileContent(fileId, content).then(() => undefined);
};

export const updateFileSpace = (fileId: string, data: UpdateFileSpaceRequest): Promise<FileDto> => {
    return coreApi.updateFileSpace(fileId, data);
};

export const updateFileMimeType = (fileId: string, data: UpdateFileMimeTypeRequest): Promise<FileDto> => {
    return coreApi.updateFileMimeType(fileId, data);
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
    return coreApi.reindexKnowledgePages(ids).then(() => undefined);
};

/**
 * Переиндексировать файл
 */
export const reindexFile = (fileId: string): Promise<void> => {
    return coreApi.reindexFile(fileId);
};

