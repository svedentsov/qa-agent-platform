import { useState, useCallback } from 'react';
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
import { TestCase } from '../types';

interface UseAIAgentsReturn {
  // Состояния
  isLoading: boolean;
  error: string | null;
  
  // Результаты
  reviewResult: AIReviewResult | null;
  similarCases: SimilarTestCase[];
  priorityResult: PriorityResult | null;
  dependencyResult: DependencyResult | null;
  duplicates: Array<{ testCase1: TestCase; testCase2: TestCase; similarityScore: number; reason: string }>;
  
  // Методы
  reviewWithAI: (testCase: TestCase) => Promise<void>;
  findSimilar: (testCase: TestCase, projectId: string) => Promise<void>;
  analyzePriority: (testCase: TestCase) => Promise<void>;
  analyzeDependencies: (testCase: TestCase, relatedTestCases: TestCase[]) => Promise<void>;
  findDuplicates: (testCases: TestCase[]) => Promise<void>;
  
  // Сброс
  reset: () => void;
}

export const useAIAgents = (): UseAIAgentsReturn => {
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  
  const [reviewResult, setReviewResult] = useState<AIReviewResult | null>(null);
  const [similarCases, setSimilarCases] = useState<SimilarTestCase[]>([]);
  const [priorityResult, setPriorityResult] = useState<PriorityResult | null>(null);
  const [dependencyResult, setDependencyResult] = useState<DependencyResult | null>(null);
  const [duplicates, setDuplicates] = useState<Array<{ testCase1: TestCase; testCase2: TestCase; similarityScore: number; reason: string }>>([]);

  const handleError = (err: unknown) => {
    const message = err instanceof Error ? err.message : 'Произошла ошибка';
    setError(message);
    setIsLoading(false);
  };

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

  const reset = useCallback(() => {
    setReviewResult(null);
    setSimilarCases([]);
    setPriorityResult(null);
    setDependencyResult(null);
    setDuplicates([]);
    setError(null);
  }, []);

  return {
    isLoading,
    error,
    reviewResult,
    similarCases,
    priorityResult,
    dependencyResult,
    duplicates,
    reviewWithAI,
    findSimilar,
    analyzePriority,
    analyzeDependencies,
    findDuplicates,
    reset
  };
};

export default useAIAgents;
