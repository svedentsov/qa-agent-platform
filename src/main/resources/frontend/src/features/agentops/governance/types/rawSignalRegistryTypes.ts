export interface RawSignalSourceDto {
  id: string;
  code?: string | null;
  name?: string | null;
  sourceType?: string | null;
  owner?: string | null;
  schemaVersion?: string | null;
}

export interface RawSignalSourceFacetDto {
  id: string;
  code: string;
  name: string;
  sourceType?: string | null;
  signalsCount: number;
}

export interface RawSignalQualitySummaryDto {
  status: string;
  label: string;
  hasWarnings?: boolean;
  missingRate?: number | null;
  freshnessSeconds?: number | null;
  volume7d?: number | null;
  volume24h?: number | null;
  volume7dAvg?: number | null;
  volumeDeltaPercent?: number | null;
  duplicateRate?: number | null;
  lastSeenAt?: string | null;
}

export interface RawSignalSummaryDto {
  id: string;
  code: string;
  displayName: string;
  category: string;
  signalType?: 'raw' | 'derived' | string | null;
  status?: 'draft' | 'active' | 'archived' | string | null;
  source?: RawSignalSourceDto | null;
  dataType: string;
  unit?: string | null;
  frequency: string;
  required: boolean;
  derivedSignalCount: number;
  sourceSignalCount?: number;
  usedInMetricsCount: number;
  domains: string[];
  quality: RawSignalQualitySummaryDto;
  formula?: string | null;
  formulaConfig?: Record<string, unknown> | null;
  owner?: string | null;
  description?: string | null;
  changedBy?: string | null;
  lastSeenAt?: string | null;
}

export interface RawSignalMetricUsageDto {
  metricId: string;
  code: string;
  name: string;
  groupCode?: string | null;
  groupName?: string | null;
  role?: string | null;
  confidence?: number | null;
  direction?: string | null;
  unit?: string | null;
  status?: string | null;
  domains: string[];
}

export interface RawSignalQualityWarningDto {
  severity: string;
  title?: string | null;
  description?: string | null;
  metricImpact?: string | null;
  detectedAt?: string | null;
}

export interface RawSignalQualityEventDto {
  id: string;
  sourceId: string;
  eventType?: string | null;
  severity?: string | null;
  title?: string | null;
  description?: string | null;
  payload?: Record<string, unknown> | null;
  detectedAt?: string | null;
  resolvedAt?: string | null;
}

export interface RawSignalRegistryResponse {
  items: RawSignalSummaryDto[];
  sources: RawSignalSourceFacetDto[];
  counts?: {
    all: number;
    raw: number;
    derived: number;
    warning: number;
    critical: number;
  } | null;
  facets: {
    categories: Array<{ value: string; count: number }>;
    domains: Array<{ value: string; count: number }>;
    qualityStatuses: Array<{ value: string; count: number }>;
    signalTypes?: Array<{ value: string; count: number }>;
    statuses?: Array<{ value: string; count: number }>;
    owners: Array<{ value: string; count: number }>;
    required: Array<{ value: string; count: number }>;
    usedInMetrics: Array<{ value: string; count: number }>;
    hasWarnings?: Array<{ value: string; count: number }>;
  };
  pageMeta: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  };
}

export interface RawSignalRelatedRunDto {
  runId?: string | null;
  runKey?: string | null;
  agentName?: string | null;
  status?: string | null;
  verdict?: string | null;
  value?: number | null;
  startedAt?: string | null;
}

export interface RawSignalHistoryEventDto {
  id: string;
  action: string;
  actor: string;
  details: Record<string, unknown>;
  createdAt: string;
}

export interface RawSignalDetailResponse {
  signal: RawSignalSummaryDto;
  source?: RawSignalSourceDto | null;
  metrics: RawSignalMetricUsageDto[];
  sampleValues: Array<Record<string, unknown>>;
  quality: RawSignalQualitySummaryDto;
  warnings: RawSignalQualityWarningDto[];
  events: RawSignalQualityEventDto[];
  derivedSignals: string[];
  sourceSignals?: string[];
  relatedRuns?: RawSignalRelatedRunDto[];
  history?: RawSignalHistoryEventDto[];
}

export interface RawSignalFiltersResponse {
  sources: RawSignalSourceFacetDto[];
  facets: RawSignalRegistryResponse['facets'];
}

export interface RawSignalRegistryQuery {
  query?: string;
  signalType?: string;
  sourceId?: string;
  category?: string;
  domain?: string;
  qualityStatus?: string;
  status?: string;
  required?: boolean | '';
  usedInMetrics?: boolean | '';
  hasWarnings?: boolean | '';
  offset?: number;
  limit?: number;
  sort?: string;
}

export interface SignalUpsertPayload {
  code: string;
  displayName: string;
  category: string;
  signalType: 'raw' | 'derived' | string;
  status?: string;
  sourceId: string;
  dataType: string;
  unit?: string | null;
  frequency: string;
  required?: boolean;
  description?: string | null;
  owner?: string | null;
  domains?: string[];
  derivedSignalCodes?: string[];
  sourceSignalCodes?: string[];
  formula?: string | null;
  formulaConfig?: Record<string, unknown> | null;
  qualityThresholds?: Record<string, unknown> | null;
  changedBy?: string;
}

export interface SignalMetricLinksUpdatePayload {
  links: Array<{
    metricId?: string;
    metricCode?: string;
    role?: string;
    confidence?: number | null;
  }>;
  changedBy?: string;
}
