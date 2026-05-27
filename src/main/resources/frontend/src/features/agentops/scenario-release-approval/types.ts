export interface ScenarioPackageReleaseReadinessResponse {
  header: ReleaseHeaderDto;
  meta: MetaStripDto;
  tabs: ReleaseTabDto[];
  changes: ChangeSummaryDto;
  approval: ApprovalProcessDto;
  checks: ReleaseCheckDto[];
  audit: AuditTimelineDto;
  comments: CommentThreadDto;
  rollbackPlan: RollbackPlanDto;
  readiness: PublicationReadinessDto;
  environmentPolicy: EnvironmentPolicyDto;
  checkRun: CheckRunStatusDto;
  publicationPreview: PublicationPreviewDto;
  policyEvaluations: PolicyEvaluationDto[];
  scenarioDiff: ScenarioChangeDto[];
  publicationOptions: PublicationOptionsDto;
  artifacts: PackageArtifactDto[];
  relatedItems: RelatedItemGroupDto[];
  actions: ActionStateDto;
}

export interface ReleaseHeaderDto {
  packageId: string;
  code: string;
  name: string;
  description?: string | null;
  version: string;
  lifecycleStatus: string;
  approvalStatus: string;
  targetEnvironment: string;
  versionFingerprint?: string | null;
  published: boolean;
  generatedAt: string;
}

export interface MetaStripDto {
  affectedAgents: AffectedAgentDto[];
  affectedAgentCount: number;
  expectedRunsPerDay?: number | null;
  expectedRunsDeltaPercent?: number | null;
  createdAt?: string | null;
  createdBy?: string | null;
  updatedAt?: string | null;
  updatedBy?: string | null;
  targetEnvironment: string;
  targetRegion?: string | null;
  tags: string[];
}

export interface AffectedAgentDto {
  name: string;
  level?: string | null;
  type?: string | null;
}

export interface ReleaseTabDto {
  code: string;
  label: string;
  count: number;
}

export interface ChangeSummaryDto {
  addedScenarios: number;
  removedScenarios: number;
  thresholdChanges: number;
  riskImpact: string;
  highRiskCount: number;
  mediumRiskCount: number;
  costDeltaPercent?: number | null;
  costDeltaDailyUsd?: number | null;
  coverageDelta?: number | null;
  coverageFrom?: number | null;
  coverageTo?: number | null;
}

export interface ApprovalProcessDto {
  requiredCount: number;
  approvedCount: number;
  complete: boolean;
  slaDueAt?: string | null;
  overdue: boolean;
  reviewers: ReviewerDto[];
}

export interface ReviewerDto {
  id: string;
  roleCode: string;
  roleLabel: string;
  reviewerId?: string | null;
  reviewerName?: string | null;
  status: string;
  required: boolean;
  comment?: string | null;
  slaDueAt?: string | null;
  actedAt?: string | null;
}

export interface ReleaseCheckDto {
  code: string;
  label: string;
  status: string;
  severity: string;
  blocking: boolean;
  details?: string | null;
  displayOrder?: number | null;
  policyRuleCode?: string | null;
  evidenceSummary?: string | null;
  remediation?: string | null;
  dataFreshnessStatus?: string | null;
  evaluatedAt?: string | null;
  artifactRefs: ArtifactRefDto[];
  action?: ActionLinkDto | null;
}

export interface ArtifactRefDto {
  id?: string | null;
  name: string;
  type?: string | null;
  uri?: string | null;
}

export interface ActionLinkDto {
  label?: string | null;
  href?: string | null;
  actionCode?: string | null;
}

export interface AuditTimelineDto {
  events: AuditEventDto[];
  totalVisible: number;
}

export interface AuditEventDto {
  id: string;
  source: string;
  actor?: string | null;
  action: string;
  summary?: string | null;
  createdAt?: string | null;
}

export interface CommentThreadDto {
  total: number;
  items: CommentDto[];
}

export interface CommentDto {
  id: string;
  authorId?: string | null;
  authorName?: string | null;
  authorRole?: string | null;
  commentType: string;
  body: string;
  parentCommentId?: string | null;
  resolved: boolean;
  createdAt: string;
  replies: CommentDto[];
}

export interface RollbackPlanDto {
  targetVersion?: string | null;
  backupMode: string;
  procedure: string;
  testStatus: string;
  lastTestAt?: string | null;
  required: boolean;
  blocking: boolean;
  details?: string | null;
}

export interface PublicationReadinessDto {
  score: number;
  blockingIssueCount: number;
  criticalRiskCount: number;
  requiredActionCount: number;
  canPublish: boolean;
  disabledReasons: string[];
  requiredActions: DisabledActionDto[];
}

export interface EnvironmentPolicyDto {
  environment: string;
  strategy: string;
  approvalRequired: boolean;
  rollbackRequired: boolean;
  scheduleAllowedBeforePublish: boolean;
  scheduleAllowedBeforeChecks: boolean;
  staleAfterDays: number;
  requiredReviewerRoles: string[];
}

export interface CheckRunStatusDto {
  status: string;
  progressPercent: number;
  message?: string | null;
  startedAt?: string | null;
  completedAt?: string | null;
}

export interface PublicationPreviewDto {
  targetEnvironment: string;
  strategy: string;
  currentVersion?: string | null;
  nextVersion?: string | null;
  summary?: string | null;
  effects: string[];
  safeguards: string[];
}

export interface PolicyEvaluationDto {
  code: string;
  label: string;
  status: string;
  severity: string;
  description?: string | null;
  remediation?: string | null;
  evidence: string[];
}

export interface ScenarioChangeDto {
  changeType: string;
  scenarioCode?: string | null;
  scenarioName?: string | null;
  reason?: string | null;
  impact?: string | null;
}

export interface DisabledActionDto {
  actionCode?: string | null;
  reason: string;
  remediationLabel?: string | null;
  remediationActionCode?: string | null;
}

export interface PublicationOptionsDto {
  targetEnvironment: string;
  strategy: string;
  windowStart?: string | null;
  windowEnd?: string | null;
  notificationsEnabled: boolean;
  scheduleStatus: string;
}

export interface PackageArtifactDto {
  id?: string | null;
  name: string;
  type?: string | null;
  uri?: string | null;
  sizeLabel?: string | null;
  createdAt?: string | null;
  metadata?: Record<string, unknown> | null;
}

export interface RelatedItemGroupDto {
  code: string;
  label: string;
  count: number;
  href?: string | null;
}

export interface ActionStateDto {
  canRunChecks: boolean;
  canPublish: boolean;
  canSchedulePublication: boolean;
  canRunRollbackTest: boolean;
  canSendReminders: boolean;
  published: boolean;
  remainingActionCount: number;
  primaryActionLabel?: string | null;
  idempotencyKey?: string | null;
  disabledReasons: string[];
  disabledActionItems: DisabledActionDto[];
}

export interface AddReleaseCommentRequest {
  body: string;
  commentType?: string;
  actor?: string;
  parentCommentId?: string;
  resolved?: boolean;
}

export interface ReviewerDecisionRequest {
  status: string;
  comment?: string;
  actor?: string;
  expectedVersion?: string;
}

export interface PublishPackageRequest {
  targetEnvironment?: string;
  strategy?: string;
  comment?: string;
  actor?: string;
  expectedVersion?: string;
  idempotencyKey?: string;
}

export interface SchedulePublicationRequest {
  targetEnvironment?: string;
  strategy?: string;
  windowStart?: string;
  windowEnd?: string;
  notificationsEnabled?: boolean;
  actor?: string;
  expectedVersion?: string;
  idempotencyKey?: string;
}
