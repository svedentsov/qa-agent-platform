import { api } from '../../../api';
import {
  TestCaseProject,
  TestCaseSource,
  ChecklistDraft,
  TestCase,
  CreateProjectRequest,
  ImportFromConfluenceRequest,
  ImportFromKnowledgeRequest,
  CreateTestCaseRequest,
  UpdateTestCaseRequest,
  UpdateDraftRequest,
  ReviewRequest,
  GenerateDraftRequest,
  GenerateTestCasesRequest,
  PipelineExecution,
  PipelineGenerationRequest,
  EnhancedPipelineRequest,
  AgentExecution,
  PendingApproval,
  Notification
} from '../types';

const BASE_URL = '/tms';
const TEST_CASES_URL = '/tms/test-cases';

// Projects
export const getProjects = async (): Promise<TestCaseProject[]> => {
  const response = await api.get(`${BASE_URL}/projects`);
  return response.data;
};

export const getActiveProjects = async (): Promise<TestCaseProject[]> => {
  const response = await api.get(`${BASE_URL}/projects/active`);
  return response.data;
};

export const getProject = async (id: string): Promise<TestCaseProject> => {
  const response = await api.get(`${BASE_URL}/projects/${id}`);
  return response.data;
};

export const createProject = async (data: CreateProjectRequest): Promise<TestCaseProject> => {
  const response = await api.post(`${BASE_URL}/projects`, data);
  return response.data;
};

export const createProjectQuick = async (): Promise<TestCaseProject> => {
  const response = await api.post(`${BASE_URL}/projects/quick`);
  return response.data;
};

export const archiveProject = async (id: string): Promise<void> => {
  await api.post(`${BASE_URL}/projects/${id}/archive`);
};

export const unarchiveProject = async (id: string): Promise<void> => {
  await api.post(`${BASE_URL}/projects/${id}/unarchive`);
};

export const updateProject = async (id: string, data: Partial<CreateProjectRequest>): Promise<TestCaseProject> => {
  const response = await api.put(`${BASE_URL}/projects/${id}`, data);
  return response.data;
};

export const deleteProject = async (id: string): Promise<void> => {
  await api.delete(`${BASE_URL}/projects/${id}`);
};

export const reorderProjects = async (projectIds: string[]): Promise<void> => {
  await api.put(`${BASE_URL}/projects/reorder`, projectIds);
};

// Sources
export const importFromConfluence = async (data: ImportFromConfluenceRequest): Promise<TestCaseSource> => {
  const response = await api.post(`${BASE_URL}/import/confluence`, data);
  return response.data;
};

export const importFromKnowledge = async (data: ImportFromKnowledgeRequest): Promise<TestCaseSource> => {
  const response = await api.post(`${BASE_URL}/import/knowledge`, data);
  return response.data;
};

export const getSourcesByProject = async (projectId: string): Promise<TestCaseSource[]> => {
  const response = await api.get(`${BASE_URL}/projects/${projectId}/sources`);
  return response.data;
};

export const deleteSource = async (sourceId: string): Promise<void> => {
  await api.delete(`${BASE_URL}/sources/${sourceId}`);
};

// Drafts
export const getDraft = async (id: string): Promise<ChecklistDraft> => {
  const response = await api.get(`${BASE_URL}/drafts/${id}`);
  return response.data;
};

export const getDraftsByProject = async (projectId: string): Promise<ChecklistDraft[]> => {
  const response = await api.get(`${BASE_URL}/projects/${projectId}/drafts`);
  return response.data;
};

export const updateDraft = async (id: string, data: UpdateDraftRequest): Promise<ChecklistDraft> => {
  const response = await api.put(`${BASE_URL}/drafts/${id}`, data);
  return response.data;
};

export const reviewDraft = async (id: string, data: ReviewRequest): Promise<ChecklistDraft> => {
  const response = await api.post(`${BASE_URL}/drafts/${id}/review`, data);
  return response.data;
};

export const submitDraftForDetailing = async (id: string, data?: GenerateTestCasesRequest): Promise<void> => {
  await api.post(`${BASE_URL}/drafts/${id}/submit`, data || {});
};

export const generateDraft = async (sourceId: string, data: GenerateDraftRequest): Promise<void> => {
  await api.post(`${BASE_URL}/sources/${sourceId}/generate-draft`, data);
};

export const getTestCasesBySource = async (sourceId: string): Promise<TestCase[]> => {
  const response = await api.get(`${BASE_URL}/sources/${sourceId}/test-cases`);
  return response.data;
};

export const generateTestCasesFromDraft = async (draftId: string, data: GenerateTestCasesRequest): Promise<void> => {
  await api.post(`${BASE_URL}/drafts/${draftId}/generate-test-cases`, data);
};

// Test Cases
export const getTestCase = async (id: string): Promise<TestCase> => {
  const response = await api.get(`${TEST_CASES_URL}/${id}`);
  return response.data;
};

export const testCaseExists = async (id: string): Promise<boolean> => {
  const response = await api.get<boolean>(`${TEST_CASES_URL}/${id}/exists`);
  return response.data;
};

export const getTestCasesByProject = async (projectId: string, page = 0, size = 20): Promise<TestCase[]> => {
  const response = await api.get(`${BASE_URL}/projects/${projectId}/test-cases`);
  return response.data;
};

export const getTestCasesByDraft = async (draftId: string): Promise<TestCase[]> => {
  const response = await api.get(`${BASE_URL}/drafts/${draftId}/test-cases`);
  return response.data;
};

export const createTestCase = async (data: CreateTestCaseRequest): Promise<TestCase> => {
  const response = await api.post(TEST_CASES_URL, data);
  return response.data;
};

export const updateTestCase = async (id: string, data: UpdateTestCaseRequest): Promise<TestCase> => {
  const response = await api.put(`${TEST_CASES_URL}/${id}`, data);
  return response.data;
};

export const reviewTestCase = async (id: string, data: ReviewRequest): Promise<TestCase> => {
  const response = await api.post(`${TEST_CASES_URL}/${id}/review`, data);
  return response.data;
};

export const deleteTestCase = async (id: string): Promise<void> => {
  await api.delete(`${TEST_CASES_URL}/${id}`);
};

// Clone Test Case
export interface CloneRequest {
  sourceTestCaseId: string;
  newTitle?: string;
  copyLabels?: boolean;
  copyAttachments?: boolean;
}

export interface CloneResponse {
  originalId: string;
  clonedId: string;
  clonedTitle: string;
}

export const cloneTestCase = async (request: CloneRequest): Promise<CloneResponse> => {
  const response = await api.post(`${BASE_URL}/clone`, {
    sourceTestCaseId: request.sourceTestCaseId,
    newTitle: request.newTitle,
    copyLabels: request.copyLabels ?? true,
    copyAttachments: request.copyAttachments ?? true,
  });
  return response.data;
};

// Workflow
export const getPendingReviews = async (): Promise<number> => {
  const response = await api.get(`${BASE_URL}/pending-reviews`);
  return response.data;
};

// AI Agents Integration
const AGENTS_URL = '/tms/agents';

export interface AIReviewResult {
  overallScore: number;
  category: 'EXCELLENT' | 'GOOD' | 'NEEDS_WORK' | 'POOR';
  summary: string;
  positives: string[];
  issues: Array<{
    type: string;
    description: string;
    severity: 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';
    location: string;
  }>;
  suggestions: string[];
}

export interface SimilarTestCase {
  id: string;
  title: string;
  similarityScore: number;
  category: 'EXACT_DUPLICATE' | 'SEMANTIC_DUPLICATE' | 'HIGHLY_SIMILAR' | 'SIMILAR' | 'RELATED';
  reasoning: string;
}

export interface PriorityResult {
  recommendedPriority: 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';
  currentPriority: string;
  criticalityScore: number;
  reasoning: string;
  factors: Array<{
    name: string;
    impact: 'POSITIVE' | 'NEGATIVE' | 'NEUTRAL';
    weight: number;
    description: string;
  }>;
}

export interface DependencyResult {
  dependsOn: Array<{
    testCaseId: string;
    title: string;
    type: string;
    strength: number;
    reasoning: string;
  }>;
  blocks: Array<{
    testCaseId: string;
    title: string;
    type: string;
    strength: number;
    reasoning: string;
  }>;
  executionOrder: string[];
}

// AI Review
export const reviewTestCaseWithAI = async (testCaseId: string, testCase: TestCase): Promise<AIReviewResult> => {
  const response = await api.post(`${AGENTS_URL}/review`, {
    testCase: {
      id: testCase.id,
      title: testCase.title,
      description: testCase.description,
      type: testCase.type,
      priority: testCase.priority,
      steps: testCase.steps,
      expectedResult: testCase.expectedResult
    }
  });
  return response.data[0]?.data?.reviewResult;
};

// Find Similar Test Cases
export const findSimilarTestCases = async (
  testCase: TestCase,
  projectId: string,
  minSimilarity = 0.7
): Promise<SimilarTestCase[]> => {
  const response = await api.post(`${AGENTS_URL}/find-similar`, {
    testCase: {
      id: testCase.id,
      title: testCase.title,
      description: testCase.description,
      type: testCase.type,
      status: testCase.status,
      steps: testCase.steps.map(s => s.action),
      expectedResult: testCase.expectedResult
    },
    projectId,
    minSimilarity,
    maxResults: 10
  });
  return response.data[0]?.data?.similarCases || [];
};

// Prioritize Test Case
export const prioritizeTestCase = async (testCase: TestCase): Promise<PriorityResult> => {
  const response = await api.post(`${AGENTS_URL}/prioritize`, {
    testCase: {
      id: testCase.id,
      title: testCase.title,
      description: testCase.description,
      type: testCase.type,
      priority: testCase.priority
    },
    usageHistory: [],
    defectHistory: [],
    businessImpact: ''
  });
  return response.data[0]?.data?.priority;
};

// Analyze Dependencies
export const analyzeTestCaseDependencies = async (
  testCase: TestCase,
  relatedTestCases: TestCase[]
): Promise<DependencyResult> => {
  const response = await api.post(`${AGENTS_URL}/analyze-dependencies`, {
    targetTestCase: {
      id: testCase.id,
      title: testCase.title,
      description: testCase.description,
      preconditions: testCase.preconditions,
      steps: testCase.steps.map(s => s.action),
      expectedResult: testCase.expectedResult
    },
    relatedTestCases: relatedTestCases.map(tc => ({
      id: tc.id,
      title: tc.title,
      description: tc.description,
      preconditions: tc.preconditions,
      steps: tc.steps.map(s => s.action),
      expectedResult: tc.expectedResult
    }))
  });
  return response.data[0]?.data?.dependencies;
};

// Bulk Operations
export const analyzeDuplicates = async (testCases: TestCase[]): Promise<Array<{
  testCase1: TestCase;
  testCase2: TestCase;
  similarityScore: number;
  reason: string;
}>> => {
  const response = await api.post(`${AGENTS_URL}/bulk-operations`, {
    testCases: testCases.map(tc => ({
      id: tc.id,
      title: tc.title,
      description: tc.description,
      type: tc.type,
      status: tc.status,
      priority: tc.priority,
      steps: tc.steps.map(s => s.action)
    })),
    operationType: 'DUPLICATE_DETECTION',
    options: { threshold: 0.85 }
  });
  return response.data[0]?.data?.result?.metadata?.potentialDuplicates || [];
};

// ==================== Pipeline API ====================

/**
 * Запустить пайплайн генерации тест-кейсов
 */
export const runGenerationPipeline = async (
  projectId: string,
  request: PipelineGenerationRequest
): Promise<PipelineExecution> => {
  const response = await api.post(`${BASE_URL}/projects/${projectId}/pipelines/generate`, request);
  return response.data;
};

/**
 * Запустить расширенный пайплайн с ревью
 */
export const runEnhancedPipeline = async (
  projectId: string,
  request: EnhancedPipelineRequest
): Promise<PipelineExecution> => {
  const response = await api.post(`${BASE_URL}/projects/${projectId}/pipelines/enhanced-generate`, request);
  return response.data;
};

/**
 * Получить статус выполнения пайплайна
 */
export const getPipelineExecution = async (executionId: string): Promise<PipelineExecution> => {
  const response = await api.get(`${BASE_URL}/pipelines/executions/${executionId}`);
  return response.data;
};

/**
 * Отменить выполнение пайплайна
 */
export const cancelPipelineExecution = async (executionId: string): Promise<PipelineExecution> => {
  const response = await api.post(`${BASE_URL}/pipelines/executions/${executionId}/cancel`);
  return response.data;
};

/**
 * Получить историю запусков пайплайнов проекта
 */
export const getProjectPipelineExecutions = async (
  projectId: string,
  limit = 10
): Promise<PipelineExecution[]> => {
  const response = await api.get(`${BASE_URL}/projects/${projectId}/pipelines/executions?limit=${limit}`);
  return response.data;
};

// ==================== Agent Execution API ====================

/**
 * Запустить AI-ревью тест-кейса
 */
export const runAgentReview = async (testCaseId: string): Promise<AgentExecution> => {
  const response = await api.post(`${AGENTS_URL}/test-cases/${testCaseId}/review`);
  return response.data;
};

/**
 * Найти похожие тест-кейсы
 */
export const runAgentSimilar = async (
  testCaseId: string,
  minSimilarity = 0.7,
  maxResults = 10
): Promise<AgentExecution> => {
  const response = await api.post(
    `${AGENTS_URL}/test-cases/${testCaseId}/similar?minSimilarity=${minSimilarity}&maxResults=${maxResults}`
  );
  return response.data;
};

/**
 * Анализ приоритета тест-кейса
 */
export const runAgentPriority = async (testCaseId: string): Promise<AgentExecution> => {
  const response = await api.post(`${AGENTS_URL}/test-cases/${testCaseId}/priority`);
  return response.data;
};

/**
 * Анализ зависимостей тест-кейса
 */
export const runAgentDependencies = async (
  testCaseId: string,
  relatedTestCaseIds: string[]
): Promise<AgentExecution> => {
  const response = await api.post(`${AGENTS_URL}/test-cases/${testCaseId}/dependencies`, relatedTestCaseIds);
  return response.data;
};

/**
 * Поиск дубликатов в проекте
 */
export const runAgentDuplicates = async (
  projectId: string,
  threshold = 0.85
): Promise<AgentExecution> => {
  const response = await api.post(
    `${AGENTS_URL}/projects/${projectId}/duplicates?threshold=${threshold}`
  );
  return response.data;
};

/**
 * История запусков агентов для тест-кейса
 */
export const getAgentHistory = async (testCaseId: string): Promise<AgentExecution[]> => {
  const response = await api.get(`${AGENTS_URL}/test-cases/${testCaseId}/history`);
  return response.data;
};

/**
 * Обогатить тест-кейсы детальными шагами
 * AI анализирует title, description и прикреплённые файлы
 */
export const enrichTestCases = async (testCaseIds: string[], projectId?: string): Promise<AgentExecution> => {
  const response = await api.post(`${AGENTS_URL}/test-cases/enrich`, {
    testCaseIds,
    projectId
  });
  return response.data;
};

// ==================== Approval API ====================

/**
 * Получить ожидающие утверждения
 */
export const getPendingApprovals = async (): Promise<PendingApproval[]> => {
  const response = await api.get(`${BASE_URL}/approvals/pending`);
  return response.data;
};

/**
 * Получить ожидающие утверждения для проекта
 */
export const getProjectPendingApprovals = async (projectId: string): Promise<PendingApproval[]> => {
  const response = await api.get(`${BASE_URL}/projects/${projectId}/approvals/pending`);
  return response.data;
};

/**
 * Утвердить запрос
 */
export const approveRequest = async (approvalId: string, comments?: string): Promise<PendingApproval> => {
  const response = await api.post(`${BASE_URL}/approvals/${approvalId}/approve`, comments || '');
  return response.data;
};

/**
 * Отклонить запрос
 */
export const rejectRequest = async (
  approvalId: string,
  rejectionReason: string
): Promise<PendingApproval> => {
  const response = await api.post(`${BASE_URL}/approvals/${approvalId}/reject`, rejectionReason);
  return response.data;
};

/**
 * Массовое утверждение
 */
export const bulkApprove = async (
  approvalIds: string[],
  comments?: string
): Promise<number> => {
  const response = await api.post(`${BASE_URL}/approvals/bulk-approve`, {
    approvalIds,
    comments
  });
  return response.data;
};

// ==================== Notification API ====================

/**
 * Получить уведомления пользователя
 */
export const getNotifications = async (): Promise<Notification[]> => {
  const response = await api.get(`${BASE_URL}/notifications`);
  return response.data;
};

/**
 * Получить непрочитанные уведомления
 */
export const getUnreadNotifications = async (): Promise<Notification[]> => {
  const response = await api.get(`${BASE_URL}/notifications/unread`);
  return response.data;
};

/**
 * Подсчитать непрочитанные уведомления
 */
export const countUnreadNotifications = async (): Promise<number> => {
  const response = await api.get(`${BASE_URL}/notifications/unread/count`);
  return response.data;
};

/**
 * Пометить уведомление как прочитанное
 */
export const markNotificationAsRead = async (notificationId: string): Promise<Notification> => {
  const response = await api.post(`${BASE_URL}/notifications/${notificationId}/read`);
  return response.data;
};

/**
 * Пометить все уведомления как прочитанные
 */
export const markAllNotificationsAsRead = async (): Promise<number> => {
  const response = await api.post(`${BASE_URL}/notifications/read-all`);
  return response.data;
};

// ==================== Token Costs API ====================

/**
 * Стоимость токенов (из конфигурации)
 */
export interface TokenCosts {
  inputCostPer1k: number;
  outputCostPer1k: number;
}

/**
 * Получить стоимость токенов из конфигурации
 */
export const getTokenCosts = async (): Promise<TokenCosts> => {
  const response = await api.get(`${BASE_URL}/token-costs`);
  return response.data;
};

// ==================== Quick Edit API ====================

/**
 * Быстрое обновление отдельного поля тест-кейса
 */
export interface QuickEditRequest {
  testCaseId: string;
  field: 'type' | 'priority' | 'status';
  newValue: string;
}

export interface QuickEditResponse {
  testCaseId: string;
  field: string;
  oldValue: unknown;
  newValue: unknown;
  updatedAt: string;
}

export const quickUpdateTestCase = async (
  testCaseId: string,
  request: Omit<QuickEditRequest, 'testCaseId'>
): Promise<QuickEditResponse> => {
  const response = await api.patch(`${BASE_URL}/quick-edit`, {
    testCaseId,
    field: request.field,
    newValue: request.value,
  });
  return response.data;
};
