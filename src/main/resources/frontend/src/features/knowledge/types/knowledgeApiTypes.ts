import type { AgentRuntimeJsonObject } from '../../chat/types/agentRuntimeTypes';

export interface KnowledgePage {
    id?: string;
    title: string;
    content: string;
    status?: 'PENDING' | 'INDEXING' | 'SUCCESS' | 'FAILED';
    errorMessage?: string;
    editRevision?: number;
    sourceFileId?: string;
    artifactPayload?: AgentRuntimeJsonObject;
    spaceId?: string | null;
    createdAt?: string;
    updatedAt?: string;
    editable?: boolean;
    shareManageable?: boolean;
}

export interface KnowledgeSourceGrant {
    granteeUserId: string;
    username: string;
    displayName: string;
    grantedAt: string;
}

export interface KnowledgeOwnershipTransfer {
    ownerUserId: string;
    username: string;
    displayName: string;
    transferredAt: string;
}

export type KnowledgePageTreeItemType = 'PAGE' | 'FILE' | 'FOLDER';

export interface KnowledgePageTreeNode {
    id: string;
    spaceId: string;
    parentId?: string | null;
    itemType: KnowledgePageTreeItemType;
    itemId?: string | null;
    title: string;
    status?: 'PENDING' | 'INDEXING' | 'SUCCESS' | 'FAILED';
    errorMessage?: string;
    sortOrder: number;
    size?: number;
    sourceFileId?: string;
    createdAt?: string;
    updatedAt?: string;
    children: KnowledgePageTreeNode[];
}

export interface CreatePageTreeNodeRequest {
    spaceId?: string | null;
    parentId?: string | null;
    itemType?: KnowledgePageTreeItemType;
    itemId?: string | null;
    title?: string;
    sortOrder?: number;
}

export interface MovePageTreeNodeRequest {
    parentId?: string | null;
    sortOrder?: number;
}

export interface UpdateKnowledgePageTitleRequest {
    title: string;
}

export interface UpdateKnowledgePageSpaceRequest {
    spaceId?: string | null;
}
