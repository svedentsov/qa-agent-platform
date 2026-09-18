import {describe, expect, it} from 'vitest';
import {matchPushQualityRunRoute} from './pushQualityRunRoute';

describe('matchPushQualityRunRoute', () => {
  it('matches and decodes the classic run page', () => {
    expect(matchPushQualityRunRoute(
      '/ai-agent-testing/push-quality/run%2F42',
    )).toEqual({
      runId: 'run/42',
    });
  });

  it.each([
    '/ai-agent-testing/push-quality/overview',
    '/ai-agent-testing/push-quality/control-room',
    '/ai-agent-testing/push-quality/investigation',
    '/ai-agent-testing/push-quality/calendar',
    '/ai-agent-testing/push-quality/dynamics',
    '/ai-agent-testing/push-quality/regressions',
    '/ai-agent-testing/push-quality/efficiency',
    '/ai-agent-testing/push-quality/stability',
    '/ai-agent-testing/push-quality/transitions',
    '/ai-agent-testing/push-quality/health',
    '/ai-agent-testing/push-quality/coverage',
    '/ai-agent-testing/push-quality/check-matrix',
    '/ai-agent-testing/push-quality/related-issues',
    '/ai-agent-testing/push-quality/evaluators',
    '/ai-agent-testing/push-quality/audits',
    '/ai-agent-testing/push-quality/annotation-batches',
    '/ai-agent-testing/push-quality/datasets',
    '/ai-agent-testing/push-quality/datasets/dataset-1',
    '/ai-agent-testing/push-quality/datasets/dataset-1/items/item-1',
  ])('does not claim the static route %s', (pathname) => {
    expect(matchPushQualityRunRoute(pathname)).toBeNull();
  });

  it.each([
    '/ai-agent-testing/push-quality',
    '/ai-agent-testing/push-quality/run-1/rows/row-1',
    '/ai-agent-testing/push-quality/run-1/v2',
    '/ai-agent-testing/push-quality/run-1/v2/evaluations/evaluation-1',
    '/ai-agent-testing/push-quality/run-1/v2/',
  ])('does not claim a non-canonical path %s', (pathname) => {
    expect(matchPushQualityRunRoute(pathname)).toBeNull();
  });
});
