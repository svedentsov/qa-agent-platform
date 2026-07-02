import { api } from '../../../api';
import {
  CreateTestCaseRequest,
  ReviewRequest,
  TestCase,
  UpdateTestCaseRequest,
} from '../types';

const BASE_URL = '/tms';
const TEST_CASES_URL = '/tms/test-cases';

export const getTestCase = async (id: string): Promise<TestCase> => {
  const response = await api.get<TestCase>(`${TEST_CASES_URL}/${id}`);
  return response.data;
};

export const testCaseExists = async (id: string): Promise<boolean> => {
  const response = await api.get<boolean>(`${TEST_CASES_URL}/${id}/exists`);
  return response.data;
};

export const getTestCasesByProject = async (projectId: string, page = 0, size = 20): Promise<TestCase[]> => {
  const response = await api.get<TestCase[]>(`${BASE_URL}/projects/${projectId}/test-cases`);
  return response.data;
};

export const getTestCasesByDraft = async (draftId: string): Promise<TestCase[]> => {
  const response = await api.get<TestCase[]>(`${BASE_URL}/drafts/${draftId}/test-cases`);
  return response.data;
};

export const createTestCase = async (data: CreateTestCaseRequest): Promise<TestCase> => {
  const response = await api.post<TestCase>(TEST_CASES_URL, data);
  return response.data;
};

export const updateTestCase = async (id: string, data: UpdateTestCaseRequest): Promise<TestCase> => {
  const response = await api.put<TestCase>(`${TEST_CASES_URL}/${id}`, data);
  return response.data;
};

export const reviewTestCase = async (id: string, data: ReviewRequest): Promise<TestCase> => {
  const response = await api.post<TestCase>(`${TEST_CASES_URL}/${id}/review`, data);
  return response.data;
};

export const deleteTestCase = async (id: string): Promise<void> => {
  await api.delete<void>(`${TEST_CASES_URL}/${id}`);
};

export interface CloneRequest {
  sourceTestCaseId: string;
  newTitle?: string;
  copyLabels?: boolean;
  copyAttachments?: boolean;
}

export interface CloneResponse {
  originalId: string;
  clonedId: string;
  clonedTitle: string;
}

export const cloneTestCase = async (request: CloneRequest): Promise<CloneResponse> => {
  const response = await api.post<CloneResponse>(`${BASE_URL}/clone`, {
    sourceTestCaseId: request.sourceTestCaseId,
    newTitle: request.newTitle,
    copyLabels: request.copyLabels ?? true,
    copyAttachments: request.copyAttachments ?? true,
  });
  return response.data;
};
