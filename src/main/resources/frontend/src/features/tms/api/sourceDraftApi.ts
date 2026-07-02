import { api } from '../../../api';
import {
  ChecklistDraft,
  GenerateDraftRequest,
  GenerateTestCasesRequest,
  ImportFromConfluenceRequest,
  ImportFromKnowledgeRequest,
  ReviewRequest,
  TestCase,
  TestCaseSource,
  UpdateDraftRequest,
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

export const getDraft = async (id: string): Promise<ChecklistDraft> => {
  const response = await api.get<ChecklistDraft>(`${BASE_URL}/drafts/${id}`);
  return response.data;
};

export const getDraftsByProject = async (projectId: string): Promise<ChecklistDraft[]> => {
  const response = await api.get<ChecklistDraft[]>(`${BASE_URL}/projects/${projectId}/drafts`);
  return response.data;
};

export const updateDraft = async (id: string, data: UpdateDraftRequest): Promise<ChecklistDraft> => {
  const response = await api.put<ChecklistDraft>(`${BASE_URL}/drafts/${id}`, data);
  return response.data;
};

export const reviewDraft = async (id: string, data: ReviewRequest): Promise<ChecklistDraft> => {
  const response = await api.post<ChecklistDraft>(`${BASE_URL}/drafts/${id}/review`, data);
  return response.data;
};

export const submitDraftForDetailing = async (id: string, data?: GenerateTestCasesRequest): Promise<void> => {
  await api.post<void>(`${BASE_URL}/drafts/${id}/submit`, data || {});
};

export const generateDraft = async (sourceId: string, data: GenerateDraftRequest): Promise<void> => {
  await api.post<void>(`${BASE_URL}/sources/${sourceId}/generate-draft`, data);
};

export const getTestCasesBySource = async (sourceId: string): Promise<TestCase[]> => {
  const response = await api.get<TestCase[]>(`${BASE_URL}/sources/${sourceId}/test-cases`);
  return response.data;
};

export interface GenerateTestCasesAcceptedResponse {
  message: string;
  draftId: string;
  status: 'IN_PROGRESS' | string;
}

export const generateTestCasesFromDraft = async (
  draftId: string,
  data: GenerateTestCasesRequest
): Promise<GenerateTestCasesAcceptedResponse> => {
  const response = await api.post<GenerateTestCasesAcceptedResponse>(
    `${BASE_URL}/drafts/${draftId}/generate-test-cases`,
    data
  );
  return response.data;
};
