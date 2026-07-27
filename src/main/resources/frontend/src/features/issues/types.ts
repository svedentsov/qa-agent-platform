/**
 * Типы и перечисления для модуля Issues
 */

// ===== ENUMS =====

export const IssueStatus = {
  OPEN: 'OPEN',
  IN_PROGRESS: 'IN_PROGRESS',
  IN_REVIEW: 'IN_REVIEW',
  RESOLVED: 'RESOLVED',
  CLOSED: 'CLOSED',
  REJECTED: 'REJECTED',
  BLOCKED: 'BLOCKED'
} as const;

export type IssueStatus = typeof IssueStatus[keyof typeof IssueStatus];

export const IssuePriority = {
  CRITICAL: 'CRITICAL',
  HIGH: 'HIGH',
  MEDIUM: 'MEDIUM',
  LOW: 'LOW'
} as const;

export type IssuePriority = typeof IssuePriority[keyof typeof IssuePriority];

export const IssueType = {
  ISSUE: 'ISSUE',
  FEATURE: 'FEATURE',
  IMPROVEMENT: 'IMPROVEMENT',
  AGENT_ISSUE: 'AGENT_ISSUE',
  EPIC: 'EPIC',
  SUB_TASK: 'SUB_TASK',
  BUG: 'BUG'
} as const;

export type IssueType = typeof IssueType[keyof typeof IssueType];

export const IssueSeverity = {
  BLOCKER: 'BLOCKER',
  CRITICAL: 'CRITICAL',
  MAJOR: 'MAJOR',
  MINOR: 'MINOR',
  TRIVIAL: 'TRIVIAL'
} as const;

export type IssueSeverity = typeof IssueSeverity[keyof typeof IssueSeverity];

export const IssueResolution = {
  FIXED: 'FIXED',
  WONT_FIX: 'WONT_FIX',
  DUPLICATE: 'DUPLICATE',
  NOT_REPRODUCIBLE: 'NOT_REPRODUCIBLE',
  CANNOT_REPRODUCE: 'CANNOT_REPRODUCE',
  BY_DESIGN: 'BY_DESIGN'
} as const;

export type IssueResolution = typeof IssueResolution[keyof typeof IssueResolution];

export const AssigneeType = {
  HUMAN: 'HUMAN',
  AGENT: 'AGENT',
  UNASSIGNED: 'UNASSIGNED'
} as const;

export type AssigneeType = typeof AssigneeType[keyof typeof AssigneeType];

export const IssueRelationType = {
    RELATES_TO: 'RELATES_TO',
    BLOCKS: 'BLOCKS',
    BLOCKED_BY: 'BLOCKED_BY',
    DUPLICATE: 'DUPLICATE',
    DEPENDS_ON: 'DEPENDS_ON',
    PARENT: 'PARENT',
    CHILD: 'CHILD'
} as const;

export type IssueRelationType = typeof IssueRelationType[keyof typeof IssueRelationType];

// ===== DTO MODELS =====

export interface IssueResponse {
  id: string;
  key: string;
  projectId: string;
  title: string;
  summary: string;
  description: string;
  type: IssueType;
  priority: IssuePriority;
  severity: IssueSeverity;
  status: IssueStatus;
  resolution: IssueResolution;
  assigneeType: AssigneeType;
  assigneeId: string | null;
  assigneeName?: string | null;
  assignee?: {
    id: string;
    displayName: string;
  };
  reporterId: string | null;
  dueDate: string | null;
  estimatedHours: number | null;
  actualHours: number | null;
  workflowStateId: string | null;
  createdBy: string;
  createdAt: string;
  updatedBy: string;
  updatedAt: string;
  resolvedAt: string | null;
  commentCount: number;
  labels?: Array<{
    id: string;
    name: string;
    color: string;
  }>;
}

export interface CreateIssueRequest {
  projectId: string;
  title: string;
  description?: string;
  type?: IssueType;
  priority?: IssuePriority;
  severity?: IssueSeverity;
  status?: IssueStatus;
  assigneeType?: AssigneeType;
  assigneeId?: string;
  reporterId?: string;
  dueDate?: string;
  estimatedHours?: number;
  labels?: string[];
}

export interface UpdateIssueRequest extends Partial<CreateIssueRequest> {
  id?: string;
}

export interface IssueSearchRequest {
  projectId?: string;
  status?: IssueStatus[];
  priority?: IssuePriority[];
  type?: IssueType[];
  severity?: IssueSeverity[];
  assigneeId?: string;
  assigneeType?: AssigneeType;
  reporterId?: string;
  searchText?: string;
  page: number;
  size: number;
  sort?: string;
  sortDir?: 'ASC' | 'DESC';
}

export type IssueSearchFilters = Partial<IssueSearchRequest>;

export interface IssueCommentDto {
  id: string;
  issueId?: string;
  IssueId?: string;
  authorId?: string | null;
  createdBy?: string | null;
  content: string;
  createdAt: string;
  updatedBy?: string | null;
  updatedAt: string;
}

export interface IssueActivityDto {
  id: string;
  issueId: string;
  version: number;
  fieldName: string;
  oldValue: string | null;
  newValue: string | null;
  changeType: string | null;
  changedBy: string | null;
  changedAt: string;
}

export interface IssueLinkDto {
  id: string;
  sourceIssueId: string;
  targetIssueId: string;
  linkType: string;
  createdAt: string;
}

export interface IssueAssignmentDto {
  issueId: string;
  assigneeType: AssigneeType;
  assigneeId: string | null;
  assignedAt: string;
  assignedBy: string;
}

export interface IssueAnalyticsDto {
  total: number;
  open: number;
  inProgress: number;
  resolved: number;
  closed: number;
  byPriority: Record<IssuePriority, number>;
  byType: Record<IssueType, number>;
  averageResolutionTime: number;
}

export interface IssueUserRef {
  id: string;
  displayName: string;
  avatarUrl?: string;
}

export interface IssueComment {
  id: string;
  issueId: string;
  author: IssueUserRef;
  text: string;
  createdAt: string;
  updatedAt: string;
}

export interface IssueRelationIssueRef {
  id: string;
  key: string;
  summary: string;
  status: string;
}

export interface IssueRelation {
  id: string;
  type: IssueRelationType;
  sourceIssue: IssueRelationIssueRef;
  targetIssue: IssueRelationIssueRef;
  direction: 'inbound' | 'outbound';
}

export interface IssueActivity {
  id: string;
  type: string;
  author: IssueUserRef;
  createdAt: string;
  changes: {
    field?: string;
    oldValue?: string | null;
    newValue?: string | null;
  };
}
