import { api } from '../../../api';
import {
  TestCaseFavorite,
  SavedFilter,
  CreateSavedFilterRequest,
  TestCaseLabel,
  CreateLabelRequest,
  BulkOperation,
  BulkOperationRequest,
  ProjectAnalytics,
  DashboardData,
  CloneRequest,
  CloneResponse,
  QuickEditRequest,
  QuickEditResponse
} from '../types';

const BASE_URL = '/tms';

// ==================== Favorites API ====================

/**
 * Добавить тест-кейс в избранное
 */
export const addToFavorites = async (testCaseId: string): Promise<TestCaseFavorite> => {
  const response = await api.post<TestCaseFavorite>(`${BASE_URL}/test-cases/${testCaseId}/favorites`);
  return response.data;
};

/**
 * Удалить тест-кейс из избранного
 */
export const removeFromFavorites = async (testCaseId: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/test-cases/${testCaseId}/favorites`);
};

/**
 * Получить избранные тест-кейсы пользователя
 */
export const getUserFavorites = async (): Promise<TestCaseFavorite[]> => {
  const response = await api.get<TestCaseFavorite[]>(`${BASE_URL}/favorites`);
  return response.data;
};

/**
 * Получить избранные тест-кейсы пользователя в проекте
 */
export const getUserFavoritesInProject = async (projectId: string): Promise<TestCaseFavorite[]> => {
  const response = await api.get<TestCaseFavorite[]>(`${BASE_URL}/projects/${projectId}/favorites`);
  return response.data;
};

/**
 * Проверить, добавлен ли тест-кейс в избранное
 */
export const checkIsFavorite = async (testCaseId: string): Promise<boolean> => {
  const response = await api.get<boolean>(`${BASE_URL}/test-cases/${testCaseId}/favorites/check`);
  return response.data;
};

// ==================== Saved Filters API ====================

/**
 * Сохранить фильтр
 */
export const saveFilter = async (request: CreateSavedFilterRequest): Promise<SavedFilter> => {
  const response = await api.post<SavedFilter>(`${BASE_URL}/filters`, request);
  return response.data;
};

/**
 * Получить сохранённые фильтры пользователя
 */
export const getUserFilters = async (): Promise<SavedFilter[]> => {
  const response = await api.get<SavedFilter[]>(`${BASE_URL}/filters`);
  return response.data;
};

/**
 * Получить фильтры проекта
 */
export const getProjectFilters = async (projectId: string): Promise<SavedFilter[]> => {
  const response = await api.get<SavedFilter[]>(`${BASE_URL}/projects/${projectId}/filters`);
  return response.data;
};

/**
 * Удалить фильтр
 */
export const deleteFilter = async (filterId: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/filters/${filterId}`);
};

// ==================== Labels API ====================

/**
 * Создать лейбл
 */
export const createLabel = async (projectId: string, request: CreateLabelRequest): Promise<TestCaseLabel> => {
  const response = await api.post<TestCaseLabel>(`${BASE_URL}/projects/${projectId}/labels`, request);
  return response.data;
};

/**
 * Получить лейблы проекта
 */
export const getProjectLabels = async (projectId: string): Promise<TestCaseLabel[]> => {
  const response = await api.get<TestCaseLabel[]>(`${BASE_URL}/projects/${projectId}/labels`);
  return response.data;
};

/**
 * Обновить лейбл
 */
export const updateLabel = async (labelId: string, request: CreateLabelRequest): Promise<TestCaseLabel> => {
  const response = await api.put<TestCaseLabel>(`${BASE_URL}/labels/${labelId}`, request);
  return response.data;
};

/**
 * Удалить лейбл
 */
export const deleteLabel = async (projectId: string, labelId: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/projects/${projectId}/labels/${labelId}`);
};

// ==================== Bulk Operations API ====================

/**
 * Выполнить массовую операцию
 */
export const executeBulkOperation = async (
  projectId: string,
  request: BulkOperationRequest
): Promise<BulkOperation> => {
  const response = await api.post<BulkOperation>(`${BASE_URL}/projects/${projectId}/bulk`, request);
  return response.data;
};

/**
 * Получить статус операции
 */
export const getOperationStatus = async (operationId: string): Promise<BulkOperation> => {
  const response = await api.get<BulkOperation>(`${BASE_URL}/bulk/${operationId}`);
  return response.data;
};

/**
 * Получить историю массовых операций
 */
export const getOperationHistory = async (projectId: string): Promise<BulkOperation[]> => {
  const response = await api.get<BulkOperation[]>(`${BASE_URL}/projects/${projectId}/bulk/history`);
  return response.data;
};

// ==================== Analytics API ====================

/**
 * Получить аналитику проекта
 */
export const getProjectAnalytics = async (projectId: string): Promise<ProjectAnalytics> => {
  const response = await api.get<ProjectAnalytics>(`${BASE_URL}/projects/${projectId}/analytics`);
  return response.data;
};

/**
 * Получить дашборд проекта
 */
export const getProjectDashboard = async (projectId: string): Promise<DashboardData> => {
  const response = await api.get<DashboardData>(`${BASE_URL}/projects/${projectId}/dashboard`);
  return response.data;
};

// ==================== Clone API ====================

/**
 * Клонировать тест-кейс
 */
export const cloneTestCase = async (request: CloneRequest): Promise<CloneResponse> => {
  const response = await api.post<CloneResponse>(`${BASE_URL}/clone`, request);
  return response.data;
};

// ==================== Quick Edit API ====================

/**
 * Быстрое редактирование поля
 */
export const quickEdit = async (request: QuickEditRequest): Promise<QuickEditResponse> => {
  const response = await api.patch<QuickEditResponse>(`${BASE_URL}/quick-edit`, request);
  return response.data;
};
