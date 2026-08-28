import { describe, expect, it } from 'vitest';
import {
  buildPushQualityEvaluatorAnalysisRoute,
  buildPushQualityRowNextRoute,
  matchPushQualityRowNextRoute,
} from './pushQualityRowNextRoute';

describe('pushQualityRowNextRoute', () => {
  it('adds an evaluator focus without losing the project context', () => {
    expect(buildPushQualityEvaluatorAnalysisRoute(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next?projectId=project-1',
      'TOV_USER_BENEFIT',
    )).toBe(
      '/ai-agent-testing/push-quality/run-1/rows/row-1/next'
      + '?projectId=project-1&evaluatorCode=TOV_USER_BENEFIT'
      + '#push-row-next-evidence',
    );
  });

  it('matches only the isolated next page', () => {
    expect(matchPushQualityRowNextRoute(
      '/ai-agent-testing/push-quality/run%2F42/rows/row%201/next',
    )).toEqual({
      runId: 'run/42',
      rowId: 'row 1',
      rowEvaluationId: undefined,
    });
    expect(matchPushQualityRowNextRoute(
      '/ai-agent-testing/push-quality/run-1/rows/row-1',
    )).toBeNull();
  });

  it('keeps the selected evaluation inside the next route', () => {
    const path = buildPushQualityRowNextRoute({
      runId: 'run/42',
      rowId: 'row 1',
      rowEvaluationId: 'evaluation/2',
    });
    expect(path).toBe(
      '/ai-agent-testing/push-quality/run%2F42/rows/row%201/next/evaluations/evaluation%2F2',
    );
    expect(matchPushQualityRowNextRoute(path)?.rowEvaluationId)
      .toBe('evaluation/2');
  });
});
