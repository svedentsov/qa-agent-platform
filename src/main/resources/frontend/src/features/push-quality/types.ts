import type {
  PushEvaluationHistoryItem as ContractPushEvaluationHistoryItem,
  PushEvaluationHistoryResponse as ContractPushEvaluationHistoryResponse,
  PushEvaluationRow as ContractPushEvaluationRow,
  PushEvaluationRowsResponse as ContractPushEvaluationRowsResponse,
  PushEvaluatorResultSummaryItem as ContractPushEvaluatorResultSummaryItem,
  PushEvaluatorResultsSummary as ContractPushEvaluatorResultsSummary,
  PushAllEvaluatorRow as ContractPushAllEvaluatorRow,
  PushAllEvaluatorRowsPage as ContractPushAllEvaluatorRowsPage,
  PushEvaluatorTriageMatrixPage as ContractPushEvaluatorTriageMatrixPage,
  PushEvaluatorRow as ContractPushEvaluatorRow,
  PushEvaluatorRowsPage as ContractPushEvaluatorRowsPage,
  PushRunStatus,
} from './pushQualityApiContract.generated';

export type PushProjectOption = {
  id: string;
  name: string;
};

export type PushPreflightError = {
  code: string;
  field: string | null;
  message: string;
};

export type PushColumnMapping = {
  id?: string | null;
  insightTitle?: string | null;
  insightDescription?: string | null;
  pushTitle: string;
  pushText: string;
};

export type PushColumnMappingProposal = {
  id: string | null;
  insightTitle: string | null;
  insightDescription: string | null;
  pushTitle: string | null;
  pushText: string | null;
};

export type PushPreflight = {
  status: string;
  encoding: string;
  delimiter: string;
  headers: string[];
  totalRows: number;
  previewRowLimit: number;
  previewRows: Array<Record<string, string>>;
  inputSchemaVersion: string;
  requiredHeaders: string[];
  ignoredHeaders: string[];
  proposedColumnMapping: PushColumnMappingProposal;
  errors: PushPreflightError[];
};

export type PushJobDiagnostic = {
  status: string;
  checkpointRowNumber: number;
  attemptCount: number;
  nextAttemptAt: string | null;
  pauseRequestedAt?: string | null;
  failureCode: string | null;
};

export type PushStateTransition = {
  sequenceNumber: number;
  previousStatus: PushRunStatus | null;
  newStatus: PushRunStatus;
  reasonCode: string | null;
  occurredAt: string;
};

/** Safe exact evaluator identities frozen with a run, without prompts or payloads. */
export type PushEvaluatorPlanBinding = {
  evaluatorCode: string;
  evaluatorVersionId: string;
  evaluatorVersion: number;
  familyCode: string;
  taskType: string;
};

export type PushEvaluatorPlanLineage = {
  profileId: string;
  profileFamilyId: string;
  profileVersion: number;
  publicationVersion: string;
  executionPlanDigest: string;
  bindings: PushEvaluatorPlanBinding[];
};

export type PushEvaluationResponse = {
  apiVersion?: 'v1';
  runId: string;
  projectId: string;
  status: PushRunStatus;
  evaluationStarted: boolean;
  startedAt: string | null;
  sourceSha256: string;
  sourceFilename?: string | null;
  auditName: string;
  auditDescription: string | null;
  sourceState: string;
  retentionDeadline: string;
  preflight: PushPreflight;
  preflightErrors: PushPreflightError[];
  schemaReady: boolean;
  startAllowed: boolean;
  allowedActions: string[];
  progress: number;
  totalRows: number;
  processedRows: number;
  partialFailure: boolean;
  partialFailureCount: number;
  totalScore: number | null;
  verdict: string | null;
  decisionVersion: number;
  runType: string;
  parentRunId: string | null;
  rootRunId: string | null;
  failureCode: string | null;
  job: PushJobDiagnostic | null;
  evaluatorPlan?: PushEvaluatorPlanLineage | null;
  timeline: PushStateTransition[];
  createdAt: string;
  uploadedAt: string;
  updatedAt: string;
  completedAt: string | null;
  etag: string;
  statusUrl: string;
  startUrl: string;
  rowsUrl: string;
  cancelUrl: string;
  retryUrl: string;
  rescoreUrl: string;
};

export type PushEvaluationHistoryItem = ContractPushEvaluationHistoryItem & {
  apiVersion?: 'v1';
  projectId?: string;
  projectName?: string;
};

export type PushEvaluationHistoryDegradedSource = {
  apiVersion: 'v1';
  reasonCode:
    | 'AUTHENTICATION_REQUIRED'
    | 'ACCESS_DENIED'
    | 'SERVICE_UNAVAILABLE'
    | 'NETWORK_ERROR'
    | 'INVALID_RESPONSE_SCHEMA'
    | 'UPSTREAM_ERROR';
  retryable: boolean;
};

export type PushEvaluationHistoryResponse =
  Omit<ContractPushEvaluationHistoryResponse, 'items'> & {
    items: PushEvaluationHistoryItem[];
    degradedSources?: PushEvaluationHistoryDegradedSource[];
    failedProjectIds?: string[];
  };

export type PushRunCommandResponse = {
  runId: string;
  command: string;
  runStatus: PushRunStatus;
  jobStatus: string | null;
  checkpointRowNumber: number | null;
  reasonCode: string | null;
  occurredAt: string;
  statusUrl: string;
};

export type PushRowFilters = {
  evaluatorCode?: string;
  systemVerdict?: string;
  effectiveVerdict?: string;
  severity?: string;
  ruleCode?: string;
  claimType?: string;
  clusterId?: string;
  reviewState?: string;
  minimumScore?: string;
  maximumScore?: string;
  language?: string;
  duplicate?: string;
  outlier?: string;
  semanticState?: string;
};

export type PushEvaluationRow = ContractPushEvaluationRow;

export type PushEvaluationRowsResponse = ContractPushEvaluationRowsResponse;

export type PushEvaluatorResultSummaryItem =
  ContractPushEvaluatorResultSummaryItem;

export type PushEvaluatorResultSummary = ContractPushEvaluatorResultsSummary;

export type PushEvaluatorRow = ContractPushEvaluatorRow;

export type PushEvaluatorRowsPage = ContractPushEvaluatorRowsPage;

export type PushAllEvaluatorRow = ContractPushAllEvaluatorRow;

export type PushAllEvaluatorRowsPage = ContractPushAllEvaluatorRowsPage;

export type PushEvaluatorTriageMatrixPage =
  ContractPushEvaluatorTriageMatrixPage;

export type PushAllEvaluatorRowsSortField =
  | 'ROW_NUMBER'
  | 'TITLE'
  | 'DESCRIPTION'
  | 'INSIGHT_TITLE'
  | 'INSIGHT_DESCRIPTION'
  | 'USER_ID'
  | 'EVALUATOR_NAME'
  | 'FAMILY_CODE'
  | 'STATUS'
  | 'SCORE'
  | 'EVALUATOR_GROUP_SCORE'
  | 'ROW_SCORE'
  | 'REASON'
  | 'EVALUATOR_CODE'
  | 'EVALUATOR_DESCRIPTION';

export type PushAllEvaluatorRowsSortOrder = {
  field: PushAllEvaluatorRowsSortField;
  descending: boolean;
};

export type PushAllEvaluatorRowsFilters = {
  query?: string;
  evaluatorCodes?: readonly string[];
  excludedEvaluatorCodes?: readonly string[];
  statuses?: readonly PushAllEvaluatorRow['status'][];
  minimumScore?: string;
  maximumScore?: string;
};

export type PushMetricResult = {
  schemaVersion: string;
  metricKey: string;
  definitionVersion: string;
  valueType: string;
  grain: string;
  unit: string;
  status: 'AVAILABLE' | 'PARTIAL' | 'N/A' | 'EMPTY';
  totalPopulation: number;
  eligiblePopulation: number;
  evaluatedPopulation: number;
  denominatorCode: string | null;
  roundingMode: string;
  precision: number;
  reasonCounts: Record<string, number>;
  reasonCode: string | null;
  configFingerprint: string;
  populationFingerprint: string;
  [key: string]: unknown;
};

export type PushDashboardResponse = {
  snapshotToken: string;
  runId: string;
  runDecisionVersion: number;
  reviewCutoff: string;
  dataWatermark: string;
  configFingerprint: string;
  filterSchemaVersion: string;
  filtersFingerprint: string;
  appliedFilters: Record<string, unknown>;
  metricCatalogVersion: string;
  registeredMetricCount: number;
  systemBatchVerdict: string | null;
  effectiveBatchVerdict: string | null;
  totalPopulation: number;
  filteredPopulation: number;
  generatedAt: string;
  expiresAt: string;
  isCurrent: boolean;
  metrics: PushMetricResult[];
};

export type PushMetricComparison = {
  metricKey: string;
  comparabilityStatus: 'COMPARABLE' | 'INCOMPATIBLE';
  reasons: string[];
  baseline: PushMetricResult;
  candidate: PushMetricResult;
  delta: number | string | null;
};

export type PushCompareResponse = {
  projectId: string;
  baselineRunId: string;
  candidateRunId: string;
  populationCompatibilityStatus: 'COMPATIBLE' | 'DIFFERENT';
  populationReasons: string[];
  metrics: PushMetricComparison[];
};

export type PushTrendPoint = {
  runId: string;
  occurredAt: string;
  comparabilityKey: string;
  configFingerprint: string;
  populationFingerprint: string;
  segment: string;
  metric: PushMetricResult;
};

export type PushTrendResponse = {
  projectId: string;
  metricKey: string;
  from: string;
  to: string;
  points: PushTrendPoint[];
};

export type PushOperationalMetricStatus =
  | 'AVAILABLE'
  | 'PARTIAL'
  | 'NOT_AVAILABLE'
  | 'EMPTY';

export type PushOperationalPointKind =
  | 'KPI'
  | 'PERCENTILE'
  | 'TIME_SERIES'
  | 'CATEGORY';

export type PushOperationalObservation = {
  groupKey: string;
  metricKey: string;
  label: string;
  kind: PushOperationalPointKind;
  status: PushOperationalMetricStatus;
  unit: string;
  value: number | null;
  numerator: number | null;
  denominator: number | null;
  bucketStart: string | null;
  category: string | null;
  reasonCode: string | null;
};

export type PushOperationalGroup = {
  groupKey: string;
  label: string;
  status: PushOperationalMetricStatus;
  observations: PushOperationalObservation[];
};

export type PushOperationalDashboardResponse = {
  schemaVersion: string;
  operationalCatalogVersion: string;
  rollupVersion: string;
  readModelVersion: string;
  projectId: string;
  from: string;
  to: string;
  asOf: string;
  generatedAt: string;
  registeredGroupCount: number;
  presentedGroupCount: number;
  groups: PushOperationalGroup[];
};

export type PushAllowedAction = {
  code: string;
  enabled: boolean;
  disabledReason: string | null;
};

export type PushSemanticCachePolicy = 'ALLOW_REUSE' | 'BYPASS';

export type PushSameContentEvaluationRequest = {
  mode: 'SAME_CONTENT';
  semanticCachePolicy: PushSemanticCachePolicy;
  reason: string;
};

export type PushEditedContentEvaluationRequest = {
  mode: 'EDITED_CONTENT';
  title: string;
  description: string;
  insightTitle: string;
  insightDescription: string;
  semanticCachePolicy: PushSemanticCachePolicy;
  reason: string;
};

export type PushRowEvaluationRequest =
  | PushSameContentEvaluationRequest
  | PushEditedContentEvaluationRequest;

export type PushRowEvaluationCreated = {
  rowEvaluationId: string;
  sourceRunId: string;
  sourceRowId: string;
  originRowId: string;
  parentRowEvaluationId: string;
  revisionNumber: number;
  status: string;
  contributesToBatchVerdict: false;
  semanticCachePolicy: PushSemanticCachePolicy;
  cacheStatus: string | null;
  statusUrl: string;
  etag: string;
};

export type PushCorrectedRunCreated = {
  runId: string;
  parentRunId: string;
  rootRunId: string;
  runType: 'ROW_CORRECTION';
  evaluationScope: 'FULL_BATCH_SNAPSHOT';
  changedOriginRowId: string;
  status: 'VALIDATING';
  statusUrl: string;
};

export type PushFindingDetail = {
  id: string;
  ruleCode: string;
  severity: string;
  source: string;
  blocksRelease: boolean;
  evidence: unknown;
  details: unknown;
  rationaleCode: string | null;
  verificationStatus: string;
  resolution: string;
};

export type PushSemanticStageDetail = {
  stageAttemptId: string;
  taskType: string;
  /** Safe server-side execution identity; never derived from an LLM payload. */
  itemRef: string | null;
  evaluatorCode: string | null;
  evaluatorVersionId: string | null;
  evaluatorVersion: number | null;
  evaluatorPromptVersion: string | null;
  attemptNumber: number;
  status: string;
  modelFingerprint: string;
  promptVersion: string;
  rubricVersion: string;
  outputSchemaVersion: string;
  semanticExecutionId: string;
  failureReasonCode: string | null;
  inputTokens: number;
  outputTokens: number;
  latencyMillis: number;
  startedAt: string;
  completedAt: string | null;
};

export type PushRevisionSummary = {
  rowEvaluationId: string;
  revisionNumber: number;
  parentRowEvaluationId: string | null;
  trigger: string;
  status: string;
  contributesToBatchVerdict: boolean;
  systemVerdict: string | null;
  effectiveVerdict: string | null;
  reviewVersion: number;
  qualityScore: number | null;
  cacheStatus: string;
  createdBy: string;
  createdAt: string;
  completedAt: string | null;
};

export type PushRowDetail = {
  apiVersion?: 'v1';
  runId: string;
  rowId: string;
  rowEvaluationId: string;
  revisionNumber: number;
  trigger: string;
  evaluationStatus: string;
  contributesToBatchVerdict: boolean;
  rowVersion: number;
  etag: string;
  reviewVersion: number;
  semanticCachePolicy: string;
  cacheStatus: string;
  semanticExecutionRef: string | null;
  rowNumber: number;
  id: string | null;
  contentHash: string;
  sourceState: string;
  contentVisibility: string;
  systemVerdict: string | null;
  effectiveVerdict: string | null;
  qualityScore: number | null;
  maxSeverity: string | null;
  requiresManualReview: boolean;
  semanticState: string;
  semanticStages: PushSemanticStageDetail[];
  reviewState: string;
  content: {
    title: string;
    description: string;
    insightTitle: string | null;
    insightDescription: string | null;
  } | null;
  displayMetrics: Record<string, unknown>;
  dimensions: unknown;
  findings: PushFindingDetail[];
  corpus: {
    status: string;
    basisRunId: string | null;
    duplicateType: string | null;
    clusterId: string | null;
    clusterSize: number;
    semanticNearDuplicate: boolean;
    canonicalForBatchVerdict: boolean;
  };
  lineage: {
    initialRowEvaluationId: string | null;
    latestRowEvaluationId: string | null;
    profileVersion: string | null;
    ruleVersion: string | null;
    promptVersion: string | null;
    rubricVersion: string | null;
    modelCapabilityProfileVersion: string | null;
    modelFingerprint: string | null;
    sourceSha256: string | null;
    configFingerprint: string | null;
    evaluatedAt: string | null;
  };
  revisionHistory: PushRevisionSummary[];
  allowedActions: PushAllowedAction[];
};

export type PushReviewAction =
  | 'ACCEPT_FINDING'
  | 'DISMISS_FINDING'
  | 'APPROVE_ROW'
  | 'BLOCK_ROW';

export type PushReviewResult = {
  rowEvaluationId: string;
  action: PushReviewAction;
  findingId: string | null;
  previousEffectiveVerdict: string;
  effectiveVerdict: string;
  reviewState: string;
  reviewVersion: number;
  occurredAt: string;
};

export type PushCorrectedExportCreated = {
  exportId: string;
  status: string;
  downloadToken: string;
  statusUrl: string;
  downloadUrl: string | null;
};

export type PushExportStatus = {
  exportId: string;
  runId: string;
  exportType: string;
  status: string;
  selectionFingerprint: string;
  reportFingerprint: string | null;
  artifactBytes: number;
  rowCount: number;
  failureCode: string | null;
  manifestMetadata: Record<string, unknown>;
  attemptCount: number;
  createdAt: string;
  completedAt: string | null;
  expiresAt: string;
  downloadUrl: string | null;
};

export type PushExportDownload = {
  blob: Blob;
  filename: string;
};

export type PushEvaluationProfile = {
  apiVersion?: 'v1';
  id: string;
  profileFamilyId: string;
  name: string;
  version: number;
  defaultProfile: boolean;
  aiMode: 'LEGACY' | 'ADVISORY' | 'DECISION';
};

export type PushReferenceSnapshotSummary = {
  id: string;
  version: number;
  name: string;
  effectiveFrom: string;
  effectiveTo: string;
  payloadHash: string;
  createdAt: string;
};

export type PushReferenceSnapshotPayload = {
  schemaVersion: 'push-reference-snapshot-v1';
  brandGuide: Record<string, unknown> | null;
  terminology: Array<Record<string, unknown>>;
  promotions: Array<Record<string, unknown>>;
  products: Array<Record<string, unknown>>;
  offers: Array<Record<string, unknown>>;
  eligibility: Array<Record<string, unknown>>;
  campaignObjectives: Array<Record<string, unknown>>;
  deliverySlas: Array<Record<string, unknown>>;
};

export type PushReferenceSnapshot = PushReferenceSnapshotSummary & {
  projectId: string;
  payload: PushReferenceSnapshotPayload;
  createdBy: string;
};

export type PublishPushReferenceSnapshotRequest = {
  name: string;
  effectiveFrom: string;
  effectiveTo: string;
  payload: PushReferenceSnapshotPayload;
};

export type StartPushEvaluationRequest = {
  /** Adapter mapping with two required and three optional canonical fields. */
  columnMapping?: PushColumnMapping;
  evaluationProfileId: string;
  campaignContext: string | null;
  referenceSnapshotId: string | null;
};

export type PushRescoreEvaluationRequest = {
  evaluationProfileId: string;
  evaluationProfileVersion: number;
};

export type PushUserContextPayload = {
  schemaVersion: 'push-user-context-v1';
  locale: string | null;
  segmentCodes: string[];
  interestCodes: string[];
  recentEventCodes: string[];
  eligibilityCodes: string[];
  numericFeatures: Record<string, number>;
  marketingSuppressed: boolean;
};

export type PushUserContextSummary = {
  id: string;
  version: number;
  subjectKeyHash: string;
  payloadHash: string;
  marketingSuppressed: boolean;
  createdAt: string;
  expiresAt: string;
};

export type PushUserContextSnapshot = PushUserContextSummary & {
  projectId: string;
  payload: PushUserContextPayload;
  createdBy: string;
};

export type PushPersonalizationActionMetadata = {
  schemaVersion: 'push-personalization-action-v1';
  locale: string | null;
  topicCodes: string[];
  audienceCodes: string[];
  requiredEligibilityCodes: string[];
  numericContextWeights: Record<string, number>;
};

export type PushPersonalizationActionSummary = {
  id: string;
  version: number;
  actionRef: string;
  rowEvaluationId: string;
  contentHash: string;
  metadataHash: string;
  createdAt: string;
};

export type PushPersonalizationAction =
  PushPersonalizationActionSummary & {
    projectId: string;
    metadata: PushPersonalizationActionMetadata;
    createdBy: string;
  };

export type PushExperimentArm = {
  armCode: string;
  actionId: string | null;
  noSend: boolean;
  allocationBasisPoints: number;
};

export type PushPersonalizationExperimentPayload = {
  schemaVersion: 'push-personalization-experiment-v1';
  experimentCode: string;
  name: string;
  primaryOutcome: PushOutcomeType;
  minimumRelevanceScore: number;
  startsAt: string;
  endsAt: string;
  arms: PushExperimentArm[];
};

export type PushPersonalizationExperimentSummary = {
  id: string;
  version: number;
  experimentCode: string;
  name: string;
  primaryOutcome: PushOutcomeType;
  startsAt: string;
  endsAt: string;
  payloadHash: string;
  createdAt: string;
};

export type PushPersonalizationExperiment =
  PushPersonalizationExperimentSummary & {
    projectId: string;
    payload: PushPersonalizationExperimentPayload;
    createdBy: string;
  };

export type PushRelevanceAssessment = {
  version: string;
  status: 'ELIGIBLE' | 'INELIGIBLE' | 'NOT_EVALUATED';
  score: number;
  reasonCodes: string[];
  matchedTopicCount: number;
  matchedAudienceCount: number;
  matchedEligibilityCount: number;
};

export type PushDecisionAction = {
  armCode: string;
  actionId: string | null;
  actionRef: string;
  noSend: boolean;
  eligible: boolean;
  relevance: PushRelevanceAssessment;
  selectionPropensity: number;
};

export type PushPersonalizationDecision = {
  id: string;
  projectId: string;
  contextSnapshotId: string;
  experimentId: string;
  selectedActionId: string | null;
  selectedActionRef: string;
  selectedArmCode: string;
  noSend: boolean;
  selectionPropensity: number;
  policyKind: 'RANDOMIZED_EXPERIMENT' | 'CONTEXTUAL_BANDIT';
  policyVersion: string;
  actions: PushDecisionAction[];
  shuffleDiagnostic: {
    version: string;
    eligibleSendActionCount: number;
    selectedRank: number;
    selectedScorePercentile: number;
  };
  idempotencyKeyHash: string;
  decidedAt: string;
};

export type PushSendEventType =
  | 'DISPATCHED'
  | 'DELIVERED'
  | 'FAILED'
  | 'BOUNCED';

export type PushPersonalizationSendEvent = {
  id: string;
  projectId: string;
  decisionId: string;
  eventType: PushSendEventType;
  providerReferenceHash: string | null;
  occurredAt: string;
  recordedAt: string;
};

export type PushPersonalizationOutcomeEvent = {
  id: string;
  projectId: string;
  decisionId: string;
  sendEventId: string | null;
  outcomeType: PushOutcomeType;
  value: number;
  occurredAt: string;
  recordedAt: string;
};

export type PushOutcomeType =
  | 'OPEN'
  | 'CLICK'
  | 'CONVERSION'
  | 'REVENUE'
  | 'UNSUBSCRIBE'
  | 'RETENTION';

export type PushShuffleTestReport = {
  version: string;
  status: string;
  sampleSize: number;
  permutations: number;
  observedMean: number | null;
  shuffledMean: number | null;
  meanDifference: number | null;
  pValue: number;
  reasonCodes: string[];
  generatedAt: string;
};

export type PushArmLift = {
  armCode: string;
  actionRef: string;
  noSend: boolean;
  assignedCount: number;
  observedCount: number;
  meanOutcome: number | null;
  incrementalLift: number | null;
  standardError: number | null;
  confidenceLower: number | null;
  confidenceUpper: number | null;
};

export type PushIncrementalLiftReport = {
  version: string;
  status: string;
  experimentId: string;
  outcomeType: PushOutcomeType;
  controlArmCode: string | null;
  arms: PushArmLift[];
  reasonCodes: string[];
  generatedAt: string;
};

export type PushOfflinePolicyEvaluationRequest = {
  experimentId: string;
  outcomeType: PushOutcomeType;
  targetPolicyVersion: string;
  targetPolicy: Array<{
    actionRef: string;
    probability: number;
  }>;
  maximumImportanceWeight: number;
};

export type PushOfflinePolicyEvaluationReport = {
  version: string;
  status: string;
  experimentId: string;
  outcomeType: PushOutcomeType;
  targetPolicyVersion: string;
  sampleSize: number;
  supportedSampleSize: number;
  matchedSampleSize: number;
  supportCoverage: number;
  outcomeCoverage: number;
  ipsEstimate: number | null;
  snipsEstimate: number | null;
  effectiveSampleSize: number | null;
  maximumObservedWeight: number | null;
  clippedWeightFraction: number;
  reasonCodes: string[];
  generatedAt: string;
};

export type PushBanditReadiness = {
  status: 'NOT_READY' | 'READY' | 'ACTIVE';
  experimentId: string;
  decisionCount: number;
  minimumActionDecisionCount: number;
  outcomeCoverage: number;
  minimumLoggedPropensity: number;
  effectiveSampleSize: number | null;
  blockerCodes: string[];
  evaluatedAt: string;
};
