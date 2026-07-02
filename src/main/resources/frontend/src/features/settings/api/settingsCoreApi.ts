import type { SystemMetricsResponse, SystemSettingsMap } from '../settingsApiTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface SettingsApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    handleApi: HandleApi;
}

export const createSettingsApi = ({apiClient, apiClientVoid, handleApi}: SettingsApiDependencies) => ({
    getSystemSettings: () => handleApi(() => apiClient<SystemSettingsMap>('/settings')),
    updateSystemSetting: (key: string, value: string) => handleApi(() => apiClientVoid('/settings', {
        method: 'PUT',
        body: JSON.stringify({key, value})
    })),
    clearSemanticCache: () => handleApi(() => apiClientVoid('/rag/cache', {method: 'DELETE'})),
    triggerIndexOptimization: () => handleApi(() => apiClientVoid('/optimizers/index/run', {method: 'POST'})),
    factoryResetSettings: () => handleApi(() => apiClientVoid('/settings/reset', {method: 'POST'})),
    checkLlmHealth: () => handleApi(() => apiClientVoid('/settings/test-llm', {method: 'POST'})),
    checkDatabaseHealth: async () => {
        const response = await fetch('/actuator/health');
        if (!response.ok) throw new Error('Проверка состояния не выполнена: эндпоинт недоступен');
        const data = await response.json();
        if (data.status !== 'UP') throw new Error(`Статус системы: ${data.status}`);
        return {status: 'UP', details: data.components};
    },
    getSystemMetrics: () =>
        handleApi(() => apiClient<SystemMetricsResponse>('/system/metrics')),
});
