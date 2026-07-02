import { api } from '../../../api';
import {
  TestCaseComment,
  CommentTypeType
} from '../types';

const BASE_URL = '/tms';

// ==================== Comment CRUD ====================

export interface CreateCommentRequest {
  parentCommentId?: string;
  content: string;
  type?: CommentTypeType;
  mentions?: string[];
}

export interface UpdateCommentRequest {
  content: string;
}

/**
 * Создать комментарий к тест-кейсу
 */
export const createComment = async (testCaseId: string, request: CreateCommentRequest): Promise<TestCaseComment> => {
  const response = await api.post<TestCaseComment>(`${BASE_URL}/test-cases/${testCaseId}/comments`, request);
  return response.data;
};

/**
 * Получить комментарий по ID
 */
export const getComment = async (id: string): Promise<TestCaseComment> => {
  const response = await api.get<TestCaseComment>(`${BASE_URL}/comments/${id}`);
  return response.data;
};

/**
 * Получить все комментарии тест-кейса
 */
export const getCommentsByTestCase = async (testCaseId: string): Promise<TestCaseComment[]> => {
  const response = await api.get<TestCaseComment[]>(`${BASE_URL}/test-cases/${testCaseId}/comments`);
  return response.data;
};

/**
 * Получить корневые комментарии (без ответов)
 */
export const getRootComments = async (testCaseId: string): Promise<TestCaseComment[]> => {
  const response = await api.get<TestCaseComment[]>(`${BASE_URL}/test-cases/${testCaseId}/comments/root`);
  return response.data;
};

/**
 * Получить ответы на комментарий
 */
export const getReplies = async (parentCommentId: string): Promise<TestCaseComment[]> => {
  const response = await api.get<TestCaseComment[]>(`${BASE_URL}/comments/${parentCommentId}/replies`);
  return response.data;
};

/**
 * Обновить комментарий
 */
export const updateComment = async (id: string, request: UpdateCommentRequest): Promise<TestCaseComment> => {
  const response = await api.put<TestCaseComment>(`${BASE_URL}/comments/${id}`, request);
  return response.data;
};

/**
 * Удалить комментарий
 */
export const deleteComment = async (id: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/comments/${id}`);
};

// ==================== Resolution ====================

/**
 * Разрешить вопрос
 */
export const resolveComment = async (id: string): Promise<TestCaseComment> => {
  const response = await api.post<TestCaseComment>(`${BASE_URL}/comments/${id}/resolve`);
  return response.data;
};

/**
 * Получить открытые вопросы
 */
export const getOpenQuestions = async (testCaseId: string): Promise<TestCaseComment[]> => {
  const response = await api.get<TestCaseComment[]>(`${BASE_URL}/test-cases/${testCaseId}/questions/open`);
  return response.data;
};

// ==================== Mentions ====================

/**
 * Получить комментарии с упоминанием пользователя
 */
export const getCommentsWithMention = async (username: string): Promise<TestCaseComment[]> => {
  const response = await api.get<TestCaseComment[]>(`${BASE_URL}/comments/mentions/${username}`);
  return response.data;
};

// ==================== Reactions ====================

/**
 * Добавить реакцию на комментарий
 */
export const addReaction = async (commentId: string, reaction: string): Promise<TestCaseComment> => {
  const response = await api.post<TestCaseComment>(`${BASE_URL}/comments/${commentId}/reactions`, { reaction });
  return response.data;
};

/**
 * Удалить реакцию с комментария
 */
export const removeReaction = async (commentId: string, reaction: string): Promise<TestCaseComment> => {
  const response = await api.delete<TestCaseComment>(`${BASE_URL}/comments/${commentId}/reactions`, {
    params: { reaction }
  });
  return response.data;
};

// ==================== Statistics ====================

/**
 * Получить количество комментариев
 */
export const getCommentCount = async (testCaseId: string): Promise<number> => {
  const response = await api.get<number>(`${BASE_URL}/test-cases/${testCaseId}/comments/count`);
  return response.data;
};

/**
 * Получить количество открытых вопросов
 */
export const getOpenQuestionsCount = async (testCaseId: string): Promise<number> => {
  const response = await api.get<number>(`${BASE_URL}/test-cases/${testCaseId}/questions/count`);
  return response.data;
};

/**
 * Получить недавние комментарии проекта
 */
export const getRecentComments = async (projectId: string, limit = 20): Promise<TestCaseComment[]> => {
  const response = await api.get<TestCaseComment[]>(`${BASE_URL}/projects/${projectId}/comments/recent`, {
    params: { limit }
  });
  return response.data;
};
