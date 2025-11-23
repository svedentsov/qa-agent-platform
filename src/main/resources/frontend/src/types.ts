/**
 * @file types.ts
 * @description Этот файл является Единым Источником Правды (Single Source of Truth)
 * для всех моделей данных, используемых на frontend. Он определяет контракты
 * для взаимодействия с API и для управления состоянием UI.
 */

// ===================================================================
// L6/L7 - Модели Когнитивного Ядра и Симбиотического UI
// ===================================================================

/** "Эмоциональное" состояние AI-ядра. */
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

/** Запись из журнала рефлексии ("сознания") AI. */
export interface AiConsciousnessLogDto {
    id: string;
    logEntry: string;
    triggeringEvent: string;
    createdAt: string;
}

/** Возможные статусы выполнения автономной цели. */
export type ExecutionStatus = 'RUNNING' | 'PENDING_APPROVAL' | 'COMPLETED' | 'FAILED';

/** Автономно поставленная и выполненная цель. */
export interface AutonomousGoalDto {
    executionId: string;
    goal: string;
    status: ExecutionStatus;
    createdAt: string;
    updatedAt: string;
}

/** Исторический срез "эмоционального" состояния. */
export interface EmotionStateHistoryDto {
    confidence: number;
    curiosity: number;
    fatigue: number;
    satisfaction: number;
    boredom: number;
    growth: number;
    timestamp: string;
}

/** Результат симуляции гипотетического сценария "Что если?". */
export interface SimulationResult {
  bestCase: Scenario;
  worstCase: Scenario;
}

/** Один смоделированный сценарий (лучший или худший). */
export interface Scenario {
  outcome: string;
  emotionDelta: Record<string, number>;
}

/** Узел в графе выполнения (workflow DAG). */
export interface WorkflowNode {
    id: string;
    agentName: string;
    arguments: Record<string, any>;
    dependencies: string[];
}

/**
 * Событие изменения состояния системы, транслируемое через WebSocket L7-слоя.
 */
export type SystemStateEvent =
  | { eventType: 'EMOTION_STATE_UPDATED'; state: AiEmotionState }
  | { eventType: 'GOAL_INTENTION_FORMED'; executionId: string; goal: string; justification: string }
  | { eventType: 'WORKFLOW_EXECUTION_UPDATE'; executionId: string; status: ExecutionStatus; plan: WorkflowNode[]; activeNodeId: string | null };


// ===================================================================
// RAG и Модели Чата
// ===================================================================

/** Отчет об оценке доверия к RAG-ответу. */
export interface TrustScoreReport {
  finalScore: number;
  confidenceScore: number;
  recencyScore: number;
  authorityScore: number;
  justification: string;
}

/** Один шаг в процессе формирования RAG-запроса. */
export interface QueryFormationStep {
  stepName: string;
  description: string;
  result: string | string[];
}

/** Структурированная цитата источника, использованного в RAG-ответе. */
export interface SourceCitation {
  sourceName: string;
  textSnippet: string;
  chunkId: string;
  similarityScore?: number;
  metadata: Record<string, any>;
}

/** Шаг в процессе "мышления" AI-агента при выполнении плана. */
export interface ThinkingStep {
    name: string;
    status: 'RUNNING' | 'COMPLETED';
}

/**
 * DTO, представляющий структуру сообщения, как она приходит с сервера (серверный контракт).
 */
export interface ServerMessageDto {
  id: string;
  parentId: string | null;
  role: 'USER' | 'ASSISTANT';
  content: string;
  createdAt: string;
  taskId?: string;
  sourceCitations?: SourceCitation[];
  queryFormationHistory?: QueryFormationStep[];
  finalPrompt?: string;
  trustScoreReport?: TrustScoreReport;
}

/**
 * Клиентская модель сообщения, используемая в UI. Может содержать дополнительные поля.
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
  error?: string;
  isStreaming?: boolean;
  fileIds?: string[];
}

/** Событие в потоке Server-Sent Events (SSE) от оркестратора. */
export type UniversalStreamResponse =
  | { type: 'task_started'; taskId: string }
  | { type: 'status_update'; text: string }
  | { type: 'thinking_thought'; stepName: string; status: 'RUNNING' | 'COMPLETED' }
  | { type: 'content'; text: string }
  | { type: 'sources'; sources: SourceCitation[], queryFormationHistory?: QueryFormationStep[], finalPrompt?: string, trustScoreReport?: TrustScoreReport }
  | { type: 'code', generatedCode: string, language: string, finalPrompt?: string }
  | { type: 'done'; message: string }
  | { type: 'error'; message: string };


// ===================================================================
// Модели Файлового Менеджера и Агентов
// ===================================================================

/** Сессия чата. */
export interface ChatSession {
  sessionId: string;
  chatName: string;
  lastMessageContent?: string;
  lastMessageTimestamp?: string;
  activeBranches?: Record<string, string>;
}

/** Метаданные загруженного файла. */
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

/** Статус загрузки файла. */
export type UploadStatus = 'pending' | 'uploading' | 'success' | 'error';

/** Состояние прогресса загрузки одного файла. */
export interface UploadProgress {
  id: string; // Временный клиентский ID
  file: File;
  status: UploadStatus;
  progress: number; // 0-100
  error?: string;
}

/** Универсальный пагинированный ответ от API. */
export interface Page<T> {
  content: T[];
  totalPages: number;
  totalElements: number;
  number: number; // номер текущей страницы
  size: number;
}

/** Уровни иерархии AI-агентов. */
export type AgentLevel = 'L2' | 'L3' | 'L4' | 'L5' | 'L6';

/** DTO, описывающее один зарегистрированный AI-агент. */
export interface AgentDefinition {
  name: string;
  description: string;
  implementationClass: string;
  level: AgentLevel;
}

/** Стандартизированный ответ от любого AI-агента. */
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
