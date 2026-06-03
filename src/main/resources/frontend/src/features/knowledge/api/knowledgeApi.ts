/**
 * API слой для работы с базой знаний
 */
import { api as coreApi } from '../../../api';
import {
    CreatePageTreeNodeRequest,
    FileDto,
    KnowledgeDecompositionRun,
    KnowledgePage,
    KnowledgePageTreeNode,
    MovePageTreeNodeRequest,
    Page,
    StartKnowledgeDecompositionRunRequest,
    UpdateKnowledgePageTitleRequest,
} from '../../../types';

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

/**
 * Обновить содержимое файла
 */
export const updateFileContent = (fileId: string, content: string): Promise<void> => {
    return coreApi.updateFileContent(fileId, content).then(() => undefined);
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

export const startFileDecompositionRun = (
    fileId: string,
    request?: StartKnowledgeDecompositionRunRequest,
): Promise<KnowledgeDecompositionRun> => {
    return coreApi.startFileDecompositionRun(fileId, request);
};

export const startPageDecompositionRun = (
    pageId: string,
    request?: StartKnowledgeDecompositionRunRequest,
): Promise<KnowledgeDecompositionRun> => {
    return coreApi.startPageDecompositionRun(pageId, request);
};

export const getKnowledgeDecompositionRun = (runId: string): Promise<KnowledgeDecompositionRun> => {
    return coreApi.getKnowledgeDecompositionRun(runId);
};

export const getLatestFileDecompositionRun = (fileId: string): Promise<KnowledgeDecompositionRun> => {
    return coreApi.getLatestFileDecompositionRun(fileId);
};

export const getLatestPageDecompositionRun = (pageId: string): Promise<KnowledgeDecompositionRun> => {
    return coreApi.getLatestPageDecompositionRun(pageId);
};
