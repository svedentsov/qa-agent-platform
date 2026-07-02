import { api } from '../../../api';

const BASE_URL = '/tms/test-data/conversational';

// ==================== Types ====================

export interface ConversationalSession {
  sessionId: string;
  status: 'ACTIVE' | 'GENERATING' | 'COMPLETED' | 'ERROR';
  createdAt: string;
  lastActivityAt: string;
  readyForGeneration: boolean;
  generatedCount?: number;
  projectId?: string;
}

export interface ClarifyingQuestion {
  id: string;
  question: string;
  type: 'TEXT' | 'SELECT' | 'MULTISELECT' | 'NUMBER';
  options?: string[];
  required: boolean;
  field?: string;
}

export interface ChatResponse {
  action?: 'CLARIFY' | 'SCHEMA_PROPOSED' | 'PREVIEW_READY' | 'GENERATION' | 'ERROR';
  message: string;
  understanding?: string;
  clarifyingQuestions?: ClarifyingQuestion[];
  dataPreview?: Record<string, unknown>[];
  readyForGeneration: boolean;
  error?: string;
}

export interface GenerationResponse {
  success: boolean;
  message: string;
  data?: Record<string, unknown>[];
  count?: number;
  error?: string;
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

export interface DataVariation {
  name: string;
  type: 'POSITIVE' | 'NEGATIVE' | 'BOUNDARY' | 'EDGE_CASE';
  data: Record<string, unknown>;
  description?: string;
}

export interface DataPreviewResponse {
  data: Record<string, unknown>[];
  total: number;
}

// ==================== Session API ====================

/**
 * Создать новую сессию генерации
 */
export const createSession = async (projectId?: string): Promise<ConversationalSession> => {
  const response = await api.post<ConversationalSession>(`${BASE_URL}/sessions`, { projectId });
  return response.data;
};

/**
 * Получить информацию о сессии
 */
export const getSession = async (sessionId: string): Promise<ConversationalSession> => {
  const response = await api.get<ConversationalSession>(`${BASE_URL}/sessions/${sessionId}`);
  return response.data;
};

/**
 * Удалить сессию
 */
export const deleteSession = async (sessionId: string): Promise<void> => {
  await api.delete<void>(`${BASE_URL}/sessions/${sessionId}`);
};

// ==================== Chat API ====================

/**
 * Отправить сообщение в диалоге
 */
export const sendMessage = async (sessionId: string, message: string): Promise<ChatResponse> => {
  const response = await api.post<ChatResponse>(`${BASE_URL}/sessions/${sessionId}/chat`, { message });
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
  const response = await api.post<GenerationResponse>(`${BASE_URL}/sessions/${sessionId}/generate`, { recordCount });
  return response.data;
};

/**
 * Получить превью данных
 */
export const getDataPreview = async (
  sessionId: string,
  limit = 10
): Promise<DataPreviewResponse> => {
  const response = await api.get<DataPreviewResponse>(`${BASE_URL}/sessions/${sessionId}/preview?limit=${limit}`);
  return response.data;
};

// ==================== Binding API ====================

/**
 * Привязать данные к тест-кейсу
 */
export const bindToTestCase = async (
  sessionId: string,
  testCaseId: string,
  testCase?: Record<string, unknown>
): Promise<DataBinding> => {
  const response = await api.post<DataBinding>(
    `${BASE_URL}/sessions/${sessionId}/bind/${testCaseId}`,
    { testCase }
  );
  return response.data;
};

// ==================== Export API ====================

export type ExportFormat = 'JSON' | 'CSV' | 'SQL';

/**
 * Экспортировать данные
 */
export const exportData = async (
  sessionId: string,
  format: ExportFormat = 'JSON'
): Promise<Blob> => {
  const response = await api.get<Blob>(`${BASE_URL}/sessions/${sessionId}/export?format=${format}`, {
    responseType: 'blob'
  });
  return response.data;
};

/**
 * Экспортировать данные как строку
 */
export const exportDataAsString = async (
  sessionId: string,
  format: ExportFormat = 'JSON'
): Promise<string> => {
  const response = await api.get<string>(`${BASE_URL}/sessions/${sessionId}/export?format=${format}`, {
    responseType: 'text'
  });
  return response.data;
};
