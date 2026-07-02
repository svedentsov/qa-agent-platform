import { api } from '../../../api';
import {
  ProjectAnalytics,
  DashboardData,
  QualityMetrics,
  CoverageReport,
  TestCaseStatistics,
  TrendAnalysis
} from '../types';

const BASE_URL = '/tms/analytics';

// ==================== Project Analytics ====================

/**
 * Получить аналитику проекта
 */
export const getProjectAnalytics = async (projectId: string): Promise<ProjectAnalytics> => {
  const response = await api.get<ProjectAnalytics>(`${BASE_URL}/project/${projectId}`);
  return response.data;
};

/**
 * Получить данные для дашборда
 */
export const getDashboardData = async (projectId: string): Promise<DashboardData> => {
  const response = await api.get<DashboardData>(`${BASE_URL}/project/${projectId}/dashboard`);
  return response.data;
};

/**
 * Получить метрики качества
 */
export const getQualityMetrics = async (projectId: string): Promise<QualityMetrics> => {
  const response = await api.get<QualityMetrics>(`${BASE_URL}/project/${projectId}/quality`);
  return response.data;
};

// ==================== Coverage Analytics ====================

/**
 * Получить отчёт по покрытию
 */
export const getCoverageReport = async (projectId: string): Promise<CoverageReport> => {
  const response = await api.get<CoverageReport>(`${BASE_URL}/project/${projectId}/coverage`);
  return response.data;
};

// ==================== Test Case Analytics ====================

/**
 * Получить статистику тест-кейса
 */
export const getTestCaseStatistics = async (testCaseId: string): Promise<TestCaseStatistics> => {
  const response = await api.get<TestCaseStatistics>(`${BASE_URL}/test-case/${testCaseId}/statistics`);
  return response.data;
};

/**
 * Получить историю выполнения тест-кейса
 */
export const getExecutionHistory = async (testCaseId: string, limit = 10): Promise<unknown[]> => {
  const response = await api.get<unknown[]>(`${BASE_URL}/test-case/${testCaseId}/history`, {
    params: { limit }
  });
  return response.data;
};

// ==================== Trends ====================

/**
 * Получить тренд процента проходов
 */
export const getPassRateTrend = async (projectId: string, days = 30): Promise<TrendAnalysis> => {
  const response = await api.get<TrendAnalysis>(`${BASE_URL}/project/${projectId}/trends/pass-rate`, {
    params: { days }
  });
  return response.data;
};
