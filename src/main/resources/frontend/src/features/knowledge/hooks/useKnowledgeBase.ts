import { useState, useMemo, useCallback, useRef, useEffect } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import * as knowledgeApi from '../api/knowledgeApi';
import * as collectionApi from '../api/collectionApi';
import { KnowledgePage, FileDto, Page } from '../../../types';
import { UnifiedItem, TypeFilter, DateFilter, SortBy, SortDirection, KnowledgeStats, PaginationState } from '../types';
import { naturalCompare } from '../utils';
import { useRouter } from '../../../hooks/useRouter';

export function useKnowledgeBase(searchTerm: string, selectedCollectionId: string | null = null) {
    const queryClient = useQueryClient();
    const { pathname, navigate } = useRouter();
    const [editingId, setEditingId] = useState<string | null>(null);
    const [editingType, setEditingType] = useState<'page' | 'file' | null>(null);
    const [title, setTitle] = useState('');
    const [content, setContent] = useState('');
    const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
    const [typeFilter, setTypeFilter] = useState<TypeFilter>('ALL');
    const [dateFilter, setDateFilter] = useState<DateFilter>('ALL');
    const [statusFilter, setStatusFilter] = useState<string>('ALL');
    const [sortBy, setSortBy] = useState<SortBy>('title');
    const [sortDirection, setSortDirection] = useState<SortDirection>('asc');
    const [filePagination, setFilePagination] = useState<PaginationState>({ page: 0, size: 20 });
    const [reindexingIds, setReindexingIds] = useState<Set<string>>(new Set());

    const fileInputRef = useRef<HTMLInputElement>(null);

    // Fetch collection item IDs when a collection is selected
    const { data: collectionPageIds = [] } = useQuery<string[]>({
        queryKey: ['collection-pages', selectedCollectionId],
        queryFn: () => collectionApi.getPageIdsByCollection(selectedCollectionId!),
        enabled: !!selectedCollectionId
    });

    const { data: collectionFileIds = [] } = useQuery<string[]>({
        queryKey: ['collection-files', selectedCollectionId],
        queryFn: () => collectionApi.getFileIdsByCollection(selectedCollectionId!),
        enabled: !!selectedCollectionId
    });

    const { data: knowledgePages = [], isLoading: isLoadingPages } = useQuery<KnowledgePage[]>({
        queryKey: ['knowledge-pages'],
        queryFn: knowledgeApi.getKnowledgePages,
        refetchInterval: (query) => query.state.data?.some(p => p.status === 'INDEXING') ? 3000 : false
    });

    const { data: filesPage, isLoading: isLoadingFiles } = useQuery<Page<FileDto>>({
        queryKey: ['files', filePagination.page, filePagination.size, searchTerm],
        queryFn: () => knowledgeApi.getFiles({
            page: filePagination.page,
            size: filePagination.size,
            sort: 'createdAt',
            direction: 'DESC',
            query: searchTerm
        })
    });

    // Create a Set of collection item IDs for efficient lookup
    const collectionItemIds = useMemo(() => {
        if (!selectedCollectionId) return null;
        return new Set([...collectionPageIds, ...collectionFileIds]);
    }, [selectedCollectionId, collectionPageIds, collectionFileIds]);

    const unifiedItems = useMemo((): UnifiedItem[] => {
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
            originalItem: p
        }));

        const files: UnifiedItem[] = (filesPage?.content || []).map((f: FileDto) => ({
            id: f.id,
            type: 'file',
            title: f.fileName,
            size: f.fileSize,
            createdAt: f.createdAt,
            updatedAt: f.updatedAt,
            mimeType: f.mimeType,
            fileName: f.fileName,
            status: reindexingIds.has(f.id) ? 'INDEXING' : 'SUCCESS',
            originalItem: f
        }));

        return [...pages, ...files];
    }, [knowledgePages, filesPage, reindexingIds]);

    const filteredAndSortedItems = useMemo(() => {
        let filtered = unifiedItems;

        // Filter by selected collection
        if (selectedCollectionId && collectionItemIds) {
            filtered = filtered.filter(item => collectionItemIds.has(item.id));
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
                    if (statusFilter === 'SUCCESS') return item.status === 'SUCCESS';
                    if (statusFilter === 'INDEXING') return item.status === 'INDEXING';
                    return false;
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
    }, [unifiedItems, selectedCollectionId, collectionItemIds, typeFilter, dateFilter, statusFilter, sortBy, sortDirection]);

    const stats = useMemo((): KnowledgeStats => {
        const pages = filteredAndSortedItems.filter(i => i.type === 'page');
        const files = filteredAndSortedItems.filter(i => i.type === 'file');
        return {
            totalPages: pages.length,
            totalFiles: files.length,
            indexedCount: pages.filter(p => p.status === 'SUCCESS').length + files.length,
            errorCount: pages.filter(p => p.status === 'FAILED').length,
            totalSize: (filteredAndSortedItems.reduce((acc, i) => acc + i.size, 0) / 1024).toFixed(2)
        };
    }, [filteredAndSortedItems]);

    const handleSort = useCallback((column: SortBy) => {
        if (sortBy === column) {
            setSortDirection(sortDirection === 'asc' ? 'desc' : 'asc');
        } else {
            setSortBy(column);
            setSortDirection('asc');
        }
    }, [sortBy, sortDirection]);

    const saveMutation = useMutation({
        mutationFn: (data: KnowledgePage) => knowledgeApi.saveKnowledgePage(data),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
            setEditingId(null);
            toast.success('Страница сохранена');
        },
        onError: (e: Error) => toast.error(`Ошибка: ${e.message}`)
    });

    const updateFileMutation = useMutation({
        mutationFn: ({ fileId, content }: { fileId: string; content: string }) => knowledgeApi.updateFileContent(fileId, content),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['files'] });
            setEditingId(null);
            toast.success('Файл сохранен');
        },
        onError: (e: Error) => toast.error(`Ошибка: ${e.message}`)
    });

    const reindexFileMutation = useMutation({
        mutationFn: (fileId: string) => knowledgeApi.reindexFile(fileId),
        onMutate: (fileId) => {
            setReindexingIds(prev => new Set(prev).add(fileId));
        },
        onSuccess: (_, fileId) => {
            queryClient.invalidateQueries({ queryKey: ['files'] });
            toast.success('1 элементов поставлено в очередь');
            setTimeout(() => {
                setReindexingIds(prev => {
                    const next = new Set(prev);
                    next.delete(fileId);
                    return next;
                });
            }, 3000);
        },
        onError: (e: Error, fileId) => {
            toast.error(`Ошибка: ${e.message}`);
            setReindexingIds(prev => {
                const next = new Set(prev);
                next.delete(fileId);
                return next;
            });
        }
    });

    const deletePageMutation = useMutation({
        mutationFn: (id: string) => knowledgeApi.deleteKnowledgePage(id),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
            toast.success('Страница удалена');
        }
    });

    const deleteFileMutation = useMutation({
        mutationFn: (ids: string[]) => knowledgeApi.deleteFiles(ids),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['files'] });
            toast.success('Файл удален');
        }
    });

    const handleSave = useCallback(() => {
        if (!title.trim()) {
            toast.error('Пожалуйста, введите заголовок');
            return;
        }
        if (editingType === 'file' && editingId !== 'new') {
            updateFileMutation.mutate({ fileId: editingId!, content });
        } else {
            saveMutation.mutate({ id: editingId === 'new' ? undefined : editingId!, title, content });
        }
    }, [title, content, editingType, editingId, saveMutation, updateFileMutation]);

    const handleBulkDelete = useCallback((selectedItems: UnifiedItem[]) => {
        if (selectedIds.size === 0) {
            toast('Выберите элементы для удаления');
            return;
        }
        if (confirm(`Удалить ${selectedIds.size} выбранных элементов?`)) {
            const pageIds = selectedItems.filter(i => selectedIds.has(i.id) && i.type === 'page').map(i => i.id);
            const fileIds = selectedItems.filter(i => selectedIds.has(i.id) && i.type === 'file').map(i => i.id);

            Promise.all([
                ...pageIds.map(id => knowledgeApi.deleteKnowledgePage(id)),
                fileIds.length > 0 ? knowledgeApi.deleteFiles(fileIds) : Promise.resolve()
            ])
                .then(() => {
                    queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
                    queryClient.invalidateQueries({ queryKey: ['files'] });
                    setSelectedIds(new Set());
                    toast.success(`${selectedIds.size} элементов удалено`);
                })
                .catch(() => toast.error('Ошибка при удалении'));
        }
    }, [selectedIds, queryClient]);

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
                console.error(`Failed to download ${item.title}`, e);
            }
        }

        toast.success(`Скачано ${downloadedCount} файлов`, { id: toastId });
    }, []);

    const handleBulkReindex = useCallback((selectedItems: UnifiedItem[]) => {
        const pageIds = selectedItems.filter(i => selectedIds.has(i.id) && i.type === 'page').map(i => i.id);
        const fileIds = selectedItems.filter(i => selectedIds.has(i.id) && i.type === 'file').map(i => i.id);

        if (pageIds.length === 0 && fileIds.length === 0) {
            toast('Выберите элементы для переиндексации');
            return;
        }

        const totalCount = pageIds.length + fileIds.length;

        if (confirm(`Переиндексировать ${totalCount} выбранных элементов?`)) {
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
    }, [selectedIds, queryClient]);

    const handleReindexFailed = useCallback((selectedItems: UnifiedItem[]) => {
        const failedIds = selectedItems
            .filter(i => selectedIds.has(i.id) && i.type === 'page' && i.status === 'FAILED')
            .map(i => i.id);

        if (failedIds.length === 0) {
            toast('Среди выбранных нет записей со статусом "Ошибка"');
            return;
        }

        if (confirm(`Переиндексировать ${failedIds.length} записей со статусом "Ошибка"?`)) {
            knowledgeApi.reindexKnowledgePages(failedIds)
                .then(() => {
                    queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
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
        if (selectedIds.size === filteredAndSortedItems.length) {
            setSelectedIds(new Set());
        } else {
            setSelectedIds(new Set(filteredAndSortedItems.map(i => i.id)));
        }
    }, [selectedIds.size, filteredAndSortedItems]);

    const handleSelectRow = useCallback((id: string) => {
        const newSelected = new Set(selectedIds);
        if (newSelected.has(id)) newSelected.delete(id);
        else newSelected.add(id);
        setSelectedIds(newSelected);
    }, [selectedIds]);

    const handleCreatePage = useCallback(() => {
        setEditingId('new');
        setEditingType('page');
        setTitle('');
        setContent('');
    }, []);

    const handleUploadFile = useCallback(() => {
        fileInputRef.current?.click();
    }, []);

    // Внутренняя функция для открытия редактора без изменения URL
    const openEditor = useCallback(async (item: UnifiedItem) => {
        if (item.type === 'page') {
            const page = item.originalItem as KnowledgePage;
            setEditingId(page.id!);
            setEditingType('page');
            setTitle(page.title);
            setContent(page.content);
        } else if (item.type === 'file') {
            const file = item.originalItem as FileDto;
            setEditingId(file.id);
            setEditingType('file');
            setTitle(file.fileName);
            try {
                const content = await knowledgeApi.getFileContent(file.id);
                setContent(content);
            } catch (error) {
                toast.error('Ошибка при загрузке содержимого файла');
                setContent('');
            }
        }
    }, []);

    // Публичная функция для открытия редактора с изменением URL (вызывается из UI)
    const handleEdit = useCallback(async (item: UnifiedItem) => {
        await openEditor(item);
        // Обновляем URL при редактировании
        navigate(`/knowledge/${item.id}`);
    }, [openEditor, navigate]);

    const handleDelete = useCallback((item: UnifiedItem) => {
        if (item.type === 'page') {
            if (confirm(`Удалить страницу "${item.title}"?`)) {
                deletePageMutation.mutate(item.id);
            }
        } else {
            if (confirm(`Удалить файл "${item.title}"?`)) {
                deleteFileMutation.mutate([item.id]);
            }
        }
    }, [deletePageMutation, deleteFileMutation]);

    const isEditing = editingId !== null;
    const isLoading = isLoadingPages || isLoadingFiles;
    const isPending = saveMutation.isPending || updateFileMutation.isPending;

    // Эффект только для обработки кнопки "назад" в браузере
    useEffect(() => {
        // Если URL изменился на /knowledge при открытом редакторе - закрываем редактор
        // Но не закрываем при создании новой страницы (editingId === 'new')
        if (editingId && editingId !== 'new' && pathname === '/knowledge') {
            setEditingId(null);
            setEditingType(null);
            setTitle('');
            setContent('');
        }
    }, [pathname, editingId]);

    // Эффект для открытия редактора при прямом переходе по URL /knowledge/{id}
    useEffect(() => {
        const match = pathname.match(/^\/knowledge\/([a-f0-9\-]+)$/);
        if (match && match[1] && !editingId && unifiedItems.length > 0) {
            const itemId = match[1];
            const item = unifiedItems.find(i => i.id === itemId);
            if (item) {
                // Используем openEditor вместо handleEdit, чтобы не менять URL
                openEditor(item);
            }
        }
    }, [pathname, editingId, unifiedItems, openEditor]);

    return {
        // State
        editingId,
        editingType,
        title,
        content,
        selectedIds,
        typeFilter,
        dateFilter,
        statusFilter,
        sortBy,
        sortDirection,
        filePagination,
        filteredAndSortedItems,
        stats,
        hasSelectedFailed,
        isEditing,
        isLoading,
        isPending,
        fileInputRef,
        totalPages: filesPage?.totalPages || 0,

        // Setters
        setTitle,
        setContent,
        setTypeFilter,
        setDateFilter,
        setStatusFilter,
        setFilePagination,
        setEditingId,

        // Handlers
        handleSort,
        handleSave,
        handleBulkDelete,
        handleBulkDownload,
        handleBulkReindex,
        handleReindexFailed,
        handleSelectAll,
        handleSelectRow,
        handleCreatePage,
        handleUploadFile,
        handleEdit,
        handleDelete,
    };
}
