import { useState, useCallback, useRef, useEffect } from 'react';
import {
  reviewTestCaseWithAI,
  findSimilarTestCases,
  prioritizeTestCase,
  analyzeTestCaseDependencies,
  analyzeDuplicates,
  AIReviewResult,
  SimilarTestCase,
  PriorityResult,
  DependencyResult
} from '../api/testCaseApi';
import {
  agentExtendedApi,
  AgentResult,
  GeneratedTestCase,
  CoverageAnalysis,
  ClusteringResult,
  DebtAnalysis,
  QualityGateResult as QualityGateResultType
} from '../api';
import { TestCase } from '../types';

// ==================== Types ====================

export interface ExecutionRecord {
  id: string;
  agentId: string;
  agentName: string;
  status: 'pending' | 'running' | 'success' | 'error';
  progress: number;
  result?: AgentResult;
  startedAt: string;
  completedAt?: string;
  error?: string;
}

export interface UseAIAgentsReturn {
  // Состояния
  isLoading: boolean;
  error: string | null;
  
  // Результаты (legacy)
  reviewResult: AIReviewResult | null;
  similarCases: SimilarTestCase[];
  priorityResult: PriorityResult | null;
  dependencyResult: DependencyResult | null;
  duplicates: Array<{ testCase1: TestCase; testCase2: TestCase; similarityScore: number; reason: string }>;
  
  // Новые результаты
  generatedTestCases: GeneratedTestCase[];
  coverageAnalysis: CoverageAnalysis | null;
  clusteringResult: ClusteringResult | null;
  debtAnalysis: DebtAnalysis | null;
  qualityGateResult: QualityGateResultType | null;
  
  // История выполнений
  executionHistory: ExecutionRecord[];
  runningExecutions: ExecutionRecord[];
  
  // Legacy методы
  reviewWithAI: (testCase: TestCase) => Promise<void>;
  findSimilar: (testCase: TestCase, projectId: string) => Promise<void>;
  analyzePriority: (testCase: TestCase) => Promise<void>;
  analyzeDependencies: (testCase: TestCase, relatedTestCases: TestCase[]) => Promise<void>;
  findDuplicates: (testCases: TestCase[]) => Promise<void>;
  
  // Новые методы
  generateTestCases: (params: {
    projectId?: string;
    sourceId?: string;
    requirements: string;
    targetCount?: number;
    testType?: string;
    priority?: string;
  }) => Promise<AgentResult | null>;
  
  analyzeCoverage: (params: {
    projectId?: string;
    testCaseId?: string;
  }) => Promise<AgentResult | null>;
  
  analyzeDebt: (params: {
    projectId?: string;
  }) => Promise<AgentResult | null>;
  
  executeClustering: (params: {
    projectId?: string;
    testCaseId?: string;
  }) => Promise<AgentResult | null>;
  
  executeQualityGate: (params: {
    projectId: string;
    releaseVersion?: string;
  }) => Promise<AgentResult | null>;
  
  executeAdversarialTester: (params: {
    testCaseId: string;
    projectId?: string;
  }) => Promise<AgentResult | null>;
  
  // Управление
  clearHistory: () => void;
  cancelExecution: (executionId: string) => void;
  reset: () => void;
}

// ==================== Hook ====================

export const useAIAgents = (): UseAIAgentsReturn => {
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  
  // Legacy results
  const [reviewResult, setReviewResult] = useState<AIReviewResult | null>(null);
  const [similarCases, setSimilarCases] = useState<SimilarTestCase[]>([]);
  const [priorityResult, setPriorityResult] = useState<PriorityResult | null>(null);
  const [dependencyResult, setDependencyResult] = useState<DependencyResult | null>(null);
  const [duplicates, setDuplicates] = useState<Array<{ testCase1: TestCase; testCase2: TestCase; similarityScore: number; reason: string }>>([]);
  
  // New results
  const [generatedTestCases, setGeneratedTestCases] = useState<GeneratedTestCase[]>([]);
  const [coverageAnalysis, setCoverageAnalysis] = useState<CoverageAnalysis | null>(null);
  const [clusteringResult, setClusteringResult] = useState<ClusteringResult | null>(null);
  const [debtAnalysis, setDebtAnalysis] = useState<DebtAnalysis | null>(null);
  const [qualityGateResult, setQualityGateResult] = useState<QualityGateResultType | null>(null);
  
  // Execution tracking
  const [executionHistory, setExecutionHistory] = useState<ExecutionRecord[]>([]);
  const cancelControllers = useRef<Map<string, AbortController>>(new Map());

  // Running executions
  const runningExecutions = executionHistory.filter(e => e.status === 'running');

  // Cleanup on unmount
  useEffect(() => {
    return () => {
      cancelControllers.current.forEach(controller => controller.abort());
    };
  }, []);

  const handleError = (err: unknown) => {
    const message = err instanceof Error ? err.message : 'Произошла ошибка';
    setError(message);
    setIsLoading(false);
  };

  const createExecution = (agentId: string, agentName: string): string => {
    const id = `${agentId}-${Date.now()}`;
    const execution: ExecutionRecord = {
      id,
      agentId,
      agentName,
      status: 'running',
      progress: 0,
      startedAt: new Date().toISOString(),
    };
    setExecutionHistory(prev => [execution, ...prev]);
    return id;
  };

  const updateExecution = (id: string, updates: Partial<ExecutionRecord>) => {
    setExecutionHistory(prev => prev.map(e => 
      e.id === id ? { ...e, ...updates } : e
    ));
  };

  const completeExecution = (id: string, result: AgentResult, success: boolean) => {
    setExecutionHistory(prev => prev.map(e => 
      e.id === id ? {
        ...e,
        status: success ? 'success' : 'error',
        progress: 100,
        result,
        completedAt: new Date().toISOString(),
        error: success ? undefined : result.error
      } : e
    ));
  };

  // ==================== Legacy Methods ====================

  const reviewWithAI = useCallback(async (testCase: TestCase) => {
    setIsLoading(true);
    setError(null);
    try {
      const result = await reviewTestCaseWithAI(testCase.id, testCase);
      setReviewResult(result);
    } catch (err) {
      handleError(err);
    } finally {
      setIsLoading(false);
    }
  }, []);

  const findSimilar = useCallback(async (testCase: TestCase, projectId: string) => {
    setIsLoading(true);
    setError(null);
    try {
      const result = await findSimilarTestCases(testCase, projectId);
      setSimilarCases(result);
    } catch (err) {
      handleError(err);
    } finally {
      setIsLoading(false);
    }
  }, []);

  const analyzePriority = useCallback(async (testCase: TestCase) => {
    setIsLoading(true);
    setError(null);
    try {
      const result = await prioritizeTestCase(testCase);
      setPriorityResult(result);
    } catch (err) {
      handleError(err);
    } finally {
      setIsLoading(false);
    }
  }, []);

  const analyzeDependencies = useCallback(async (testCase: TestCase, relatedTestCases: TestCase[]) => {
    setIsLoading(true);
    setError(null);
    try {
      const result = await analyzeTestCaseDependencies(testCase, relatedTestCases);
      setDependencyResult(result);
    } catch (err) {
      handleError(err);
    } finally {
      setIsLoading(false);
    }
  }, []);

  const findDuplicates = useCallback(async (testCases: TestCase[]) => {
    setIsLoading(true);
    setError(null);
    try {
      const result = await analyzeDuplicates(testCases);
      setDuplicates(result);
    } catch (err) {
      handleError(err);
    } finally {
      setIsLoading(false);
    }
  }, []);

  // ==================== New Methods ====================

  const generateTestCases = useCallback(async (params: {
    projectId?: string;
    sourceId?: string;
    requirements: string;
    targetCount?: number;
    testType?: string;
    priority?: string;
  }): Promise<AgentResult | null> => {
    const executionId = createExecution('test-case-generator', 'Test Case Generator');
    setIsLoading(true);
    setError(null);

    try {
      const result = await agentExtendedApi.executeTestCaseGenerator(params);
      const success = result.status === 'SUCCESS';
      
      completeExecution(executionId, result, success);
      
      if (success && result.output) {
        const output = result.output as { testCases?: GeneratedTestCase[]; generatedTestCases?: GeneratedTestCase[] };
        const testCases = output.testCases || output.generatedTestCases || [];
        setGeneratedTestCases(testCases);
      }
      
      return result;
    } catch (err) {
      handleError(err);
      updateExecution(executionId, { 
        status: 'error', 
        error: err instanceof Error ? err.message : 'Unknown error',
        completedAt: new Date().toISOString()
      });
      return null;
    } finally {
      setIsLoading(false);
    }
  }, []);

  const analyzeCoverage = useCallback(async (params: {
    projectId?: string;
    testCaseId?: string;
  }): Promise<AgentResult | null> => {
    const executionId = createExecution('test-coverage-analyzer', 'Coverage Analyzer');
    setIsLoading(true);
    setError(null);

    try {
      const result = await agentExtendedApi.executeCoverageAnalyzer(params);
      const success = result.status === 'SUCCESS';
      
      completeExecution(executionId, result, success);
      
      if (success && result.output) {
        setCoverageAnalysis(result.output as CoverageAnalysis);
      }
      
      return result;
    } catch (err) {
      handleError(err);
      updateExecution(executionId, { 
        status: 'error', 
        error: err instanceof Error ? err.message : 'Unknown error',
        completedAt: new Date().toISOString()
      });
      return null;
    } finally {
      setIsLoading(false);
    }
  }, []);

  const analyzeDebt = useCallback(async (params: {
    projectId?: string;
  }): Promise<AgentResult | null> => {
    const executionId = createExecution('test-debt-analyzer', 'Debt Analyzer');
    setIsLoading(true);
    setError(null);

    try {
      const result = await agentExtendedApi.executeDebtAnalyzer(params);
      const success = result.status === 'SUCCESS';
      
      completeExecution(executionId, result, success);
      
      if (success && result.output) {
        setDebtAnalysis(result.output as DebtAnalysis);
      }
      
      return result;
    } catch (err) {
      handleError(err);
      updateExecution(executionId, { 
        status: 'error', 
        error: err instanceof Error ? err.message : 'Unknown error',
        completedAt: new Date().toISOString()
      });
      return null;
    } finally {
      setIsLoading(false);
    }
  }, []);

  const executeClustering = useCallback(async (params: {
    projectId?: string;
    testCaseId?: string;
  }): Promise<AgentResult | null> => {
    const executionId = createExecution('test-case-clustering', 'Test Clustering');
    setIsLoading(true);
    setError(null);

    try {
      const result = await agentExtendedApi.executeClustering(params);
      const success = result.status === 'SUCCESS';
      
      completeExecution(executionId, result, success);
      
      if (success && result.output) {
        setClusteringResult(result.output as ClusteringResult);
      }
      
      return result;
    } catch (err) {
      handleError(err);
      updateExecution(executionId, { 
        status: 'error', 
        error: err instanceof Error ? err.message : 'Unknown error',
        completedAt: new Date().toISOString()
      });
      return null;
    } finally {
      setIsLoading(false);
    }
  }, []);

  const executeQualityGate = useCallback(async (params: {
    projectId: string;
    releaseVersion?: string;
  }): Promise<AgentResult | null> => {
    const executionId = createExecution('test-quality-gate', 'Quality Gate');
    setIsLoading(true);
    setError(null);

    try {
      const result = await agentExtendedApi.executeQualityGate(params);
      const success = result.status === 'SUCCESS';
      
      completeExecution(executionId, result, success);
      
      if (success && result.output) {
        setQualityGateResult(result.output as QualityGateResultType);
      }
      
      return result;
    } catch (err) {
      handleError(err);
      updateExecution(executionId, { 
        status: 'error', 
        error: err instanceof Error ? err.message : 'Unknown error',
        completedAt: new Date().toISOString()
      });
      return null;
    } finally {
      setIsLoading(false);
    }
  }, []);

  const executeAdversarialTester = useCallback(async (params: {
    testCaseId: string;
    projectId?: string;
  }): Promise<AgentResult | null> => {
    const executionId = createExecution('adversarial-tester', 'Adversarial Tester');
    setIsLoading(true);
    setError(null);

    try {
      const result = await agentExtendedApi.executeAdversarialTester(params);
      const success = result.status === 'SUCCESS';
      
      completeExecution(executionId, result, success);
      
      if (success && result.output) {
        const output = result.output as { testCases?: GeneratedTestCase[]; generatedTestCases?: GeneratedTestCase[] };
        const testCases = output.testCases || output.generatedTestCases || [];
        setGeneratedTestCases(prev => [...prev, ...testCases]);
      }
      
      return result;
    } catch (err) {
      handleError(err);
      updateExecution(executionId, { 
        status: 'error', 
        error: err instanceof Error ? err.message : 'Unknown error',
        completedAt: new Date().toISOString()
      });
      return null;
    } finally {
      setIsLoading(false);
    }
  }, []);

  // ==================== Management Methods ====================

  const clearHistory = useCallback(() => {
    setExecutionHistory([]);
  }, []);

  const cancelExecution = useCallback((executionId: string) => {
    const controller = cancelControllers.current.get(executionId);
    if (controller) {
      controller.abort();
      cancelControllers.current.delete(executionId);
    }
    updateExecution(executionId, { 
      status: 'error', 
      error: 'Cancelled by user',
      completedAt: new Date().toISOString()
    });
  }, []);

  const reset = useCallback(() => {
    // Legacy
    setReviewResult(null);
    setSimilarCases([]);
    setPriorityResult(null);
    setDependencyResult(null);
    setDuplicates([]);
    // New
    setGeneratedTestCases([]);
    setCoverageAnalysis(null);
    setClusteringResult(null);
    setDebtAnalysis(null);
    setQualityGateResult(null);
    // Common
    setError(null);
    setExecutionHistory([]);
  }, []);

  return {
    // States
    isLoading,
    error,
    
    // Legacy results
    reviewResult,
    similarCases,
    priorityResult,
    dependencyResult,
    duplicates,
    
    // New results
    generatedTestCases,
    coverageAnalysis,
    clusteringResult,
    debtAnalysis,
    qualityGateResult,
    
    // Execution tracking
    executionHistory,
    runningExecutions,
    
    // Legacy methods
    reviewWithAI,
    findSimilar,
    analyzePriority,
    analyzeDependencies,
    findDuplicates,
    
    // New methods
    generateTestCases,
    analyzeCoverage,
    analyzeDebt,
    executeClustering,
    executeQualityGate,
    executeAdversarialTester,
    
    // Management
    clearHistory,
    cancelExecution,
    reset
  };
};

export default useAIAgents;