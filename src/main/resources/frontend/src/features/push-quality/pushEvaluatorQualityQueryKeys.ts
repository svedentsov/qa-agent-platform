import type {
  PushEvaluatorQualityAnnotationMode,
  PushEvaluatorQualityComparisonItemsQuery,
  PushEvaluatorQualityComparisonListQuery,
  PushEvaluatorQualityEvaluatorQuery,
  PushEvaluatorQualityMatrixQuery,
} from './pushEvaluatorQualityClient';
import type { PushEvaluatorQualityFixtureScenario } from './pushEvaluatorQualityContractFixtures';

const scenarioKey = (
  scenario: PushEvaluatorQualityFixtureScenario | null,
) => scenario ?? 'http';

export const pushEvaluatorQualityKeys = {
  root: () => ['push-evaluator-quality-v1'] as const,
  matrix: (
    query: PushEvaluatorQualityMatrixQuery,
    scenario: PushEvaluatorQualityFixtureScenario | null,
  ) => [...pushEvaluatorQualityKeys.root(), 'matrix', query, scenarioKey(scenario)] as const,
  evaluator: (
    query: PushEvaluatorQualityEvaluatorQuery,
    scenario: PushEvaluatorQualityFixtureScenario | null,
  ) => [...pushEvaluatorQualityKeys.root(), 'evaluator', query, scenarioKey(scenario)] as const,
  comparisons: (
    query: PushEvaluatorQualityComparisonListQuery,
    scenario: PushEvaluatorQualityFixtureScenario | null,
  ) => [...pushEvaluatorQualityKeys.root(), 'comparisons', query, scenarioKey(scenario)] as const,
  comparison: (
    projectId: string,
    evaluatorCode: string,
    comparisonId: string,
    scenario: PushEvaluatorQualityFixtureScenario | null,
  ) => [
    ...pushEvaluatorQualityKeys.root(),
    'comparison',
    projectId,
    evaluatorCode,
    comparisonId,
    scenarioKey(scenario),
  ] as const,
  items: (
    query: PushEvaluatorQualityComparisonItemsQuery,
    scenario: PushEvaluatorQualityFixtureScenario | null,
  ) => [...pushEvaluatorQualityKeys.root(), 'items', query, scenarioKey(scenario)] as const,
  annotationBatches: (
    projectId: string,
    scenario: PushEvaluatorQualityFixtureScenario | null,
  ) => [
    ...pushEvaluatorQualityKeys.root(),
    'annotation-batches',
    projectId,
    scenarioKey(scenario),
  ] as const,
  annotationAssignment: (
    projectId: string,
    batchId: string,
    mode: PushEvaluatorQualityAnnotationMode,
    scenario: PushEvaluatorQualityFixtureScenario | null,
  ) => [
    ...pushEvaluatorQualityKeys.root(),
    'annotation-assignment',
    projectId,
    batchId,
    mode,
    scenarioKey(scenario),
  ] as const,
};
