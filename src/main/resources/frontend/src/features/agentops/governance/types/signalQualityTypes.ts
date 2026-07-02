export interface SignalQualityRuleQuery {
  query?: string;
  domain?: string;
  severity?: string;
  action?: string;
  enabled?: boolean | '';
  offset?: number;
  limit?: number;
}

export interface SignalQualityRuleResponse {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  signalCode: string;
  conditionType: string;
  conditionConfig: Record<string, unknown>;
  severity: 'critical' | 'medium' | 'low' | string;
  action: 'block_metric_calculation' | 'reduce_confidence' | string;
  domain: string;
  groupId?: string | null;
  groupCode?: string | null;
  groupName?: string | null;
  metricCodes: string[];
  enabled: boolean;
  lastTriggeredAt?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  changedBy?: string | null;
}

export interface SignalQualityRuleListResponse {
  items: SignalQualityRuleResponse[];
  facets: {
    domains: Array<{ value: string; count: number }>;
    severities: Array<{ value: string; count: number }>;
    actions: Array<{ value: string; count: number }>;
    enabled: Array<{ value: string; count: number }>;
  };
  pageMeta: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  };
}

export interface SignalQualityRulePayload {
  code: string;
  name: string;
  description?: string | null;
  signalCode: string;
  conditionType: string;
  conditionConfig?: Record<string, unknown>;
  severity: string;
  action: string;
  domain: string;
  groupId?: string | null;
  metricCodes?: string[];
  enabled?: boolean;
  changedBy?: string;
}

export interface SignalQualityRuleGroupDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  sortOrder: number;
  enabled: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface SignalQualityProfileDto {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  ruleCodes: string[];
  enabled: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface SignalQualityViolationResponse {
  id: string;
  checkId: string;
  ruleId: string;
  ruleCode: string;
  ruleName: string;
  signalCode: string;
  severity: string;
  action: string;
  actualValue?: unknown;
  expectedValue?: unknown;
  message?: string | null;
  metricCodes: string[];
  createdAt?: string | null;
}

export interface SignalQualityCheckResponse {
  id?: string | null;
  runId?: string | null;
  scorecardId?: string | null;
  status: string;
  agentName?: string | null;
  scenario?: string | null;
  domain?: string | null;
  profileCode?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
  severityCounts: {
    critical: number;
    medium: number;
    low: number;
  };
  metricCalculationStatus: 'allowed' | 'blocked' | 'confidence_reduced' | string;
  context?: Record<string, unknown> | null;
  violations: SignalQualityViolationResponse[];
}

export interface SignalQualityHistoryResponse {
  checkId: string;
  runId: string;
  profileCode?: string | null;
  status: string;
  metricCalculationStatus: string;
  critical: number;
  medium: number;
  low: number;
  completedAt?: string | null;
}

export interface SignalQualityCheckPayload {
  profileCode?: string | null;
  modelVersionId?: string | null;
  projectId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  createdBy?: string;
}
