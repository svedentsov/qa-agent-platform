import { describe, expect, it } from 'vitest';
import {
  buildPushQualityTriageRoute,
  matchPushQualityTriageRoute,
} from './pushQualityTriageRoute';

describe('pushQualityTriageRoute', () => {
  it('builds and matches an isolated encoded run route', () => {
    const path = buildPushQualityTriageRoute('run/42');

    expect(path).toBe('/ai-agent-testing/push-quality/run%2F42/triage');
    expect(matchPushQualityTriageRoute(path)).toEqual({ runId: 'run/42' });
  });

  it('does not consume the run or row-detail routes', () => {
    expect(matchPushQualityTriageRoute(
      '/ai-agent-testing/push-quality/run-1',
    )).toBeNull();
    expect(matchPushQualityTriageRoute(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next',
    )).toBeNull();
  });
});
