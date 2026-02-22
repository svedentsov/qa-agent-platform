import { AgentAction } from '../types';

const BASE_URL = '/api/v1/testcases/agents';

// ==================== Types ====================

export interface AgentInfo {
  name: string;
  description: string;
  level: string;
  categories: string[];
  requiresApproval: boolean;
}

export interface AgentExecutionRequest {
  testCaseId: string;
  projectId?: string;
  input?: Record<string, unknown>;
}

export interface WorkflowExecutionRequest {
  workflowType: WorkflowTypeType;
  testCaseId: string;
  projectId?: string;
  mode?: ExecutionModeType;
  input?: Record<string, unknown>;
}

export interface ParallelExecutionRequest {
  agentNames: string[];
  testCaseId: string;
  projectId?: string;
  input?: Record<string, unknown>;
}

export interface AgentResult {
  status: 'SUCCESS' | 'FAILURE' | 'PENDING';
  output?: Record<string, unknown>;
  error?: string;
}

export interface WorkflowStep {
  agentName: string;
  status: string;
  timestamp: number;
}

export interface WorkflowResult {
  workflowType: string;
  testCaseId: string;
  projectId?: string;
  executionMode: string;
  steps: WorkflowStep[];
  results: Record<string, AgentResult>;
  success: boolean;
  completedAt: string;
  recommendations: string[];
}

export const WorkflowType = {
  FULL_REVIEW: 'FULL_REVIEW',
  QUICK_CHECK: 'QUICK_CHECK',
  DUPLICATE_SCAN: 'DUPLICATE_SCAN',
  PRIORITY_ANALYSIS: 'PRIORITY_ANALYSIS',
  GENERATION_PIPELINE: 'GENERATION_PIPELINE',
} as const;

export type WorkflowTypeType = typeof WorkflowType[keyof typeof WorkflowType];

export const ExecutionMode = {
  AUTO: 'AUTO',
  SEMI_AUTO: 'SEMI_AUTO',
  MANUAL_APPROVAL: 'MANUAL_APPROVAL',
} as const;

export type ExecutionModeType = typeof ExecutionMode[keyof typeof ExecutionMode];

export const WorkflowTypeLabels: Record<WorkflowTypeType, string> = {
  [WorkflowType.FULL_REVIEW]: 'Полный анализ',
  [WorkflowType.QUICK_CHECK]: 'Быстрая проверка',
  [WorkflowType.DUPLICATE_SCAN]: 'Поиск дубликатов',
  [WorkflowType.PRIORITY_ANALYSIS]: 'Анализ приоритета',
  [WorkflowType.GENERATION_PIPELINE]: 'Генерация тест-кейсов',
};

export const ExecutionModeLabels: Record<ExecutionModeType, string> = {
  [ExecutionMode.AUTO]: 'Автоматический',
  [ExecutionMode.SEMI_AUTO]: 'Полуавтоматический',
  [ExecutionMode.MANUAL_APPROVAL]: 'С ручным утверждением',
};

// ==================== API Functions ====================

/**
 * Получить список доступных агентов.
 */
export const getAvailableAgents = async (): Promise<AgentInfo[]> => {
  const response = await fetch(BASE_URL);
  if (!response.ok) throw new Error('Failed to fetch available agents');
  return response.json();
};

/**
 * Получить агентов, доступных для статуса тест-кейса.
 */
export const getAgentsForStatus = async (status: string): Promise<AgentInfo[]> => {
  const response = await fetch(`${BASE_URL}/for-status/${status}`);
  if (!response.ok) throw new Error('Failed to fetch agents for status');
  return response.json();
};

/**
 * Запустить отдельного агента.
 */
export const executeAgent = async (
  agentName: string,
  request: AgentExecutionRequest
): Promise<AgentResult> => {
  const response = await fetch(`${BASE_URL}/${agentName}/execute`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error(`Failed to execute agent: ${agentName}`);
  return response.json();
};

/**
 * Запустить workflow агентов.
 */
export const executeWorkflow = async (
  request: WorkflowExecutionRequest
): Promise<WorkflowResult> => {
  const response = await fetch(`${BASE_URL}/workflow`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute workflow');
  return response.json();
};

/**
 * Запустить полный анализ тест-кейса.
 */
export const executeFullReview = async (
  request: Omit<WorkflowExecutionRequest, 'workflowType'>
): Promise<WorkflowResult> => {
  const response = await fetch(`${BASE_URL}/workflow/full-review`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute full review');
  return response.json();
};

/**
 * Запустить быструю проверку.
 */
export const executeQuickCheck = async (
  request: Omit<WorkflowExecutionRequest, 'workflowType'>
): Promise<WorkflowResult> => {
  const response = await fetch(`${BASE_URL}/workflow/quick-check`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute quick check');
  return response.json();
};

/**
 * Запустить поиск дубликатов.
 */
export const executeDuplicateScan = async (
  request: Omit<WorkflowExecutionRequest, 'workflowType'>
): Promise<WorkflowResult> => {
  const response = await fetch(`${BASE_URL}/workflow/duplicate-scan`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute duplicate scan');
  return response.json();
};

/**
 * Запустить анализ приоритета.
 */
export const executePriorityAnalysis = async (
  request: Omit<WorkflowExecutionRequest, 'workflowType'>
): Promise<WorkflowResult> => {
  const response = await fetch(`${BASE_URL}/workflow/priority-analysis`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute priority analysis');
  return response.json();
};

/**
 * Запустить несколько агентов параллельно.
 */
export const executeAgentsParallel = async (
  request: ParallelExecutionRequest
): Promise<Record<string, AgentResult>> => {
  const response = await fetch(`${BASE_URL}/parallel`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute agents in parallel');
  return response.json();
};

// ==================== Agent Execution API Object ====================

export const agentExecutionApi = {
  getAvailableAgents,
  getAgentsForStatus,
  executeAgent,
  executeWorkflow,
  executeFullReview,
  executeQuickCheck,
  executeDuplicateScan,
  executePriorityAnalysis,
  executeAgentsParallel,
};

export default agentExecutionApi;