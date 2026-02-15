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
  FILE: 'FILE'
} as const;

export const DraftStatus = {
  DRAFT: 'DRAFT',
  REVIEWING: 'REVIEWING',
  APPROVED: 'APPROVED',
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

// Status helpers with strict typing
export const TestCaseStatusLabels: Record<TestCaseStatusType, string> = {
  [TestCaseStatus.DRAFT]: 'Черновик',
  [TestCaseStatus.DETAILING]: 'Детализация',
  [TestCaseStatus.EDITING]: 'Редактирование',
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
  [TestCaseType.EDGE_CASE]: 'Граничный случай'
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
  tags: string[];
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
  step: string;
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
  createdBy: string;
  createdAt: string;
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
  tags?: string[];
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
  tags?: string[];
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
}

export interface GenerateTestCasesRequest {
  assignedTo?: string;
}
