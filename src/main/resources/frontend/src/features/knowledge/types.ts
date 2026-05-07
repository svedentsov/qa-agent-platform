import { KnowledgePage, FileDto } from '../../types';

export type ItemType = 'page' | 'file';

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
    originalItem: KnowledgePage | FileDto;
}

export type TypeFilter = 'ALL' | 'page' | 'file';
export type DateFilter = 'ALL' | 'today' | '7days' | '30days';
export type SortBy = 'title' | 'size' | 'date';
export type SortDirection = 'asc' | 'desc';

export interface FilterState {
    typeFilter: TypeFilter;
    dateFilter: DateFilter;
    statusFilter: string;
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
