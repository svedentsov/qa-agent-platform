import type { IntegrationDto } from '../integrationApiTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface IntegrationApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    handleApi: HandleApi;
}

export const createIntegrationApi = ({apiClient, apiClientVoid, handleApi}: IntegrationApiDependencies) => ({
    getIntegrations: () => handleApi(() => apiClient<IntegrationDto[]>('/integrations-config')),
    getIntegrationById: (id: string) => handleApi(() => apiClient<IntegrationDto>(`/integrations-config/${id}`)),
    saveIntegration: (data: IntegrationDto) => handleApi(() => apiClient<IntegrationDto>('/integrations-config', {
        method: 'POST',
        body: JSON.stringify(data)
    })),
    deleteIntegration: (id: string) => handleApi(() => apiClientVoid(`/integrations-config/${id}`, {method: 'DELETE'})),
    checkIntegrationConnection: (data: IntegrationDto) => handleApi(() => apiClientVoid('/integrations-config/check', {
        method: 'POST',
        body: JSON.stringify(data)
    })),
    triggerConfluenceSync: (spaceKey: string, integrationId?: string) =>
        handleApi(() => apiClientVoid(`/crawlers/confluence/spaces/${spaceKey}/index${integrationId ? `?integrationId=${integrationId}` : ''}`, {method: 'POST'})),
});
