import { describe, expect, it } from 'vitest';
import { matchPushQualityPreparedRoute } from './pushQualityRoutePreparation';

describe('evaluator quality canonical route preparation', () => {
  it('keeps comparisonId separate from operational run identities', () => {
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/evaluators/TOV_TITLE_LENGTH'
      + '/quality-comparisons/comparison%2Ffixture?projectId=p1',
    )).toEqual({
      kind: 'evaluator-comparison',
      pathname: '/ai-agent-testing/push-quality/evaluators/TOV_TITLE_LENGTH'
        + '/quality-comparisons/comparison%2Ffixture',
      search: '?projectId=p1',
      evaluatorCode: 'TOV_TITLE_LENGTH',
      comparisonId: 'comparison/fixture',
    });
  });

  it('recognizes annotation assignments as their own canonical surface', () => {
    expect(matchPushQualityPreparedRoute(
      '/ai-agent-testing/push-quality/annotation-batches/batch-42?projectId=p1',
    )).toEqual({
      kind: 'annotation-batch',
      pathname: '/ai-agent-testing/push-quality/annotation-batches/batch-42',
      search: '?projectId=p1',
      batchId: 'batch-42',
    });
  });
});
