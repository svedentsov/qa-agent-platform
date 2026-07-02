import { api } from '../../../api';
import { CreateSpaceRequest, KnowledgeSpace, UpdateSpaceRequest } from '../types/space.types';

const BASE_URL = '/knowledge/spaces';

export const getSpaces = async (): Promise<KnowledgeSpace[]> => {
  const response = await api.get<KnowledgeSpace[]>(BASE_URL);
  return response.data;
};

export const getActiveSpaces = async (): Promise<KnowledgeSpace[]> => {
  const response = await api.get<KnowledgeSpace[]>(`${BASE_URL}/active`);
  return response.data;
};

export const getSpace = async (id: string): Promise<KnowledgeSpace> => {
  const response = await api.get<KnowledgeSpace>(`${BASE_URL}/${id}`);
  return response.data;
};

export const createSpace = async (data: CreateSpaceRequest): Promise<KnowledgeSpace> => {
  const response = await api.post<KnowledgeSpace>(BASE_URL, data);
  return response.data;
};

export const createSpaceQuick = async (): Promise<KnowledgeSpace> => {
  const response = await api.post<KnowledgeSpace>(`${BASE_URL}/quick`);
  return response.data;
};

export const updateSpace = async (id: string, data: UpdateSpaceRequest): Promise<KnowledgeSpace> => {
  const response = await api.put<KnowledgeSpace>(`${BASE_URL}/${id}`, data);
  return response.data;
};

export const deleteSpace = async (id: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/${id}`);
};

export const archiveSpace = async (id: string): Promise<KnowledgeSpace> => {
  const response = await api.post<KnowledgeSpace>(`${BASE_URL}/${id}/archive`);
  return response.data;
};

export const unarchiveSpace = async (id: string): Promise<KnowledgeSpace> => {
  const response = await api.post<KnowledgeSpace>(`${BASE_URL}/${id}/unarchive`);
  return response.data;
};

export const getPageIdsBySpace = async (spaceId: string): Promise<string[]> => {
  const response = await api.get<string[]>(`${BASE_URL}/${spaceId}/pages`);
  return response.data;
};

export const getFileIdsBySpace = async (spaceId: string): Promise<string[]> => {
  const response = await api.get<string[]>(`${BASE_URL}/${spaceId}/files`);
  return response.data;
};
