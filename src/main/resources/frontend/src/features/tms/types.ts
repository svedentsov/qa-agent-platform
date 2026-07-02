export const TestCaseStatus = {
  DRAFT: 'DRAFT',
  DETAILING: 'DETAILING',
  EDITING: 'EDITING',
  PENDING_APPROVAL: 'PENDING_APPROVAL',
  APPROVED: 'APPROVED',
  ACTIVE: 'ACTIVE',
  ARCHIVED: 'ARCHIVED'
} as const;

export const TestCaseType = {
  POSITIVE: 'POSITIVE',
  NEGATIVE: 'NEGATIVE',
  EDGE_CASE: 'EDGE_CASE'
} as const;

export const Priority = {
  HIGH: 'HIGH',
  MEDIUM: 'MEDIUM',
  LOW: 'LOW'
} as const;

export const ProjectStatus = {
  ACTIVE: 'ACTIVE',
  ARCHIVED: 'ARCHIVED'
} as const;

export const SourceType = {
  CONFLUENCE: 'CONFLUENCE',
  MANUAL: 'MANUAL',
  FILE: 'FILE',
  KNOWLEDGE_PAGE: 'KNOWLEDGE_PAGE'
} as const;

export const DraftStatus = {
  DRAFT: 'DRAFT',
  REVIEWING: 'REVIEWING',
  APPROVED: 'APPROVED',
  NEEDS_CHANGES: 'NEEDS_CHANGES',
  REJECTED: 'REJECTED'
} as const;

export const ReviewDecision = {
  APPROVED: 'APPROVED',
  REJECTED: 'REJECTED',
  NEEDS_CHANGES: 'NEEDS_CHANGES'
} as const;

// Type aliases
export type TestCaseStatusType = typeof TestCaseStatus[keyof typeof TestCaseStatus];
export type TestCaseTypeType = typeof TestCaseType[keyof typeof TestCaseType];
export type PriorityType = typeof Priority[keyof typeof Priority];
export type ProjectStatusType = typeof ProjectStatus[keyof typeof ProjectStatus];
export type SourceTypeType = typeof SourceType[keyof typeof SourceType];
export type DraftStatusType = typeof DraftStatus[keyof typeof DraftStatus];
export type ReviewDecisionType = typeof ReviewDecision[keyof typeof ReviewDecision];

export type TestCaseStatus = TestCaseStatusType;
export type TestCaseType = TestCaseTypeType;
export type Priority = PriorityType;
export type ProjectStatus = ProjectStatusType;
export type SourceType = SourceTypeType;
export type DraftStatus = DraftStatusType;
export type ReviewDecision = ReviewDecisionType;

// Status helpers with strict typing
export const TestCaseStatusLabels: Record<TestCaseStatusType, string> = {
  [TestCaseStatus.DRAFT]: 'Черновик',
  [TestCaseStatus.DETAILING]: 'Детализация',
  [TestCaseStatus.EDITING]: 'В работе',
  [TestCaseStatus.PENDING_APPROVAL]: 'На ревью',
  [TestCaseStatus.APPROVED]: 'Одобрен',
  [TestCaseStatus.ACTIVE]: 'Активен',
  [TestCaseStatus.ARCHIVED]: 'Архивирован'
};

export const TestCaseStatusColors: Record<TestCaseStatusType, string> = {
  [TestCaseStatus.DRAFT]: '#6c757d',
  [TestCaseStatus.DETAILING]: '#17a2b8',
  [TestCaseStatus.EDITING]: '#ffc107',
  [TestCaseStatus.PENDING_APPROVAL]: '#fd7e14',
  [TestCaseStatus.APPROVED]: '#28a745',
  [TestCaseStatus.ACTIVE]: '#20c997',
  [TestCaseStatus.ARCHIVED]: '#6c757d'
};

export const TestTypeLabels: Record<TestCaseTypeType, string> = {
  [TestCaseType.POSITIVE]: 'Позитивный',
  [TestCaseType.NEGATIVE]: 'Негативный',
  [TestCaseType.EDGE_CASE]: 'Граничный'
};

export const PriorityLabels: Record<PriorityType, string> = {
  [Priority.HIGH]: 'Высокий',
  [Priority.MEDIUM]: 'Средний',
  [Priority.LOW]: 'Низкий'
};

// Interfaces
export interface TestCaseProject {
  id: string;
  name: string;
  description?: string;
  confluenceUrl?: string;
  jiraProjectKey?: string;
  status: ProjectStatusType;
  sortOrder?: number;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
  totalTestCases: number;
  activeTestCases: number;
  draftTestCases: number;
}

export interface TestCaseSource {
  id: string;
  projectId: string;
  sourceType: SourceTypeType;
  confluenceUrl?: string;
  confluencePageId?: string;
  knowledgePageId?: string;
  title: string;
  contentPreview?: string;
  contentHash?: string;
  extractedAt: string;
  createdBy: string;
  createdAt: string;
}

export interface DraftItem {
  id: string;
  title: string;
  description?: string;
  priority: PriorityType;
  tags?: string[];
}

export interface ChecklistDraft {
  id: string;
  sourceId: string;
  projectId: string;
  status: DraftStatusType;
  draftItems: DraftItem[];
  generatedByAgent: string;
  humanReviewed: boolean;
  reviewedBy?: string;
  reviewedAt?: string;
  reviewComments?: string;
  createdAt: string;
  updatedAt: string;
}

export interface TestCaseStep {
  /** Порядковый номер шага */
  order?: number;
  /** Описание действия/шага */
  action: string;
  testData?: string;
  expectedResult?: string;
}

export interface TestCase {
  id: string;
  projectId: string;
  sourceId: string;
  checklistDraftId?: string;
  title: string;
  description?: string;
  type: TestCaseTypeType;
  priority: PriorityType;
  status: TestCaseStatusType;
  preconditions?: string;
  steps: TestCaseStep[];
  expectedResult: string;
  testData?: Record<string, unknown>;
  tags?: string[];
  inputTokens?: number;
  outputTokens?: number;
  generationDurationMs?: number;
  progress?: number; // Прогресс детализации/обогащения (0-100)
  createdBy: string;
  createdAt: string;
  updatedBy?: string;
  updatedAt: string;
  approvedBy?: string;
  approvedAt?: string;
}

// Request types
export interface CreateProjectRequest {
  name: string;
  description?: string;
  confluenceUrl?: string;
  jiraProjectKey?: string;
}

export interface ImportFromConfluenceRequest {
  projectId: string;
  confluenceUrl: string;
  confluencePageId?: string;
  title?: string;
}

export interface ImportFromKnowledgeRequest {
  projectId: string;
  knowledgePageId: string;
  title?: string;
  content?: string;
}

export interface CreateTestCaseRequest {
  projectId: string;
  sourceId?: string;
  checklistDraftId?: string;
  title: string;
  description?: string;
  type: TestCaseTypeType;
  priority?: PriorityType;
  status?: TestCaseStatusType;
  preconditions?: string;
  steps: TestCaseStep[];
  expectedResult: string;
  testData?: Record<string, unknown>;
}

export interface UpdateTestCaseRequest {
  title: string;
  description?: string;
  type: TestCaseTypeType;
  priority?: PriorityType;
  status: TestCaseStatusType;
  preconditions?: string;
  steps: TestCaseStep[];
  expectedResult: string;
  testData?: Record<string, unknown>;
}

export interface UpdateDraftRequest {
  draftItems: DraftItem[];
  reviewComments?: string;
}

export interface ReviewRequest {
  decision: ReviewDecisionType;
  comments?: string;
}

export interface GenerateDraftRequest {
  assignedTo?: string;
  testTypes?: TestCaseTypeType[];
  count?: number;
  priority?: 'AUTO' | PriorityType;
  additionalContext?: string;
}

export interface GenerateTestCasesRequest {
  assignedTo?: string;
}

// ==================== Pipeline Types ====================

export const PipelineStatus = {
  RUNNING: 'RUNNING',
  COMPLETED: 'COMPLETED',
  FAILED: 'FAILED',
  CANCELLED: 'CANCELLED'
} as const;

export type PipelineStatusType = typeof PipelineStatus[keyof typeof PipelineStatus];
export type PipelineStatus = PipelineStatusType;

export const PipelineStatusLabels: Record<PipelineStatusType, string> = {
  [PipelineStatus.RUNNING]: 'Выполняется',
  [PipelineStatus.COMPLETED]: 'Завершён',
  [PipelineStatus.FAILED]: 'Ошибка',
  [PipelineStatus.CANCELLED]: 'Отменён'
};

export const PipelineStatusColors: Record<PipelineStatusType, string> = {
  [PipelineStatus.RUNNING]: '#17a2b8',
  [PipelineStatus.COMPLETED]: '#28a745',
  [PipelineStatus.FAILED]: '#dc3545',
  [PipelineStatus.CANCELLED]: '#6c757d'
};

export interface PipelineExecution {
  id: string;
  pipelineName: string;
  status: PipelineStatusType;
  triggeredBy: string;
  inputArguments: Record<string, unknown>;
  outputResult?: Record<string, unknown>;
  stageResults?: PipelineStageResult[];
  errorMessage?: string;
  startedAt: string;
  completedAt?: string;
  durationMs?: number;
}

export interface PipelineStageResult {
  stageName: string;
  status: string;
  startedAt: string;
  completedAt?: string;
  durationMs?: number;
  result?: Record<string, unknown>;
  error?: string;
}

export interface PipelineGenerationRequest {
  sourceId?: string;
  options?: PipelineOptions;
}

export interface PipelineOptions {
  generateDrafts?: boolean;
  autoApprove?: boolean;
  targetCount?: number;
}

export interface EnhancedPipelineRequest {
  sourceId?: string;
  includeReview?: boolean;
  includeSimilarityCheck?: boolean;
  includePriorityAnalysis?: boolean;
}

// ==================== Agent Execution Types ====================

export const AgentStatus = {
  PENDING: 'PENDING',
  RUNNING: 'RUNNING',
  COMPLETED: 'COMPLETED',
  FAILED: 'FAILED'
} as const;

export type AgentStatusType = typeof AgentStatus[keyof typeof AgentStatus];
export type AgentStatus = AgentStatusType;

export interface AgentExecution {
  executionId: string;
  agentName: string;
  status: AgentStatusType;
  summary?: string;
  result?: Record<string, unknown>;
  durationMs: number;
  completedAt?: string;
  /** ID сессии обогащения (для отслеживания прогресса) */
  sessionId?: string;
}

export interface AgentAction {
  id: string;
  name: string;
  displayName: string;
  description: string;
  category: 'ANALYSIS' | 'GENERATION' | 'REVIEW';
  icon: string;
  availableForStatus: TestCaseStatusType[];
}

// ==================== Approval Types ====================

export const ApprovalStatus = {
  PENDING: 'PENDING',
  APPROVED: 'APPROVED',
  REJECTED: 'REJECTED'
} as const;

export type ApprovalStatusType = typeof ApprovalStatus[keyof typeof ApprovalStatus];

export const ApprovalType = {
  GENERATION: 'GENERATION',
  REVIEW: 'REVIEW',
  EDIT: 'EDIT',
  DETAILING: 'DETAILING'
} as const;

export type ApprovalTypeType = typeof ApprovalType[keyof typeof ApprovalType];
export type ApprovalType = ApprovalTypeType;

export interface PendingApproval {
  id: string;
  testCaseId?: string;
  draftId?: string;
  projectId?: string;
  approvalType: ApprovalTypeType;
  status: ApprovalStatusType;
  context?: Record<string, unknown>;
  requestedBy: string;
  requestedAt?: string;
  createdAt: string;
  approvedBy?: string;
  approvedAt?: string;
  rejectedBy?: string;
  rejectedAt?: string;
  reviewedBy?: string;
  reviewedAt?: string;
  comment?: string;
  comments?: string;
  rejectionReason?: string;
}

// ==================== Notification Types ====================

export const NotificationType = {
  SUCCESS: 'SUCCESS',
  ERROR: 'ERROR',
  WARNING: 'WARNING',
  INFO: 'INFO',
  APPROVAL_REQUIRED: 'APPROVAL_REQUIRED',
  APPROVAL_GRANTED: 'APPROVAL_GRANTED',
  APPROVAL_REJECTED: 'APPROVAL_REJECTED',
  PIPELINE_COMPLETED: 'PIPELINE_COMPLETED',
  PIPELINE_FAILED: 'PIPELINE_FAILED',
  SYSTEM: 'SYSTEM'
} as const;

export type NotificationTypeType = typeof NotificationType[keyof typeof NotificationType];
export type NotificationType = NotificationTypeType;

export const NotificationSeverity = {
  INFO: 'INFO',
  WARNING: 'WARNING',
  ERROR: 'ERROR',
  SUCCESS: 'SUCCESS'
} as const;

export type NotificationSeverityType = typeof NotificationSeverity[keyof typeof NotificationSeverity];
export type NotificationSeverity = NotificationSeverityType;

export interface Notification {
  id: string;
  userId: string;
  type: NotificationTypeType;
  title: string;
  message?: string;
  severity: NotificationSeverityType;
  relatedEntityType?: string;
  relatedEntityId?: string;
  isRead: boolean;
  readAt?: string;
  createdAt: string;
  expiresAt?: string;
}

// ==================== Test Run Types ====================

export const RunType = {
  MANUAL: 'MANUAL',
  AUTOMATED: 'AUTOMATED',
  MIXED: 'MIXED'
} as const;

export const RunStatus = {
  PLANNED: 'PLANNED',
  IN_PROGRESS: 'IN_PROGRESS',
  COMPLETED: 'COMPLETED',
  CANCELLED: 'CANCELLED',
  PAUSED: 'PAUSED'
} as const;

export const ResultStatus = {
  PASSED: 'PASSED',
  FAILED: 'FAILED',
  BLOCKED: 'BLOCKED',
  SKIPPED: 'SKIPPED',
  NOT_RUN: 'NOT_RUN'
} as const;

export type RunTypeType = typeof RunType[keyof typeof RunType];
export type RunStatusType = typeof RunStatus[keyof typeof RunStatus];
export type ResultStatusType = typeof ResultStatus[keyof typeof ResultStatus];
export type RunType = RunTypeType;
export type RunStatus = RunStatusType;
export type ResultStatus = ResultStatusType;

export const RunStatusLabels: Record<RunStatusType, string> = {
  [RunStatus.PLANNED]: 'Запланирован',
  [RunStatus.IN_PROGRESS]: 'В выполнении',
  [RunStatus.COMPLETED]: 'Завершён',
  [RunStatus.CANCELLED]: 'Отменён',
  [RunStatus.PAUSED]: 'Приостановлен'
};

// Shadcn-inspired colors for status (transparent backgrounds for black text readability)
export const RunStatusColors: Record<RunStatusType, string> = {
  [RunStatus.PLANNED]: 'hsl(220, 9%, 85%)',      // gray-300 (transparent)
  [RunStatus.IN_PROGRESS]: 'hsl(221, 83%, 90%)', // blue-200 (transparent)
  [RunStatus.COMPLETED]: 'hsl(142, 71%, 88%)',   // green-200 (transparent)
  [RunStatus.CANCELLED]: 'hsl(0, 84%, 88%)',     // red-200 (transparent)
  [RunStatus.PAUSED]: 'hsl(38, 92%, 88%)'        // amber-200 (transparent)
};

export const ResultStatusLabels: Record<ResultStatusType, string> = {
  [ResultStatus.PASSED]: 'Пройден',
  [ResultStatus.FAILED]: 'Провален',
  [ResultStatus.BLOCKED]: 'Заблокирован',
  [ResultStatus.SKIPPED]: 'Пропущен',
  [ResultStatus.NOT_RUN]: 'Не выполнен'
};

export const ResultStatusColors: Record<ResultStatusType, string> = {
  [ResultStatus.PASSED]: '#28a745',
  [ResultStatus.FAILED]: '#dc3545',
  [ResultStatus.BLOCKED]: '#fd7e14',
  [ResultStatus.SKIPPED]: '#6c757d',
  [ResultStatus.NOT_RUN]: '#adb5bd'
};

export interface TestRun {
  id: string;
  projectId: string;
  suiteId?: string;
  name: string;
  description?: string;
  type: RunTypeType;
  status: RunStatusType;
  plannedStartDate?: string;
  plannedEndDate?: string;
  actualStartDate?: string;
  actualEndDate?: string;
  totalCases: number;
  passedCount: number;
  failedCount: number;
  blockedCount: number;
  skippedCount: number;
  notRunCount: number;
  environment?: string;
  browser?: string;
  os?: string;
  version?: string;
  configuration?: Record<string, unknown>;
  jiraSprintId?: string;
  buildNumber?: string;
  branch?: string;
  createdBy: string;
  createdAt: string;
  updatedBy?: string;
  updatedAt?: string;
  completedBy?: string;
  completedAt?: string;
  completionNotes?: string;
}

export interface TestRunResult {
  id: string;
  runId: string;
  testCaseId: string;
  testCaseTitle?: string;
  status: ResultStatusType;
  actualResult?: string;
  comments?: string;
  defects?: string[];
  durationSeconds?: number;
  executedBy?: string;
  executedAt?: string;
}

export interface RunStatistics {
  totalCases: number;
  passedCount: number;
  failedCount: number;
  blockedCount: number;
  skippedCount: number;
  notRunCount: number;
  passRate: number;
  progressRate: number;
  averageDuration?: number;
}

// ==================== Test Suite Types ====================

export const SuiteType = {
  FUNCTIONAL: 'FUNCTIONAL',
  REGRESSION: 'REGRESSION',
  SMOKE: 'SMOKE',
  INTEGRATION: 'INTEGRATION',
  E2E: 'E2E',
  PERFORMANCE: 'PERFORMANCE',
  SECURITY: 'SECURITY',
  ACCEPTANCE: 'ACCEPTANCE',
  EXPLORATORY: 'EXPLORATORY'
} as const;

export const SuiteStatus = {
  DRAFT: 'DRAFT',
  ACTIVE: 'ACTIVE',
  ARCHIVED: 'ARCHIVED'
} as const;

export type SuiteTypeType = typeof SuiteType[keyof typeof SuiteType];
export type SuiteStatusType = typeof SuiteStatus[keyof typeof SuiteStatus];
export type SuiteType = SuiteTypeType;
export type SuiteStatus = SuiteStatusType;

export const SuiteTypeLabels: Record<SuiteTypeType, string> = {
  [SuiteType.FUNCTIONAL]: 'Функциональные',
  [SuiteType.REGRESSION]: 'Регрессия',
  [SuiteType.SMOKE]: 'Дымовые',
  [SuiteType.INTEGRATION]: 'Интеграционные',
  [SuiteType.E2E]: 'E2E',
  [SuiteType.PERFORMANCE]: 'Производительность',
  [SuiteType.SECURITY]: 'Безопасность',
  [SuiteType.ACCEPTANCE]: 'Приёмочные',
  [SuiteType.EXPLORATORY]: 'Исследовательские'
};

export const SuiteStatusLabels: Record<SuiteStatusType, string> = {
  [SuiteStatus.DRAFT]: 'Черновик',
  [SuiteStatus.ACTIVE]: 'Активен',
  [SuiteStatus.ARCHIVED]: 'Архивирован'
};

export interface TestSuite {
  id: string;
  projectId: string;
  parentSuiteId?: string;
  name: string;
  description?: string;
  type: SuiteTypeType;
  status: SuiteStatusType;
  priority: number;
  estimatedDurationMinutes?: number;
  tags?: string[];
  testCaseCount: number;
  lastRunAt?: string;
  lastRunStatus?: string;
  createdBy: string;
  createdAt: string;
  updatedBy?: string;
  updatedAt?: string;
}

export interface TestSuiteItem {
  id: string;
  suiteId: string;
  testCaseId: string;
  testCase?: TestCase;
  orderIndex: number;
  isEnabled: boolean;
  customPriority?: string;
  notes?: string;
  addedBy: string;
  addedAt: string;
}

// ==================== Comment Types ====================

export const CommentType = {
  COMMENT: 'COMMENT',
  QUESTION: 'QUESTION',
  REVIEW: 'REVIEW',
  DEFECT_REPORT: 'DEFECT_REPORT'
} as const;

export type CommentTypeType = typeof CommentType[keyof typeof CommentType];
export type CommentType = CommentTypeType;

export interface TestCaseComment {
  id: string;
  testCaseId: string;
  parentCommentId?: string;
  content: string;
  commentType: CommentTypeType;
  mentions?: string[];
  reactions?: Record<string, string[]>;
  isResolved: boolean;
  resolvedBy?: string;
  resolvedAt?: string;
  createdBy: string;
  createdAt: string;
  updatedAt?: string;
}

// ==================== Template Types ====================

export const TemplateCategory = {
  SMOKE: 'SMOKE',
  REGRESSION: 'REGRESSION',
  FUNCTIONAL: 'FUNCTIONAL',
  API: 'API',
  UI: 'UI',
  INTEGRATION: 'INTEGRATION',
  PERFORMANCE: 'PERFORMANCE',
  SECURITY: 'SECURITY'
} as const;

export type TemplateCategoryType = typeof TemplateCategory[keyof typeof TemplateCategory];
export type TemplateCategory = TemplateCategoryType;

export const TemplateCategoryLabels: Record<TemplateCategoryType, string> = {
  [TemplateCategory.SMOKE]: 'Дымовые тесты',
  [TemplateCategory.REGRESSION]: 'Регрессия',
  [TemplateCategory.FUNCTIONAL]: 'Функциональные',
  [TemplateCategory.API]: 'API тесты',
  [TemplateCategory.UI]: 'UI тесты',
  [TemplateCategory.INTEGRATION]: 'Интеграционные',
  [TemplateCategory.PERFORMANCE]: 'Производительность',
  [TemplateCategory.SECURITY]: 'Безопасность'
};

export interface TestCaseTemplate {
  id: string;
  name: string;
  description?: string;
  category: TemplateCategoryType;
  testType: TestCaseTypeType;
  isDefault: boolean;
  isActive: boolean;
  templateContent: {
    title?: string;
    description?: string;
    preconditions?: string;
    steps?: TestCaseStep[];
    expectedResult?: string;
    tags?: string[];
  };
  usageCount: number;
  createdBy: string;
  createdAt: string;
  updatedAt?: string;
}

// ==================== Version Types ====================

export interface TestCaseVersion {
  id: string;
  testCaseId: string;
  versionNumber: number;
  title: string;
  description?: string;
  type: TestCaseTypeType;
  priority: PriorityType;
  status: TestCaseStatusType;
  preconditions?: string;
  steps: TestCaseStep[];
  expectedResult: string;
  testData?: Record<string, unknown>;
  tags?: string[];
  changeReason?: string;
  changedBy: string;
  changedAt: string;
}

export interface VersionDiff {
  version1: number;
  version2: number;
  diff: VersionFieldChange[];
}

export interface VersionFieldChange {
  field: string;
  oldValue: unknown;
  newValue: unknown;
}

// ==================== Analytics Types ====================

export interface ProjectAnalytics {
  projectId: string;
  totalTestCases: number;
  activeTestCases: number;
  draftTestCases: number;
  archivedTestCases: number;
  totalRuns: number;
  activeRuns: number;
  totalSuites: number;
  totalDefects: number;
  activeDefects: number;
  averagePassRate: number;
  lastRunAt?: string;
}

export interface DashboardOverviewData {
  summary: {
    totalTestCases: number;
    activeRuns: number;
    pendingApprovals: number;
  };
  recentRuns: TestRun[];
  passRateTrend: Array<{ date: string; rate: number }>;
}

export interface QualityMetrics {
  coveragePercentage: number;
  automationPercentage: number;
  averageExecutionTime: number;
  flakyTestsCount: number;
  staleTestsCount: number;
  defectDensity: number;
}

export interface CoverageReport {
  totalRequirements: number;
  coveredRequirements: number;
  uncoveredRequirements: number;
  coveragePercentage: number;
  byModule: Array<{
    module: string;
    total: number;
    covered: number;
    percentage: number;
  }>;
}

export interface TestCaseStatistics {
  testCaseId: string;
  totalExecutions: number;
  passCount: number;
  failCount: number;
  passRate: number;
  averageDuration?: number;
  lastExecution?: string;
  lastResult?: ResultStatusType;
  linkedDefectsCount: number;
}

export interface TrendAnalysis {
  data: Array<{
    date: string;
    value: number;
  }>;
  trend: 'IMPROVING' | 'DECLINING' | 'STABLE';
  averageValue: number;
}

// ==================== SSE Event Types ====================

export const PipelineEventType = {
  STARTED: 'STARTED',
  STAGE_STARTED: 'STAGE_STARTED',
  STAGE_COMPLETED: 'STAGE_COMPLETED',
  PROGRESS_UPDATE: 'PROGRESS_UPDATE',
  WAITING_APPROVAL: 'WAITING_APPROVAL',
  COMPLETED: 'COMPLETED',
  FAILED: 'FAILED',
  CANCELLED: 'CANCELLED'
} as const;

export type PipelineEventTypeType = typeof PipelineEventType[keyof typeof PipelineEventType];
export type PipelineEventType = PipelineEventTypeType;

export interface PipelineExecutionEvent {
  executionId: string;
  pipelineName: string;
  type: PipelineEventTypeType;
  stage: number;
  totalStages: number;
  stageName: string;
  progress: number;
  data: Record<string, unknown>;
  timestamp: string;
}

// ==================== Extended Types ====================

export const AutomationStatus = {
  NOT_AUTOMATED: 'NOT_AUTOMATED',
  IN_PROGRESS: 'IN_PROGRESS',
  AUTOMATED: 'AUTOMATED',
  CANNOT_AUTOMATE: 'CANNOT_AUTOMATE'
} as const;

export const Complexity = {
  LOW: 'LOW',
  MEDIUM: 'MEDIUM',
  HIGH: 'HIGH'
} as const;

export type AutomationStatusType = typeof AutomationStatus[keyof typeof AutomationStatus];
export type ComplexityType = typeof Complexity[keyof typeof Complexity];
export type AutomationStatus = AutomationStatusType;
export type Complexity = ComplexityType;

export const AutomationStatusLabels: Record<AutomationStatusType, string> = {
  [AutomationStatus.NOT_AUTOMATED]: 'Не автоматизирован',
  [AutomationStatus.IN_PROGRESS]: 'В процессе',
  [AutomationStatus.AUTOMATED]: 'Автоматизирован',
  [AutomationStatus.CANNOT_AUTOMATE]: 'Нельзя автоматизировать'
};

export const ComplexityLabels: Record<ComplexityType, string> = {
  [Complexity.LOW]: 'Низкая',
  [Complexity.MEDIUM]: 'Средняя',
  [Complexity.HIGH]: 'Высокая'
};

// ==================== Favorite Types ====================

export interface TestCaseFavorite {
  id: string;
  testCaseId: string;
  testCaseTitle: string;
  userId: string;
  createdAt: string;
}

// ==================== Saved Filter Types ====================

export interface SavedFilter {
  id: string;
  projectId?: string;
  userId: string;
  name: string;
  description?: string;
  filterConfig: Record<string, unknown>;
  isPublic: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface CreateSavedFilterRequest {
  projectId?: string;
  name: string;
  description?: string;
  filterConfig: Record<string, unknown>;
  isPublic?: boolean;
}

// ==================== Label Types ====================

export interface TestCaseLabel {
  id: string;
  projectId: string;
  name: string;
  color: string;
  icon?: string;
  description?: string;
  priority: number;
  createdBy: string;
  createdAt: string;
}

export interface CreateLabelRequest {
  name: string;
  color?: string;
  icon?: string;
  description?: string;
  priority?: number;
}

// ==================== Bulk Operation Types ====================

export const BulkOperationType = {
  STATUS_CHANGE: 'STATUS_CHANGE',
  PRIORITY_CHANGE: 'PRIORITY_CHANGE',
  TYPE_CHANGE: 'TYPE_CHANGE',
  TAG_ADD: 'TAG_ADD',
  TAG_REMOVE: 'TAG_REMOVE',
  LABEL_ADD: 'LABEL_ADD',
  LABEL_REMOVE: 'LABEL_REMOVE',
  OWNER_CHANGE: 'OWNER_CHANGE',
  REVIEWER_CHANGE: 'REVIEWER_CHANGE',
  MOVE_TO_PROJECT: 'MOVE_TO_PROJECT',
  AUTOMATION_STATUS_CHANGE: 'AUTOMATION_STATUS_CHANGE',
  COMPLEXITY_CHANGE: 'COMPLEXITY_CHANGE',
  DELETE: 'DELETE',
  ARCHIVE: 'ARCHIVE',
  RESTORE: 'RESTORE',
  CLONE: 'CLONE'
} as const;

export type BulkOperationTypeType = typeof BulkOperationType[keyof typeof BulkOperationType];
export type BulkOperationType = BulkOperationTypeType;

export const BulkOperationTypeLabels: Record<BulkOperationTypeType, string> = {
  [BulkOperationType.STATUS_CHANGE]: 'Изменить статус',
  [BulkOperationType.PRIORITY_CHANGE]: 'Изменить приоритет',
  [BulkOperationType.TYPE_CHANGE]: 'Изменить тип',
  [BulkOperationType.TAG_ADD]: 'Добавить теги',
  [BulkOperationType.TAG_REMOVE]: 'Удалить теги',
  [BulkOperationType.LABEL_ADD]: 'Добавить лейблы',
  [BulkOperationType.LABEL_REMOVE]: 'Удалить лейблы',
  [BulkOperationType.OWNER_CHANGE]: 'Изменить владельца',
  [BulkOperationType.REVIEWER_CHANGE]: 'Изменить ревьюера',
  [BulkOperationType.MOVE_TO_PROJECT]: 'Переместить в проект',
  [BulkOperationType.AUTOMATION_STATUS_CHANGE]: 'Изменить статус автоматизации',
  [BulkOperationType.COMPLEXITY_CHANGE]: 'Изменить сложность',
  [BulkOperationType.DELETE]: 'Удалить',
  [BulkOperationType.ARCHIVE]: 'Архивировать',
  [BulkOperationType.RESTORE]: 'Восстановить',
  [BulkOperationType.CLONE]: 'Клонировать'
};

export const BulkOperationStatus = {
  PENDING: 'PENDING',
  PROCESSING: 'PROCESSING',
  COMPLETED: 'COMPLETED',
  FAILED: 'FAILED',
  CANCELLED: 'CANCELLED'
} as const;

export type BulkOperationStatusType = typeof BulkOperationStatus[keyof typeof BulkOperationStatus];
export type BulkOperationStatus = BulkOperationStatusType;

export interface BulkOperation {
  id: string;
  projectId: string;
  userId: string;
  operationType: BulkOperationTypeType;
  totalCount: number;
  processedCount: number;
  successCount: number;
  errorCount: number;
  status: BulkOperationStatusType;
  errors: Array<{ testCaseId: string; error: string }>;
  createdAt: string;
  completedAt?: string;
}

export interface BulkOperationRequest {
  operationType: BulkOperationTypeType;
  targetIds: string[];
  operationConfig: Record<string, unknown>;
}

// ==================== Analytics Types ====================

export interface ProjectAnalytics {
  projectId: string;
  projectName: string;
  totalTestCases: number;
  activeTestCases: number;
  draftTestCases: number;
  archivedTestCases: number;
  automatedTestCases: number;
  totalRuns: number;
  activeRuns: number;
  totalSuites: number;
  totalDefects: number;
  openDefects: number;
  avgPassRate: number;
  avgExecutionTimeSeconds?: number;
  coveragePercentage: number;
  flakyTestsCount: number;
  staleTestsCount: number;
  lastRunAt?: string;
  statusDistribution: Array<{ status: string; count: number }>;
  priorityDistribution: Array<{ priority: string; count: number }>;
  typeDistribution: Array<{ type: string; count: number }>;
}

export interface DashboardData {
  summary: SummaryStats;
  recentActivities: RecentActivity[];
  passRateTrend: TrendPoint[];
  flakyTestCases: FlakyTestCase[];
  staleTestCases: StaleTestCase[];
}

export interface SummaryStats {
  totalTestCases: number;
  activeRuns: number;
  pendingApprovals: number;
  avgPassRate: number;
  automatedCount: number;
  automationPercentage: number;
}

export interface RecentActivity {
  type: string;
  entityId: string;
  entityTitle: string;
  action: string;
  user: string;
  timestamp: string;
}

export interface TrendPoint {
  date: string;
  value: number;
}

export interface FlakyTestCase {
  id: string;
  title: string;
  flakyScore: number;
  totalExecutions: number;
  passRate?: number;
}

export interface StaleTestCase {
  id: string;
  title: string;
  lastExecutedAt?: string;
  daysSinceExecution: number;
}


// ==================== Test Plan Types ====================

export const PlanType = {
  FUNCTIONAL: 'FUNCTIONAL',
  REGRESSION: 'REGRESSION',
  SMOKE: 'SMOKE',
  INTEGRATION: 'INTEGRATION',
  E2E: 'E2E',
  PERFORMANCE: 'PERFORMANCE',
  SECURITY: 'SECURITY',
  ACCEPTANCE: 'ACCEPTANCE',
  EXPLORATORY: 'EXPLORATORY'
} as const;

export const PlanStatus = {
  DRAFT: 'DRAFT',
  ACTIVE: 'ACTIVE',
  IN_PROGRESS: 'IN_PROGRESS',
  COMPLETED: 'COMPLETED',
  ARCHIVED: 'ARCHIVED'
} as const;

export type PlanTypeType = typeof PlanType[keyof typeof PlanType];
export type PlanStatusType = typeof PlanStatus[keyof typeof PlanStatus];
export type PlanType = PlanTypeType;
export type PlanStatus = PlanStatusType;

export const PlanTypeLabels: Record<PlanTypeType, string> = {
  [PlanType.FUNCTIONAL]: 'Функциональные',
  [PlanType.REGRESSION]: 'Регрессия',
  [PlanType.SMOKE]: 'Дымовые',
  [PlanType.INTEGRATION]: 'Интеграционные',
  [PlanType.E2E]: 'E2E',
  [PlanType.PERFORMANCE]: 'Производительность',
  [PlanType.SECURITY]: 'Безопасность',
  [PlanType.ACCEPTANCE]: 'Приёмочные',
  [PlanType.EXPLORATORY]: 'Исследовательские'
};

export const PlanStatusLabels: Record<PlanStatusType, string> = {
  [PlanStatus.DRAFT]: 'Черновик',
  [PlanStatus.ACTIVE]: 'Активен',
  [PlanStatus.IN_PROGRESS]: 'В выполнении',
  [PlanStatus.COMPLETED]: 'Завершён',
  [PlanStatus.ARCHIVED]: 'Архивирован'
};

// Shadcn-inspired colors for status (transparent backgrounds for black text readability)
export const PlanStatusColors: Record<PlanStatusType, string> = {
  [PlanStatus.DRAFT]: 'hsl(220, 9%, 85%)',      // gray-300 (transparent)
  [PlanStatus.ACTIVE]: 'hsl(221, 83%, 90%)',    // blue-200 (transparent)
  [PlanStatus.IN_PROGRESS]: 'hsl(38, 92%, 88%)', // amber-200 (transparent)
  [PlanStatus.COMPLETED]: 'hsl(142, 71%, 88%)', // green-200 (transparent)
  [PlanStatus.ARCHIVED]: 'hsl(220, 9%, 80%)'    // gray-300 (transparent)
};

export interface TestPlan {
  id: string;
  projectId: string;
  parentPlanId?: string;
  name: string;
  description?: string;
  type: PlanTypeType;
  status: PlanStatusType;
  priority?: number;
  estimatedDurationMinutes?: number;
  tags?: string[];
  testCaseCount: number;
  lastRunAt?: string;
  lastRunStatus?: string;
  createdBy: string;
  createdAt: string;
  updatedBy?: string;
  updatedAt?: string;
}

export interface TestPlanItem {
  id: string;
  planId: string;
  testCaseId: string;
  testCase?: TestCase;
  orderIndex: number;
  isEnabled: boolean;
  customPriority?: PriorityType;
  notes?: string;
  addedBy: string;
  addedAt: string;
}

// ==================== Clone Types ====================

export interface CloneRequest {
  sourceTestCaseId: string;
  newTitle?: string;
  copyTags?: boolean;
  copyLabels?: boolean;
  copyAttachments?: boolean;
}

export interface CloneResponse {
  originalId: string;
  clonedId: string;
  clonedTitle: string;
}

// ==================== Quick Edit Types ====================

export interface QuickEditRequest {
  testCaseId: string;
  field: string;
  value?: unknown;
  newValue: unknown;
}

export interface QuickEditResponse {
  testCaseId: string;
  field: string;
  oldValue: unknown;
  newValue: unknown;
  updatedAt: string;
}

// ==================== Extended Test Case ====================

export interface ExtendedTestCase extends TestCase {
  projectName: string;
  labels: TestCaseLabel[];
  automationStatus?: AutomationStatusType;
  automationNotes?: string;
  estimatedDurationMinutes?: number;
  complexity?: ComplexityType;
  owner?: string;
  reviewer?: string;
  lastExecutedAt?: string;
  lastExecutionStatus?: string;
  executionCount: number;
  isFavorite: boolean;
  metrics?: ExecutionMetrics;
  customFields?: Record<string, unknown>;
}

export interface ExecutionMetrics {
  totalExecutions: number;
  passedCount: number;
  failedCount: number;
  passRate?: number;
  avgDurationSeconds?: number;
  flakyScore?: number;
  stabilityTrend?: string;
}

// ==================== Agent-TestCase Collaboration Types ====================

export const AgentRole = {
  OWNER: 'OWNER',
  CONTRIBUTOR: 'CONTRIBUTOR',
  REVIEWER: 'REVIEWER',
  OBSERVER: 'OBSERVER',
  DELEGATE: 'DELEGATE'
} as const;

export type AgentRoleType = typeof AgentRole[keyof typeof AgentRole];
export type AgentRole = AgentRoleType;

export const AgentRoleLabels: Record<AgentRoleType, string> = {
  [AgentRole.OWNER]: 'Владелец',
  [AgentRole.CONTRIBUTOR]: 'Участник',
  [AgentRole.REVIEWER]: 'Ревьюер',
  [AgentRole.OBSERVER]: 'Наблюдатель',
  [AgentRole.DELEGATE]: 'Делегат'
};

// Agent-TestCase Mapping
export interface AgentTestCaseMapping {
  id: string;
  agentName: string;
  testCaseId: string;
  projectId?: string;
  role: AgentRoleType;
  assignedAt: string;
  assignedBy?: string;
  isActive: boolean;
  autoAssigned: boolean;
  assignmentCriteria?: Record<string, unknown>;
  createdAt: string;
  updatedAt: string;
}

// Agent Delegation
export const DelegationStatus = {
  PENDING: 'PENDING',
  ACCEPTED: 'ACCEPTED',
  REJECTED: 'REJECTED',
  COMPLETED: 'COMPLETED',
  CANCELLED: 'CANCELLED'
} as const;

export type DelegationStatusType = typeof DelegationStatus[keyof typeof DelegationStatus];

export const DelegationStatusLabels: Record<DelegationStatusType, string> = {
  [DelegationStatus.PENDING]: 'Ожидает',
  [DelegationStatus.ACCEPTED]: 'Принято',
  [DelegationStatus.REJECTED]: 'Отклонено',
  [DelegationStatus.COMPLETED]: 'Завершено',
  [DelegationStatus.CANCELLED]: 'Отменено'
};

export interface AgentDelegation {
  id: string;
  delegatorAgent: string;
  delegateAgent: string;
  testCaseId?: string;
  projectId?: string;
  taskType: string;
  taskDescription?: string;
  status: DelegationStatusType;
  priority: number;
  dueAt?: string;
  context?: Record<string, unknown>;
  result?: Record<string, unknown>;
  delegationReason?: string;
  rejectionReason?: string;
  completedAt?: string;
  createdAt: string;
  updatedAt: string;
}

// Collaboration Timeline
export const CollaborationEventType = {
  CREATED: 'CREATED',
  UPDATED: 'UPDATED',
  REVIEWED: 'REVIEWED',
  APPROVED: 'APPROVED',
  REJECTED: 'REJECTED',
  COMMENTED: 'COMMENTED',
  DELEGATED: 'DELEGATED',
  COMPLETED: 'COMPLETED',
  BLOCKED: 'BLOCKED',
  UNBLOCKED: 'UNBLOCKED',
  MENTIONED: 'MENTIONED',
  STATUS_CHANGED: 'STATUS_CHANGED'
} as const;

export type CollaborationEventTypeType = typeof CollaborationEventType[keyof typeof CollaborationEventType];

export const CollaborationEventTypeLabels: Record<CollaborationEventTypeType, string> = {
  [CollaborationEventType.CREATED]: 'Создан',
  [CollaborationEventType.UPDATED]: 'Обновлён',
  [CollaborationEventType.REVIEWED]: 'Проверен',
  [CollaborationEventType.APPROVED]: 'Одобрен',
  [CollaborationEventType.REJECTED]: 'Отклонён',
  [CollaborationEventType.COMMENTED]: 'Прокомментирован',
  [CollaborationEventType.DELEGATED]: 'Делегирован',
  [CollaborationEventType.COMPLETED]: 'Завершён',
  [CollaborationEventType.BLOCKED]: 'Заблокирован',
  [CollaborationEventType.UNBLOCKED]: 'Разблокирован',
  [CollaborationEventType.MENTIONED]: 'Упомянут',
  [CollaborationEventType.STATUS_CHANGED]: 'Статус изменён'
};

export interface CollaborationTimelineEvent {
  id: string;
  testCaseId: string;
  projectId?: string;
  agentName: string;
  eventType: CollaborationEventTypeType;
  eventData?: Record<string, unknown>;
  previousValue?: Record<string, unknown>;
  newValue?: Record<string, unknown>;
  description?: string;
  relatedAgent?: string;
  isAiGenerated: boolean;
  createdAt: string;
}

// Agent Approval Workflow
export const WorkflowType = {
  GENERATION: 'GENERATION',
  REVIEW: 'REVIEW',
  EDITION: 'EDITION',
  DETAILING: 'DETAILING',
  APPROVAL: 'APPROVAL'
} as const;

export type WorkflowTypeType = typeof WorkflowType[keyof typeof WorkflowType];

export const ApprovalType2 = {
  AUTO: 'AUTO',
  MANUAL: 'MANUAL',
  DELEGATED: 'DELEGATED'
} as const;

export type ApprovalType2Type = typeof ApprovalType2[keyof typeof ApprovalType2];

export const WorkflowStatus = {
  PENDING: 'PENDING',
  IN_REVIEW: 'IN_REVIEW',
  APPROVED: 'APPROVED',
  REJECTED: 'REJECTED',
  CANCELLED: 'CANCELLED'
} as const;

export type WorkflowStatusType = typeof WorkflowStatus[keyof typeof WorkflowStatus];

export const WorkflowTypeLabels: Record<WorkflowTypeType, string> = {
  [WorkflowType.GENERATION]: 'Генерация',
  [WorkflowType.REVIEW]: 'Ревью',
  [WorkflowType.EDITION]: 'Редактирование',
  [WorkflowType.DETAILING]: 'Детализация',
  [WorkflowType.APPROVAL]: 'Утверждение'
};

export const WorkflowStatusLabels: Record<WorkflowStatusType, string> = {
  [WorkflowStatus.PENDING]: 'Ожидает',
  [WorkflowStatus.IN_REVIEW]: 'На проверке',
  [WorkflowStatus.APPROVED]: 'Одобрено',
  [WorkflowStatus.REJECTED]: 'Отклонено',
  [WorkflowStatus.CANCELLED]: 'Отменено'
};

export interface AgentApprovalWorkflow {
  id: string;
  testCaseId?: string;
  draftId?: string;
  projectId?: string;
  workflowType: WorkflowTypeType;
  requestingAgent: string;
  approvingAgent?: string;
  approvalType: ApprovalType2Type;
  status: WorkflowStatusType;
  priority: number;
  context?: Record<string, unknown>;
  approvalNotes?: string;
  rejectionReason?: string;
  dueAt?: string;
  approvedAt?: string;
  rejectedAt?: string;
  createdAt: string;
  updatedAt: string;
}

// Agent Performance Metrics
export interface AgentPerformanceMetrics {
  id: string;
  agentName: string;
  projectId?: string;
  testCaseId?: string;
  totalTasks: number;
  completedTasks: number;
  failedTasks: number;
  avgCompletionTimeSeconds?: number;
  qualityScore?: number;
  collaborationScore?: number;
  lastTaskAt?: string;
  calculatedAt: string;
}

// Test Case Pairs
export const PairType = {
  REGRESSION: 'REGRESSION',
  DEPENDENCY: 'DEPENDENCY',
  SIMILAR: 'SIMILAR',
  COMPLEMENTARY: 'COMPLEMENTARY'
} as const;

export type PairTypeType = typeof PairType[keyof typeof PairType];

export const PairTypeLabels: Record<PairTypeType, string> = {
  [PairType.REGRESSION]: 'Регрессия',
  [PairType.DEPENDENCY]: 'Зависимость',
  [PairType.SIMILAR]: 'Похожие',
  [PairType.COMPLEMENTARY]: 'Дополнительные'
};

export interface TestCasePair {
  id: string;
  primaryTestCaseId: string;
  pairedTestCaseId: string;
  projectId?: string;
  pairType: PairTypeType;
  similarityScore?: number;
  reason?: string;
  isActive: boolean;
  createdByAgent?: string;
  createdAt: string;
}

// Test Case Recommendations
export const RecommendationType = {
  SIMILAR: 'SIMILAR',
  RELATED: 'RELATED',
  BLOCKING: 'BLOCKING',
  DEPENDENT: 'DEPENDENT',
  ALTERNATIVE: 'ALTERNATIVE'
} as const;

export type RecommendationTypeType = typeof RecommendationType[keyof typeof RecommendationType];

export const RecommendationTypeLabels: Record<RecommendationTypeType, string> = {
  [RecommendationType.SIMILAR]: 'Похожие',
  [RecommendationType.RELATED]: 'Связанные',
  [RecommendationType.BLOCKING]: 'Блокирующие',
  [RecommendationType.DEPENDENT]: 'Зависимые',
  [RecommendationType.ALTERNATIVE]: 'Альтернативные'
};

export interface TestCaseRecommendation {
  id: string;
  sourceTestCaseId: string;
  recommendedTestCaseId: string;
  projectId?: string;
  recommendationType: RecommendationTypeType;
  confidenceScore?: number;
  reason?: string;
  generatedByAgent?: string;
  isRelevant?: boolean;
  feedbackNote?: string;
  createdAt: string;
}

// Test Case Observers
export const ObserverType = {
  AGENT: 'AGENT',
  USER: 'USER',
  SYSTEM: 'SYSTEM'
} as const;

export type ObserverTypeType = typeof ObserverType[keyof typeof ObserverType];

export interface TestCaseObserver {
  id: string;
  testCaseId: string;
  projectId?: string;
  observerType: ObserverTypeType;
  observerIdentifier: string;
  watchEvents: string[];
  notificationChannel?: string;
  isActive: boolean;
  lastNotifiedAt?: string;
  createdAt: string;
}

// Agent Notifications
export const AgentNotificationType = {
  TASK_ASSIGNED: 'TASK_ASSIGNED',
  TASK_COMPLETED: 'TASK_COMPLETED',
  APPROVAL_REQUIRED: 'APPROVAL_REQUIRED',
  BLOCKED: 'BLOCKED',
  MENTIONED: 'MENTIONED',
  DELEGATED: 'DELEGATED',
  STATUS_CHANGED: 'STATUS_CHANGED'
} as const;

export type AgentNotificationTypeType = typeof AgentNotificationType[keyof typeof AgentNotificationType];

export const AgentNotificationPriority = {
  LOW: 'LOW',
  NORMAL: 'NORMAL',
  HIGH: 'HIGH',
  URGENT: 'URGENT'
} as const;

export type AgentNotificationPriorityType = typeof AgentNotificationPriority[keyof typeof AgentNotificationPriority];

export const AgentNotificationStatus = {
  PENDING: 'PENDING',
  SENT: 'SENT',
  READ: 'READ',
  ACKNOWLEDGED: 'ACKNOWLEDGED',
  DISMISSED: 'DISMISSED'
} as const;

export type AgentNotificationStatusType = typeof AgentNotificationStatus[keyof typeof AgentNotificationStatus];

export const AgentNotificationTypeLabels: Record<AgentNotificationTypeType, string> = {
  [AgentNotificationType.TASK_ASSIGNED]: 'Назначена задача',
  [AgentNotificationType.TASK_COMPLETED]: 'Задача завершена',
  [AgentNotificationType.APPROVAL_REQUIRED]: 'Требуется утверждение',
  [AgentNotificationType.BLOCKED]: 'Заблокировано',
  [AgentNotificationType.MENTIONED]: 'Упомянуто',
  [AgentNotificationType.DELEGATED]: 'Делегировано',
  [AgentNotificationType.STATUS_CHANGED]: 'Статус изменён'
};

export const NotificationTypeLabels: Record<NotificationTypeType, string> = {
  [NotificationType.SUCCESS]: 'Успех',
  [NotificationType.ERROR]: 'Ошибка',
  [NotificationType.WARNING]: 'Предупреждение',
  [NotificationType.INFO]: 'Информация',
  [NotificationType.APPROVAL_REQUIRED]: 'Требуется утверждение',
  [NotificationType.APPROVAL_GRANTED]: 'Утверждено',
  [NotificationType.APPROVAL_REJECTED]: 'Отклонено',
  [NotificationType.PIPELINE_COMPLETED]: 'Pipeline завершён',
  [NotificationType.PIPELINE_FAILED]: 'Pipeline провален',
  [NotificationType.SYSTEM]: 'Система'
};

export const NotificationStatusLabels: Record<AgentNotificationStatusType, string> = {
  [AgentNotificationStatus.PENDING]: 'Ожидает',
  [AgentNotificationStatus.SENT]: 'Отправлено',
  [AgentNotificationStatus.READ]: 'Прочитано',
  [AgentNotificationStatus.ACKNOWLEDGED]: 'Подтверждено',
  [AgentNotificationStatus.DISMISSED]: 'Отклонено'
};

export interface AgentNotification {
  id: string;
  agentName: string;
  testCaseId?: string;
  projectId?: string;
  notificationType: AgentNotificationTypeType;
  title: string;
  message?: string;
  priority: AgentNotificationPriorityType;
  status: AgentNotificationStatusType;
  context?: Record<string, unknown>;
  actionUrl?: string;
  sentAt?: string;
  readAt?: string;
  acknowledgedAt?: string;
  createdAt: string;
}

// Agent Coverage Matrix
export interface AgentCoverageMatrix {
  agentName: string;
  projectId: string;
  projectName: string;
  assignedCount: number;
  activeCount: number;
  automatedCount: number;
  approvedCount: number;
}

// Request/Response Types
export interface CreateAgentMappingRequest {
  agentName: string;
  testCaseId: string;
  projectId?: string;
  role?: AgentRoleType;
  isActive?: boolean;
  autoAssigned?: boolean;
  assignmentCriteria?: Record<string, unknown>;
}

export interface CreateDelegationRequest {
  delegateAgent: string;
  testCaseId?: string;
  projectId?: string;
  taskType: string;
  taskDescription?: string;
  priority?: number;
  dueAt?: string;
  context?: Record<string, unknown>;
  delegationReason?: string;
}

export interface CreateApprovalWorkflowRequest {
  testCaseId?: string;
  draftId?: string;
  projectId?: string;
  workflowType: WorkflowTypeType;
  approvingAgent?: string;
  approvalType?: ApprovalType2Type;
  priority?: number;
  context?: Record<string, unknown>;
}

export interface ApproveWorkflowRequest {
  decision: 'APPROVED' | 'REJECTED';
  notes?: string;
  rejectionReason?: string;
}

export interface CreateRecommendationRequest {
  recommendedTestCaseId: string;
  projectId?: string;
  recommendationType: RecommendationTypeType;
  confidenceScore?: number;
  reason?: string;
}

export interface CreateObserverRequest {
  testCaseId: string;
  projectId?: string;
  observerType: ObserverTypeType;
  observerIdentifier: string;
  watchEvents?: string[];
  notificationChannel?: string;
}

export interface UpdateRecommendationFeedbackRequest {
  isRelevant: boolean;
  feedbackNote?: string;
}

// Collaboration Dashboard
export interface CollaborationDashboard {
  activeMappings: number;
  pendingDelegations: number;
  pendingApprovals: number;
  recentEvents: CollaborationTimelineEvent[];
  agentNotifications: AgentNotification[];
  topContributors: Array<{
    agentName: string;
    taskCount: number;
    successRate: number;
  }>;
}

// ==================== Integration Types ====================

export const IntegrationType = {
  JIRA: 'JIRA',
  CONFLUENCE: 'CONFLUENCE',
  CICD: 'CICD'
} as const;

export type IntegrationTypeType = typeof IntegrationType[keyof typeof IntegrationType];

export const IntegrationTypeLabels: Record<IntegrationTypeType, string> = {
  [IntegrationType.JIRA]: 'Jira',
  [IntegrationType.CONFLUENCE]: 'Confluence',
  [IntegrationType.CICD]: 'CI/CD'
};

export interface AgentIntegrationConfig {
  id: string;
  projectId?: string;
  integrationType: IntegrationTypeType;
  configName: string;
  baseUrl: string;
  apiKeyEncrypted?: string;
  username?: string;
  authTokenEncrypted?: string;
  settings?: Record<string, unknown>;
  isActive: boolean;
  webhookUrl?: string;
  createdAt: string;
  updatedAt: string;
}

export interface TestCaseJiraLink {
  id: string;
  testCaseId: string;
  projectId?: string;
  jiraIssueKey: string;
  jiraIssueType?: string;
  jiraStatus?: string;
  jiraPriority?: string;
  jiraUrl?: string;
  linkType: 'BLOCKED_BY' | 'VALIDATES' | 'COVERS' | 'DUPLICATES';
  syncStatus: 'SYNCED' | 'PENDING' | 'ERROR';
  lastSyncAt?: string;
  syncError?: string;
  createdAt: string;
  updatedAt: string;
}

export const CicdProvider = {
  GITHUB_ACTIONS: 'GITHUB_ACTIONS',
  GITLAB_CI: 'GITLAB_CI',
  JENKINS: 'JENKINS',
  TEAMCITY: 'TEAMCITY'
} as const;

export type CicdProviderType = typeof CicdProvider[keyof typeof CicdProvider];

export const CicdProviderLabels: Record<CicdProviderType, string> = {
  [CicdProvider.GITHUB_ACTIONS]: 'GitHub Actions',
  [CicdProvider.GITLAB_CI]: 'GitLab CI',
  [CicdProvider.JENKINS]: 'Jenkins',
  [CicdProvider.TEAMCITY]: 'TeamCity'
};

export interface TestExecutionLog {
  id: string;
  testCaseId: string;
  projectId?: string;
  executionId: string;
  cicdProvider?: CicdProviderType;
  pipelineName?: string;
  runUrl?: string;
  startedAt: string;
  finishedAt?: string;
  durationMs?: number;
  status: 'RUNNING' | 'PASSED' | 'FAILED' | 'SKIPPED' | 'ERROR';
  exitCode?: number;
  totalTests?: number;
  passedTests?: number;
  failedTests?: number;
  skippedTests?: number;
  errorMessage?: string;
  stackTrace?: string;
  triggeredByAgent?: string;
  createdAt: string;
}

export const ExecutionStatusLabels: Record<string, string> = {
  RUNNING: 'Выполняется',
  PASSED: 'Пройден',
  FAILED: 'Провален',
  SKIPPED: 'Пропущен',
  ERROR: 'Ошибка'
};

export interface AgentEditLock {
  id: string;
  testCaseId: string;
  agentName: string;
  lockType: 'EDIT' | 'VIEW';
  lockToken: string;
  expiresAt: string;
  lockedFields?: string[];
  lockReason?: string;
  createdAt: string;
}

// Create Integration Request
export interface CreateIntegrationConfigRequest {
  projectId?: string;
  integrationType: IntegrationTypeType;
  configName: string;
  baseUrl: string;
  apiKeyEncrypted?: string;
  username?: string;
  authTokenEncrypted?: string;
  settings?: Record<string, unknown>;
  webhookUrl?: string;
}

// Create Jira Link Request
export interface CreateJiraLinkRequest {
  testCaseId: string;
  projectId?: string;
  jiraIssueKey: string;
  jiraIssueType?: string;
  jiraStatus?: string;
  jiraPriority?: string;
  jiraUrl?: string;
  linkType: 'BLOCKED_BY' | 'VALIDATES' | 'COVERS' | 'DUPLICATES';
}

// Create Execution Log Request
export interface CreateExecutionLogRequest {
  testCaseId: string;
  projectId?: string;
  executionId: string;
  cicdProvider?: CicdProviderType;
  pipelineName?: string;
  runUrl?: string;
  startedAt: string;
  finishedAt?: string;
  durationMs?: number;
  status: 'RUNNING' | 'PASSED' | 'FAILED' | 'SKIPPED' | 'ERROR';
  exitCode?: number;
  totalTests?: number;
  passedTests?: number;
  failedTests?: number;
  skippedTests?: number;
  errorMessage?: string;
  stackTrace?: string;
  triggeredByAgent?: string;
}

// ==================== Duplicate Scan Types ====================

export const SimilarityCategory = {
  EXACT_DUPLICATE: 'EXACT_DUPLICATE',
  SEMANTIC_DUPLICATE: 'SEMANTIC_DUPLICATE',
  HIGHLY_SIMILAR: 'HIGHLY_SIMILAR',
  SIMILAR: 'SIMILAR',
  RELATED: 'RELATED'
} as const;

export type SimilarityCategoryType = typeof SimilarityCategory[keyof typeof SimilarityCategory];

export const SimilarityCategoryLabels: Record<SimilarityCategoryType, string> = {
  [SimilarityCategory.EXACT_DUPLICATE]: 'Точный дубликат',
  [SimilarityCategory.SEMANTIC_DUPLICATE]: 'Семантический дубликат',
  [SimilarityCategory.HIGHLY_SIMILAR]: 'Высокая схожесть',
  [SimilarityCategory.SIMILAR]: 'Похожие',
  [SimilarityCategory.RELATED]: 'Связанные'
};

export const SimilarityCategoryColors: Record<SimilarityCategoryType, string> = {
  [SimilarityCategory.EXACT_DUPLICATE]: '#ef4444',
  [SimilarityCategory.SEMANTIC_DUPLICATE]: '#f97316',
  [SimilarityCategory.HIGHLY_SIMILAR]: '#eab308',
  [SimilarityCategory.SIMILAR]: '#3b82f6',
  [SimilarityCategory.RELATED]: '#6b7280'
};

export const DuplicateActionType = {
  MERGE: 'MERGE',
  DEPRECATE: 'DEPRECATE',
  KEEP_BOTH: 'KEEP_BOTH',
  LINK_AS_RELATED: 'LINK_AS_RELATED',
  NEEDS_REVIEW: 'NEEDS_REVIEW'
} as const;

export type DuplicateActionTypeType = typeof DuplicateActionType[keyof typeof DuplicateActionType];

export const DuplicateActionTypeLabels: Record<DuplicateActionTypeType, string> = {
  [DuplicateActionType.MERGE]: 'Объединить',
  [DuplicateActionType.DEPRECATE]: 'Пометить устаревшим',
  [DuplicateActionType.KEEP_BOTH]: 'Оставить оба',
  [DuplicateActionType.LINK_AS_RELATED]: 'Связать',
  [DuplicateActionType.NEEDS_REVIEW]: 'На ревью'
};

export const ScanStatus = {
  PENDING: 'PENDING',
  RUNNING: 'RUNNING',
  COMPLETED: 'COMPLETED',
  FAILED: 'FAILED',
  CANCELLED: 'CANCELLED'
} as const;

export type ScanStatusType = typeof ScanStatus[keyof typeof ScanStatus];

export const ScanStatusLabels: Record<ScanStatusType, string> = {
  [ScanStatus.PENDING]: 'Ожидает',
  [ScanStatus.RUNNING]: 'Выполняется',
  [ScanStatus.COMPLETED]: 'Завершено',
  [ScanStatus.FAILED]: 'Ошибка',
  [ScanStatus.CANCELLED]: 'Отменено'
};

export const ScanStage = {
  LOADING_TEST_CASES: 'LOADING_TEST_CASES',
  CALCULATING_SIMILARITY: 'CALCULATING_SIMILARITY',
  ANALYZING_PAIRS: 'ANALYZING_PAIRS',
  COMPLETED: 'COMPLETED'
} as const;

export type ScanStageType = typeof ScanStage[keyof typeof ScanStage];

export const ScanStageLabels: Record<ScanStageType, string> = {
  [ScanStage.LOADING_TEST_CASES]: 'Загрузка тест-кейсов',
  [ScanStage.CALCULATING_SIMILARITY]: 'Расчёт схожести',
  [ScanStage.ANALYZING_PAIRS]: 'Анализ пар',
  [ScanStage.COMPLETED]: 'Завершено'
};

// Duplicate Scan Interfaces
export interface RecommendedAction {
  action: DuplicateActionTypeType;
  targetTestCaseId: string;
  reasoning: string;
  confidence: number;
}

export interface DuplicatePair {
  testCaseAId: string;
  testCaseATitle: string;
  testCaseBId: string;
  testCaseBTitle: string;
  similarityScore: number;
  category: SimilarityCategoryType;
  matchReasons: string[];
  differences: string[];
  recommendedAction?: RecommendedAction;
}

export interface DuplicateScanRequest {
  testCaseIds: string[];
  projectId?: string;
  similarityThreshold?: number;
  includeActions?: boolean;
  autoApply?: boolean;
}

export interface DuplicateScanResult {
  scanId: string;
  totalScanned: number;
  duplicateCount: number;
  pairs: DuplicatePair[];
  byCategory: Record<string, number>;
  summary: string;
  durationMs: number;
}

export interface ScanProgressEvent {
  sessionId: string;
  stage: ScanStageType;
  progress: number;
  message: string;
  currentTestCase?: {
    id: string;
    title: string;
  };
  foundDuplicates: DuplicatePair[];
}

export interface ScanSession {
  id: string;
  projectId?: string;
  status: ScanStatusType;
  totalScanned: number;
  duplicatesFound: number;
  startedAt?: string;
  completedAt?: string;
  similarityThreshold: number;
  pairs: DuplicatePair[];
}

export interface ApplyActionRequest {
  sessionId: string;
  primaryTestCaseId: string;
  duplicateTestCaseId: string;
  action: DuplicateActionTypeType;
  reason?: string;
}

export interface ActionResult {
  success: boolean;
  message: string;
  affectedIds: string[];
  action: DuplicateActionTypeType;
}

export interface SessionStatistics {
  totalScans: number;
  totalDuplicatesFound: number;
  totalMerged: number;
  totalDeprecated: number;
  averageScanDuration: number;
  byCategory: Record<string, number>;
}
