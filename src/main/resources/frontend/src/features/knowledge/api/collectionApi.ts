/**
 * API для работы с коллекциями базы знаний
 */
import { api } from '../../../api';
import {
  KnowledgeCollection,
  CreateCollectionRequest,
  UpdateCollectionRequest,
  AddItemToCollectionRequest,
  ItemType
} from '../types/collection.types';

const BASE_URL = '/knowledge/collections';

export const getCollections = async (): Promise<KnowledgeCollection[]> => {
  const response = await api.get(BASE_URL);
  return response.data;
};

export const getActiveCollections = async (): Promise<KnowledgeCollection[]> => {
  const response = await api.get(`${BASE_URL}/active`);
  return response.data;
};

export const getCollection = async (id: string): Promise<KnowledgeCollection> => {
  const response = await api.get(`${BASE_URL}/${id}`);
  return response.data;
};

export const createCollection = async (data: CreateCollectionRequest): Promise<KnowledgeCollection> => {
  const response = await api.post(BASE_URL, data);
  return response.data;
};

export const createCollectionQuick = async (): Promise<KnowledgeCollection> => {
  const response = await api.post(`${BASE_URL}/quick`);
  return response.data;
};

export const updateCollection = async (id: string, data: UpdateCollectionRequest): Promise<KnowledgeCollection> => {
  const response = await api.put(`${BASE_URL}/${id}`, data);
  return response.data;
};

export const deleteCollection = async (id: string): Promise<void> => {
  await api.delete(`${BASE_URL}/${id}`);
};

export const archiveCollection = async (id: string): Promise<KnowledgeCollection> => {
  const response = await api.post(`${BASE_URL}/${id}/archive`);
  return response.data;
};

export const unarchiveCollection = async (id: string): Promise<KnowledgeCollection> => {
  const response = await api.post(`${BASE_URL}/${id}/unarchive`);
  return response.data;
};

export const addItemToCollection = async (collectionId: string, data: AddItemToCollectionRequest): Promise<void> => {
  await api.post(`${BASE_URL}/${collectionId}/items`, data);
};

export const removeItemFromCollection = async (
  collectionId: string,
  itemId: string,
  type: ItemType
): Promise<void> => {
  await api.delete(`${BASE_URL}/${collectionId}/items/${itemId}?type=${type}`);
};

export const isItemInCollection = async (
  collectionId: string,
  itemId: string,
  type: ItemType
): Promise<boolean> => {
  const response = await api.get(`${BASE_URL}/${collectionId}/items/check?itemId=${itemId}&type=${type}`);
  return response.data;
};

export const getPageIdsByCollection = async (collectionId: string): Promise<string[]> => {
  const response = await api.get(`${BASE_URL}/${collectionId}/pages`);
  return response.data;
};

export const getFileIdsByCollection = async (collectionId: string): Promise<string[]> => {
  const response = await api.get(`${BASE_URL}/${collectionId}/files`);
  return response.data;
};
