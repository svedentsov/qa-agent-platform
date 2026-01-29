/**
 * @file types.ts
 * @description Единый источник правды для моделей данных на фронтенде.
 */

// ===================================================================
// L6/L7 - Модели Когнитивного Ядра и Симбиотического UI
// ===================================================================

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
    arguments: Record<string, any>;
    dependencies: string[];
}

export type SystemStateEvent =
  | { eventType: 'EMOTION_STATE_UPDATED'; state: AiEmotionState }
  | { eventType: 'GOAL_INTENTION_FORMED'; executionId: string; goal: string; justification: string }
  | { eventType: 'WORKFLOW_EXECUTION_UPDATE'; executionId: string; status: ExecutionStatus; plan: WorkflowNode[]; activeNodeId: string | null };


// ===================================================================
// RAG и Модели Чата
// ===================================================================

export interface TrustScoreReport {
  finalScore: number;
  confidenceScore: number;
  recencyScore: number;
  authorityScore: number;
  justification: string;
}

export interface ValidationReport {
    isValid: boolean;
    findings: Array<{ type: string; description: string }>;
    wasRefined?: boolean;
}

export interface QueryFormationStep {
  stepName: string;
  description: string;
  result: string | string[];
}

export interface SourceCitation {
  sourceName: string;
  textSnippet: string;
  chunkId: string;
  similarityScore?: number; // Важная метрика для UI
  metadata: Record<string, any>;
}

export interface ThinkingStep {
    name: string;
    status: 'RUNNING' | 'COMPLETED';
}

/**
 * Метрики генерации ответа LLM.
 */
export interface GenerationStats {
    model: string;
    totalTokens: number;
    durationMs: number;
    tokensPerSecond: number;
}

/**
 * DTO с сервера.
 */
export interface ServerMessageDto {
  id: string;
  parentId: string | null;
  role: 'USER' | 'ASSISTANT';
  content: string;
  createdAt: string; // ISO-8601 string
  taskId?: string;
  sourceCitations?: SourceCitation[];
  queryFormationHistory?: QueryFormationStep[];
  finalPrompt?: string;
  trustScoreReport?: TrustScoreReport;
  validationReport?: ValidationReport;
  generationStats?: GenerationStats;
}

/**
 * Клиентская модель сообщения.
 */
export interface Message {
  id: string;
  taskId?: string;
  type: 'user' | 'assistant';
  text: string;
  createdAt: string;
  parentId?: string;
  sources?: SourceCitation[];
  queryFormationHistory?: QueryFormationStep[];
  finalPrompt?: string;
  trustScoreReport?: TrustScoreReport;
  validationReport?: ValidationReport;
  generationStats?: GenerationStats;
  error?: string;
  isStreaming?: boolean;
  fileIds?: string[];
}

export type UniversalStreamResponse =
  | { type: 'task_started'; taskId: string }
  | { type: 'status_update'; text: string }
  | { type: 'thinking_thought'; stepName: string; status: 'RUNNING' | 'COMPLETED' }
  | { type: 'content'; text: string }
  | { type: 'sources'; sources: SourceCitation[], queryFormationHistory?: QueryFormationStep[], finalPrompt?: string, trustScoreReport?: TrustScoreReport, validationReport?: ValidationReport }
  | { type: 'code', generatedCode: string, language: string, finalPrompt?: string }
  | { type: 'bugAnalysis', analysis: any }
  | { type: 'stats', model: string, totalTokens: number, durationMs: number, tokensPerSecond: number } // Добавлено событие статистики
  | { type: 'done'; message: string }
  | { type: 'error'; message: string };


// ===================================================================
// Модели Файлового Менеджера и Агентов
// ===================================================================

export interface ChatSession {
  sessionId: string;
  chatName: string;
  lastMessageContent?: string;
  lastMessageTimestamp?: string; // ISO-8601 string
  activeBranches?: Record<string, string>;
}

export interface FileDto {
  id: string;
  fileName: string;
  filePath: string;
  mimeType: string;
  fileSize: number;
  createdAt: string;
  updatedAt: string;
  userName: string;
}

export type UploadStatus = 'pending' | 'uploading' | 'success' | 'error';

export interface UploadProgress {
  id: string;
  file: File;
  status: UploadStatus;
  progress: number;
  error?: string;
}

export interface Page<T> {
  content: T[];
  totalPages: number;
  totalElements: number;
  number: number;
  size: number;
}

export type AgentLevel = 'L2' | 'L3' | 'L4' | 'L5' | 'L6';

export interface AgentDefinition {
  name: string;
  description: string;
  implementationClass: string;
  level: AgentLevel;
  lastRunAt?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface AgentResult {
    agentName: string;
    status: 'SUCCESS' | 'FAILURE';
    summary: string;
    details: Record<string, any>;
}

export interface PromptSummary {
    name: string;
    content: string;
}

// ===================================================================
// Модели LLM (Ollama)
// ===================================================================

export interface OllamaModel {
    name: string;
    model: string;
    modified_at: string | number;
    size: number;
    digest: string;
    details: {
        parent_model: string;
        format: string;
        family: string;
        families: string[];
        parameter_size: string;
        quantization_level: string;
    };
}

export interface OllamaModelDetails {
    license: string;
    modelfile: string;
    parameters: string;
    template: string;
}
