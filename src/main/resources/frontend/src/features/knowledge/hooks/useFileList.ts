import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { api } from '@/api';
import type { Page } from '@/types';
import type { FileDto } from '../types/fileApiTypes';

const FILES_QUERY_KEY = 'files';

type SortOptions = {
    id: string;
    desc: boolean;
};

export function useFileList(page: number, size: number, sort: SortOptions, searchTerm: string) {
    const queryClient = useQueryClient();
    const queryKey = [FILES_QUERY_KEY, page, size, sort, searchTerm];

    const { data, isLoading, error } = useQuery<Page<FileDto>>({
        queryKey,
        queryFn: () => api.getFiles({ page, size, sort: sort.id, direction: sort.desc ? 'DESC' : 'ASC', query: searchTerm }),
    });

    const deleteMutation = useMutation({
        mutationFn: (fileIds: string[]) => api.deleteFiles(fileIds),
        onSuccess: (_, fileIds) => {
            toast.success(`Удалено файлов: ${fileIds.length}`);
        },
        onError: () => toast.error('Не удалось удалить файлы.'),
        onSettled: () => queryClient.invalidateQueries({ queryKey: [FILES_QUERY_KEY] }),
    });

    return {
        pageData: data,
        isLoading,
        error: error as Error | null,
        deleteFiles: deleteMutation.mutate,
        isDeleting: deleteMutation.isPending,
    };
}
