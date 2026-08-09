export type ProjectStatus = 'ACTIVE' | 'ARCHIVED';

export interface Project {
  id: string;
  name: string;
  description?: string | null;
  confluenceUrl?: string | null;
  jiraProjectKey?: string | null;
  status: ProjectStatus;
  sortOrder: number;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
  totalTestCases: number;
  activeTestCases: number;
  draftTestCases: number;
}

export interface ProjectFormData {
  name: string;
  description: string;
  confluenceUrl: string;
  jiraProjectKey: string;
}

export type ProjectStatusFilter = 'ACTIVE' | 'ARCHIVED' | 'ALL';
