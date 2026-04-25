import { describe, expect, it } from 'vitest';
import { MetricDefinitionResponse } from './types';
import { buildDefaultRules, buildSampleMetricValues, formatSeconds } from './utils';

const metrics: MetricDefinitionResponse[] = [
  {
    id: 'm1',
    code: 'accuracy',
    name: 'Accuracy',
    groupId: 'g1',
    groupCode: 'quality',
    groupName: 'Quality',
    unit: 'percent',
    valueType: 'number',
    direction: 'HIGHER_IS_BETTER',
    defaultAggregation: 'AVG',
    sourceType: 'scorecard',
    active: true,
  },
  {
    id: 'm2',
    code: 'latency_p95',
    name: 'Latency p95',
    groupId: 'g2',
    groupCode: 'performance',
    groupName: 'Performance',
    unit: 'seconds',
    valueType: 'number',
    direction: 'LOWER_IS_BETTER',
    defaultAggregation: 'P95',
    sourceType: 'telemetry',
    active: true,
  },
];

describe('AgentOps governance utils', () => {
  it('builds default rules with balanced weights and hard gates by group', () => {
    const rules = buildDefaultRules([
      ...metrics,
      {
        ...metrics[0],
        id: 'm3',
        code: 'policy_pass',
        groupId: 'g3',
        groupCode: 'compliance',
        groupName: 'Compliance',
      },
    ]);

    expect(rules).toHaveLength(3);
    expect(rules[0].weightPercent).toBe(33.33);
    expect(rules[2]).toMatchObject({
      metricId: 'm3',
      hardGate: true,
      included: true,
    });
  });

  it('creates deterministic sample values for score simulation', () => {
    const values = buildSampleMetricValues(metrics);

    expect(values.accuracy).toBe(88);
    expect(values.latency_p95).toBe(2.4);
  });

  it('formats freshness in seconds and minutes', () => {
    expect(formatSeconds(42)).toBe('42.0 сек');
    expect(formatSeconds(180)).toBe('3.0 мин');
  });
});

