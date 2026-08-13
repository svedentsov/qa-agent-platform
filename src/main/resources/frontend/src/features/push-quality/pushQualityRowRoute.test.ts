import { describe, expect, it } from 'vitest';
import { matchPushQualityRowRoute } from './pushQualityRowRoute';

describe('matchPushQualityRowRoute', () => {
  it.each([
    [
      '/ai-agent-testing/push-quality/run-1/rows/row-1',
      undefined,
    ],
    [
      '/ai-agent-testing/push-quality/run-1/rows/row-1/evaluations/evaluation-1',
      'evaluation-1',
    ],
  ])('matches the classic row route %s', (pathname, rowEvaluationId) => {
    expect(matchPushQualityRowRoute(pathname)).toEqual({
      runId: 'run-1',
      rowId: 'row-1',
      rowEvaluationId,
    });
  });

  it('does not claim non-canonical nested paths', () => {
    [
      '/ai-agent-testing/push-quality/run-1/rows/row-1/v2',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/v2/evaluations/evaluation-1',
      '/ai-agent-testing/push-quality/run-1/rows/row-1/evaluations/evaluation-1/v2',
    ].forEach(pathname => {
      expect(matchPushQualityRowRoute(pathname)).toBeNull();
    });
  });
});
