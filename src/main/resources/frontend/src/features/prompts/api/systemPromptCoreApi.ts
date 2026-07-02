import type { PromptSummary } from '../types';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type ApiClientText = (endpoint: string, options?: RequestInit) => Promise<string>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface SystemPromptApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    apiClientText: ApiClientText;
    handleApi: HandleApi;
}

export const createSystemPromptApi = ({
    apiClient,
    apiClientVoid,
    apiClientText,
    handleApi,
}: SystemPromptApiDependencies) => ({
    getPromptsList: () => handleApi(() => apiClient<PromptSummary[]>('/system-prompts')),
    getPromptContent: (name: string) => handleApi(() => apiClientText(`/system-prompts/${name}`)),
    savePrompt: (name: string, content: string) => handleApi(() => apiClientVoid(`/system-prompts/${name}`, {
        method: 'PUT',
        body: JSON.stringify({content})
    })),
    resetPrompt: (name: string) => handleApi(() => apiClientVoid(`/system-prompts/${name}`, {method: 'DELETE'})),
});
