import { describe, expect, it } from 'vitest';
import {
  isPushMetricVisible,
  PUSH_METRIC_PRESENTATION_REGISTRY_VERSION,
  pushMetricPresentation,
  pushMetricPresentationCoverage,
  pushMetricPresentationDefinitions,
} from './PushMetricPresentationRegistry';
import type { PushMetricResult } from './types';

const metric = (metricKey: string): PushMetricResult => ({
  schemaVersion: 'push-metric-v1',
  metricKey,
  definitionVersion: 'push-product-metric-v1',
  valueType: 'SCALAR',
  grain: 'ROW',
  unit: 'ROWS',
  status: 'AVAILABLE',
  totalPopulation: 1,
  eligiblePopulation: 1,
  evaluatedPopulation: 1,
  denominatorCode: null,
  roundingMode: 'HALF_UP',
  precision: 4,
  reasonCounts: {},
  reasonCode: null,
  configFingerprint: 'a'.repeat(64),
  populationFingerprint: 'b'.repeat(64),
  value: 1,
});

describe('PushMetricPresentationRegistry', () => {
  it('pins one primary presentation for all 29 product metrics', () => {
    const definitions = pushMetricPresentationDefinitions();
    expect(PUSH_METRIC_PRESENTATION_REGISTRY_VERSION)
      .toBe('push-metric-presentation-v2');
    expect(definitions).toHaveLength(29);
    expect(new Set(definitions.map((definition) => definition.metricKey)).size)
      .toBe(29);
    expect(definitions.every((definition) => (
      ['KPI', 'CHART', 'TABLE'].includes(definition.presentation)
    ))).toBe(true);
    expect(definitions.find((definition) => (
      definition.metricKey === 'hard_gate_rule_distribution'
    ))).toMatchObject({
      group: 'safety',
      presentation: 'CHART',
      drilldownFilter: 'ruleCode',
    });
    expect(pushMetricPresentation(metric('soft_score_quantiles')))
      .toMatchObject({
        label: 'Квантили оценки качества',
        visible: false,
      });
    expect(isPushMetricVisible(metric('soft_score_quantiles'))).toBe(false);
    expect(isPushMetricVisible(metric('batch_quality_score'))).toBe(true);
  });

  it('uses a safe table fallback and reports an unknown persisted metric', () => {
    const unknown = metric('future_metric');
    expect(pushMetricPresentation(unknown)).toMatchObject({
      metricKey: 'future_metric',
      presentation: 'TABLE',
    });
    expect(pushMetricPresentationCoverage([
      metric('total_rows'),
      unknown,
    ])).toEqual({
      coverageType: 'PRESENTATION',
      registered: 2,
      presented: 2,
      unknown: ['future_metric'],
    });
  });
});
