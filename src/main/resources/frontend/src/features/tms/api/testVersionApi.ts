import { api } from '../../../api';
import {
  TestCase,
  TestCaseVersion,
  VersionDiff
} from '../types';

const BASE_URL = '/tms/test-cases';

/**
 * Получить историю версий тест-кейса
 */
export const getVersionHistory = async (testCaseId: string): Promise<TestCaseVersion[]> => {
  const response = await api.get<TestCaseVersion[]>(`${BASE_URL}/${testCaseId}/versions`);
  return response.data;
};

/**
 * Получить конкретную версию тест-кейса
 */
export const getVersion = async (testCaseId: string, versionNumber: number): Promise<TestCaseVersion> => {
  const response = await api.get<TestCaseVersion>(`${BASE_URL}/${testCaseId}/versions/${versionNumber}`);
  return response.data;
};

/**
 * Получить последнюю версию тест-кейса
 */
export const getLatestVersion = async (testCaseId: string): Promise<TestCaseVersion | null> => {
  const response = await api.get<TestCaseVersion | undefined>(`${BASE_URL}/${testCaseId}/versions/latest`);
  return response.data ?? null;
};

/**
 * Получить первую версию тест-кейса
 */
export const getFirstVersion = async (testCaseId: string): Promise<TestCaseVersion | null> => {
  const response = await api.get<TestCaseVersion | undefined>(`${BASE_URL}/${testCaseId}/versions/first`);
  return response.data ?? null;
};

/**
 * Получить количество версий тест-кейса
 */
export const getVersionCount = async (testCaseId: string): Promise<number> => {
  const response = await api.get<number>(`${BASE_URL}/${testCaseId}/versions/count`);
  return response.data;
};

// ==================== Version Comparison ====================

/**
 * Сравнить две версии тест-кейса
 */
export const compareVersions = async (
  testCaseId: string,
  version1: number,
  version2: number
): Promise<VersionDiff> => {
  const response = await api.get<VersionDiff>(`${BASE_URL}/${testCaseId}/versions/compare`, {
    params: { version1, version2 }
  });
  return response.data;
};

// ==================== Restore ====================

/**
 * Восстановить версию тест-кейса
 */
export const restoreVersion = async (testCaseId: string, versionNumber: number): Promise<TestCase> => {
  const response = await api.post<TestCase>(`${BASE_URL}/${testCaseId}/versions/${versionNumber}/restore`);
  return response.data;
};

// ==================== Navigation ====================

/**
 * Получить предыдущую версию
 */
export const getPreviousVersion = async (testCaseId: string, versionNumber: number): Promise<TestCaseVersion | null> => {
  const response = await api.get<TestCaseVersion | undefined>(`${BASE_URL}/${testCaseId}/versions/${versionNumber}/previous`);
  return response.data ?? null;
};

/**
 * Получить следующую версию
 */
export const getNextVersion = async (testCaseId: string, versionNumber: number): Promise<TestCaseVersion | null> => {
  const response = await api.get<TestCaseVersion | undefined>(`${BASE_URL}/${testCaseId}/versions/${versionNumber}/next`);
  return response.data ?? null;
};
