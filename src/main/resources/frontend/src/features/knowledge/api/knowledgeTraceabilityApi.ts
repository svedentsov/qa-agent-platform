/**
 * API модуль для работы с traceability связями между документами знаний и тест-кейсами
 */
import { api } from '../../../api';

export interface KnowledgeTestRelation {
  id: string;
  knowledgePageId: string;
  testCaseId: string;
  relationType: string;
  confidenceScore: number;
  createdByAi: boolean;
  metadata?: Record<string, unknown>;
  createdAt: string;
  updatedAt: string;
}

export interface KnowledgeTestRelationWithTestCase {
  relation: KnowledgeTestRelation;
  testCase: {
    id: string;
    title: string;
    description?: string;
    status?: string;
    priority?: string;
  };
}

/**
 * Создать связь между документом знаний и тест-кейсом
 */
export const createRelation = async (
  knowledgePageId: string,
  testCaseId: string,
  relationType: string = 'covers'
): Promise<KnowledgeTestRelation> => {
  const params = new URLSearchParams({
    knowledgePageId,
    testCaseId,
    relationType,
  });
  
  const response = await api.post<KnowledgeTestRelation>(`/knowledge/traceability/relations?${params}`);
  return response.data;
};

/**
 * Связать тест-кейс с документом (после генерации)
 */
export const linkTestCase = async (
  knowledgePageId: string,
  testCaseId: string
): Promise<KnowledgeTestRelation> => {
  const params = new URLSearchParams({
    knowledgePageId,
    testCaseId,
  });
  
  const response = await api.post<KnowledgeTestRelation>(`/knowledge/traceability/link?${params}`);
  return response.data;
};

/**
 * Получить все связи для документа знаний
 */
export const getRelationsForKnowledgePage = async (
  knowledgePageId: string
): Promise<KnowledgeTestRelation[]> => {
  const response = await api.get<KnowledgeTestRelation[]>(`/knowledge/traceability/knowledge/${knowledgePageId}/relations`);
  return response.data;
};

/**
 * Получить все связи для тест-кейса
 */
export const getRelationsForTestCase = async (
  testCaseId: string
): Promise<KnowledgeTestRelation[]> => {
  const response = await api.get<KnowledgeTestRelation[]>(`/knowledge/traceability/testcase/${testCaseId}/relations`);
  return response.data;
};

/**
 * Получить количество связанных тест-кейсов для документа
 */
export const getTestCaseCount = async (
  knowledgePageId: string
): Promise<number> => {
  const response = await api.get<number>(`/knowledge/traceability/knowledge/${knowledgePageId}/testcase-count`);
  return response.data;
};

/**
 * Удалить связь
 */
export const deleteRelation = async (relationId: string): Promise<void> => {
  await api.delete(`/knowledge/traceability/relations/${relationId}`);
};

/**
 * Удалить связь между документом и тест-кейсом
 */
export const deleteRelationBetween = async (
  knowledgePageId: string,
  testCaseId: string
): Promise<void> => {
  const params = new URLSearchParams({
    knowledgePageId,
    testCaseId,
  });
  
  await api.delete(`/knowledge/traceability/relations?${params}`);
};

/**
 * Получить связанные тест-кейсы с полной информацией
 */
export const getLinkedTestCases = async (
  knowledgePageId: string
): Promise<KnowledgeTestRelationWithTestCase[]> => {
  const response = await api.get<KnowledgeTestRelationWithTestCase[]>(`/knowledge/traceability/knowledge/${knowledgePageId}/test-cases`);
  return response.data;
};

/**
 * Обновить связь
 */
export const updateRelation = async (
  relationId: string,
  relationType?: string,
  confidenceScore?: number
): Promise<KnowledgeTestRelation> => {
  const params = new URLSearchParams();
  
  if (relationType) {
    params.append('relationType', relationType);
  }
  if (confidenceScore !== undefined) {
    params.append('confidenceScore', confidenceScore.toString());
  }
  
  const response = await api.post<KnowledgeTestRelation>(`/knowledge/traceability/relations/${relationId}?${params}`);
  return response.data;
};

// === Matrix API ===

export interface TraceabilityMatrixDto {
  knowledgePages: KnowledgePageRow[];
  testCases: TestCaseColumn[];
  links: Record<string, Record<string, LinkInfo>>;
  statistics: MatrixStatistics;
}

export interface KnowledgePageRow {
  id: string;
  title: string;
  requirementType?: string;
  requirementPriority?: string;
  classificationConfidence?: number;
  linkedTestCasesCount: number;
  coveragePercentage: number;
  lastModified?: string;
}

export interface TestCaseColumn {
  id: string;
  title: string;
  status: string;
  priority: string;
  linkedDocumentsCount: number;
}

export interface LinkInfo {
  id: string;
  relationType: 'COVERS' | 'VALIDATES' | 'REFERENCES' | 'DEPENDS_ON';
  confidenceScore?: number;
  createdByAi: boolean;
  createdAt: string;
}

export interface MatrixStatistics {
  totalKnowledgePages: number;
  totalTestCases: number;
  totalLinks: number;
  coveragePercentage: number;
  pagesWithoutTests: number;
  orphanTests: number;
  aiGeneratedLinks: number;
  manualLinks: number;
}

/**
 * Получить полную матрицу прослеживаемости
 */
export const getTraceabilityMatrix = async (): Promise<TraceabilityMatrixDto> => {
  const response = await api.get<TraceabilityMatrixDto>('/knowledge/traceability/matrix');
  return response.data;
};

/**
 * Получить матрицу прослеживаемости для проекта
 */
export const getTraceabilityMatrixForProject = async (
  projectId: string
): Promise<TraceabilityMatrixDto> => {
  const response = await api.get<TraceabilityMatrixDto>(`/knowledge/traceability/matrix/project/${projectId}`);
  return response.data;
};

// === Coverage API ===

export interface PageCoverageMetrics {
  pageId: string;
  pageTitle: string;
  requirementType?: string;
  requirementPriority?: string;
  classificationConfidence?: number;
  totalTestCases: number;
  manualTestCases: number;
  aiGeneratedTestCases: number;
  averageConfidence: number;
  coverageScore: number;
  coverageLevel: 'NONE' | 'LOW' | 'MEDIUM' | 'HIGH';
  lastModified: string;
  analyzedAt: string;
}

export interface CoverageReport {
  totalPages: number;
  coveredPages: number;
  uncoveredPages: number;
  overallCoverage: number;
  totalTestRelations: number;
  averageTestsPerPage: number;
  coverageByRequirementType: CoverageBreakdown[];
  coverageByRequirementPriority: CoverageBreakdown[];
  pageMetrics: PageCoverageMetrics[];
  topUncoveredPages: PageCoverageMetrics[];
  topLowCoveragePages: PageCoverageMetrics[];
  analyzedAt: string;
}

export interface CoverageBreakdown {
  key: string;
  total: number;
  covered: number;
  uncovered: number;
  coverage: number;
}

export interface CoverageGap {
  pageId: string;
  pageTitle: string;
  requirementType?: string;
  requirementPriority?: string;
  gapType: 'NO_COVERAGE' | 'LOW_COVERAGE' | 'OUTDATED_TESTS';
  priority: number;
  reason: string;
  suggestedAction: string;
  currentCoverage?: number;
}

export interface PrioritizedPage {
  pageId: string;
  pageTitle: string;
  requirementType?: string;
  requirementPriority?: string;
  currentTestCount: number;
  riskScore: number;
  priority: number;
  riskFactors: string[];
  recommendation: string;
}

/**
 * Получить статистику покрытия документа
 */
export const getCoverageStats = async (
  knowledgePageId: string
): Promise<PageCoverageMetrics> => {
  const response = await api.get<PageCoverageMetrics>(`/knowledge/traceability/knowledge/${knowledgePageId}/coverage-stats`);
  return response.data;
};

/**
 * Получить общий отчёт о покрытии
 */
export const getCoverageReport = async (): Promise<CoverageReport> => {
  const response = await api.get<CoverageReport>('/knowledge/traceability/coverage/report');
  return response.data;
};

/**
 * Найти непокрытые документы
 */
export const findCoverageGaps = async (): Promise<CoverageGap[]> => {
  const response = await api.get<CoverageGap[]>('/knowledge/traceability/coverage/gaps');
  return response.data;
};

/**
 * Приоритизация документов по рискам
 */
export const prioritizeByRisk = async (): Promise<PrioritizedPage[]> => {
  const response = await api.get<PrioritizedPage[]>('/knowledge/traceability/coverage/priorities');
  return response.data;
};

// === Auto-link API ===

/**
 * Автоматически связать документ с тест-кейсами
 */
export const autoLinkKnowledgePage = async (
  knowledgePageId: string,
  projectId?: string
): Promise<KnowledgeTestRelation[]> => {
  const params = new URLSearchParams();
  if (projectId) {
    params.append('projectId', projectId);
  }
  const response = await api.post<KnowledgeTestRelation[]>(`/knowledge/traceability/auto-link/knowledge/${knowledgePageId}?${params}`);
  return response.data;
};

/**
 * Массовое автоматическое связывание
 */
export const autoLinkAllUncoveredPages = async (
  projectId?: string
): Promise<number> => {
  const params = new URLSearchParams();
  if (projectId) {
    params.append('projectId', projectId);
  }
  const response = await api.post<number>(`/knowledge/traceability/auto-link/all?${params}`);
  return response.data;
};

// === Legacy support - for backward compatibility ===
export const getIncomingLinks = async (
  entityType: string,
  entityId: string
): Promise<KnowledgeTestRelation[]> => {
  if (entityType === 'KNOWLEDGE_PAGE') {
    return getRelationsForKnowledgePage(entityId);
  }
  return [];
};

export const countLinks = async (
  entityType: string,
  entityId: string
): Promise<number> => {
  if (entityType === 'KNOWLEDGE_PAGE') {
    return getTestCaseCount(entityId);
  }
  return 0;
};

export type LinkType = 'covers' | 'validates' | 'references' | 'depends_on';

export const getLinkTypeLabel = (type: string): string => {
  const labels: Record<string, string> = {
    'covers': 'Покрывает',
    'validates': 'Валидирует',
    'references': 'Ссылается',
    'depends_on': 'Зависит от'
  };
  return labels[type] || type;
};
