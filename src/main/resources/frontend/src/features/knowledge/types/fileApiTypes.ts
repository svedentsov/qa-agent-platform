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

export interface GenerateTestsFromFileRequest {
    fileId: string;
    projectId?: string;
    testTypes?: string[];
    count?: number;
    assignedTo?: string;
    additionalContext?: string;
}

export interface GeneratedTestCaseResponse {
    sourceId: string;
    draftId?: string;
    fileName: string;
    testCases: GeneratedTestCase[];
    totalCount: number;
    positiveCount: number;
    negativeCount: number;
    boundaryCount: number;
}

export interface GeneratedTestCase {
    id: string;
    title: string;
    description?: string;
    type: 'POSITIVE' | 'NEGATIVE' | 'BOUNDARY';
    priority: 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
    preconditions?: string;
    steps: TestCaseStep[];
    expectedResult: string;
    tags?: string[];
}

export interface TestCaseStep {
    stepNumber: number;
    action: string;
    expectedResult?: string;
}
