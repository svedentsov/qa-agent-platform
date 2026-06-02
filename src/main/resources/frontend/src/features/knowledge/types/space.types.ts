export type SpaceStatus = 'ACTIVE' | 'ARCHIVED';

export interface KnowledgeSpace {
  id: string;
  name: string;
  description?: string;
  status: SpaceStatus;
  sortOrder: number;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
  totalItems: number;
}

export interface CreateSpaceRequest {
  name: string;
  description?: string;
}

export interface UpdateSpaceRequest {
  name: string;
  description?: string;
}
