import { api } from '../../../api';
import {
  TestCaseTemplate,
  TestCaseStep,
  TemplateCategoryType,
  TestCaseTypeType
} from '../types';

const BASE_URL = '/tms/templates';

// ==================== Template CRUD ====================

export interface CreateTemplateRequest {
  name: string;
  description?: string;
  category: TemplateCategoryType;
  testType: TestCaseTypeType;
  isDefault?: boolean;
  templateContent: {
    title?: string;
    description?: string;
    preconditions?: string;
    steps?: TestCaseStep[];
    expectedResult?: string;
    tags?: string[];
  };
}

export interface UpdateTemplateRequest {
  name?: string;
  description?: string;
  category?: TemplateCategoryType;
  testType?: TestCaseTypeType;
  isDefault?: boolean;
  templateContent?: {
    title?: string;
    description?: string;
    preconditions?: string;
    steps?: TestCaseStep[];
    expectedResult?: string;
    tags?: string[];
  };
}

/**
 * Создать новый шаблон
 */
export const createTemplate = async (request: CreateTemplateRequest): Promise<TestCaseTemplate> => {
  const response = await api.post<TestCaseTemplate>(BASE_URL, request);
  return response.data;
};

/**
 * Получить все активные шаблоны
 */
export const getAllTemplates = async (): Promise<TestCaseTemplate[]> => {
  const response = await api.get<TestCaseTemplate[]>(BASE_URL);
  return response.data;
};

/**
 * Получить шаблон по ID
 */
export const getTemplate = async (id: string): Promise<TestCaseTemplate> => {
  const response = await api.get<TestCaseTemplate>(`${BASE_URL}/${id}`);
  return response.data;
};

/**
 * Получить шаблоны по категории
 */
export const getTemplatesByCategory = async (category: TemplateCategoryType): Promise<TestCaseTemplate[]> => {
  const response = await api.get<TestCaseTemplate[]>(`${BASE_URL}/category/${category}`);
  return response.data;
};

/**
 * Получить шаблоны по типу теста
 */
export const getTemplatesByType = async (type: TestCaseTypeType): Promise<TestCaseTemplate[]> => {
  const response = await api.get<TestCaseTemplate[]>(`${BASE_URL}/type/${type}`);
  return response.data;
};

/**
 * Получить шаблон по умолчанию для типа теста
 */
export const getDefaultTemplate = async (type: TestCaseTypeType): Promise<TestCaseTemplate | null> => {
  const response = await api.get<TestCaseTemplate | null>(`${BASE_URL}/default/${type}`);
  return response.data;
};

/**
 * Обновить шаблон
 */
export const updateTemplate = async (id: string, request: UpdateTemplateRequest): Promise<TestCaseTemplate> => {
  const response = await api.put<TestCaseTemplate>(`${BASE_URL}/${id}`, request);
  return response.data;
};

/**
 * Деактивировать шаблон
 */
export const deactivateTemplate = async (id: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/${id}`);
};
