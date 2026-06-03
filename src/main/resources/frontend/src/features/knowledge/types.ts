import { KnowledgePage, FileDto, KnowledgePageTreeNode } from '../../types';

export type ItemType = 'page' | 'file' | 'folder';

export interface UnifiedItem {
    id: string;
    type: ItemType;
    title: string;
    content?: string;
    size: number;
    status?: 'PENDING' | 'INDEXING' | 'SUCCESS' | 'FAILED';
    errorMessage?: string;
    createdAt?: string;
    updatedAt?: string;
    mimeType?: string;
    fileName?: string;
    sourceFileId?: string;
    sourcePageId?: string;
    sourceFragmentType?: string;
    testModelSource?: boolean;
    requirementType?: string;
    requirementPriority?: string;
    classificationConfidence?: number;
    spaceId?: string;
    treeNodeId?: string;
    parentTreeNodeId?: string | null;
    treeDepth?: number;
    sortOrder?: number;
    originalItem: KnowledgePage | FileDto | KnowledgePageTreeNode;
}

export type TypeFilter = 'ALL' | 'page' | 'file';
export type RequirementTypeFilter = 'ALL' | 'FUNCTIONAL' | 'NON_FUNCTIONAL' | 'BUSINESS_RULE' | 'CONSTRAINT' | 'SECURITY' | 'PERFORMANCE' | 'USABILITY' | 'AVAILABILITY' | 'UNCLASSIFIED';
export type DateFilter = 'ALL' | 'today' | '7days' | '30days';
export type SortBy = 'title' | 'size' | 'date';
export type SortDirection = 'asc' | 'desc';

export interface FilterState {
    typeFilter: TypeFilter;
    dateFilter: DateFilter;
    statusFilter: string;
    requirementTypeFilter: RequirementTypeFilter;
    sortBy: SortBy;
    sortDirection: SortDirection;
}

export interface PaginationState {
    page: number;
    size: number;
}

export interface KnowledgeStats {
    totalPages: number;
    totalFiles: number;
    indexedCount: number;
    errorCount: number;
    totalSize: string;
}
