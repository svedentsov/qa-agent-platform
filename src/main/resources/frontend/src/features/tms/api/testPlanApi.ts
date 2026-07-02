import { api } from '../../../api';
import {
  TestPlan,
  TestPlanItem,
  TestCase,
  PlanTypeType,
  PlanStatusType,
  PriorityType
} from '../types';

const BASE_URL = '/tms/plans';

// ==================== Plan CRUD ====================

export interface CreatePlanRequest {
  projectId: string;
  parentPlanId?: string;
  name: string;
  description?: string;
  type?: PlanTypeType;
  priority?: number;
  estimatedDurationMinutes?: number;
  tags?: string[];
}

export interface UpdatePlanRequest {
  name?: string;
  description?: string;
  type?: PlanTypeType;
  status?: PlanStatusType;
  priority?: number;
  estimatedDurationMinutes?: number;
  tags?: string[];
}

export interface UpdatePlanItemRequest {
  isEnabled?: boolean;
  customPriority?: PriorityType;
  notes?: string;
}

/**
 * Создать план тестирования
 */
export const createPlan = async (request: CreatePlanRequest): Promise<TestPlan> => {
  const response = await api.post<TestPlan>(BASE_URL, request);
  return response.data;
};

/**
 * Получить план тестирования по ID
 */
export const getPlan = async (id: string): Promise<TestPlan> => {
  const response = await api.get<TestPlan>(`${BASE_URL}/${id}`);
  return response.data;
};

/**
 * Получить все планы проекта
 */
export const getPlansByProject = async (projectId: string): Promise<TestPlan[]> => {
  const response = await api.get<TestPlan[]>(`${BASE_URL}/project/${projectId}`);
  return response.data;
};

/**
 * Получить активные планы проекта
 */
export const getActivePlansByProject = async (projectId: string): Promise<TestPlan[]> => {
  const response = await api.get<TestPlan[]>(`${BASE_URL}/project/${projectId}/active`);
  return response.data;
};

/**
 * Получить дочерние планы
 */
export const getChildPlans = async (planId: string): Promise<TestPlan[]> => {
  const response = await api.get<TestPlan[]>(`${BASE_URL}/${planId}/children`);
  return response.data;
};

/**
 * Обновить план тестирования
 */
export const updatePlan = async (id: string, request: UpdatePlanRequest): Promise<TestPlan> => {
  const response = await api.put<TestPlan>(`${BASE_URL}/${id}`, request);
  return response.data;
};

/**
 * Удалить план тестирования
 */
export const deletePlan = async (id: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/${id}`);
};

/**
 * Архивировать план тестирования
 */
export const archivePlan = async (id: string): Promise<TestPlan> => {
  const response = await api.post<TestPlan>(`${BASE_URL}/${id}/archive`);
  return response.data;
};

// ==================== Plan Items ====================

/**
 * Добавить тест-кейс в план
 */
export const addTestCaseToPlan = async (planId: string, testCaseId: string): Promise<TestPlanItem> => {
  const response = await api.post<TestPlanItem>(`${BASE_URL}/${planId}/test-cases`, { testCaseId });
  return response.data;
};

/**
 * Добавить несколько тест-кейсов в план
 */
export const addTestCasesToPlan = async (planId: string, testCaseIds: string[]): Promise<void> => {
  await api.post<void>(`${BASE_URL}/${planId}/test-cases/bulk`, { testCaseIds });
};

/**
 * Удалить тест-кейс из плана
 */
export const removeTestCaseFromPlan = async (planId: string, testCaseId: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/${planId}/test-cases/${testCaseId}`);
};

/**
 * Получить элементы плана
 */
export const getPlanItems = async (planId: string): Promise<TestPlanItem[]> => {
  const response = await api.get<TestPlanItem[]>(`${BASE_URL}/${planId}/items`);
  return response.data;
};

/**
 * Получить тест-кейсы плана
 */
export const getPlanTestCases = async (planId: string): Promise<TestCase[]> => {
  const response = await api.get<TestCase[]>(`${BASE_URL}/${planId}/test-cases`);
  return response.data;
};

/**
 * Получить включённые элементы плана
 */
export const getEnabledPlanItems = async (planId: string): Promise<TestPlanItem[]> => {
  const response = await api.get<TestPlanItem[]>(`${BASE_URL}/${planId}/items/enabled`);
  return response.data;
};

/**
 * Переупорядочить элементы плана
 */
export const reorderPlanItems = async (planId: string, itemIds: string[]): Promise<void> => {
  await api.put<void>(`${BASE_URL}/${planId}/items/reorder`, itemIds);
};

/**
 * Обновить элемент плана
 */
export const updatePlanItem = async (itemId: string, request: UpdatePlanItemRequest): Promise<TestPlanItem> => {
  const response = await api.put<TestPlanItem>(`${BASE_URL}/items/${itemId}`, request);
  return response.data;
};

// ==================== Bulk Operations ====================

/**
 * Включить/выключить все элементы плана
 */
export const enableAllItems = async (planId: string, enabled: boolean): Promise<void> => {
  await api.post<void>(`${BASE_URL}/${planId}/items/enable?enabled=${enabled}`);
};

/**
 * Очистить план
 */
export const clearPlan = async (planId: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/${planId}/items`);
};

/**
 * Клонировать план
 */
export const clonePlan = async (planId: string, newName: string): Promise<TestPlan> => {
  const response = await api.post<TestPlan>(`${BASE_URL}/${planId}/clone`, { newName });
  return response.data;
};

// ==================== Search ====================

/**
 * Поиск планов
 */
export const searchPlans = async (projectId: string, query: string): Promise<TestPlan[]> => {
  const response = await api.get<TestPlan[]>(`${BASE_URL}/project/${projectId}/search`, {
    params: { query }
  });
  return response.data;
};

/**
 * Найти планы по тегу
 */
export const findPlansByTag = async (projectId: string, tag: string): Promise<TestPlan[]> => {
  const response = await api.get<TestPlan[]>(`${BASE_URL}/project/${projectId}/by-tag`, {
    params: { tag }
  });
  return response.data;
};
