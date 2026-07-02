import type {
    FileDto,
    GenerateTestsFromFileRequest,
    GeneratedTestCaseResponse,
    UpdateFileMimeTypeRequest,
    UpdateFileSpaceRequest,
} from '../types/fileApiTypes';
import type {
    Page,
} from '../../../types';

type ApiClient = <T>(endpoint: string, options?: RequestInit) => Promise<T>;
type ApiClientVoid = (endpoint: string, options?: RequestInit) => Promise<void>;
type ApiClientText = (endpoint: string, options?: RequestInit) => Promise<string>;
type ApiClientMultipart = <T>(endpoint: string, formData: FormData) => Promise<T>;
type HandleApi = <T>(apiCall: () => Promise<T>) => Promise<T>;

interface FileApiDependencies {
    apiClient: ApiClient;
    apiClientVoid: ApiClientVoid;
    apiClientText: ApiClientText;
    apiClientMultipart: ApiClientMultipart;
    handleApi: HandleApi;
}

export const createFileApi = ({
    apiClient,
    apiClientVoid,
    apiClientText,
    apiClientMultipart,
    handleApi,
}: FileApiDependencies) => ({
    getFiles: (params: { page: number; size: number; sort: string; direction: string; query: string }) => {
        const queryParams = new URLSearchParams({
            page: params.page.toString(),
            size: params.size.toString(),
            sort: params.sort,
            direction: params.direction,
            query: params.query
        });
        return handleApi(() => apiClient<Page<FileDto>>(`/files?${queryParams.toString()}`));
    },
    uploadFile: (file: File, spaceId?: string | null) => {
        const formData = new FormData();
        formData.append('file', file);
        const query = spaceId ? `?spaceId=${encodeURIComponent(spaceId)}` : '';
        return handleApi(() => apiClientMultipart<FileDto>(`/files${query}`, formData));
    },
    deleteFiles: (fileIds: string[]) => handleApi(() => apiClientVoid('/files', {
        method: 'DELETE',
        body: JSON.stringify(fileIds)
    })),
    getFileContent: (fileId: string) => handleApi(() => apiClientText(`/files/${fileId}/content`)),
    updateFileContent: (fileId: string, content: string) => handleApi(() => apiClient<FileDto>(`/files/${fileId}/content`, {
        method: 'PUT',
        body: content,
        headers: {'Content-Type': 'text/plain'}
    })),
    updateFileSpace: (fileId: string, data: UpdateFileSpaceRequest) => handleApi(() => apiClient<FileDto>(`/files/${fileId}/space`, {
        method: 'PATCH',
        body: JSON.stringify(data)
    })),
    updateFileMimeType: (fileId: string, data: UpdateFileMimeTypeRequest) => handleApi(() => apiClient<FileDto>(`/files/${fileId}/mime-type`, {
        method: 'PATCH',
        body: JSON.stringify(data)
    })),
    reindexFile: (fileId: string) => handleApi(() => apiClientVoid(`/files/${fileId}/reindex`, {method: 'POST'})),
    generateTestsFromFile: (fileId: string, request: GenerateTestsFromFileRequest) => handleApi(() =>
        apiClient<GeneratedTestCaseResponse>(`/files/${fileId}/generate-tests`, {
            method: 'POST',
            body: JSON.stringify(request)
        })
    ),
    linkFileToProject: (fileId: string, projectId: string | null) => handleApi(() =>
        apiClient<FileDto>(`/files/${fileId}/project`, {
            method: 'PUT',
            body: projectId ? JSON.stringify(projectId) : null
        })
    ),
    unlinkFileFromProject: (fileId: string) => handleApi(() =>
        apiClient<FileDto>(`/files/${fileId}/project`, {
            method: 'PUT',
            body: JSON.stringify(null)
        })
    ),
    getFilesByProject: (projectId: string) => handleApi(() =>
        apiClient<FileDto[]>(`/files/by-project/${projectId}`)
    ),
});
