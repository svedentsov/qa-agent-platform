import type {
    CreatePageTreeNodeRequest,
    KnowledgePage,
    KnowledgePageTreeNode,
    MovePageTreeNodeRequest,
    UpdateKnowledgePageSpaceRequest,
    UpdateKnowledgePageTitleRequest,
} from '../types/knowledgeApiTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface KnowledgeApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    handleApi: HandleApi;
}

export const createKnowledgeApi = ({apiClient, apiClientVoid, handleApi}: KnowledgeApiDependencies) => ({
    getKnowledgePages: () => handleApi(() => apiClient<KnowledgePage[]>('/knowledge-base')),
    getKnowledgePageById: (id: string) => handleApi(() => apiClient<KnowledgePage>(`/knowledge-base/${id}`)),
    saveKnowledgePage: (data: KnowledgePage) => handleApi(() => apiClient<KnowledgePage>('/knowledge-base', {
        method: 'POST',
        body: JSON.stringify(data)
    })),
    updateKnowledgePage: (id: string, data: KnowledgePage) => handleApi(() => apiClient<KnowledgePage>(`/knowledge-base/${id}`, {
        method: 'PUT',
        body: JSON.stringify(data)
    })),
    updateKnowledgePageTitle: (id: string, data: UpdateKnowledgePageTitleRequest) => handleApi(() => apiClient<KnowledgePage>(`/knowledge-base/${id}/title`, {
        method: 'PATCH',
        body: JSON.stringify(data)
    })),
    updateKnowledgePageSpace: (id: string, data: UpdateKnowledgePageSpaceRequest) => handleApi(() => apiClient<KnowledgePage>(`/knowledge-base/${id}/space`, {
        method: 'PATCH',
        body: JSON.stringify(data)
    })),
    deleteKnowledgePage: (id: string) => handleApi(() => apiClientVoid(`/knowledge-base/${id}`, {method: 'DELETE'})),
    reindexKnowledgePages: (ids: string[]) => handleApi(() => apiClient<KnowledgePage[]>('/knowledge-base/reindex', {
        method: 'POST',
        body: JSON.stringify(ids)
    })),
    getKnowledgePageTree: (spaceId?: string | null) => {
        const query = spaceId ? `?spaceId=${encodeURIComponent(spaceId)}` : '';
        return handleApi(() => apiClient<KnowledgePageTreeNode[]>(`/knowledge/page-tree${query}`));
    },
    createKnowledgePageTreeNode: (data: CreatePageTreeNodeRequest) => handleApi(() => apiClient<KnowledgePageTreeNode>('/knowledge/page-tree', {
        method: 'POST',
        body: JSON.stringify(data)
    })),
    moveKnowledgePageTreeNode: (id: string, data: MovePageTreeNodeRequest) => handleApi(() => apiClientVoid(`/knowledge/page-tree/${id}/move`, {
        method: 'PUT',
        body: JSON.stringify(data)
    })),
    reorderKnowledgePageTree: (nodeIds: string[]) => handleApi(() => apiClientVoid('/knowledge/page-tree/reorder', {
        method: 'PUT',
        body: JSON.stringify({nodeIds})
    })),
});
