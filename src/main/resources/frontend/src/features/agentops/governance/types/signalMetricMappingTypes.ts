export interface SignalMetricMappingQuery {
  query?: string;
  metricGroup?: string;
  domain?: string;
  status?: string;
  includeInactive?: boolean;
  modelVersionId?: string;
  runId?: string;
  projectId?: string;
  agentName?: string;
  agentLevel?: string;
  selectedMappingId?: string;
  offset?: number;
  limit?: number;
  sort?: string;
}

export interface SignalMetricMappingExplainPayload {
  modelVersionId?: string | null;
  projectId?: string | null;
  runId?: string | null;
  agentName?: string | null;
  agentLevel?: string | null;
  signalValues?: Record<string, number>;
  metricValues?: Record<string, number>;
}

export interface SignalMetricMappingNodeDto {
  id?: string | null;
  code: string;
  displayName?: string | null;
  signalType?: string | null;
  dataType?: string | null;
  unit?: string | null;
  status?: string | null;
}

export interface SignalMetricMappingMetricDto {
  id?: string | null;
  code: string;
  name: string;
  description?: string | null;
  unit?: string | null;
  direction?: string | null;
  status?: string | null;
}

export interface SignalMetricMappingGroupDto {
  id?: string | null;
  code: string;
  name: string;
  color?: string | null;
  icon?: string | null;
}

export interface SignalMetricMappingRowDto {
  mappingId: string;
  rawSignals: SignalMetricMappingNodeDto[];
  transformation?: {
    type?: string | null;
    label?: string | null;
    operator?: string | null;
    inputCodes?: string[];
  } | null;
  derivedSignal?: SignalMetricMappingNodeDto | null;
  formula?: string | null;
  finalMetric: SignalMetricMappingMetricDto;
  metricGroup?: SignalMetricMappingGroupDto | null;
  weight?: number | null;
  domains: string[];
  hardGateImpact?: {
    level?: string | null;
    label?: string | null;
    hardGate: boolean;
    passed?: boolean | null;
    effect?: string | null;
    reason?: string | null;
  } | null;
  status?: string | null;
}

export interface SignalMetricMappingSelectedChainDto {
  mappingId: string;
  chain: Array<{
    type: string;
    code: string;
    label?: string | null;
  }>;
  equation?: string | null;
  runExample?: {
    runId?: string | null;
    parameters?: Record<string, number | null>;
    value?: number | null;
    unit?: string | null;
    missingReason?: string | null;
    calculatedAt?: string | null;
  } | null;
  thresholdBands: Array<{
    code: string;
    label: string;
    minInclusive?: number | null;
    maxInclusive?: number | null;
    level?: string | null;
    scoreImpactPercent?: number | null;
    hardGate: boolean;
    matched: boolean;
  }>;
  scoreImpact?: {
    weight?: number | null;
    normalizedScore?: number | null;
    contribution?: number | null;
    maxContribution?: number | null;
    contributionLoss?: number | null;
    impactDelta?: number | null;
    status?: string | null;
  } | null;
  meaning?: string | null;
  recommendations: string[];
}

export interface SignalMetricMappingResponse {
  items: SignalMetricMappingRowDto[];
  filters: {
    metricGroups: Array<{ value: string; label: string; count: number }>;
    domains: Array<{ value: string; label: string; count: number }>;
    statuses: Array<{ value: string; label: string; count: number }>;
  };
  selectedChain?: SignalMetricMappingSelectedChainDto | null;
  pageMeta: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  };
  summary: {
    totalMappings: number;
    activeMappings: number;
    hardGateMappings: number;
    totalWeight?: number | null;
  };
}
