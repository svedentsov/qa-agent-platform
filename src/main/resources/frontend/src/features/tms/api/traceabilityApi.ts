import { api } from '../../../api';

/**
 * Типы для API отслеживания
 */

export type EntityType = 
  | 'TEST_CASE' 
  | 'KNOWLEDGE_PAGE' 
  | 'DOCUMENT' 
  | 'REQUIREMENT' 
  | 'JIRA_TASK' 
  | 'ANALYTICS_REPORT' 
  | 'API_SPEC' 
  | 'DESIGN_DOC';

export type LinkType = 
  | 'DERIVED_FROM' 
  | 'VALIDATES' 
  | 'COVERS' 
  | 'REFERENCES' 
  | 'IMPLEMENTS' 
  | 'SUPERSEDES' 
  | 'TESTED_BY' 
  | 'COVERED_BY' 
  | 'RELATED_TO' 
  | 'DEPENDS_ON' 
  | 'BLOCKS' 
  | 'DUPLICATE_OF';

export interface TraceabilityLinkDto {
  id: string;
  sourceEntityType: EntityType;
  sourceEntityId: string;
  targetEntityType: EntityType;
  targetEntityId: string;
  linkType: LinkType;
  strength: number;
  confidence: number;
  isManual: boolean;
  createdAt: string;
  createdBy: string;
  document?: DocumentInfo | null;
  context?: EvaluationContext | null;
}

export interface EvaluationContext {
  suggestedLinkType: string;
  reason: string;
  evidence: string | null;
}

export interface DocumentInfo {
  id: string;
  externalId?: string;
  title: string;
  documentType: string;
  sourceSystem: string;
  sourceUrl: string | null;
}

export interface CreateTraceabilityLinkRequest {
  sourceEntityType: EntityType;
  sourceEntityId: string;
  targetEntityType: EntityType;
  targetEntityId: string;
  linkType: LinkType;
  strength?: number;
  confidence?: number;
  isManual?: boolean;
  createdBy?: string;
}

export interface LinkCount {
  outgoing: number;
  incoming: number;
}

/**
 * API функции для работы с отслеживанием
 */

const BASE_URL = '/tms/traceability';

/**
 * Создать новую связь
 */
export async function createLink(request: CreateTraceabilityLinkRequest): Promise<TraceabilityLinkDto> {
  const response = await api.post<TraceabilityLinkDto>(`${BASE_URL}/links`, request);
  return response.data;
}

/**
 * Создать связь между тест-кейсом и документом
 */
export async function linkTestCaseToDocument(
  testCaseId: string,
  documentId: string,
  linkType: LinkType = 'DERIVED_FROM',
  createdBy?: string
): Promise<TraceabilityLinkDto> {
  const params = new URLSearchParams({ linkType });
  if (createdBy?.trim()) {
    params.set('createdBy', createdBy.trim());
  }
  const response = await api.post<TraceabilityLinkDto>(
    `${BASE_URL}/links/test-case/${testCaseId}/document/${documentId}?${params.toString()}`
  );
  return response.data;
}

/**
 * Создать связь между тест-кейсом и страницей базы знаний
 */
export async function linkTestCaseToKnowledgePage(
  testCaseId: string,
  knowledgePageId: string,
  linkType: LinkType = 'DERIVED_FROM',
  createdBy?: string
): Promise<TraceabilityLinkDto> {
  const params = new URLSearchParams({ linkType });
  if (createdBy?.trim()) {
    params.set('createdBy', createdBy.trim());
  }
  const response = await api.post<TraceabilityLinkDto>(
    `${BASE_URL}/links/test-case/${testCaseId}/knowledge-page/${knowledgePageId}?${params.toString()}`
  );
  return response.data;
}

/**
 * Создать связь между тест-кейсом и загруженным файлом
 */
export async function linkTestCaseToFile(
  testCaseId: string,
  fileId: string,
  linkType: LinkType = 'DERIVED_FROM',
  createdBy?: string
): Promise<TraceabilityLinkDto> {
  const params = new URLSearchParams({ linkType });
  if (createdBy?.trim()) {
    params.set('createdBy', createdBy.trim());
  }
  const response = await api.post<TraceabilityLinkDto>(
    `${BASE_URL}/links/test-case/${testCaseId}/file/${fileId}?${params.toString()}`
  );
  return response.data;
}

/**
 * Получить исходящие связи для сущности
 */
export async function getOutgoingLinks(
  entityType: EntityType,
  entityId: string
): Promise<TraceabilityLinkDto[]> {
  const response = await api.get<TraceabilityLinkDto[]>(
    `${BASE_URL}/links/outgoing/${entityType}/${entityId}`
  );
  return response.data;
}

/**
 * Получить входящие связи для сущности
 */
export async function getIncomingLinks(
  entityType: EntityType,
  entityId: string
): Promise<TraceabilityLinkDto[]> {
  const response = await api.get<TraceabilityLinkDto[]>(
    `${BASE_URL}/links/incoming/${entityType}/${entityId}`
  );
  return response.data;
}

/**
 * Получить все связи для сущности
 */
export async function getAllLinks(
  entityType: EntityType,
  entityId: string
): Promise<TraceabilityLinkDto[]> {
  const response = await api.get<TraceabilityLinkDto[]>(
    `${BASE_URL}/links/all/${entityType}/${entityId}`
  );
  return response.data;
}

/**
 * Получить связи для тест-кейса с информацией о документах
 */
export async function getTestCaseLinks(testCaseId: string): Promise<TraceabilityLinkDto[]> {
  const response = await api.get<TraceabilityLinkDto[]>(`${BASE_URL}/links/test-case/${testCaseId}`);
  return response.data;
}

/**
 * Получить document-связи для требования
 */
export async function getRequirementLinks(requirementId: string): Promise<TraceabilityLinkDto[]> {
  const response = await api.get<TraceabilityLinkDto[]>(`${BASE_URL}/links/requirement/${requirementId}`);
  return response.data;
}

/**
 * Получить входящие связи для документа
 */
export async function getDocumentIncomingLinks(documentId: string): Promise<TraceabilityLinkDto[]> {
  const response = await api.get<TraceabilityLinkDto[]>(`${BASE_URL}/links/document/${documentId}/incoming`);
  return response.data;
}

/**
 * Получить TMS-связи страницы Knowledge по публичному ID страницы.
 */
export async function getKnowledgePageLinks(knowledgePageId: string): Promise<TraceabilityLinkDto[]> {
  const response = await api.get<TraceabilityLinkDto[]>(
    `${BASE_URL}/links/knowledge-page/${knowledgePageId}`
  );
  return response.data;
}

/**
 * Получить связи для проекта
 */
export async function getProjectLinks(projectId: string): Promise<TraceabilityLinkDto[]> {
  const response = await api.get<TraceabilityLinkDto[]>(`${BASE_URL}/links/project/${projectId}`);
  return response.data;
}

/**
 * Деактивировать связь
 */
export async function deactivateLink(linkId: string, reason?: string): Promise<void> {
  const url = reason 
    ? `${BASE_URL}/links/${linkId}?reason=${encodeURIComponent(reason)}`
    : `${BASE_URL}/links/${linkId}`;
  await api.delete<void>(url);
}

/**
 * Получить количество связей для сущности
 */
export async function countLinks(
  entityType: EntityType,
  entityId: string
): Promise<LinkCount> {
  const response = await api.get<LinkCount>(
    `${BASE_URL}/links/count/${entityType}/${entityId}`
  );
  return response.data;
}

/**
 * Вспомогательные функции для отображения
 */

export function getLinkTypeLabel(linkType: LinkType): string {
  const labels: Record<LinkType, string> = {
    DERIVED_FROM: 'Создан на основе',
    VALIDATES: 'Проверяет',
    COVERS: 'Покрывает',
    REFERENCES: 'Ссылается на',
    IMPLEMENTS: 'Реализует',
    SUPERSEDES: 'Заменяет',
    TESTED_BY: 'Тестируется',
    COVERED_BY: 'Покрывается',
    RELATED_TO: 'Связан с',
    DEPENDS_ON: 'Зависит от',
    BLOCKS: 'Блокирует',
    DUPLICATE_OF: 'Дубликат'
  };
  return labels[linkType] || linkType;
}

export function getEntityTypeLabel(entityType: EntityType): string {
  const labels: Record<EntityType, string> = {
    TEST_CASE: 'Тест-кейс',
    KNOWLEDGE_PAGE: 'Страница БЗ',
    DOCUMENT: 'Документ',
    REQUIREMENT: 'Требование',
    JIRA_TASK: 'Задача Jira',
    ANALYTICS_REPORT: 'Аналитический отчёт',
    API_SPEC: 'API спецификация',
    DESIGN_DOC: 'Дизайн-документ'
  };
  return labels[entityType] || entityType;
}

export function getSourceSystemLabel(sourceSystem: string): string {
  const labels: Record<string, string> = {
    CONFLUENCE: 'Confluence',
    JIRA: 'Jira',
    GIT: 'Git',
    FILE: 'Файл',
    MANUAL: 'Вручную',
    KNOWLEDGE_BASE: 'База знаний',
    EXTERNAL_API: 'Внешний API'
  };
  return labels[sourceSystem] || sourceSystem;
}

/**
 * Результат оценки уверенности связи
 */
export interface LinkConfidenceResult {
  linkId: string;
  confidence: number;
  suggestedLinkType: string;
  reason: string;
  evidence: string | null;
}

/**
 * Оценить уверенность связи с помощью ИИ
 */
export async function evaluateLinkConfidence(linkId: string): Promise<LinkConfidenceResult> {
  const response = await api.post<LinkConfidenceResult>(`${BASE_URL}/links/${linkId}/evaluate`);
  return response.data;
}

/**
 * Обновить уверенность связи
 */
export async function updateLinkConfidence(
  linkId: string, 
  confidence: number, 
  reason?: string
): Promise<TraceabilityLinkDto> {
  const url = reason 
    ? `${BASE_URL}/links/${linkId}/confidence?confidence=${confidence}&reason=${encodeURIComponent(reason)}`
    : `${BASE_URL}/links/${linkId}/confidence?confidence=${confidence}`;
  const response = await api.patch<TraceabilityLinkDto>(url);
  return response.data;
}
