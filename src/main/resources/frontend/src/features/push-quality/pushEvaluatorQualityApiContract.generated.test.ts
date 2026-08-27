import { describe, expect, it } from 'vitest';
import {
  PUSH_EVALUATOR_QUALITY_V1_API_VERSION,
  PUSH_EVALUATOR_QUALITY_V1_OPERATIONS,
  pushEvaluatorQualityV1OperationPath,
} from './pushEvaluatorQualityApiContract.generated';

describe('push evaluator quality generated contract', () => {
  it('keeps the early contract version and canonical operations explicit', () => {
    expect(PUSH_EVALUATOR_QUALITY_V1_API_VERSION).toBe('0.1.0');
    expect(PUSH_EVALUATOR_QUALITY_V1_OPERATIONS).toMatchObject({
      getPushEvaluatorQualityCapabilitiesV1: {
        method: 'GET',
        path: '/api/v1/projects/{projectId}/push-quality/evaluator-quality/capabilities',
      },
      getPushEvaluatorQualityMatrixV1: {
        method: 'GET',
        path: '/api/v1/projects/{projectId}/push-quality/evaluator-quality/matrix',
      },
      getPushEvaluatorQualityDetailV1: {
        method: 'GET',
        path: '/api/v1/projects/{projectId}/push-evaluators/{evaluatorCode}/quality',
      },
      createPushEvaluatorQualityComparisonV1: {
        method: 'POST',
      },
      decidePushEvaluatorQualityComparisonV1: {
        method: 'POST',
      },
      getMyPushQualityAnnotationAssignmentV1: {
        method: 'GET',
      },
    });
  });

  it('encodes every path identity and rejects missing identities', () => {
    expect(pushEvaluatorQualityV1OperationPath(
      'getPushEvaluatorQualityComparisonV1',
      {
        projectId: 'project / one',
        evaluatorCode: 'FORMAT TITLE',
        comparisonId: 'comparison/1',
      },
    )).toBe(
      '/api/v1/projects/project%20%2F%20one/push-evaluators/FORMAT%20TITLE'
      + '/quality-comparisons/comparison%2F1',
    );
    expect(() => pushEvaluatorQualityV1OperationPath(
      'getPushEvaluatorQualityComparisonV1',
      { projectId: 'p1', evaluatorCode: 'E1' },
    )).toThrow('Missing path parameter comparisonId');
  });
});
