import { api } from '../../../api';
import { TestCaseVersion } from '../types';

const BASE_URL = '/tms';

/**
 * Получить все версии тест-кейса
 */
export const getVersions = async (testCaseId: string): Promise<TestCaseVersion[]> => {
  const response = await api.get(`${BASE_URL}/test-cases/${testCaseId}/versions`);
  return response.data;
};

/**
 * Получить конкретную версию тест-кейса
 */
export const getVersion = async (testCaseId: string, versionNumber: number): Promise<TestCaseVersion> => {
  const response = await api.get(`${BASE_URL}/test-cases/${testCaseId}/versions/${versionNumber}`);
  return response.data;
};

/**
 * Получить текущую версию тест-кейса
 */
export const getCurrentVersion = async (testCaseId: string): Promise<TestCaseVersion> => {
  const response = await api.get(`${BASE_URL}/test-cases/${testCaseId}/versions/current`);
  return response.data;
};

/**
 * Сравнить две версии
 */
export const compareVersions = async (
  testCaseId: string,
  fromVersion: number,
  toVersion: number
): Promise<{ from: TestCaseVersion; to: TestCaseVersion; diff: any }> => {
  const response = await api.get(`${BASE_URL}/test-cases/${testCaseId}/versions/compare`, {
    params: { fromVersion, toVersion },
  });
  return response.data;
};

/**
 * Восстановить версию
 */
export const restoreVersion = async (testCaseId: string, versionNumber: number): Promise<TestCaseVersion> => {
  const response = await api.post(`${BASE_URL}/test-cases/${testCaseId}/versions/${versionNumber}/restore`);
  return response.data;
};

/**
 * Получить diff между версиями
 */
export const getVersionDiff = async (
  testCaseId: string,
  fromVersion: number,
  toVersion: number
): Promise<string> => {
  const response = await api.get(`${BASE_URL}/test-cases/${testCaseId}/versions/diff`, {
    params: { fromVersion, toVersion },
  });
  return response.data;
};