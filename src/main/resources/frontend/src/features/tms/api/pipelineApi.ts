import { PipelineExecution, PipelineExecutionEvent, PipelineOptions } from '../types';

const API_BASE = '/api/v1/tms';

// ==================== Pipeline Execution ====================

/**
 * Запустить пайплайн генерации тест-кейсов
 */
export const runGenerationPipeline = async (
  projectId: string,
  options: PipelineOptions
): Promise<PipelineExecution> => {
  const response = await fetch(`${API_BASE}/projects/${projectId}/pipelines/generate`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(options),
  });
  if (!response.ok) throw new Error('Не удалось запустить пайплайн');
  return response.json();
};

/**
 * Запустить расширенный пайплайн с ИИ-ревью
 */
export const runEnhancedPipeline = async (
  projectId: string,
  options: {
    sourceId?: string;
    includeReview?: boolean;
    includeSimilarityCheck?: boolean;
    includePriorityAnalysis?: boolean;
  }
): Promise<PipelineExecution> => {
  const response = await fetch(`${API_BASE}/projects/${projectId}/pipelines/enhanced-generate`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(options),
  });
  if (!response.ok) throw new Error('Не удалось запустить расширенный пайплайн');
  return response.json();
};

/**
 * Получить статус выполнения пайплайна
 */
export const getPipelineStatus = async (executionId: string): Promise<PipelineExecution> => {
  const response = await fetch(`${API_BASE}/pipelines/executions/${executionId}/status`);
  if (!response.ok) throw new Error('Не удалось получить статус пайплайна');
  return response.json();
};

/**
 * Отменить выполнение пайплайна
 */
export const cancelPipeline = async (executionId: string): Promise<PipelineExecution> => {
  const response = await fetch(`${API_BASE}/pipelines/executions/${executionId}/cancel`, {
    method: 'POST',
  });
  if (!response.ok) throw new Error('Не удалось отменить пайплайн');
  return response.json();
};

/**
 * Получить SSE поток событий пайплайна
 */
export const getPipelineEventStream = (executionId: string): EventSource => {
  return new EventSource(`${API_BASE}/pipelines/executions/${executionId}/stream`);
};

/**
 * Получить SSE поток всех событий пользователя
 */
export const getUserPipelineEventStream = (): EventSource => {
  return new EventSource(`${API_BASE}/pipelines/stream`);
};

// ==================== Pipeline History ====================

/**
 * Получить историю выполнений пайплайнов проекта
 */
export const getPipelineHistory = async (
  projectId: string,
  params?: { limit?: number; offset?: number }
): Promise<PipelineExecution[]> => {
  const query = new URLSearchParams();
  if (params?.limit) query.set('limit', String(params.limit));
  if (params?.offset) query.set('offset', String(params.offset));
  
  const response = await fetch(
    `${API_BASE}/projects/${projectId}/pipelines/history?${query.toString()}`
  );
  if (!response.ok) throw new Error('Не удалось загрузить историю пайплайнов');
  return response.json();
};

/**
 * Получить детали выполнения пайплайна
 */
export const getPipelineExecution = async (executionId: string): Promise<PipelineExecution> => {
  const response = await fetch(`${API_BASE}/pipelines/executions/${executionId}`);
  if (!response.ok) throw new Error('Не удалось загрузить выполнение пайплайна');
  return response.json();
};
