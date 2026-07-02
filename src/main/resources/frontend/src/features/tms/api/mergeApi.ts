import { api } from '../../../api';

// ==================== Types ====================

export interface MergeOptions {
  preserveHistory?: boolean;
  mergeComments?: boolean;
  mergeTraceabilityLinks?: boolean;
  archiveMerged?: boolean;
  customTitle?: string;
  mergeReason?: string;
}

export interface MergePreviewRequest {
  testCaseIds: string[];
  projectId?: string;
  options?: MergeOptions;
}

export interface MergeExecuteRequest {
  testCaseIds: string[];
  projectId: string;
  options?: MergeOptions;
  approvedPreview?: ApprovedMergePreview;
}

export interface ApprovedMergePreview {
  title: string;
  description?: string;
  steps: MergedStep[];
  preconditions?: string;
  expectedResult?: string;
  type?: 'POSITIVE' | 'NEGATIVE' | 'EDGE_CASE';
  priority?: 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';
}

export interface MergedStep {
  order: number;
  action: string;
  testData?: string;
  expectedResult?: string;
  sourceTestCases?: string[];
  isMerged?: boolean;
  mergeNote?: string;
}

export interface MergePreviewResponse {
  success: boolean;
  error?: string;
  proposedTitle?: string;
  proposedDescription?: string;
  proposedType?: string;
  proposedPriority?: string;
  mergedSteps?: MergedStep[];
  mergedPreconditions?: string;
  mergedExpectedResult?: string;
  mergedTestData?: Record<string, unknown>;
  combinedLinks?: TraceabilityLinkInfo[];
  combinedComments?: CommentInfo[];
  conflicts?: MergeConflict[];
  recommendation?: MergeRecommendation;
  sourceStatistics?: MergeSourceStatistics;
}

export interface MergeResultResponse {
  success: boolean;
  error?: string;
  mergedTestCaseId?: string;
  mergedTitle?: string;
  archivedTestCaseIds?: string[];
  transferredLinksCount?: number;
  transferredCommentsCount?: number;
  mergeRecordId?: string;
  durationMs?: number;
}

export interface TraceabilityLinkInfo {
  linkId: string;
  targetEntityId: string;
  targetEntityType: string;
  targetTitle?: string;
  linkType: string;
  sourceTestCaseId: string;
}

export interface CommentInfo {
  commentId: string;
  content: string;
  commentType: string;
  author?: string;
  createdAt?: string;
  sourceTestCaseId: string;
  sourceTestCaseTitle?: string;
}

export interface MergeConflict {
  field: string;
  fieldLabel: string;
  values: ConflictValue[];
  proposedResolution?: string;
  autoResolvable: boolean;
}

export interface ConflictValue {
  testCaseId: string;
  testCaseTitle: string;
  value: string;
}

export interface MergeRecommendation {
  shouldMerge: boolean;
  confidence: number;
  reasoning?: string;
  warnings?: string[];
}

export interface MergeSourceStatistics {
  count: number;
  totalSteps: number;
  mergedSteps: number;
  totalLinks: number;
  totalComments: number;
  testCases: SourceTestCaseInfo[];
}

export interface SourceStepDto {
  order: number;
  action: string;
  expectedResult?: string;
}

export interface SourceTestCaseInfo {
  id: string;
  title: string;
  type?: string;
  priority?: string;
  description?: string;
  preconditions?: string;
  expectedResult?: string;
  steps?: SourceStepDto[];
  testData?: string;
  stepsCount: number;
  linksCount: number;
  commentsCount: number;
}

export interface MergeHistoryRecord {
  id: string;
  projectId: string;
  mergedTestCaseId: string;
  mergedTestCaseTitle?: string;
  sourceTestCaseIds: string[];
  sourceTestCaseTitles: string[];
  mergeReason?: string;
  mergedBy?: string;
  mergedAt?: string;
  canRollback: boolean;
}

// ==================== API Functions ====================

/**
 * Предпросмотр объединения тест-кейсов
 */
export const previewMerge = async (request: MergePreviewRequest): Promise<MergePreviewResponse> => {
  const response = await api.post<MergePreviewResponse>('/tms/merge/preview', request);
  return response.data;
};

/**
 * Выполнить объединение тест-кейсов
 */
export const executeMerge = async (request: MergeExecuteRequest): Promise<MergeResultResponse> => {
  const response = await api.post<MergeResultResponse>('/tms/merge/execute', request);
  return response.data;
};

/**
 * Получить историю объединений проекта
 */
export const getMergeHistory = async (projectId: string, limit = 50): Promise<MergeHistoryRecord[]> => {
  const response = await api.get<MergeHistoryRecord[]>(`/tms/merge/history/${projectId}`, {
    params: { limit }
  });
  return response.data;
};

/**
 * Получить детали объединения по ID
 */
export const getMergeRecord = async (mergeId: string): Promise<MergeHistoryRecord> => {
  const response = await api.get<MergeHistoryRecord>(`/tms/merge/record/${mergeId}`);
  return response.data;
};

/**
 * Откатить объединение
 */
export const rollbackMerge = async (mergeId: string): Promise<void> => {
  await api.post<void>(`/tms/merge/rollback/${mergeId}`);
};
