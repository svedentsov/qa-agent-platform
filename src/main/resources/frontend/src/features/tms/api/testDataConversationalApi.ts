import { api } from '../../../api';

const BASE_URL = '/tms/test-data/conversational';

// ==================== Types ====================

export interface ClarifyingQuestion {
  id: string;
  question: string;
  options?: string[];
  required?: boolean;
}

export interface FieldDefinition {
  name: string;
  type: string;
  constraints?: string;
  sample?: any;
  required?: boolean;
  defaultValue?: any;
}

export interface DataSchema {
  fields: FieldDefinition[];
  description?: string;
  constraints?: Record<string, any>;
}

export interface SessionResponse {
  sessionId: string;
  status: 'ACTIVE' | 'GENERATING' | 'COMPLETED' | 'EXPORTED' | 'EXPIRED';
  createdAt: string;
  lastActivityAt: string;
  readyForGeneration: boolean;
  generatedCount?: number;
}

export interface ChatResponse {
  action: 'INITIAL_REQUEST' | 'CLARIFICATION' | 'MODIFICATION' | 'GENERATION' | 'EXPORT' | 'ERROR';
  message: string;
  understanding?: string;
  clarifyingQuestions?: ClarifyingQuestion[];
  dataPreview?: Record<string, any>[];
  readyForGeneration: boolean;
  error?: string;
}

export interface GenerationResponse {
  success: boolean;
  message: string;
  data?: Record<string, any>[];
  count?: number;
  error?: string;
}

export interface DataVariation {
  name: string;
  type: 'POSITIVE' | 'NEGATIVE' | 'BOUNDARY' | 'EDGE_CASE';
  data: Record<string, any>;
  description: string;
}

export interface FieldRequirement {
  name: string;
  type: string;
  constraints?: string;
  source: 'EXISTING' | 'GENERATE' | 'MANUAL';
}

export interface DatasetReference {
  datasetId: string;
  name: string;
  relevanceScore: number;
  matchingFields: string[];
}

export interface DataBinding {
  bindingId: string;
  testCaseId: string;
  requiredFields: FieldRequirement[];
  suggestedDatasets: DatasetReference[];
  dataVariations: DataVariation[];
  generationNeeded: boolean;
  summary: string;
}

export interface BindingResponse {
  success: boolean;
  message: string;
  binding?: DataBinding;
  error?: string;
}

export interface DataPreviewResponse {
  data: Record<string, any>[];
  total: number;
}

export type ExportFormat = 'JSON' | 'CSV' | 'SQL';

// ==================== Session API ====================

/**
 * Создать новую сессию генерации
 */
export const createSession = async (projectId?: string): Promise<SessionResponse> => {
  const response = await api.post(`${BASE_URL}/sessions`, projectId ? { projectId } : {});
  return response.data;
};

/**
 * Получить информацию о сессии
 */
export const getSession = async (sessionId: string): Promise<SessionResponse> => {
  const response = await api.get(`${BASE_URL}/sessions/${sessionId}`);
  return response.data;
};

/**
 * Удалить сессию
 */
export const deleteSession = async (sessionId: string): Promise<void> => {
  await api.delete(`${BASE_URL}/sessions/${sessionId}`);
};

// ==================== Chat API ====================

/**
 * Отправить сообщение в диалоге
 */
export const sendMessage = async (sessionId: string, message: string): Promise<ChatResponse> => {
  const response = await api.post(`${BASE_URL}/sessions/${sessionId}/chat`, { message });
  return response.data;
};

// ==================== Generation API ====================

/**
 * Сгенерировать полный датасет
 */
export const generateDataset = async (
  sessionId: string,
  recordCount?: number
): Promise<GenerationResponse> => {
  const response = await api.post(
    `${BASE_URL}/sessions/${sessionId}/generate`,
    recordCount ? { recordCount } : {}
  );
  return response.data;
};

/**
 * Получить превью данных
 */
export const getDataPreview = async (
  sessionId: string,
  limit = 10
): Promise<DataPreviewResponse> => {
  const response = await api.get(`${BASE_URL}/sessions/${sessionId}/preview?limit=${limit}`);
  return response.data;
};

// ==================== Binding API ====================

/**
 * Привязать данные к тест-кейсу
 */
export const bindToTestCase = async (
  sessionId: string,
  testCaseId: string,
  testCase?: Record<string, any>
): Promise<BindingResponse> => {
  const response = await api.post(
    `${BASE_URL}/sessions/${sessionId}/bind/${testCaseId}`,
    testCase ? { testCase } : {}
  );
  return response.data;
};

// ==================== Export API ====================

/**
 * Экспортировать данные
 */
export const exportData = async (
  sessionId: string,
  format: ExportFormat = 'JSON'
): Promise<any> => {
  const response = await api.get(`${BASE_URL}/sessions/${sessionId}/export?format=${format}`, {
    responseType: format === 'JSON' ? 'json' : 'blob'
  });
  
  if (format === 'JSON') {
    return response.data;
  }
  
  // Для CSV и SQL возвращаем текст
  return response.data;
};

/**
 * Скачать данные как файл
 */
export const downloadData = async (
  sessionId: string,
  format: ExportFormat = 'JSON',
  filename = 'test-data'
): Promise<void> => {
  const response = await api.get(`${BASE_URL}/sessions/${sessionId}/export?format=${format}`, {
    responseType: 'blob'
  });
  
  const url = window.URL.createObjectURL(new Blob([response.data]));
  const link = document.createElement('a');
  link.href = url;
  
  const extensions: Record<ExportFormat, string> = {
    JSON: 'json',
    CSV: 'csv',
    SQL: 'sql'
  };
  
  link.setAttribute('download', `${filename}.${extensions[format]}`);
  document.body.appendChild(link);
  link.click();
  link.remove();
  window.URL.revokeObjectURL(url);
};

// ==================== Quick Generation API ====================

/**
 * Быстрая генерация данных для тест-кейса
 */
export const quickGenerateForTestCase = async (
  testCaseId: string,
  description: string,
  recordCount = 10
): Promise<GenerationResponse> => {
  // Создаём сессию
  const session = await createSession();
  
  // Отправляем описание
  await sendMessage(session.sessionId, description);
  
  // Генерируем данные
  return generateDataset(session.sessionId, recordCount);
};