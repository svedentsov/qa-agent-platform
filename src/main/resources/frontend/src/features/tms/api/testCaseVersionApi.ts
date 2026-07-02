import { api } from '../../../api';
import { TestCaseVersion, VersionDiff } from '../types';

const BASE_URL = '/tms';

/**
 * Получить все версии тест-кейса
 */
export const getVersions = async (testCaseId: string): Promise<TestCaseVersion[]> => {
  const response = await api.get<TestCaseVersion[]>(`${BASE_URL}/test-cases/${testCaseId}/versions`);
  return response.data;
};

/**
 * Получить конкретную версию тест-кейса
 */
export const getVersion = async (testCaseId: string, versionNumber: number): Promise<TestCaseVersion> => {
  const response = await api.get<TestCaseVersion>(`${BASE_URL}/test-cases/${testCaseId}/versions/${versionNumber}`);
  return response.data;
};

/**
 * Получить текущую версию тест-кейса
 */
export const getCurrentVersion = async (testCaseId: string): Promise<TestCaseVersion> => {
  const response = await api.get<TestCaseVersion>(`${BASE_URL}/test-cases/${testCaseId}/versions/current`);
  return response.data;
};

/**
 * Сравнить две версии
 */
export const compareVersions = async (
  testCaseId: string,
  version1: number,
  version2: number
): Promise<VersionDiff> => {
  const response = await api.get<VersionDiff>(`${BASE_URL}/test-cases/${testCaseId}/versions/compare`, {
    params: { version1, version2 },
  });
  return response.data;
};

/**
 * Восстановить версию
 */
export const restoreVersion = async (testCaseId: string, versionNumber: number): Promise<TestCaseVersion> => {
  const response = await api.post<TestCaseVersion>(`${BASE_URL}/test-cases/${testCaseId}/versions/${versionNumber}/restore`);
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
  const response = await api.get<string>(`${BASE_URL}/test-cases/${testCaseId}/versions/diff`, {
    params: { fromVersion, toVersion },
  });
  return response.data;
};
