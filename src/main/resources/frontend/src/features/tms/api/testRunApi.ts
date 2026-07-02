import { api } from '../../../api';
import {
  TestRun,
  TestRunResult,
  RunStatistics,
  RunTypeType,
  RunStatusType,
  ResultStatusType
} from '../types';

const BASE_URL = '/tms/runs';

// ==================== Run CRUD ====================

export interface CreateRunRequest {
  projectId: string;
  suiteId?: string;
  planId?: string;
  name: string;
  description?: string;
  type?: RunTypeType;
  plannedStartDate?: string;
  plannedEndDate?: string;
  environment?: string;
  browser?: string;
  os?: string;
  version?: string;
  jiraSprintId?: string;
  buildNumber?: string;
  branch?: string;
}

export interface UpdateRunRequest {
  name?: string;
  description?: string;
  plannedStartDate?: string;
  plannedEndDate?: string;
  environment?: string;
  browser?: string;
  os?: string;
  version?: string;
}

export interface ExecuteTestRequest {
  status: ResultStatusType;
  actualResult?: string;
  comments?: string;
}

export interface UpdateResultRequest {
  status: ResultStatusType;
  actualResult?: string;
  comments?: string;
  defects?: string[];
  durationSeconds?: number;
}

/**
 * Создать тестовый прогон
 */
export const createRun = async (request: CreateRunRequest): Promise<TestRun> => {
  const response = await api.post<TestRun>(BASE_URL, request);
  return response.data;
};

/**
 * Получить тестовый прогон по ID
 */
export const getRun = async (id: string): Promise<TestRun> => {
  const response = await api.get<TestRun>(`${BASE_URL}/${id}`);
  return response.data;
};

/**
 * Получить все прогоны проекта
 */
export const getRunsByProject = async (projectId: string): Promise<TestRun[]> => {
  const response = await api.get<TestRun[]>(`${BASE_URL}/project/${projectId}`);
  return response.data;
};

/**
 * Получить активные прогоны проекта
 */
export const getActiveRuns = async (projectId: string): Promise<TestRun[]> => {
  const response = await api.get<TestRun[]>(`${BASE_URL}/project/${projectId}/active`);
  return response.data;
};

/**
 * Получить прогоны по набору
 */
export const getRunsBySuite = async (suiteId: string): Promise<TestRun[]> => {
  const response = await api.get<TestRun[]>(`${BASE_URL}/suite/${suiteId}`);
  return response.data;
};

/**
 * Обновить тестовый прогон
 */
export const updateRun = async (id: string, request: UpdateRunRequest): Promise<TestRun> => {
  const response = await api.put<TestRun>(`${BASE_URL}/${id}`, request);
  return response.data;
};

/**
 * Удалить тестовый прогон
 */
export const deleteRun = async (id: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/${id}`);
};

/**
 * Клонировать тестовый прогон
 */
export const cloneRun = async (id: string, newName: string): Promise<TestRun> => {
  const response = await api.post<TestRun>(`${BASE_URL}/${id}/clone`, { newName });
  return response.data;
};

// ==================== Run Lifecycle ====================

/**
 * Запустить тестовый прогон
 */
export const startRun = async (id: string): Promise<TestRun> => {
  const response = await api.post<TestRun>(`${BASE_URL}/${id}/start`);
  return response.data;
};

/**
 * Завершить тестовый прогон
 */
export const completeRun = async (id: string, notes?: string): Promise<TestRun> => {
  const response = await api.post<TestRun>(`${BASE_URL}/${id}/complete`, { notes });
  return response.data;
};

/**
 * Отменить тестовый прогон
 */
export const cancelRun = async (id: string): Promise<TestRun> => {
  const response = await api.post<TestRun>(`${BASE_URL}/${id}/cancel`);
  return response.data;
};

// ==================== Results ====================

/**
 * Получить результаты прогона
 */
export const getRunResults = async (runId: string): Promise<TestRunResult[]> => {
  const response = await api.get<TestRunResult[]>(`${BASE_URL}/${runId}/results`);
  return response.data;
};

/**
 * Получить результат по ID
 */
export const getResult = async (resultId: string): Promise<TestRunResult> => {
  const response = await api.get<TestRunResult>(`${BASE_URL}/results/${resultId}`);
  return response.data;
};

/**
 * Обновить результат выполнения
 */
export const updateResult = async (resultId: string, request: UpdateResultRequest): Promise<TestRunResult> => {
  const response = await api.put<TestRunResult>(`${BASE_URL}/results/${resultId}`, request);
  return response.data;
};

/**
 * Выполнить тест-кейс в прогоне
 */
export const executeTest = async (
  runId: string,
  testCaseId: string,
  request: ExecuteTestRequest
): Promise<TestRunResult> => {
  const response = await api.post<TestRunResult>(
    `${BASE_URL}/${runId}/test-cases/${testCaseId}/execute`,
    request
  );
  return response.data;
};

/**
 * Получить следующий невыполненный тест
 */
export const getNextNotExecuted = async (runId: string): Promise<TestRunResult | null> => {
  const response = await api.get<TestRunResult | undefined>(`${BASE_URL}/${runId}/next`);
  return response.data ?? null;
};

/**
 * Получить выполненные результаты
 */
export const getExecutedResults = async (runId: string): Promise<TestRunResult[]> => {
  const response = await api.get<TestRunResult[]>(`${BASE_URL}/${runId}/executed`);
  return response.data;
};

// ==================== Statistics ====================

/**
 * Получить статистику прогона
 */
export const getRunStatistics = async (runId: string): Promise<RunStatistics> => {
  const response = await api.get<RunStatistics>(`${BASE_URL}/${runId}/statistics`);
  return response.data;
};

/**
 * Получить средний pass rate проекта
 */
export const getAveragePassRate = async (projectId: string): Promise<number> => {
  const response = await api.get<number>(`${BASE_URL}/project/${projectId}/pass-rate`);
  return response.data;
};
