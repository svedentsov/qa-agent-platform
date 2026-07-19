import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { v4 as uuidv4 } from 'uuid';
import { api } from '@/api';
import type { FileDto, UploadProgress } from '../types/fileApiTypes';

const CONCURRENT_UPLOADS = 3;
const FILES_QUERY_KEY = 'files';

type SingleUploadVariables = { file: File; uploadId: string; spaceId?: string | null };

type UploadResult = {
    successful: FileDto[];
    failed: File[];
};

export function useFileUpload() {
    const queryClient = useQueryClient();
    const [uploads, setUploads] = useState<UploadProgress[]>([]);

    const singleUploadMutation = useMutation({
        mutationFn: (vars: SingleUploadVariables) => api.uploadFile(vars.file, vars.spaceId),
        onSuccess: (_newFile, variables) => {
            setUploads(prev => prev.map(u => u.id === variables.uploadId ? { ...u, status: 'success', progress: 100 } : u));
        },
        onError: (err: Error, variables) => {
            setUploads(prev => prev.map(u => u.id === variables.uploadId ? { ...u, status: 'error', error: err.message } : u));
            toast.error(`Ошибка при загрузке файла: ${variables.file.name}`);
        },
    });

    const uploadFilesAsync = async (
        filesToUpload: File[],
        spaceId?: string | null
    ): Promise<UploadResult> => {
        const newUploads: UploadProgress[] = filesToUpload.map(file => ({
            id: uuidv4(), file, status: 'pending', progress: 0,
        }));
        setUploads(prev => [...prev, ...newUploads]);

        const successful: FileDto[] = [];
        const failed: File[] = [];

        const uploadQueue = [...newUploads];
        const worker = async () => {
            while (uploadQueue.length > 0) {
                const task = uploadQueue.shift();
                if (task) {
                    setUploads(prev => prev.map(u => u.id === task.id ? { ...u, status: 'uploading' } : u));
                    try {
                        const newFile = await singleUploadMutation.mutateAsync({
                            file: task.file,
                            uploadId: task.id,
                            spaceId,
                        });
                        successful.push(newFile);
                    } catch (e) {
                        failed.push(task.file);
                    }
                }
            }
        };

        const workers = Array.from({ length: CONCURRENT_UPLOADS }, () => worker());
        await Promise.all(workers);

        if (successful.length > 0) {
            await queryClient.invalidateQueries({ queryKey: [FILES_QUERY_KEY] });
            await queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
            await queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] });
            await queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] });
            await queryClient.invalidateQueries({ queryKey: ['space-pages', spaceId] });
            await queryClient.invalidateQueries({ queryKey: ['space-files', spaceId] });
        }

        // Successful rows are transient. Failed rows stay until the user dismisses or retries them.
        setTimeout(() => setUploads(prev => prev.filter(u => u.status !== 'success')), 5000);

        return { successful, failed };
    };

    return {
        uploads,
        uploadFilesAsync,
        dismissUpload: (uploadId: string) => {
            setUploads(prev => prev.filter(upload => upload.id !== uploadId));
        },
        isUploading: singleUploadMutation.isPending || uploads.some(u => ['pending', 'uploading'].includes(u.status)),
    };
}
