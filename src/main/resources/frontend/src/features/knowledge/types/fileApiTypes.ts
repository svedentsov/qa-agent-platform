export interface UpdateFileSpaceRequest {
    spaceId?: string | null;
}

export interface UpdateFileMimeTypeRequest {
    mimeType: string;
}

export interface FileDto {
    id: string;
    fileName: string;
    filePath: string;
    mimeType: string;
    fileSize: number;
    createdAt: string;
    updatedAt: string;
    userName: string;
    projectId?: string;
    spaceId?: string | null;
}

export type UploadStatus = 'pending' | 'uploading' | 'success' | 'error';

export interface UploadProgress {
    id: string;
    file: File;
    status: UploadStatus;
    progress: number;
    error?: string;
}
