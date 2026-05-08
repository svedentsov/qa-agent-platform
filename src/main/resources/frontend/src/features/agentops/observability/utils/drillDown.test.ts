import { describe, expect, it } from 'vitest';
import { buildDrillDownFilter } from './drillDown';
import { CostPerformanceDashboardResponse } from '../types';

const dashboardFixture: CostPerformanceDashboardResponse = {
  headerMeta: { generatedAt: new Date().toISOString(), autoRefreshSeconds: 60, dataFreshness: 'just now' },
  kpis: [],
  costTrend: [],
  latencyTrend: [],
  agentGroupCost: [],
  modelComparison: [
    {
      modelName: 'gpt-4o',
      executions: 10,
      successRate: 95,
      totalCostUsd: 12,
      costPerExecutionUsd: 1.2,
      totalTokens: 10000,
      avgLatencySec: 1.2,
    },
  ],
  runs: [],
  budget: {
    monthlyBudgetUsd: 100,
    usedBudgetUsd: 10,
    usagePercent: 10,
    monthlyTokenBudget: 100000,
    usedTokens: 1000,
    tokenUsagePercent: 1,
    warningThresholdPercent: 85,
    criticalThresholdPercent: 95,
    budgetSource: 'configured',
  },
  tokenCompliance: { inLimitPercent: 98, inLimitTokens: 980, overLimitTokens: 20 },
  costAnomalies: [],
  efficiencyRecommendations: [],
  efficiencyIndex: { totalScore: 80, costScore: 75, performanceScore: 83, reliabilityScore: 82, verdict: 'Good' },
};

describe('buildDrillDownFilter', () => {
  it('extracts model and agent level from context', () => {
    const filter = buildDrillDownFilter('Spike on gpt-4o for L4 agents', dashboardFixture, 'anomaly');
    expect(filter.modelName).toBe('gpt-4o');
    expect(filter.agentLevel).toBe('L4');
  });

  it('adds problem statuses for anomaly source', () => {
    const filter = buildDrillDownFilter('Cost anomaly detected', dashboardFixture, 'anomaly');
    expect(filter.statuses?.length).toBeGreaterThan(0);
  });

  it('adds latency threshold when text mentions latency', () => {
    const filter = buildDrillDownFilter('Latency increase for gpt-4o', dashboardFixture, 'recommendation');
    expect(filter.minDurationMs).toBe(3000);
  });

  it('falls back to text filter when no structured hints', () => {
    const filter = buildDrillDownFilter('Generic optimization idea', dashboardFixture, 'recommendation');
    expect(filter.text).toBe('Generic optimization idea');
  });
});
