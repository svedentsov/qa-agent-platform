import { api } from '../../../api';
import { AgentResult } from './agentExtendedApi';

/**
 * Типы для API требований
 */

export type RequirementType = 
  | 'FUNCTIONAL' 
  | 'NON_FUNCTIONAL' 
  | 'BUSINESS_RULE' 
  | 'CONSTRAINT' 
  | 'SECURITY' 
  | 'PERFORMANCE' 
  | 'USABILITY';

export type RequirementPriority = 
  | 'CRITICAL' 
  | 'HIGH' 
  | 'MEDIUM' 
  | 'LOW' 
  | 'OPTIONAL';

export const RequirementWorkflowStatuses = [
  'DRAFT',
  'DETAILING',
  'EDITING',
  'PENDING_APPROVAL',
  'APPROVED',
  'ACTIVE',
  'ARCHIVED'
] as const;

export type RequirementWorkflowStatus = typeof RequirementWorkflowStatuses[number];

export type RequirementStatus =
  | RequirementWorkflowStatus
  | 'NEW'
  | 'REJECTED';

export type SourceType = 
  | 'FILE' 
  | 'KNOWLEDGE_BASE' 
  | 'MANUAL';

export type LinkType = 
  | 'COVERS'
  | 'PARTIALLY_COVERS'
  | 'RELATED';

export interface RequirementDto {
  id: string;
  projectId: string;
  title: string;
  description: string;
  type: RequirementType;
  priority: RequirementPriority;
  status: RequirementStatus;
  sourceType?: SourceType;
  sourceId?: string;
  sourceReference?: string;
  confidence?: number;
  metadata?: Record<string, unknown>;
  createdBy: string;
  createdAt: string;
  updatedBy?: string;
  updatedAt?: string;
  approvedBy?: string;
  approvedAt?: string;
}

export interface RequirementLinkDto {
  id: string;
  requirementId: string;
  requirementTitle?: string;
  testCaseId: string;
  testCaseTitle?: string;
  linkType: LinkType;
  confidence: number;
  linkedBy: 'AI' | 'MANUAL';
  reason?: string;
  evidence?: string;
  isActive: boolean;
  createdBy: string;
  createdAt: string;
  testCase?: {
    id: string;
    title: string;
    type: string;
    status: string;
  };
  requirement?: {
    id: string;
    title: string;
    type: string;
    priority: string;
  };
}

export interface TraceabilityMatrixDto {
  projectId: string;
  projectName: string;
  totalRequirements: number;
  coveredRequirements: number;
  uncoveredRequirements: number;
  coveragePercentage: number;
  requirements: RequirementRow[];
  testCases: TestCaseColumn[];
  cells: MatrixCell[];
  summary: CoverageSummary;
}

export interface RequirementRow {
  id: string;
  title: string;
  type: string;
  priority: string;
  status: string;
  linkedTestCases: number;
  coverageScore: number;
}

export interface TestCaseColumn {
  id: string;
  title: string;
  type: string;
  automated: boolean;
}

export interface MatrixCell {
  requirementId: string;
  testCaseId: string;
  linkType: LinkType;
  confidence: number;
  linkedBy: string;
}

export interface CoverageSummary {
  totalLinks: number;
  aiGeneratedLinks: number;
  manualLinks: number;
  fullCoverageLinks: number;
  partialCoverageLinks: number;
  relatedLinks: number;
  averageConfidence: number;
}

export interface CoverageStats {
  totalRequirements: number;
  coveredRequirements: number;
  uncoveredRequirements: number;
  coveragePercentage: number;
  byPriority: Record<RequirementPriority, { total: number; covered: number }>;
  byType: Record<RequirementType, { total: number; covered: number }>;
}

export interface ExtractRequest {
  projectId: string;
  documentTitle: string;
  documentContent: string;
  sourceType?: SourceType;
  sourceId?: string;
  sourceReference?: string;
  confidenceThreshold?: number;
  extractionMode?: 'STRICT' | 'BALANCED' | 'MAX_COVERAGE';
  types?: RequirementType[];
  priority?: RequirementPriority;
  maxRequirements?: number;
}

export type ExtractRequirementsRequest = ExtractRequest;

export interface MatchRequest {
  projectId: string;
  requirementIds?: string[];
  testCaseIds?: string[];
  confidenceThreshold?: number;
  maxLinks?: number;
}

export type MatchRequirementsRequest = MatchRequest;

export type CreateRequirementRequest = Omit<RequirementDto, 'id' | 'createdAt' | 'createdBy'>;

export interface GenerateDraftsFromRequirementsRequest {
  projectId: string;
  requirementIds: string[];
  assignedTo?: string;
  testTypes?: string[];
  count?: number;
  priority?: 'AUTO' | 'HIGH' | 'MEDIUM' | 'LOW';
  additionalContext?: string;
}

export interface ChecklistDraftResponse {
  id?: string;
  sourceId?: string;
  projectId?: string;
  status?: string;
  generatedByAgent?: string;
  testCaseIds?: string[];
}

export interface CreateLinkRequest {
  requirementId: string;
  testCaseId: string;
  linkType: LinkType;
  reason?: string;
  confidence?: number;
}

/**
 * API функции для работы с требованиями
 */

const BASE_URL = '/tms/requirements';

// ==================== CRUD ====================

/**
 * Получить все требования проекта
 */
export async function getProjectRequirements(projectId: string): Promise<RequirementDto[]> {
  const response = await api.get<RequirementDto[]>(`${BASE_URL}/project/${projectId}`);
  return response.data;
}

/**
 * Получить требование по ID
 */
export async function getRequirement(id: string): Promise<RequirementDto> {
  const response = await api.get<RequirementDto>(`${BASE_URL}/${id}`);
  return response.data;
}

/**
 * Создать требование вручную
 */
export async function createRequirement(
  dto: CreateRequirementRequest
): Promise<RequirementDto> {
  const response = await api.post<RequirementDto>(`${BASE_URL}`, dto);
  return response.data;
}

/**
 * Утвердить требование
 */
export async function approveRequirement(id: string): Promise<RequirementDto> {
  const response = await api.put<RequirementDto>(`${BASE_URL}/${id}/approve`);
  return response.data;
}

/**
 * Отклонить требование
 */
export async function rejectRequirement(id: string): Promise<RequirementDto> {
  const response = await api.put<RequirementDto>(`${BASE_URL}/${id}/reject`);
  return response.data;
}

/**
 * Обновить требование
 */
export async function updateRequirement(
  id: string,
  dto: Partial<Omit<RequirementDto, 'id' | 'createdAt' | 'createdBy' | 'updatedAt' | 'updatedBy'>>
): Promise<RequirementDto> {
  const response = await api.put<RequirementDto>(`${BASE_URL}/${id}`, dto);
  return response.data;
}

/**
 * Удалить требование
 */
export async function deleteRequirement(id: string): Promise<void> {
  await api.delete<void>(`${BASE_URL}/${id}`);
}

// ==================== Извлечение через ИИ ====================

/**
 * Извлечь требования из текста документа с помощью ИИ
 */
export async function extractRequirements(request: ExtractRequest): Promise<AgentResult> {
  const response = await api.post<AgentResult>(`${BASE_URL}/extract`, request);
  return response.data;
}

/**
 * Извлечь требования из файла с помощью ИИ
 */
export async function extractRequirementsFromFile(
  file: File,
  projectId: string,
  sourceId?: string
): Promise<AgentResult> {
  const formData = new FormData();
  formData.append('file', file);
  formData.append('projectId', projectId);
  if (sourceId) {
    formData.append('sourceId', sourceId);
  }

  const response = await api.post<AgentResult>(`${BASE_URL}/extract/file`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' }
  });
  return response.data;
}

/**
 * Сопоставить требования с тест-кейсами с помощью ИИ
 */
export async function matchRequirements(request: MatchRequest, signal?: AbortSignal): Promise<AgentResult> {
  const response = await api.post<AgentResult>(`${BASE_URL}/match`, request, { signal });
  return response.data;
}

/**
 * Отменить задачу сопоставления требований
 */
export async function cancelMatchTask(taskId: string): Promise<{ cancelled: boolean; message: string }> {
  const response = await api.delete<{ cancelled: boolean; message: string }>(`${BASE_URL}/match/${taskId}`);
  return response.data;
}

/**
 * Проверить статус задачи сопоставления требований
 */
export async function getMatchTaskStatus(taskId: string): Promise<{ taskId: string; status: 'RUNNING' | 'COMPLETED' | 'CANCELLED' }> {
  const response = await api.get<{ taskId: string; status: 'RUNNING' | 'COMPLETED' | 'CANCELLED' }>(`${BASE_URL}/match/${taskId}/status`);
  return response.data;
}

/**
 * Сопоставить одно требование с тест-кейсами
 */
export async function matchSingleRequirement(requirementId: string): Promise<AgentResult> {
  const response = await api.post<AgentResult>(`${BASE_URL}/${requirementId}/match-tests`);
  return response.data;
}

/**
 * Полный цикл: извлечь требования и сопоставить с тест-кейсами
 */
export async function extractAndMatch(request: ExtractRequest): Promise<AgentResult> {
  const response = await api.post<AgentResult>(`${BASE_URL}/extract-and-match`, request);
  return response.data;
}

/**
 * Сгенерировать черновики тест-кейсов из выбранных требований
 */
export async function generateDraftsFromRequirements(
  request: GenerateDraftsFromRequirementsRequest
): Promise<ChecklistDraftResponse> {
  const response = await api.post<ChecklistDraftResponse>(`${BASE_URL}/generate-drafts`, request);
  return response.data;
}

// ==================== Links ====================

/**
 * Получить связи требования с тест-кейсами
 */
export async function getRequirementLinks(requirementId: string): Promise<RequirementLinkDto[]> {
  const response = await api.get<RequirementLinkDto[]>(`${BASE_URL}/${requirementId}/links`);
  return response.data;
}

/**
 * Получить связи тест-кейса с требованиями
 */
export async function getTestCaseRequirementLinks(testCaseId: string): Promise<RequirementLinkDto[]> {
  const response = await api.get<RequirementLinkDto[]>(`${BASE_URL}/test-case/${testCaseId}/links`);
  return response.data;
}

/**
 * Создать связь вручную
 */
export async function createLink(request: CreateLinkRequest): Promise<RequirementLinkDto> {
  const response = await api.post<RequirementLinkDto>(`${BASE_URL}/links`, request);
  return response.data;
}

/**
 * Оценить уверенность связи с помощью ИИ
 */
export async function evaluateLink(
  requirementId: string,
  testCaseId: string
): Promise<{ confidence: number; reason: string; evidence: string[] }> {
  const response = await api.post<{ confidence: number; reason: string; evidence: string[] }>(`${BASE_URL}/links/evaluate`, {
    requirementId,
    testCaseId
  });
  return response.data;
}

/**
 * Удалить связь
 */
export async function deleteLink(linkId: string): Promise<void> {
  await api.delete<void>(`${BASE_URL}/links/${linkId}`);
}

// ==================== Matrix & Stats ====================

/**
 * Получить матрицу трассировки проекта
 */
export async function getTraceabilityMatrix(projectId: string): Promise<TraceabilityMatrixDto> {
  const response = await api.get<TraceabilityMatrixDto>(`${BASE_URL}/project/${projectId}/matrix`);
  return response.data;
}

/**
 * Получить непокрытые требования проекта
 */
export async function getUncoveredRequirements(projectId: string): Promise<RequirementDto[]> {
  const response = await api.get<RequirementDto[]>(`${BASE_URL}/project/${projectId}/uncovered`);
  return response.data;
}

/**
 * Получить статистику покрытия требований
 */
export async function getCoverageStats(projectId: string): Promise<CoverageStats> {
  const response = await api.get<CoverageStats>(`${BASE_URL}/project/${projectId}/stats`);
  return response.data;
}

// ==================== Helpers ====================

export function getRequirementTypeLabel(type: RequirementType): string {
  const labels: Record<RequirementType, string> = {
    FUNCTIONAL: 'Функциональное',
    NON_FUNCTIONAL: 'Нефункциональное',
    BUSINESS_RULE: 'Бизнес-правило',
    CONSTRAINT: 'Ограничение',
    SECURITY: 'Безопасность',
    PERFORMANCE: 'Производительность',
    USABILITY: 'Юзабилити'
  };
  return labels[type] || type;
}

export function getRequirementPriorityLabel(priority: RequirementPriority): string {
  const labels: Record<RequirementPriority, string> = {
    CRITICAL: 'Критический',
    HIGH: 'Высокий',
    MEDIUM: 'Средний',
    LOW: 'Низкий',
    OPTIONAL: 'Опциональный'
  };
  return labels[priority] || priority;
}

export function getRequirementStatusLabel(status: RequirementStatus): string {
  const labels: Record<RequirementStatus, string> = {
    DRAFT: 'Черновик',
    DETAILING: 'Детализация',
    EDITING: 'В работе',
    PENDING_APPROVAL: 'На ревью',
    APPROVED: 'Одобрен',
    ACTIVE: 'Активен',
    ARCHIVED: 'Архивирован',
    NEW: 'Черновик',
    REJECTED: 'Черновик'
  };
  return labels[status] || status;
}

export function getLinkTypeLabel(linkType: LinkType): string {
  const labels: Record<LinkType, string> = {
    COVERS: 'Покрывает',
    PARTIALLY_COVERS: 'Частично покрывает',
    RELATED: 'Связано'
  };
  return labels[linkType] || linkType;
}

export function getSourceTypeLabel(sourceType: SourceType): string {
  const labels: Record<SourceType, string> = {
    FILE: 'Файл',
    KNOWLEDGE_BASE: 'База знаний',
    MANUAL: 'Вручную'
  };
  return labels[sourceType] || sourceType;
}
