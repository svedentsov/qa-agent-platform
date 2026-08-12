export type ObservabilityGranularity = '5m' | '15m' | 'hour' | 'day' | 'week';

export type DashboardWidgetKey = 'kpi' | 'trends' | 'groupsModels' | 'runs';

export interface ObservabilityQuery {
  start: string;
  end: string;
  compareStart?: string;
  compareEnd?: string;
  granularity?: ObservabilityGranularity;
  projectId?: string;
  agentGroup?: string;
  model?: string;
  scope?: 'push-quality';
}

export interface HeaderMetaDto {
  generatedAt: string;
  autoRefreshSeconds: number;
  dataFreshness: string;
}

export interface KpiCardDto {
  key: string;
  title: string;
  value: number;
  formattedValue: string;
  unit: string;
  secondaryValue?: string | null;
  secondaryLabel?: string | null;
  deltaPercent?: number;
  deltaDirection: 'up' | 'down' | 'flat' | string;
}

export interface TrendPointDto {
  timestamp: string;
  value: number | null;
  secondaryValue?: number | null;
  compareValue?: number | null;
}

export interface SemanticUsageTrendPointDto {
  timestamp: string;
  calls: number;
  tokens: number;
}

export interface AgentGroupCostDto {
  group: string;
  totalCostUsd: number;
  executions: number;
  totalTokens: number;
}

export interface AgentGroupCostTrendPointDto {
  timestamp: string;
  groupCosts: Record<string, number>;
  totalCostUsd: number;
}

export interface ModelComparisonRowDto {
  modelName: string;
  executions: number;
  successRate?: number;
  totalCostUsd: number;
  costPerExecutionUsd?: number | null;
  totalTokens: number;
  inputTokens?: number | null;
  outputTokens?: number | null;
  avgLatencySec?: number | null;
}

export interface AgentRunRowDto {
  runId: string;
  startedAt: string;
  agentName: string;
  agentLevel: string;
  modelName: string;
  status: string;
  durationMs?: number | null;
  costUsd?: number | null;
  totalTokens?: number | null;
  inputTokens?: number | null;
  outputTokens?: number | null;
  retryCount?: number | null;
  verdict?: string;
  baselineCostDeltaPercent?: number | null;
}

export interface RunsDrillDownFilter {
  label: string;
  text?: string;
  modelName?: string;
  agentLevel?: string;
  statuses?: string[];
  minDurationMs?: number;
}

export interface BudgetDto {
  monthlyBudgetUsd: number;
  usedBudgetUsd: number;
  usagePercent: number;
  monthlyTokenBudget: number;
  usedTokens: number;
  tokenUsagePercent: number;
  warningThresholdPercent: number;
  criticalThresholdPercent: number;
  budgetSource: 'configured' | 'not_configured' | string;
}

export interface TokenComplianceDto {
  inLimitPercent: number;
  inLimitTokens: number;
  overLimitTokens: number;
}

export interface CostAnomalyDto {
  title: string;
  metricName: string;
  currentValue?: number;
  deviationPercent?: number;
  severity: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL' | string;
}

export interface EfficiencyRecommendationDto {
  title: string;
  description: string;
  type: string;
  estimatedSavingsUsd?: number;
  impactPercent?: number;
}

export interface EfficiencyIndexDto {
  totalScore: number;
  costScore: number;
  performanceScore: number;
  reliabilityScore: number;
  verdict: string;
}

export interface CostPerformanceDashboardResponse {
  headerMeta: HeaderMetaDto;
  kpis: KpiCardDto[];
  costTrend: TrendPointDto[];
  latencyTrend: TrendPointDto[];
  semanticUsageTrend?: SemanticUsageTrendPointDto[];
  agentGroupCost: AgentGroupCostDto[];
  agentGroupCostTrend?: AgentGroupCostTrendPointDto[];
  modelComparison: ModelComparisonRowDto[];
  runs: AgentRunRowDto[];
  budget: BudgetDto;
  tokenCompliance: TokenComplianceDto;
  costAnomalies: CostAnomalyDto[];
  efficiencyRecommendations: EfficiencyRecommendationDto[];
  efficiencyIndex: EfficiencyIndexDto;
}
