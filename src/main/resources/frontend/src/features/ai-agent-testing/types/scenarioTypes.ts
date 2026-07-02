export interface AIAgentTestingScenarioCatalog {
  packages: ScenarioPackageSummaryDto[];
  generatedAt: string;
}

export interface ScenarioPackageSummaryDto {
  id: string;
  code: string;
  title: string;
  version?: string | null;
  description?: string | null;
  status: string;
  scenarios: ScenarioSummaryDto[];
}

export interface ScenarioSummaryDto {
  id: string;
  code: string;
  title: string;
  agentName: string;
  activeVersionId?: string | null;
  activeVersion?: string | null;
  lastRunId?: string | null;
  lastVerdict?: string | null;
  lastRiskLevel?: string | null;
  baselineRunId?: string | null;
  runCount: number;
  successRate?: number | null;
  hasOracle: boolean;
}

export interface TestbenchRunDto {
  runId: string;
  agentName: string;
  scenarioVersionId: string;
  scenarioId: string;
  status: string;
  verdict?: string | null;
  progress?: number | null;
}

export interface TestbenchBaselineDto {
  id: string;
  agentName: string;
  scenarioId: string;
  scenarioVersionId: string;
  runId: string;
  baselineVersion: string;
  status: string;
}

export interface AIAgentTestingScenarioDetail {
  header: ScenarioDetailHeaderDto;
  meta: ScenarioDetailMetaStripDto;
  payload: ScenarioPayloadDto;
  expectedResult: ScenarioExpectedResultDto;
  description: ScenarioDescriptionDto;
  scoreTrend: ScoreTrendPointDto[];
  latestRun?: ScenarioLatestRunDto | null;
  failedAssertions: ScenarioAssertionDto[];
  approvalChecklist: ScenarioApprovalChecklistDto;
  artifacts: ScenarioArtifactDto[];
  artifactPreviews: ScenarioArtifactPreviewDto[];
  liveRun?: ScenarioLiveRunDto | null;
  versions: ScenarioVersionHistoryDto[];
  versionDiff?: ScenarioVersionDiffDto | null;
  reviewReadiness: ScenarioReviewReadinessDto;
  actions: ScenarioActionDto[];
  tags: string[];
  additional: ScenarioAdditionalInfoDto;
  generatedAt: string;
}

export interface ScenarioDetailHeaderDto {
  scenarioId: string;
  code: string;
  title: string;
  status: string;
  statusLabel: string;
  ownerName?: string | null;
  ownerRole?: string | null;
  version?: string | null;
  agentName: string;
  agentTitle: string;
  agentVersion?: string | null;
  promptVersion?: string | null;
  model?: string | null;
  temperature?: number | null;
}

export interface ScenarioDetailMetaStripDto {
  dataset?: ScenarioDatasetDto | null;
  knowledgeSource?: ScenarioKnowledgeSourceDto | null;
  baseline?: ScenarioBaselineReferenceDto | null;
}

export interface ScenarioDatasetDto {
  title: string;
  recordCount?: number | null;
}

export interface ScenarioKnowledgeSourceDto {
  title: string;
  version?: string | null;
  updatedAt?: string | null;
}

export interface ScenarioBaselineReferenceDto {
  runId?: string | null;
  version?: string | null;
  date?: string | null;
  metricName?: string | null;
  score?: number | null;
}

export interface ScenarioPayloadDto {
  value: Record<string, unknown>;
  format: string;
  empty: boolean;
}

export interface ScenarioExpectedResultDto {
  schema: Record<string, unknown>;
  schemaUri?: string | null;
  schemaLabel?: string | null;
  stats: SchemaStatDto[];
  successCriteria: string[];
  negativeCases: string[];
  boundaryCases: string[];
  traceabilityRequirements: string[];
  validationIssues: SchemaValidationIssueDto[];
}

export interface SchemaStatDto {
  label: string;
  value: number;
}

export interface SchemaValidationIssueDto {
  code: string;
  severity: string;
  message: string;
}

export interface ScenarioDescriptionDto {
  text?: string | null;
}

export interface ScoreTrendPointDto {
  timestamp?: string | null;
  label: string;
  score?: number | null;
  threshold?: number | null;
  runId?: string | null;
  status?: string | null;
}

export interface ScenarioLatestRunDto {
  runId: string;
  status: string;
  statusLabel: string;
  startedAt?: string | null;
  durationMs?: number | null;
  environment?: string | null;
  initiatedBy?: string | null;
  agentVersion?: string | null;
  promptVersion?: string | null;
  model?: string | null;
  score?: number | null;
  threshold?: number | null;
  reviewStatus?: string | null;
}

export interface ScenarioLiveRunDto {
  runId: string;
  status: string;
  statusLabel: string;
  progress?: number | null;
  currentStage?: string | null;
  running: boolean;
  stages: RunStageDto[];
  logs: RunLogDto[];
  scorecard: ScenarioRunScorecardDto;
  failedAssertions: ScenarioAssertionDto[];
  artifacts: ScenarioArtifactDto[];
}

export interface RunStageDto {
  code: string;
  label: string;
  status: string;
  progress?: number | null;
  message?: string | null;
  timestamp?: string | null;
}

export interface RunLogDto {
  level: string;
  source: string;
  message: string;
  timestamp?: string | null;
}

export interface ScenarioRunScorecardDto {
  totalScore?: number | null;
  verdict?: string | null;
  verdictLabel?: string | null;
  criteria: ScenarioScoreCriterionDto[];
}

export interface ScenarioScoreCriterionDto {
  code: string;
  label: string;
  score?: number | null;
  weight?: number | null;
  status: string;
  explanation?: string | null;
}

export interface ScenarioAssertionDto {
  code: string;
  title: string;
  message?: string | null;
  severity: string;
  blocking: boolean;
  source: string;
}

export interface ScenarioApprovalChecklistDto {
  completed: number;
  total: number;
  progressPercent: number;
  items: ScenarioApprovalChecklistItemDto[];
  canApprove: boolean;
}

export interface ScenarioApprovalChecklistItemDto {
  code: string;
  label: string;
  checked: boolean;
  required: boolean;
  checkedBy?: string | null;
  checkedAt?: string | null;
}

export interface ScenarioArtifactDto {
  id: string;
  artifactType: string;
  title: string;
  internalUri: string;
  metadata: Record<string, unknown>;
  createdAt?: string | null;
}

export interface ScenarioArtifactPreviewDto {
  id: string;
  title: string;
  artifactType: string;
  previewKind: string;
  payload: Record<string, unknown>;
  lines: string[];
  createdAt?: string | null;
}

export interface ScenarioVersionHistoryDto {
  versionId: string;
  version: string;
  active: boolean;
  promptVersion?: string | null;
  model?: string | null;
  temperature?: number | null;
  payloadFingerprint?: string | null;
  expectedFingerprint?: string | null;
  criteriaCount: number;
}

export interface ScenarioVersionDiffDto {
  leftVersion?: string | null;
  rightVersion?: string | null;
  items: ScenarioVersionDiffItemDto[];
}

export interface ScenarioVersionDiffItemDto {
  section: string;
  label: string;
  changeType: string;
  leftValue: string;
  rightValue: string;
  impact: string;
}

export interface ScenarioReviewReadinessDto {
  status: string;
  blockerCount: number;
  warningCount: number;
  checks: ScenarioReviewCheckDto[];
  recommendations: string[];
}

export interface ScenarioReviewCheckDto {
  code: string;
  label: string;
  status: string;
  severity: string;
  message: string;
}

export interface ScenarioActionDto {
  code: string;
  label: string;
  tone: string;
  enabled: boolean;
  path?: string | null;
}

export interface ScenarioAdditionalInfoDto {
  packageTitle?: string | null;
  environment?: string | null;
  priority?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface ScenarioRunLaunchResponse {
  runId: string;
  scenarioId: string;
  status: string;
  progress?: number | null;
  runDetailPath?: string | null;
}

