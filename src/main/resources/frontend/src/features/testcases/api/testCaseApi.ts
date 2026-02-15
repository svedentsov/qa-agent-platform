import { api } from '../../../api';
import {
  TestCaseProject,
  TestCaseSource,
  ChecklistDraft,
  TestCase,
  CreateProjectRequest,
  ImportFromConfluenceRequest,
  CreateTestCaseRequest,
  UpdateTestCaseRequest,
  UpdateDraftRequest,
  ReviewRequest,
  GenerateDraftRequest,
  GenerateTestCasesRequest
} from '../types';

const BASE_URL = '/test-cases';

// Projects
export const getProjects = async (): Promise<TestCaseProject[]> => {
  const response = await api.get(`${BASE_URL}/projects`);
  return response.data;
};

export const getActiveProjects = async (): Promise<TestCaseProject[]> => {
  const response = await api.get(`${BASE_URL}/projects/active`);
  return response.data;
};

export const getProject = async (id: string): Promise<TestCaseProject> => {
  const response = await api.get(`${BASE_URL}/projects/${id}`);
  return response.data;
};

export const createProject = async (data: CreateProjectRequest): Promise<TestCaseProject> => {
  const response = await api.post(`${BASE_URL}/projects`, data);
  return response.data;
};

export const archiveProject = async (id: string): Promise<void> => {
  await api.post(`${BASE_URL}/projects/${id}/archive`);
};

export const unarchiveProject = async (id: string): Promise<void> => {
  await api.post(`${BASE_URL}/projects/${id}/unarchive`);
};

export const updateProject = async (id: string, data: Partial<CreateProjectRequest>): Promise<TestCaseProject> => {
  const response = await api.put(`${BASE_URL}/projects/${id}`, data);
  return response.data;
};

export const deleteProject = async (id: string): Promise<void> => {
  await api.delete(`${BASE_URL}/projects/${id}`);
};

// Sources
export const importFromConfluence = async (data: ImportFromConfluenceRequest): Promise<TestCaseSource> => {
  const response = await api.post(`${BASE_URL}/import/confluence`, data);
  return response.data;
};

export const getSourcesByProject = async (projectId: string): Promise<TestCaseSource[]> => {
  const response = await api.get(`${BASE_URL}/projects/${projectId}/sources`);
  return response.data;
};

export const deleteSource = async (sourceId: string): Promise<void> => {
  await api.delete(`${BASE_URL}/sources/${sourceId}`);
};

// Drafts
export const getDraft = async (id: string): Promise<ChecklistDraft> => {
  const response = await api.get(`${BASE_URL}/drafts/${id}`);
  return response.data;
};

export const getDraftsByProject = async (projectId: string): Promise<ChecklistDraft[]> => {
  const response = await api.get(`${BASE_URL}/projects/${projectId}/drafts`);
  return response.data;
};

export const updateDraft = async (id: string, data: UpdateDraftRequest): Promise<ChecklistDraft> => {
  const response = await api.put(`${BASE_URL}/drafts/${id}`, data);
  return response.data;
};

export const reviewDraft = async (id: string, data: ReviewRequest): Promise<ChecklistDraft> => {
  const response = await api.post(`${BASE_URL}/drafts/${id}/review`, data);
  return response.data;
};

export const submitDraftForDetailing = async (id: string, data?: GenerateTestCasesRequest): Promise<void> => {
  await api.post(`${BASE_URL}/drafts/${id}/submit`, data || {});
};

export const generateDraft = async (sourceId: string, data: GenerateDraftRequest): Promise<void> => {
  await api.post(`${BASE_URL}/drafts/${sourceId}/generate`, data);
};

export const generateTestCasesFromDraft = async (draftId: string, data: GenerateTestCasesRequest): Promise<void> => {
  await api.post(`${BASE_URL}/drafts/${draftId}/generate-test-cases`, data);
};

// Test Cases
export const getTestCase = async (id: string): Promise<TestCase> => {
  const response = await api.get(`${BASE_URL}/${id}`);
  return response.data;
};

export const getTestCasesByProject = async (projectId: string, page = 0, size = 20): Promise<TestCase[]> => {
  const response = await api.get(`${BASE_URL}/projects/${projectId}/test-cases`);
  return response.data;
};

export const getTestCasesByDraft = async (draftId: string): Promise<TestCase[]> => {
  const response = await api.get(`${BASE_URL}/drafts/${draftId}/test-cases`);
  return response.data;
};

export const createTestCase = async (data: CreateTestCaseRequest): Promise<TestCase> => {
  const response = await api.post(BASE_URL, data);
  return response.data;
};

export const updateTestCase = async (id: string, data: UpdateTestCaseRequest): Promise<TestCase> => {
  const response = await api.put(`${BASE_URL}/${id}`, data);
  return response.data;
};

export const reviewTestCase = async (id: string, data: ReviewRequest): Promise<TestCase> => {
  const response = await api.post(`${BASE_URL}/${id}/review`, data);
  return response.data;
};

export const deleteTestCase = async (id: string): Promise<void> => {
  await api.delete(`${BASE_URL}/${id}`);
};

// Workflow
export const getPendingReviews = async (): Promise<number> => {
  const response = await api.get(`${BASE_URL}/pending-reviews`);
  return response.data;
};
