import { describe, expect, it } from 'vitest';
import {
  migratePushEvaluatorQualityLegacyPreferences,
  migratePushEvaluatorQualityLegacyRoute,
  PUSH_EVALUATOR_QUALITY_ROUTE_MANIFEST_VERSION,
} from './pushEvaluatorQualityRouteManifest';

const root = '/ai-agent-testing/push-quality';

describe('versioned evaluator quality legacy route manifest', () => {
  it('moves Health to evaluator detail with an allow-listed query', () => {
    const result = migratePushEvaluatorQualityLegacyRoute(
      `${root}/health`,
      '?project=p1&evaluator=EVAL_A&window=30&metric=F1&run=run-7&secret=x',
    );
    expect(result).toMatchObject({
      schemaVersion: PUSH_EVALUATOR_QUALITY_ROUTE_MANIFEST_VERSION,
      routeId: 'health',
      parity: 'PARITY_READY',
      droppedParams: ['secret'],
      noticeCode: 'UNSUPPORTED_PARAMETERS_DROPPED',
    });
    expect(result?.targetUrl).toContain(`${root}/evaluators/EVAL_A?`);
    expect(result?.targetUrl).toContain('projectId=p1');
    expect(result?.targetUrl).toContain('operationalRunId=run-7');
    expect(result?.targetUrl).not.toContain('secret');
  });

  it('keeps Dynamics on the legacy route until group/family and delta parity exist', () => {
    expect(migratePushEvaluatorQualityLegacyRoute(
      `${root}/dynamics`, '?projectId=p1&group=copy&family=semantic',
    )).toMatchObject({
      parity: 'HIDDEN_UNTIL_PARITY',
      targetUrl: null,
      noticeCode: 'PARITY_NOT_READY',
      droppedParams: ['family', 'group'],
    });
    expect(migratePushEvaluatorQualityLegacyRoute(
      `${root}/dynamics`, '?projectId=p1&evaluatorCode=EVAL_B',
    )).toMatchObject({ parity: 'HIDDEN_UNTIL_PARITY', targetUrl: null });
  });

  it('does not invent a Stability or Transitions comparison identity', () => {
    expect(migratePushEvaluatorQualityLegacyRoute(
      `${root}/stability`, '?projectId=p1&evaluator=EVAL_A&demo=true',
    )).toMatchObject({ parity: 'HIDDEN_UNTIL_PARITY', targetUrl: null });
    expect(migratePushEvaluatorQualityLegacyRoute(
      `${root}/transitions`, '?projectId=p1&evaluator=EVAL_A&run=run-1',
    )).toMatchObject({ parity: 'DEPRECATED_ONLY', targetUrl: null });
  });

  it('moves exact Stability and Transitions contexts to comparison detail', () => {
    const stability = migratePushEvaluatorQualityLegacyRoute(
      `${root}/stability`, '?projectId=p1&evaluator=EVAL_A&comparison=cmp-1&spc=demo',
    );
    const transitions = migratePushEvaluatorQualityLegacyRoute(
      `${root}/transitions`,
      '?projectId=p1&evaluator=EVAL_A&comparison=cmp-1&transition=FP',
    );
    expect(stability?.targetUrl).toContain('/EVAL_A/quality-comparisons/cmp-1?');
    expect(stability?.droppedParams).toContain('spc');
    expect(transitions?.targetUrl).toContain('transition=FALSE_POSITIVE');
  });

  it('drops an unknown legacy transition instead of sending an invalid enum', () => {
    const result = migratePushEvaluatorQualityLegacyRoute(
      `${root}/transitions`,
      '?projectId=p1&evaluator=EVAL_A&comparison=cmp-1&transition=legacy_magic',
    );
    expect(result).toMatchObject({
      parity: 'PARITY_READY',
      noticeCode: 'UNSUPPORTED_PARAMETERS_DROPPED',
      droppedParams: ['transition'],
    });
    expect(result?.targetUrl).not.toContain('transition=');
  });

  it('keeps aggregate Efficiency in Overview and never migrates synthetic preferences', () => {
    expect(migratePushEvaluatorQualityLegacyRoute(
      `${root}/efficiency`, '?projectId=p1&syntheticSeries=demo',
    )?.targetUrl).toContain(`${root}/overview?`);
    expect(migratePushEvaluatorQualityLegacyPreferences({
      windowDays: 30,
      metric: 'F1',
      changesOnly: true,
      group: 'copy',
      family: 'semantic',
      syntheticSeries: [1, 2, 3],
      spcDemo: true,
    })).toEqual({
      schemaVersion: PUSH_EVALUATOR_QUALITY_ROUTE_MANIFEST_VERSION,
      values: { windowDays: 30, metric: 'F1', changesOnly: true },
      droppedKeys: ['family', 'group', 'spcDemo', 'syntheticSeries'],
    });
  });
});
