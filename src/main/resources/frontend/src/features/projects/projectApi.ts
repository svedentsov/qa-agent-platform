import { api } from '../../api';
import type { Project, ProjectFormData, ProjectStatusFilter } from './projectTypes';

const BASE_URL = '/projects';

export const getProjects = async (status: ProjectStatusFilter, q?: string): Promise<Project[]> => {
  const response = await api.get<Project[]>(BASE_URL, { params: { status, q } });
  return response.data;
};

export const getProject = async (id: string): Promise<Project> => {
  const response = await api.get<Project>(`${BASE_URL}/${id}`);
  return response.data;
};

export const createProject = async (data: ProjectFormData): Promise<Project> => {
  const response = await api.post<Project>(BASE_URL, data);
  return response.data;
};

export const updateProject = async (id: string, data: ProjectFormData): Promise<Project> => {
  const response = await api.patch<Project>(`${BASE_URL}/${id}`, data);
  return response.data;
};

export const archiveProject = async (id: string): Promise<void> => {
  await api.post(`${BASE_URL}/${id}/archive`);
};

export const restoreProject = async (id: string): Promise<void> => {
  await api.post(`${BASE_URL}/${id}/restore`);
};
