import type { ChatSkillMention } from '../../../types';
import type { SkillRunSnapshot } from '../../skills/skillApiTypes';

export interface CustomAgentRuntimeTestMessage {
    role: 'user' | 'agent';
    text: string;
}

export interface CustomAgentRuntimeTestRequest {
    agentId?: string;
    name: string;
    description: string;
    prompt: string;
    guide: string;
    task: string;
    history: CustomAgentRuntimeTestMessage[];
    skills?: ChatSkillMention[];
    skillIds?: string[];
    modelName?: string;
}

export interface CustomAgentRuntimeTestResponse {
    answer: string;
    renderedPrompt: string;
    promptTokens: number;
    completionTokens: number;
    totalTokens: number;
    durationMs: number;
    modelName?: string | null;
    createdAt: string;
    skillsUsed?: ChatSkillMention[];
    runId?: string;
    skillRunSnapshots?: SkillRunSnapshot[];
}
