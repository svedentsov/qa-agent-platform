const BASE_URL = '/api/v1/testcases/agents';

// Base AgentResult type
export interface BaseAgentResult {
  status: 'SUCCESS' | 'FAILURE' | 'PARTIAL';
  output?: unknown;
  error?: string;
}

// Extended AgentResult with metrics
export interface AgentResult extends BaseAgentResult {
  metrics?: {
    duration?: number;
    model?: string;
    tokensUsed?: number;
    [key: string]: unknown;
  };
}

// ==================== Types ====================

export interface AdversarialTesterRequest {
  testCaseId: string;
  projectId?: string;
}

export interface CoverageAnalyzerRequest {
  projectId?: string;
  testCaseId?: string;
}

export interface TestCaseGeneratorRequest {
  projectId?: string;
  sourceId?: string;
  requirements: string;
  targetCount?: number;
  testType?: string;
  priority?: string;
}

export interface TestDesignerRequest {
  requirements?: string;
  feature?: string;
  userStory?: string;
}

export interface ClusteringRequest {
  projectId?: string;
  testCaseId?: string;
}

export interface DebtAnalyzerRequest {
  projectId?: string;
}

export interface RequirementTracerRequest {
  testCaseId?: string;
  projectId?: string;
  requirements?: string;
}

export interface QualityGateRequest {
  projectId: string;
  releaseVersion?: string;
  qualityCriteria?: Record<string, unknown>;
}

export interface GeneratedTestCase {
  title: string;
  description?: string;
  type: 'POSITIVE' | 'NEGATIVE' | 'EDGE_CASE';
  priority: 'HIGH' | 'MEDIUM' | 'LOW';
  preconditions?: string;
  steps: Array<{
    step: string;
    testData?: string;
    expectedResult?: string;
  }>;
  expectedResult: string;
  tags?: string[];
  estimatedDuration?: number;
  automationPotential?: 'HIGH' | 'MEDIUM' | 'LOW' | 'NONE';
  relatedRequirements?: string[];
  projectId?: string;
  sourceId?: string;
  generatedBy: string;
  generatedAt: string;
  status: string;
}

export interface CoverageAnalysis {
  coveragePercentage: number;
  coverageByType: {
    positive: number;
    negative: number;
    edgeCase: number;
  };
  coverageGaps: Array<{
    area: string;
    description: string;
    severity: 'HIGH' | 'MEDIUM' | 'LOW';
    suggestedTests: string[];
  }>;
  riskAreas: Array<{
    area: string;
    riskLevel: 'HIGH' | 'MEDIUM' | 'LOW';
    reason: string;
    mitigation: string;
  }>;
  recommendations: string[];
  priorityActions: Array<{
    action: string;
    priority: 'HIGH' | 'MEDIUM' | 'LOW';
    effort: 'LOW' | 'MEDIUM' | 'HIGH';
  }>;
}

export interface ClusteringResult {
  clusters: Array<{
    clusterId: string;
    clusterName: string;
    clusterTheme: string;
    testCaseIds: string[];
    representativeTestId: string;
    similarityScore: number;
    recommendation: string;
  }>;
  potentialDuplicates: Array<{
    testCaseId1: string;
    testCaseId2: string;
    similarityScore: number;
    reason: string;
    action: 'MERGE' | 'KEEP_BOTH' | 'REVIEW';
  }>;
  clustersCount: number;
  potentialDuplicatesCount: number;
  optimizationPotential: number;
  recommendations: string[];
}

export interface DebtAnalysis {
  totalDebtScore: number;
  debtCategories: Array<{
    category: string;
    score: number;
    description: string;
    items: Array<{
      testCaseId: string;
      issue: string;
      recommendation: string;
      effort: 'LOW' | 'MEDIUM' | 'HIGH';
    }>;
  }>;
  criticalItems: Array<{
    testCaseId: string;
    title: string;
    issue: string;
    impact: 'HIGH' | 'MEDIUM' | 'LOW';
    recommendation: string;
  }>;
  criticalItemsCount: number;
  estimatedEffortHours: number;
  priorityActions: Array<{
    action: string;
    priority: number;
    effort: 'LOW' | 'MEDIUM' | 'HIGH';
    impact: 'HIGH' | 'MEDIUM' | 'LOW';
  }>;
  recommendations: string[];
  debtTrend: 'INCREASING' | 'STABLE' | 'DECREASING';
}

export interface QualityGateResult {
  passed: boolean;
  overallScore: number;
  decision: 'GO' | 'NO_GO' | 'CONDITIONAL_GO';
  criteriaResults: Array<{
    criterion: string;
    target: number;
    actual: number;
    passed: boolean;
    weight: number;
    notes: string;
  }>;
  riskAssessment: {
    overallRisk: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
    risks: Array<{
      area: string;
      severity: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
      description: string;
      mitigation: string;
    }>;
  };
  recommendations: Array<{
    priority: 'HIGH' | 'MEDIUM' | 'LOW';
    recommendation: string;
    impact: string;
  }>;
  blockers: string[];
  criticalIssuesCount: number;
  conditionsForGo: string[];
  signOff: {
    ready: boolean;
    confidence: number;
    nextSteps: string[];
  };
}

// ==================== API Functions ====================

/**
 * Запуск генерации негативных и граничных тестов.
 */
export const executeAdversarialTester = async (
  request: AdversarialTesterRequest
): Promise<AgentResult> => {
  const response = await fetch(`${BASE_URL}/adversarial-tester/execute`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute adversarial tester');
  return response.json();
};

/**
 * Запуск анализа покрытия тестами.
 */
export const executeCoverageAnalyzer = async (
  request: CoverageAnalyzerRequest
): Promise<AgentResult> => {
  const response = await fetch(`${BASE_URL}/coverage-analyzer/execute`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute coverage analyzer');
  return response.json();
};

/**
 * Запуск генерации тест-кейсов из требований.
 */
export const executeTestCaseGenerator = async (
  request: TestCaseGeneratorRequest
): Promise<AgentResult> => {
  const response = await fetch(`${BASE_URL}/test-generator/execute`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute test case generator');
  return response.json();
};

/**
 * Запуск проектирования happy path теста.
 */
export const executeTestDesigner = async (
  request: TestDesignerRequest
): Promise<AgentResult> => {
  const response = await fetch(`${BASE_URL}/test-designer/execute`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute test designer');
  return response.json();
};

/**
 * Запуск кластеризации тест-кейсов.
 */
export const executeClustering = async (
  request: ClusteringRequest
): Promise<AgentResult> => {
  const response = await fetch(`${BASE_URL}/clustering/execute`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute clustering');
  return response.json();
};

/**
 * Запуск анализа тестового техдолга.
 */
export const executeDebtAnalyzer = async (
  request: DebtAnalyzerRequest
): Promise<AgentResult> => {
  const response = await fetch(`${BASE_URL}/debt-analyzer/execute`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute debt analyzer');
  return response.json();
};

/**
 * Запуск трассировки требований.
 */
export const executeRequirementTracer = async (
  request: RequirementTracerRequest
): Promise<AgentResult> => {
  const response = await fetch(`${BASE_URL}/requirement-tracer/execute`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute requirement tracer');
  return response.json();
};

/**
 * Запуск оценки качества (Quality Gate).
 */
export const executeQualityGate = async (
  request: QualityGateRequest
): Promise<AgentResult> => {
  const response = await fetch(`${BASE_URL}/quality-gate/execute`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
  });
  if (!response.ok) throw new Error('Failed to execute quality gate');
  return response.json();
};

// ==================== Agent Extended API Object ====================

export const agentExtendedApi = {
  executeAdversarialTester,
  executeCoverageAnalyzer,
  executeTestCaseGenerator,
  executeTestDesigner,
  executeClustering,
  executeDebtAnalyzer,
  executeRequirementTracer,
  executeQualityGate,
};

export default agentExtendedApi;