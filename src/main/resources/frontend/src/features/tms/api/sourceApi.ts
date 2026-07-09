import { api } from '../../../api';
import {
  ImportFromConfluenceRequest,
  ImportFromKnowledgeRequest,
  TestCase,
  TestCaseSource,
} from '../types';

const BASE_URL = '/tms';

export const importFromConfluence = async (data: ImportFromConfluenceRequest): Promise<TestCaseSource> => {
  const response = await api.post<TestCaseSource>(`${BASE_URL}/import/confluence`, data);
  return response.data;
};

export const importFromKnowledge = async (data: ImportFromKnowledgeRequest): Promise<TestCaseSource> => {
  const response = await api.post<TestCaseSource>(`${BASE_URL}/import/knowledge`, data);
  return response.data;
};

export const getSourcesByProject = async (projectId: string): Promise<TestCaseSource[]> => {
  const response = await api.get<TestCaseSource[]>(`${BASE_URL}/projects/${projectId}/sources`);
  return response.data;
};

export const deleteSource = async (sourceId: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/sources/${sourceId}`);
};

export const getTestCasesBySource = async (sourceId: string): Promise<TestCase[]> => {
  const response = await api.get<TestCase[]>(`${BASE_URL}/sources/${sourceId}/test-cases`);
  return response.data;
};
