export interface UpdateFileSpaceRequest {
    spaceId?: string | null;
}

export interface UpdateFileMimeTypeRequest {
    mimeType: string;
}

export interface FileDto {
    id: string;
    fileName: string;
    mimeType: string;
    fileSize: number;
    createdAt: string;
    updatedAt: string;
    projectId?: string;
    spaceId?: string | null;
    source?: SourceHandleDto | null;
    sourceVersionNumber?: number | null;
}

export type SourceLifecycleStatus =
    | 'UPLOADED'
    | 'EXTRACTING'
    | 'INDEXING'
    | 'READY'
    | 'FAILED'
    | 'QUARANTINED'
    | 'DELETED';

export interface SourceHandleDto {
    sourceId: string;
    versionId: string;
    displayName: string;
    aliases: string[];
    contentHash: string;
    mimeType: string;
    size: number;
    status: SourceLifecycleStatus;
    failureCode?: string | null;
    failureMessage?: string | null;
    createdAt: string;
    readyAt?: string | null;
}

export type UploadStatus = 'pending' | 'uploading' | 'success' | 'error';

export interface UploadProgress {
    id: string;
    file: File;
    status: UploadStatus;
    progress: number;
    error?: string;
}
