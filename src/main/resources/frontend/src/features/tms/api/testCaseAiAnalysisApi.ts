import { api } from '../../../api';
import { TestCase } from '../types';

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

type AgentEnvelope<TData> = Array<{
  data?: TData;
}>;

type DuplicateCandidate = {
  testCase1: TestCase;
  testCase2: TestCase;
  similarityScore: number;
  reason: string;
};

export const reviewTestCaseWithAI = async (testCaseId: string, testCase: TestCase): Promise<AIReviewResult> => {
  const response = await api.post<AgentEnvelope<{ reviewResult: AIReviewResult }>>(`${AGENTS_URL}/review`, {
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
  return response.data[0]?.data?.reviewResult as AIReviewResult;
};

export const findSimilarTestCases = async (
  testCase: TestCase,
  projectId: string,
  minSimilarity = 0.7
): Promise<SimilarTestCase[]> => {
  const response = await api.post<AgentEnvelope<{ similarCases?: SimilarTestCase[] }>>(`${AGENTS_URL}/find-similar`, {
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

export const prioritizeTestCase = async (testCase: TestCase): Promise<PriorityResult> => {
  const response = await api.post<AgentEnvelope<{ priority: PriorityResult }>>(`${AGENTS_URL}/prioritize`, {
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
  return response.data[0]?.data?.priority as PriorityResult;
};

export const analyzeTestCaseDependencies = async (
  testCase: TestCase,
  relatedTestCases: TestCase[]
): Promise<DependencyResult> => {
  const response = await api.post<AgentEnvelope<{ dependencies: DependencyResult }>>(`${AGENTS_URL}/analyze-dependencies`, {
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
  return response.data[0]?.data?.dependencies as DependencyResult;
};

export const analyzeDuplicates = async (testCases: TestCase[]): Promise<DuplicateCandidate[]> => {
  const response = await api.post<AgentEnvelope<{
    result?: {
      metadata?: {
        potentialDuplicates?: DuplicateCandidate[];
      };
    };
  }>>(`${AGENTS_URL}/bulk-operations`, {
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
