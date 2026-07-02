import { useState, useEffect, useCallback } from 'react';
import {
  getRelationsForKnowledgePage,
  getTestCaseCount,
  getLinkedTestCases,
  deleteRelation,
  type KnowledgeTestRelation,
  type KnowledgeTestRelationWithTestCase,
} from './knowledgeTraceabilityApi';

interface UseKnowledgeTraceabilityResult {
  relations: KnowledgeTestRelation[];
  linkedTestCases: KnowledgeTestRelationWithTestCase[];
  testCaseCount: number;
  loading: boolean;
  error: string | null;
  refreshRelations: () => Promise<void>;
  refreshTestCaseCount: () => Promise<void>;
  removeRelation: (relationId: string) => Promise<void>;
}

export const useKnowledgeTraceability = (
  knowledgePageId: string | null
): UseKnowledgeTraceabilityResult => {
  const [relations, setRelations] = useState<KnowledgeTestRelation[]>([]);
  const [linkedTestCases, setLinkedTestCases] = useState<KnowledgeTestRelationWithTestCase[]>([]);
  const [testCaseCount, setTestCaseCount] = useState<number>(0);
  const [loading, setLoading] = useState<boolean>(false);
  const [error, setError] = useState<string | null>(null);

  const refreshRelations = useCallback(async () => {
    if (!knowledgePageId) return;
    
    setLoading(true);
    setError(null);
    
    try {
      const [rels, cases] = await Promise.all([
        getRelationsForKnowledgePage(knowledgePageId),
        getLinkedTestCases(knowledgePageId),
      ]);
      
      setRelations(rels);
      setLinkedTestCases(cases);
    } catch (err) {
      console.error('Не удалось загрузить связи трассируемости:', err);
      setError(err instanceof Error ? err.message : 'Не удалось загрузить связи');
    } finally {
      setLoading(false);
    }
  }, [knowledgePageId]);

  const refreshTestCaseCount = useCallback(async () => {
    if (!knowledgePageId) return;
    
    try {
      const count = await getTestCaseCount(knowledgePageId);
      setTestCaseCount(count);
    } catch (err) {
      console.error('Не удалось загрузить количество тест-кейсов:', err);
    }
  }, [knowledgePageId]);

  const removeRelation = useCallback(async (relationId: string) => {
    try {
      await deleteRelation(relationId);
      await refreshRelations();
      await refreshTestCaseCount();
    } catch (err) {
      console.error('Не удалось удалить связь:', err);
      setError(err instanceof Error ? err.message : 'Не удалось удалить связь');
    }
  }, [refreshRelations, refreshTestCaseCount]);

  useEffect(() => {
    if (knowledgePageId) {
      refreshRelations();
      refreshTestCaseCount();
    }
  }, [knowledgePageId, refreshRelations, refreshTestCaseCount]);

  return {
    relations,
    linkedTestCases,
    testCaseCount,
    loading,
    error,
    refreshRelations,
    refreshTestCaseCount,
    removeRelation,
  };
};
