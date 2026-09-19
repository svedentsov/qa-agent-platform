export type ProjectStatus = 'ACTIVE' | 'ARCHIVED';

export interface ProjectCapabilities {
  view: boolean;
  edit: boolean;
  archive: boolean;
  restore: boolean;
  delete: boolean;
}

export type ProjectUsageCountState = 'AVAILABLE' | 'NOT_AVAILABLE' | 'FORBIDDEN' | 'FAILED';

export interface ProjectUsageItem {
  module: string;
  label: string;
  count: number | null;
  countState: ProjectUsageCountState;
  href?: string | null;
  visible?: boolean;
  blocksDeletion: boolean;
}

export interface ProjectDeletionBlocker {
  code: string;
  label?: string | null;
  count?: number | null;
}

export interface Project {
  id: string;
  name: string;
  description: string | null;
  confluenceUrl: string | null;
  jiraProjectKey: string | null;
  status: ProjectStatus;
  sortOrder?: number;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
  totalTestCases: number | null;
  activeTestCases?: number | null;
  draftTestCases?: number | null;
  capabilities: ProjectCapabilities;
}

export interface ProjectDetail extends Project {
  usage: ProjectUsageItem[];
  deletionBlockers: ProjectDeletionBlocker[];
  version?: number | string | null;
  etag?: string | null;
}

export interface ProjectFormData {
  name: string;
  description: string;
  confluenceUrl: string;
  jiraProjectKey: string;
}

export interface ProjectCreateRequest {
  name: string;
  description: string | null;
  confluenceUrl: string | null;
  jiraProjectKey: string | null;
}

export interface ProjectPatchRequest {
  expectedUpdatedAt: string;
  name?: string;
  description?: string | null;
  confluenceUrl?: string | null;
  jiraProjectKey?: string | null;
}

export type ProjectStatusFilter = 'ACTIVE' | 'ARCHIVED' | 'ALL';
export type ProjectSort = 'name' | 'updatedAt' | 'createdAt';
export type ProjectSortDirection = 'asc' | 'desc';

export interface ProjectFilters {
  status: ProjectStatusFilter;
  q: string;
  sort: ProjectSort;
  direction: ProjectSortDirection;
  page: number;
  limit: number;
}

export interface ProjectListResponse {
  items: Project[];
  page: number;
  limit: number;
  totalItems: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
  canCreate: boolean;
}

export interface ProjectUsageResponse {
  projectId: string;
  usage: ProjectUsageItem[];
  deletionBlockers: ProjectDeletionBlocker[];
  deletable: boolean;
}

export const DEFAULT_PROJECT_FILTERS: ProjectFilters = {
  status: 'ACTIVE',
  q: '',
  sort: 'updatedAt',
  direction: 'desc',
  page: 0,
  limit: 25,
};
