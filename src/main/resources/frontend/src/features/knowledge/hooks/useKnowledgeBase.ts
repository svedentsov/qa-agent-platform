import { useState, useMemo, useCallback, useRef, useEffect } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as knowledgeApi from '../api/knowledgeApi';
import * as spaceApi from '../api/spaceApi';
import type { Page } from '../../../types';
import type { FileDto } from '../types/fileApiTypes';
import type { KnowledgePage } from '../types/knowledgeApiTypes';
import { UnifiedItem, TypeFilter, DateFilter, SortBy, SortDirection, KnowledgeStats, PaginationState } from '../types';
import { naturalCompare } from '../utils';
import { confirmAction } from '@/components/confirmation/confirmAction';

export function useKnowledgeBase(
    searchTerm: string,
    selectedSpaceId: string | null = null
) {
    const queryClient = useQueryClient();
    const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
    const [typeFilter, setTypeFilter] = useState<TypeFilter>('ALL');
    const [dateFilter, setDateFilter] = useState<DateFilter>('ALL');
    const [statusFilter, setStatusFilter] = useState<string>('ALL');
    const [sortBy, setSortBy] = useState<SortBy>('title');
    const [sortDirection, setSortDirection] = useState<SortDirection>('asc');
    const [filePagination, setFilePagination] = useState<PaginationState>({ page: 0, size: 50 });
    const [reindexingIds, setReindexingIds] = useState<Set<string>>(new Set());

    const fileInputRef = useRef<HTMLInputElement>(null);

    const { data: spacePageIds = [] } = useQuery<string[]>({
        queryKey: ['space-pages', selectedSpaceId],
        queryFn: () => spaceApi.getPageIdsBySpace(selectedSpaceId!),
        enabled: !!selectedSpaceId
    });

    const { data: spaceFileIds = [] } = useQuery<string[]>({
        queryKey: ['space-files', selectedSpaceId],
        queryFn: () => spaceApi.getFileIdsBySpace(selectedSpaceId!),
        enabled: !!selectedSpaceId
    });

    const { data: knowledgePages = [], isLoading: isLoadingPages } = useQuery<KnowledgePage[]>({
        queryKey: ['knowledge-pages'],
        queryFn: knowledgeApi.getKnowledgePages,
        refetchInterval: (query) => query.state.data?.some(p => p.status === 'INDEXING') ? 3000 : false
    });

    const { data: filesSummaryPage, isLoading: isLoadingFilesSummary } = useQuery<Page<FileDto>>({
        queryKey: ['files', 'summary', searchTerm],
        queryFn: () => knowledgeApi.getFiles({
            page: 0,
            size: 1,
            sort: 'createdAt',
            direction: 'DESC',
            query: searchTerm
        })
    });

    const allFilesFetchSize = Math.max(filesSummaryPage?.totalElements ?? 1, 1);

    const { data: filesPage, isLoading: isLoadingFiles } = useQuery<Page<FileDto>>({
        queryKey: ['files', 'all', searchTerm, allFilesFetchSize],
        queryFn: () => knowledgeApi.getFiles({
            page: 0,
            size: allFilesFetchSize,
            sort: 'createdAt',
            direction: 'DESC',
            query: searchTerm
        }),
        enabled: !!filesSummaryPage
    });

    const spaceItemIds = useMemo(() => {
        if (!selectedSpaceId) return null;
        return new Set([...spacePageIds, ...spaceFileIds]);
    }, [selectedSpaceId, spacePageIds, spaceFileIds]);

    const unifiedItems = useMemo((): UnifiedItem[] => {
        const filePageStatusByFileId = new Map<string, UnifiedItem['status']>();
        const pages: UnifiedItem[] = knowledgePages.map(p => ({
            id: p.id!,
            type: 'page',
            title: p.title,
            content: p.content,
            size: p.content?.length || 0,
            status: p.status || 'PENDING',
            errorMessage: p.errorMessage,
            createdAt: p.createdAt,
            updatedAt: p.updatedAt,
            sourceFileId: p.sourceFileId,
            spaceId: p.spaceId,
            originalItem: p
        }));
        knowledgePages.forEach(page => {
            if (!page.sourceFileId) {
                return;
            }
            filePageStatusByFileId.set(page.sourceFileId, page.status || 'PENDING');
        });

        const files: UnifiedItem[] = (filesPage?.content || []).map((f: FileDto) => ({
            id: f.id,
            type: 'file',
            title: f.fileName,
            size: f.fileSize,
            createdAt: f.createdAt,
            updatedAt: f.updatedAt,
            mimeType: f.mimeType,
            fileName: f.fileName,
            status: reindexingIds.has(f.id) ? 'INDEXING' : (filePageStatusByFileId.get(f.id) ?? 'PENDING'),
            spaceId: f.spaceId,
            originalItem: f
        }));

        return [...pages, ...files];
    }, [knowledgePages, filesPage, reindexingIds]);

    const filteredAndSortedItems = useMemo(() => {
        let filtered = unifiedItems;
        const normalizedSearchTerm = searchTerm.trim().toLowerCase();

        if (selectedSpaceId && spaceItemIds) {
            filtered = filtered.filter(item => spaceItemIds.has(item.id));
        }

        if (normalizedSearchTerm) {
            filtered = filtered.filter(item => {
                if (item.type === 'file') {
                    return true;
                }

                const searchableText = `${item.title} ${item.content ?? ''}`.toLowerCase();
                return searchableText.includes(normalizedSearchTerm);
            });
        }

        if (typeFilter !== 'ALL') {
            filtered = filtered.filter(item => item.type === typeFilter);
        }

        if (dateFilter !== 'ALL') {
            const now = new Date();
            const todayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
            const sevenDaysAgo = now.getTime() - (7 * 24 * 60 * 60 * 1000);
            const thirtyDaysAgo = now.getTime() - (30 * 24 * 60 * 60 * 1000);

            filtered = filtered.filter(item => {
                const dateStr = item.updatedAt || item.createdAt;
                if (!dateStr) return false;
                const itemTime = new Date(dateStr).getTime();

                switch (dateFilter) {
                    case 'today': return itemTime >= todayStart;
                    case '7days': return itemTime >= sevenDaysAgo;
                    case '30days': return itemTime >= thirtyDaysAgo;
                    default: return true;
                }
            });
        }

        if (statusFilter !== 'ALL') {
            filtered = filtered.filter(item => {
                if (item.type === 'file') {
                    return item.status === statusFilter || (statusFilter === 'PENDING' && !item.status);
                }
                return item.status === statusFilter || (statusFilter === 'PENDING' && !item.status);
            });
        }

        const sorted = [...filtered].sort((a, b) => {
            let comparison = 0;
            if (sortBy === 'title') comparison = naturalCompare(a.title, b.title);
            else if (sortBy === 'size') comparison = a.size - b.size;
            else if (sortBy === 'date') {
                const dateA = (a.updatedAt || a.createdAt) ? new Date(a.updatedAt || a.createdAt!).getTime() : 0;
                const dateB = (b.updatedAt || b.createdAt) ? new Date(b.updatedAt || b.createdAt!).getTime() : 0;
                comparison = dateA - dateB;
            }
            return sortDirection === 'asc' ? comparison : -comparison;
        });

        return sorted;
    }, [unifiedItems, searchTerm, selectedSpaceId, spaceItemIds, typeFilter, dateFilter, statusFilter, sortBy, sortDirection]);

    const stats = useMemo((): KnowledgeStats => {
        const pages = filteredAndSortedItems.filter(i => i.type === 'page');
        const files = filteredAndSortedItems.filter(i => i.type === 'file');
        return {
            totalPages: pages.length,
            totalFiles: files.length,
            indexedCount: pages.filter(p => p.status === 'SUCCESS').length + files.filter(file => file.status === 'SUCCESS').length,
            errorCount: pages.filter(p => p.status === 'FAILED').length,
            totalSize: (filteredAndSortedItems.reduce((acc, i) => acc + i.size, 0) / 1024).toFixed(2)
        };
    }, [filteredAndSortedItems]);

    const totalItems = filteredAndSortedItems.length;
    const totalPaginationPages = totalItems > 0 ? Math.ceil(totalItems / filePagination.size) : 0;
    const currentPage = Math.min(filePagination.page, Math.max(totalPaginationPages - 1, 0));

    const paginatedItems = useMemo(() => {
        const startIndex = currentPage * filePagination.size;
        return filteredAndSortedItems.slice(startIndex, startIndex + filePagination.size);
    }, [currentPage, filePagination.size, filteredAndSortedItems]);

    useEffect(() => {
        if (filePagination.page !== currentPage) {
            setFilePagination(prev => ({ ...prev, page: currentPage }));
        }
    }, [currentPage, filePagination.page]);

    const handleSort = useCallback((column: SortBy) => {
        if (sortBy === column) {
            setSortDirection(sortDirection === 'asc' ? 'desc' : 'asc');
        } else {
            setSortBy(column);
            setSortDirection('asc');
        }
    }, [sortBy, sortDirection]);

    const deletePageMutation = useMutation({
        mutationFn: (id: string) => knowledgeApi.deleteKnowledgePage(id),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
            queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] });
            queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] });
            queryClient.invalidateQueries({ queryKey: ['space-pages'] });
            toast.success('Страница удалена');
        }
    });

    const deleteFileMutation = useMutation({
        mutationFn: (ids: string[]) => knowledgeApi.deleteFiles(ids),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['files'] });
            queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] });
            queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] });
            queryClient.invalidateQueries({ queryKey: ['space-files'] });
            toast.success('Файл удален');
        }
    });

    const handleBulkDelete = useCallback(async (selectedItems: UnifiedItem[]) => {
        if (selectedItems.length === 0) {
            toast('Выберите элементы для удаления');
            return;
        }
        if (await confirmAction(`Удалить ${selectedItems.length} выбранных элементов?`)) {
            const pageIds = selectedItems.filter(i => i.type === 'page').map(i => i.id);
            const fileIds = selectedItems.filter(i => i.type === 'file').map(i => i.id);

            Promise.all([
                ...pageIds.map(id => knowledgeApi.deleteKnowledgePage(id)),
                fileIds.length > 0 ? knowledgeApi.deleteFiles(fileIds) : Promise.resolve()
            ])
                .then(() => {
                    queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
                    queryClient.invalidateQueries({ queryKey: ['files'] });
                    queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] });
                    queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] });
                    queryClient.invalidateQueries({ queryKey: ['space-pages'] });
                    queryClient.invalidateQueries({ queryKey: ['space-files'] });
                    setSelectedIds(new Set());
                    toast.success(`${selectedItems.length} элементов удалено`);
                })
                .catch(() => toast.error('Ошибка при удалении'));
        }
    }, [queryClient]);

    const handleBulkDownload = useCallback(async (selectedItems: UnifiedItem[]) => {
        if (selectedItems.length === 0) {
            toast('Выберите элементы для скачивания');
            return;
        }

        let downloadedCount = 0;
        const toastId = toast.loading('Подготовка файлов...');

        for (const item of selectedItems) {
            try {
                let content = item.content;
                let fileName = item.title;

                if (item.type === 'page') {
                    fileName = `${item.title.replace(/[<>"/\\|?*]/g, '_')}.txt`;
                } else if (item.type === 'file' && !content) {
                    content = await knowledgeApi.getFileContent(item.id);
                }

                if (content) {
                    const blob = new Blob([content], { type: 'text/plain' });
                    const url = URL.createObjectURL(blob);
                    const link = document.createElement('a');
                    link.href = url;
                    link.download = fileName;
                    document.body.appendChild(link);
                    link.click();
                    document.body.removeChild(link);
                    URL.revokeObjectURL(url);
                    downloadedCount++;
                    await new Promise(r => setTimeout(r, 200));
                }
            } catch (e) {
                console.error(`Не удалось скачать ${item.title}`, e);
            }
        }

        toast.success(`Скачано ${downloadedCount} файлов`, { id: toastId });
    }, []);

    const handleBulkReindex = useCallback(async (selectedItems: UnifiedItem[]) => {
        const pageIds = selectedItems.filter(i => i.type === 'page').map(i => i.id);
        const fileIds = selectedItems.filter(i => i.type === 'file').map(i => i.id);

        if (pageIds.length === 0 && fileIds.length === 0) {
            toast('Выберите элементы для переиндексации');
            return;
        }

        const totalCount = pageIds.length + fileIds.length;

        if (await confirmAction(`Переиндексировать ${totalCount} выбранных элементов?`)) {
            if (fileIds.length > 0) {
                setReindexingIds(prev => {
                    const next = new Set(prev);
                    fileIds.forEach(id => next.add(id));
                    return next;
                });
            }

            const promises: Promise<unknown>[] = [];

            if (pageIds.length > 0) {
                promises.push(knowledgeApi.reindexKnowledgePages(pageIds));
            }

            fileIds.forEach(id => promises.push(knowledgeApi.reindexFile(id)));

            Promise.all(promises)
                .then(() => {
                    queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
                    queryClient.invalidateQueries({ queryKey: ['files'] });
                    queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] });
                    setSelectedIds(new Set());
                    toast.success(`${totalCount} элементов поставлено в очередь`);

                    if (fileIds.length > 0) {
                        setTimeout(() => {
                            setReindexingIds(prev => {
                                const next = new Set(prev);
                                fileIds.forEach(id => next.delete(id));
                                return next;
                            });
                        }, 3000);
                    }
                })
                .catch((e) => {
                    toast.error(`Ошибка при переиндексации: ${e.message}`);
                    if (fileIds.length > 0) {
                        setReindexingIds(prev => {
                            const next = new Set(prev);
                            fileIds.forEach(id => next.delete(id));
                            return next;
                        });
                    }
                });
        }
    }, [queryClient]);

    const handleReindexFailed = useCallback(async (selectedItems: UnifiedItem[]) => {
        const failedIds = selectedItems
            .filter(i => selectedIds.has(i.id) && i.type === 'page' && i.status === 'FAILED')
            .map(i => i.id);

        if (failedIds.length === 0) {
            toast('Среди выбранных нет записей со статусом "Ошибка"');
            return;
        }

        if (await confirmAction(`Переиндексировать ${failedIds.length} записей со статусом "Ошибка"?`)) {
            knowledgeApi.reindexKnowledgePages(failedIds)
                .then(() => {
                    queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
                    queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] });
                    setSelectedIds(new Set());
                    toast.success(`${failedIds.length} элементов поставлено в очередь`);
                })
                .catch(() => toast.error('Ошибка при переиндексации'));
        }
    }, [selectedIds, queryClient]);

    const hasSelectedFailed = useMemo(() =>
        unifiedItems.filter(i => selectedIds.has(i.id) && i.type === 'page').some(i => i.status === 'FAILED'),
        [selectedIds, unifiedItems]
    );

    const handleSelectAll = useCallback(() => {
        const visibleIds = paginatedItems.map(i => i.id);
        const allVisibleSelected = visibleIds.length > 0 && visibleIds.every(id => selectedIds.has(id));

        setSelectedIds(prev => {
            const next = new Set(prev);

            if (allVisibleSelected) {
                visibleIds.forEach(id => next.delete(id));
            } else {
                visibleIds.forEach(id => next.add(id));
            }

            return next;
        });
    }, [paginatedItems, selectedIds]);

    const handleSelectRow = useCallback((id: string) => {
        const newSelected = new Set(selectedIds);
        if (newSelected.has(id)) newSelected.delete(id);
        else newSelected.add(id);
        setSelectedIds(newSelected);
    }, [selectedIds]);

    const handleSelectIds = useCallback((ids: Set<string>) => {
        setSelectedIds(new Set(ids));
    }, []);

    const handleUploadFile = useCallback(() => {
        fileInputRef.current?.click();
    }, []);

    const handleDelete = useCallback(async (item: UnifiedItem) => {
        if (item.type === 'page') {
            if (await confirmAction(`Удалить страницу "${item.title}"?`)) {
                deletePageMutation.mutate(item.id);
            }
        } else {
            if (await confirmAction(`Удалить файл "${item.title}"?`)) {
                deleteFileMutation.mutate([item.id]);
            }
        }
    }, [deletePageMutation, deleteFileMutation]);

    const isLoading = isLoadingPages || isLoadingFilesSummary || isLoadingFiles;

    return {
        // State
        selectedIds,
        typeFilter,
        dateFilter,
        statusFilter,
        sortBy,
        sortDirection,
        filePagination,
        filteredAndSortedItems,
        paginatedItems,
        stats,
        hasSelectedFailed,
        isLoading,
        fileInputRef,
        currentPage,
        totalPages: totalPaginationPages,
        totalItems,

        // Setters
        setTypeFilter,
        setDateFilter,
        setStatusFilter,
        setSortBy,
        setSortDirection,
        setFilePagination,

        // Handlers
        handleSort,
        handleBulkDelete,
        handleBulkDownload,
        handleBulkReindex,
        handleReindexFailed,
        handleSelectAll,
        handleSelectIds,
        handleSelectRow,
        handleUploadFile,
        handleDelete,
    };
}
