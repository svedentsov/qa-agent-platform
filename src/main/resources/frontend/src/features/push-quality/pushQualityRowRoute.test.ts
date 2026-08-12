import { describe, expect, it } from 'vitest';
import {
  buildPushQualityRowRoute,
  matchPushQualityRowRoute,
  type PushQualityRowPageVersion,
} from './pushQualityRowRoute';

describe('buildPushQualityRowRoute', () => {
  it.each<{
    version: PushQualityRowPageVersion;
    rowEvaluationId?: string;
    expected: string;
  }>([
    {
      version: 'legacy',
      expected: '/ai-agent-testing/push-quality/run%2F42/rows/row%201',
    },
    {
      version: 'legacy',
      rowEvaluationId: 'evaluation/2',
      expected: '/ai-agent-testing/push-quality/run%2F42/rows/row%201/evaluations/evaluation%2F2',
    },
    {
      version: 'v2',
      expected: '/ai-agent-testing/push-quality/run%2F42/rows/row%201/v2',
    },
    {
      version: 'v2',
      rowEvaluationId: 'evaluation/2',
      expected: '/ai-agent-testing/push-quality/run%2F42/rows/row%201/v2/evaluations/evaluation%2F2',
    },
  ])('builds the exact $version path with evaluation $rowEvaluationId', ({
    version,
    rowEvaluationId,
    expected,
  }) => {
    expect(buildPushQualityRowRoute({
      version,
      runId: 'run/42',
      rowId: 'row 1',
      rowEvaluationId,
    })).toBe(expected);
  });
});

describe('matchPushQualityRowRoute', () => {
  it('matches the standalone V2 page and decodes its route scope', () => {
    expect(matchPushQualityRowRoute(
      '/ai-agent-testing/push-quality/run%2F42/rows/row%201/v2',
    )).toEqual({
      version: 'v2',
      runId: 'run/42',
      rowId: 'row 1',
      rowEvaluationId: undefined,
    });
  });

  it('keeps an evaluation selection inside the V2 route', () => {
    expect(matchPushQualityRowRoute(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/v2/evaluations/evaluation%2F2',
    )).toEqual({
      version: 'v2',
      runId: 'run-1',
      rowId: 'row-1',
      rowEvaluationId: 'evaluation/2',
    });
  });

  it.each([
    [
      '/ai-agent-testing/push-quality/run-1/rows/row-1',
      undefined,
    ],
    [
      '/ai-agent-testing/push-quality/run-1/rows/row-1/evaluations/evaluation-1',
      'evaluation-1',
    ],
  ])('preserves the legacy row route %s', (pathname, rowEvaluationId) => {
    expect(matchPushQualityRowRoute(pathname)).toEqual({
      version: 'legacy',
      runId: 'run-1',
      rowId: 'row-1',
      rowEvaluationId,
    });
  });

  it('does not claim non-canonical nested paths', () => {
    expect(matchPushQualityRowRoute(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/evaluations/evaluation-1/v2',
    )).toBeNull();
  });
});
