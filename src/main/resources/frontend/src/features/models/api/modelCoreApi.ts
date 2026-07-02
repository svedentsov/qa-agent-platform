import type { UniversalStreamResponse } from '../../../types';
import type { OllamaModel, OllamaModelDetails } from '../types';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;
type BuildIdentityHeaders = (endpoint: string) => Record<string, string>;
type ProcessSSEResponse = (response: Response) => AsyncGenerator<UniversalStreamResponse, void, undefined>;

interface ModelApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    handleApi: HandleApi;
    apiBaseUrl: string;
    buildIdentityHeaders: BuildIdentityHeaders;
    processSSEResponse: ProcessSSEResponse;
}

export const createModelApi = ({
    apiClient,
    apiClientVoid,
    handleApi,
    apiBaseUrl,
    buildIdentityHeaders,
    processSSEResponse,
}: ModelApiDependencies) => ({
    getModels: () => handleApi(() => apiClient<OllamaModel[]>('/models')),
    getModelDetails: (name: string) => handleApi(() => apiClient<OllamaModelDetails>(`/models/${name}`)),
    deleteModel: (name: string) => handleApi(() => apiClientVoid(`/models/${name}`, {method: 'DELETE'})),
    pullModel: (name: string) => handleApi(() => apiClient<{ taskId: string }>('/models/pull', {
        method: 'POST',
        body: JSON.stringify({name})
    })),
    cancelPullTask: (taskId: string) => handleApi(() => apiClientVoid(`/models/tasks/${taskId}`, {method: 'DELETE'})),
    trackTaskStream: async function* (taskId: string): AsyncGenerator<UniversalStreamResponse, void, undefined> {
        const endpoint = `/models/tasks/${taskId}/stream`;
        const response = await fetch(`${apiBaseUrl}${endpoint}`, {
            headers: {
                'Accept': 'text/event-stream',
                ...buildIdentityHeaders(endpoint),
            },
        });
        yield* processSSEResponse(response);
    },
});
