import type { AgentRuntimeJsonObject } from '../chat/types/agentRuntimeTypes';

export type AgentLevel = 'L2' | 'L3' | 'L4' | 'L5' | 'L6';

export type AgentCategory =
  | 'SECURITY'
  | 'TESTING'
  | 'CODE_GENERATION'
  | 'ANALYTICS'
  | 'ARCHITECTURE'
  | 'COMPLIANCE'
  | 'DATA'
  | 'KNOWLEDGE'
  | 'PERFORMANCE'
  | 'UX_UI'
  | 'INFRASTRUCTURE'
  | 'INTEGRATIONS'
  | 'INCIDENT_RESPONSE'
  | 'STRATEGY'
  | 'EXECUTIVE'
  | 'XAI';

export interface CategoryInfo {
  name: AgentCategory;
  displayName: string;
  description: string;
  color: string;
  icon: string;
  agentCount: number;
}

export interface AgentStats {
  totalAgents: number;
  byCategory: Record<AgentCategory, number>;
  byLevel: Record<string, number>;
  requiresApprovalCount: number;
}

export interface AgentDefinition {
  name: string;
  description: string;
  implementationClass: string;
  level: AgentLevel;
  category?: AgentCategory;
  tags?: string[];
  promptTemplateName?: string;
  requiresApproval?: boolean;
  lastRunAt?: string;
  createdAt?: string;
  updatedAt?: string;
}

export interface AgentResult {
  agentName: string;
  status: 'SUCCESS' | 'FAILURE';
  summary: string;
  details: AgentRuntimeJsonObject;
}

export interface AgentExecutionHistoryDto {
  id: string;
  agentName: string;
  pipelineName: string | null;
  executionId: string | null;
  status: 'RUNNING' | 'SUCCESS' | 'FAILURE';
  inputPayload: AgentRuntimeJsonObject;
  outputResult: AgentRuntimeJsonObject;
  summary: string | null;
  errorMessage: string | null;
  durationMs: number | null;
  startedAt: string;
  completedAt: string | null;
  createdAt: string;
}

export interface AgentExecutionStats {
  agentName: string;
  totalRuns: number;
  successCount: number;
  failureCount: number;
  successRate: number;
  averageDurationMs: number;
}

// Types for Agent Monitoring

export type ExecutionStatus = 
  | 'QUEUED' 
  | 'STARTED' 
  | 'RUNNING' 
  | 'COMPLETED' 
  | 'FAILED' 
  | 'CANCELLED' 
  | 'TIMEOUT';

export interface AgentExecutionEvent {
  eventId: string;
  agentId: string;
  agentName: string;
  agentLevel: string;
  status: ExecutionStatus;
  startedAt: string;
  completedAt?: string;
  durationMs?: number;
  inputTokens?: number;
  outputTokens?: number;
  totalTokens?: number;
  costUsd?: number;
  modelName?: string;
  requestId?: string;
  sessionId?: string;
  errorMessage?: string;
  metadata?: Record<string, unknown>;
  progressPercent?: number;
  currentStep?: string;
}

export interface AgentMetricItem {
  agentId: string;
  agentName: string;
  agentLevel: string;
  executionCount: number;
  successRate: number;
  avgDurationMs: number;
  totalTokens: number;
  totalCostUsd: number;
  lastStatus?: ExecutionStatus;
  lastExecutedAt?: string;
}

export interface ModelMetrics {
  modelName: string;
  executionCount: number;
  avgDurationMs: number;
  totalTokens: number;
  totalCostUsd: number;
  costPer1kTokens: number;
}

export interface TimeRange {
  start: string;
  end: string;
  granularity: string;
}

export interface AgentMetricsSummary {
  totalAgents: number;
  activeAgents: number;
  runningAgents: number;
  queuedAgents: number;
  totalExecutions: number;
  successfulExecutions: number;
  failedExecutions: number;
  successRate: number;
  totalDurationMs: number;
  avgDurationMs: number;
  totalTokens: number;
  totalCostUsd: number;
  agentMetrics?: AgentMetricItem[];
  modelMetrics?: Record<string, ModelMetrics>;
  timeRange?: TimeRange;
  generatedAt: string;
}

// Cost Metrics
export interface AgentCostBreakdown {
  agentId: string;
  agentName: string;
  agentLevel: string;
  costUsd: number;
  tokens: number;
  executionCount: number;
  percentage: number;
}

export interface DailyCost {
  date: string;
  costUsd: number;
  tokens: number;
  executions: number;
}

export interface CostTrend {
  percentChange: number;
  direction: 'UP' | 'DOWN' | 'STABLE';
  previousPeriodCost: number;
  currentPeriodCost: number;
}

export interface QuotaInfo {
  monthlyTokenLimit: number;
  currentMonthTokens: number;
  monthlyCostLimit: number;
  currentMonthCost: number;
  usagePercentage: number;
  isQuotaExceeded: boolean;
}

export interface CostMetricsDto {
  totalCostUsd: number;
  totalTokens: number;
  inputTokens: number;
  outputTokens: number;
  inputCostPer1k: number;
  outputCostPer1k: number;
  executionCount: number;
  avgCostPerExecution: number;
  costByAgent?: AgentCostBreakdown[];
  costByModel?: Record<string, number>;
  dailyCosts?: DailyCost[];
  trend?: CostTrend;
  quotaInfo?: QuotaInfo;
  periodStart: string;
  periodEnd: string;
}

// Alerts
export type AlertType = 
  | 'HIGH_LATENCY' 
  | 'HIGH_ERROR_RATE' 
  | 'HIGH_TOKEN_USAGE' 
  | 'BUDGET_EXCEEDED' 
  | 'QUOTA_EXCEEDED' 
  | 'ANOMALY_DETECTED' 
  | 'AGENT_FAILURE' 
  | 'AGENT_TIMEOUT' 
  | 'EXECUTION_FAILED' 
  | 'THRESHOLD_BREACH';

export type Severity = 'INFO' | 'WARNING' | 'CRITICAL';

export type AlertStatus = 'ACTIVE' | 'ACKNOWLEDGED' | 'RESOLVED';

export interface AlertDto {
  id: string;
  alertType: AlertType;
  severity: Severity;
  agentId?: string;
  agentName?: string;
  title: string;
  message: string;
  details?: Record<string, unknown>;
  metricName?: string;
  metricValue?: number;
  thresholdValue?: number;
  status: AlertStatus;
  triggeredAt: string;
  acknowledgedAt?: string;
  acknowledgedBy?: string;
  resolvedAt?: string;
}

export interface AlertRuleDto {
  id: string;
  name: string;
  description?: string;
  agentId?: string;
  metricName: string;
  operator: string;
  thresholdValue: number;
  durationSeconds?: number;
  severity: Severity;
  titleTemplate?: string;
  messageTemplate?: string;
  notifyWebsocket: boolean;
  notifyEmail: boolean;
  emailRecipients?: string[];
  isEnabled: boolean;
  createdAt: string;
}

export interface AlertListResponse {
  alerts: AlertDto[];
  totalCount: number;
  activeCount: number;
  criticalCount: number;
  warningCount: number;
}

export interface AlertStatsResponse {
  total: number;
  active: number;
  acknowledged: number;
  resolved: number;
  critical: number;
  warning: number;
}
