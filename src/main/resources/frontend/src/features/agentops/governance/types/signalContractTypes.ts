export interface SignalContractQuery {
  query?: string;
  sourceId?: string;
  status?: string;
  validationStatus?: string;
  showDeprecated?: boolean;
  offset?: number;
  limit?: number;
  sort?: string;
}

export interface SignalContractSourceDto {
  id: string;
  code?: string | null;
  name?: string | null;
  sourceType?: string | null;
  owner?: string | null;
  schemaVersion?: string | null;
}

export interface SignalContractSourceFacetDto {
  id: string;
  code: string;
  name?: string | null;
  sourceType?: string | null;
  contractCount: number;
}

export interface SignalContractSummaryDto {
  id: string;
  code: string;
  displayName?: string | null;
  description?: string | null;
  status?: string | null;
  domain?: string | null;
  currentVersionId?: string | null;
  version?: string | null;
  lifecycleStatus?: string | null;
  fieldCount: number;
  requiredFieldCount: number;
  compatibleMetricCount: number;
  breakingChangeCount: number;
  compatibilityStatus?: string | null;
  validationStatus?: string | null;
  source?: SignalContractSourceDto | null;
  owner?: string | null;
  changedBy?: string | null;
  updatedAt?: string | null;
}

export interface SignalContractVersionDto {
  id: string;
  version: string;
  versionOrder: number;
  lifecycleStatus?: string | null;
  compatibilityStatus?: string | null;
  validationStatus?: string | null;
  fieldCount: number;
  requiredCount: number;
  breakingChangeCount: number;
  previousVersionId?: string | null;
  changeSummary?: Record<string, unknown> | null;
  publishedAt?: string | null;
  updatedAt?: string | null;
}

export interface SignalContractFieldDto {
  id: string;
  versionId: string;
  fieldPath: string;
  fieldName?: string | null;
  parentPath?: string | null;
  jsonType: string;
  format?: string | null;
  required: boolean;
  nullable: boolean;
  enumValues: string[];
  description?: string | null;
  sourceSignalId?: string | null;
  sourceSignalCode?: string | null;
  sortOrder: number;
}

export interface SignalContractConsumerDto {
  id: string;
  consumerType: string;
  consumerId?: string | null;
  consumerCode: string;
  consumerName?: string | null;
  relationRole?: string | null;
  impactLevel?: string | null;
  requiresUpdate: boolean;
  details?: Record<string, unknown> | null;
}

export interface SignalContractValidationResultDto {
  id: string;
  severity: string;
  fieldPath?: string | null;
  message: string;
  expectedValue?: unknown;
  actualValue?: unknown;
  sampleRef?: string | null;
}

export interface SignalContractValidationRunDto {
  id: string;
  runScope?: string | null;
  status: string;
  errorCount: number;
  warningCount: number;
  sampleSize: number;
  completedAt?: string | null;
  context?: Record<string, unknown> | null;
  results: SignalContractValidationResultDto[];
}

export interface SignalContractFieldChangeDto {
  fieldPath: string;
  changeType: 'added' | 'changed' | 'removed' | string;
  fromType?: string | null;
  toType?: string | null;
  fromRequired?: boolean | null;
  toRequired?: boolean | null;
  compatibility?: string | null;
  breaking: boolean;
  description?: string | null;
}

export interface SignalContractDiffSummaryDto {
  added: number;
  changed: number;
  removed: number;
  compatible: number;
  warnings: number;
  breaking: number;
}

export interface SignalContractImpactBucketDto {
  total: number;
  requireUpdate: number;
  compatible: number;
}

export interface SignalContractImpactDto {
  totalConsumers: number;
  metrics: SignalContractImpactBucketDto;
  profiles: SignalContractImpactBucketDto;
  checks: SignalContractImpactBucketDto;
  impactedConsumers: SignalContractConsumerDto[];
}

export interface SignalContractCompareResponse {
  fromVersion?: SignalContractVersionDto | null;
  toVersion?: SignalContractVersionDto | null;
  summary: SignalContractDiffSummaryDto;
  changes: SignalContractFieldChangeDto[];
  impact: SignalContractImpactDto;
}

export interface SignalContractDetailResponse {
  contract: SignalContractSummaryDto;
  fields: SignalContractFieldDto[];
  jsonSchema: Record<string, unknown>;
  latestValidation?: SignalContractValidationRunDto | null;
  consumers: SignalContractConsumerDto[];
  impact: SignalContractImpactDto;
  versions: SignalContractVersionDto[];
  compare?: SignalContractCompareResponse | null;
}

export interface SignalContractResponse {
  items: SignalContractSummaryDto[];
  sources: SignalContractSourceFacetDto[];
  counts: {
    all: number;
    current: number;
    deprecated: number;
    withWarnings: number;
    withErrors: number;
  };
  facets: {
    statuses: Array<{ value: string; count: number }>;
    sources: Array<{ value: string; count: number }>;
    domains: Array<{ value: string; count: number }>;
    owners: Array<{ value: string; count: number }>;
    validationStatuses: Array<{ value: string; count: number }>;
  };
  pageMeta: {
    offset: number;
    limit: number;
    returned: number;
    total: number;
    hasMore: boolean;
  };
}

export interface SignalContractValidationPayload {
  payload?: Record<string, unknown>;
  context?: Record<string, unknown>;
  createdBy?: string;
}
