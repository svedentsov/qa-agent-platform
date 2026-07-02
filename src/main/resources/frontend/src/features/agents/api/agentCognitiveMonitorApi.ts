import type { AgentResult } from '../types';
import type {
    AiConsciousnessLogDto,
    AiEmotionState,
    AutonomousGoalDto,
    EmotionStateHistoryDto,
} from '../types/agentCognitiveMonitorTypes';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface AgentCognitiveMonitorApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    handleApi: HandleApi;
}

export const createAgentCognitiveMonitorApi = ({
    apiClient,
    apiClientVoid,
    handleApi,
}: AgentCognitiveMonitorApiDependencies) => ({
    getEmotionState: () => handleApi(() => apiClient<AiEmotionState>('/monitor/emotion-state')),
    getEmotionStateHistory: () => handleApi(() => apiClient<EmotionStateHistoryDto[]>('/monitor/emotion-state-history')),
    getConsciousnessLog: () => handleApi(() => apiClient<AiConsciousnessLogDto[]>('/monitor/consciousness-log')),
    getAutonomousGoals: () => handleApi(() => apiClient<AutonomousGoalDto[]>('/monitor/autonomous-goals')),
    seedMonitorData: () => handleApi(() => apiClientVoid('/debug/seed-monitor-data', {method: 'POST'})),
    runSimulation: (hypotheticalGoal: string) => handleApi(() => apiClient<AgentResult>('/cognitive-engine/simulate', {
        method: 'POST',
        body: JSON.stringify({hypotheticalGoal}),
    })),
});
