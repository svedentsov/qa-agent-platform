import {describe, expect, it} from 'vitest';
import {
  buildPushQualityRunRoute,
  matchPushQualityRunRoute,
  type PushQualityRunPageVersion,
} from './pushQualityRunRoute';

describe('buildPushQualityRunRoute', () => {
  it.each<{
    version: PushQualityRunPageVersion;
    expected: string;
  }>([
    {
      version: 'legacy',
      expected: '/ai-agent-testing/push-quality/run%2F42',
    },
    {
      version: 'v2',
      expected: '/ai-agent-testing/push-quality/run%2F42/v2',
    },
  ])('builds the canonical $version run path', ({version, expected}) => {
    expect(buildPushQualityRunRoute({
      version,
      runId: 'run/42',
    })).toBe(expected);
  });
});

describe('matchPushQualityRunRoute', () => {
  it('matches and decodes the standalone V2 run page', () => {
    expect(matchPushQualityRunRoute(
      '/ai-agent-testing/push-quality/run%2F42/v2',
    )).toEqual({
      version: 'v2',
      runId: 'run/42',
    });
  });

  it('preserves the legacy run page', () => {
    expect(matchPushQualityRunRoute(
      '/ai-agent-testing/push-quality/run%2F42',
    )).toEqual({
      version: 'legacy',
      runId: 'run/42',
    });
  });

  it.each([
    '/ai-agent-testing/push-quality/overview',
    '/ai-agent-testing/push-quality/evaluators',
    '/ai-agent-testing/push-quality/audits',
  ])('does not claim the static route %s', (pathname) => {
    expect(matchPushQualityRunRoute(pathname)).toBeNull();
  });

  it.each([
    '/ai-agent-testing/push-quality',
    '/ai-agent-testing/push-quality/run-1/rows/row-1',
    '/ai-agent-testing/push-quality/run-1/v2/evaluations/evaluation-1',
    '/ai-agent-testing/push-quality/run-1/v2/',
  ])('does not claim a non-canonical path %s', (pathname) => {
    expect(matchPushQualityRunRoute(pathname)).toBeNull();
  });
});
