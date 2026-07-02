import type { AgentRuntimeJsonObject } from '../../chat/types/agentRuntimeTypes';

export interface AiEmotionState {
    personalityId: string;
    confidence: number;
    curiosity: number;
    fatigue: number;
    satisfaction: number;
    boredom: number;
    growth: number;
    updatedAt: string;
}

export interface AiConsciousnessLogDto {
    id: string;
    logEntry: string;
    triggeringEvent: string;
    createdAt: string;
}

export type ExecutionStatus = 'RUNNING' | 'PENDING_APPROVAL' | 'COMPLETED' | 'FAILED';

export interface AutonomousGoalDto {
    executionId: string;
    goal: string;
    status: ExecutionStatus;
    createdAt: string;
    updatedAt: string;
}

export interface EmotionStateHistoryDto {
    confidence: number;
    curiosity: number;
    fatigue: number;
    satisfaction: number;
    boredom: number;
    growth: number;
    timestamp: string;
}

export interface SimulationResult {
    bestCase: Scenario;
    worstCase: Scenario;
}

export interface Scenario {
    outcome: string;
    emotionDelta: Record<string, number>;
}

export interface WorkflowNode {
    id: string;
    agentName: string;
    arguments: AgentRuntimeJsonObject;
    dependencies: string[];
}

export type SystemStateEvent =
    | { eventType: 'EMOTION_STATE_UPDATED'; state: AiEmotionState }
    | { eventType: 'GOAL_INTENTION_FORMED'; executionId: string; goal: string; justification: string }
    | { eventType: 'WORKFLOW_EXECUTION_UPDATE'; executionId: string; status: ExecutionStatus; plan: WorkflowNode[]; activeNodeId: string | null };
