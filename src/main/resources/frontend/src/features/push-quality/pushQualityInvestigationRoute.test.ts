import { describe, expect, it } from 'vitest';
import {
  buildPushQualityInvestigationRoute,
  matchPushQualityInvestigationRoute,
  parsePushQualityInvestigationRoute,
  updatePushQualityInvestigationLocation,
} from './pushQualityInvestigationRoute';

describe('pushQualityInvestigationRoute', () => {
  it('matches only the project-scoped static investigation path', () => {
    expect(matchPushQualityInvestigationRoute(
      '/ai-agent-testing/push-quality/investigation',
    )).toBe(true);
    expect(matchPushQualityInvestigationRoute(
      '/ai-agent-testing/push-quality/run-1',
    )).toBe(false);
  });

  it('normalizes unsupported values without inventing an explicit baseline', () => {
    expect(parsePushQualityInvestigationRoute(
      '?projectId=project-1&windowDays=365&runScope=unknown&metric=nope&baselineRunId=run-1',
    )).toMatchObject({
      projectId: 'project-1',
      windowDays: 90,
      runScope: 'batch',
      metric: 'delta',
      hierarchy: 'macro',
      baselineMode: 'previous-compatible',
      baselineRunId: null,
    });
  });

  it('keeps exact evidence identity and ignores drawer without both row identifiers', () => {
    const complete = parsePushQualityInvestigationRoute(
      '?rowId=row-1&rowEvaluationId=evaluation-1&evaluatorCode=RU_TONE&drawer=evidence',
    );
    const incomplete = parsePushQualityInvestigationRoute(
      '?rowId=row-1&evaluatorCode=RU_TONE&drawer=evidence',
    );

    expect(complete.evidenceOpen).toBe(true);
    expect(incomplete.evidenceOpen).toBe(false);
  });

  it('preserves unrelated shell parameters and closes evidence atomically', () => {
    expect(updatePushQualityInvestigationLocation(
      '/ai-agent-testing/push-quality/investigation',
      '?projectId=project-1&sessionId=session-1&rowId=row-1&rowEvaluationId=evaluation-1&drawer=evidence',
      { rowId: null, rowEvaluationId: null },
    )).toBe(
      '/ai-agent-testing/push-quality/investigation?projectId=project-1&sessionId=session-1',
    );
  });

  it('builds a canonical deep link without default-only noise', () => {
    expect(buildPushQualityInvestigationRoute({
      projectId: 'project / 1',
      candidateRunId: 'run-2',
      metric: 'score',
      hierarchy: 'formula',
    })).toBe(
      '/ai-agent-testing/push-quality/investigation?projectId=project+%2F+1&candidateRunId=run-2&metric=score&hierarchy=formula',
    );
  });
});
