import { api } from '../../../api';
import {
  CreateProjectRequest,
  TestCaseProject,
} from '../types';

const BASE_URL = '/tms';

export const getProjects = async (): Promise<TestCaseProject[]> => {
  const response = await api.get<TestCaseProject[]>(`${BASE_URL}/projects`);
  return response.data;
};

export const getActiveProjects = async (): Promise<TestCaseProject[]> => {
  const response = await api.get<TestCaseProject[]>(`${BASE_URL}/projects/active`);
  return response.data;
};

export const getProject = async (id: string): Promise<TestCaseProject> => {
  const response = await api.get<TestCaseProject>(`${BASE_URL}/projects/${id}`);
  return response.data;
};

export const createProject = async (data: CreateProjectRequest): Promise<TestCaseProject> => {
  const response = await api.post<TestCaseProject>(`${BASE_URL}/projects`, data);
  return response.data;
};

export const createProjectQuick = async (): Promise<TestCaseProject> => {
  const response = await api.post<TestCaseProject>(`${BASE_URL}/projects/quick`);
  return response.data;
};

export const archiveProject = async (id: string): Promise<void> => {
  await api.post<void>(`${BASE_URL}/projects/${id}/archive`);
};

export const unarchiveProject = async (id: string): Promise<void> => {
  await api.post<void>(`${BASE_URL}/projects/${id}/unarchive`);
};

export const updateProject = async (id: string, data: Partial<CreateProjectRequest>): Promise<TestCaseProject> => {
  const response = await api.put<TestCaseProject>(`${BASE_URL}/projects/${id}`, data);
  return response.data;
};

export const deleteProject = async (id: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/projects/${id}`);
};

export const reorderProjects = async (projectIds: string[]): Promise<void> => {
  await api.put<void>(`${BASE_URL}/projects/reorder`, projectIds);
};
