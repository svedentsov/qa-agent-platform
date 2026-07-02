import type { AgentRuntimeJsonObject } from '../../chat/types/agentRuntimeTypes';

export interface PipelineDefinition {
    name: string;
    description: string;
    stages: PipelineStage[];
    createdAt?: string;
    updatedAt?: string;
}

export interface PipelineStage {
    agents: string[];
    parallel?: boolean;
}

export type PipelineStatus = 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED' | 'PENDING_APPROVAL';

export interface PipelineExecution {
    id: string;
    pipelineName: string;
    status: PipelineStatus;
    triggeredBy?: string;
    inputArguments?: AgentRuntimeJsonObject;
    outputResult?: AgentRuntimeJsonObject;
    errorMessage?: string;
    startedAt: string;
    completedAt?: string;
    durationMs?: number;
    stageResults?: StageResult[];
}

export interface StageResult {
    stageIndex: number;
    stageName?: string;
    agentResults?: AgentStageResult[];
    startedAt?: string;
    completedAt?: string;
    durationMs?: number;
    status?: PipelineStatus;
}

export interface AgentStageResult {
    agentName: string;
    status?: PipelineStatus;
    summary?: string;
    output?: AgentRuntimeJsonObject;
}

export interface PipelineStats {
    total: number;
    completed: number;
    failed: number;
    avgDuration: number | null;
}

export interface CustomPipeline {
    id: string;
    name: string;
    description?: string;
    stages: PipelineStageConfig[];
    createdBy?: string;
    isTemplate: boolean;
    tags?: string[];
    createdAt: string;
    updatedAt: string;
}

export interface PipelineStageConfig {
    order: number;
    agents: AgentConfig[];
    parallel: boolean;
}

export interface AgentConfig {
    agentName: string;
    description?: string;
    required: boolean;
}

export interface PipelineRunTemplate {
    id: string;
    pipelineName: string;
    templateName: string;
    description?: string;
    arguments: AgentRuntimeJsonObject;
    createdBy?: string;
    isDefault: boolean;
    createdAt: string;
    updatedAt: string;
}

export interface ExecutionComparison {
    execution1: PipelineExecution;
    execution2: PipelineExecution;
    stageDiffs: StageDiff[];
    outputDiff: AgentRuntimeJsonObject;
    durationDiffMs: number;
}

export interface StageDiff {
    stageIndex: number;
    status1?: PipelineStatus;
    status2?: PipelineStatus;
    durationMs1?: number;
    durationMs2?: number;
}
