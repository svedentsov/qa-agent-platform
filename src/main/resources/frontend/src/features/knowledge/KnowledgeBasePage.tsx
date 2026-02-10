import React, { FC, useState, useEffect, useMemo, useCallback, useRef, DragEvent } from 'react';
import * as ReactDOM from 'react-dom';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Book, Pencil, Trash2, ArrowLeft, Save, Loader2, CheckCircle2, AlertCircle, Clock, Trash, RefreshCw, AlertTriangle, Download, MoreVertical, ChevronUp, ChevronDown, Settings, FileText, UploadCloud } from 'lucide-react';
import { api } from '../../api';
import { KnowledgePage, FileDto } from '../../types';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useKnowledgeStore } from './useKnowledgeStore';
import { useFileManagerStore } from '../file-manager/useFileManagerStore';
import { useFileUpload } from '../file-manager/useFileUpload';
import { KnowledgePageToolbar } from './components/KnowledgePageToolbar';
import { KnowledgeConfigPanel } from './components/KnowledgeConfigPanel';
import { FileUploadProgress } from '../file-manager/components/FileUploadProgress';
import { PaginationControls } from '../file-manager/components/PaginationControls';
import { Modal } from '../../components/Modal';
import { CodeBlock } from '../chat/components/CodeBlock';
import { Tooltip } from '../../components/Tooltip';
import { useDebounce } from '../../hooks/useDebounce';
import toast from 'react-hot-toast';
import styles from './KnowledgeBase.module.css';
import fileManagerStyles from '../file-manager/FileManager.module.css';

type ItemType = 'page' | 'file';

interface UnifiedItem {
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
    originalItem: KnowledgePage | FileDto;
}

const StatusBadge: FC<{ status?: string; error?: string }> = ({ status, error }) => {
    switch (status) {
        case 'SUCCESS':
            return (
                <Tooltip content="Проиндексировано и доступно AI">
                    <div className={`${styles.statusBadge} ${styles.statusSuccess}`}>
                        <CheckCircle2 size={18} />
                    </div>
                </Tooltip>
            );
        case 'INDEXING':
            return (
                <Tooltip content="Идет обработка и создание эмбеддингов">
                    <div className={`${styles.statusBadge} ${styles.statusIndexing}`}>
                        <Loader2 size={18} className="animate-spin" />
                    </div>
                </Tooltip>
            );
        case 'FAILED':
            return (
                <Tooltip content={error || 'Ошибка индексации'}>
                    <div className={`${styles.statusBadge} ${styles.statusFailed}`}>
                        <AlertCircle size={18} />
                    </div>
                </Tooltip>
            );
        default:
            return (
                <Tooltip content="Ожидает индексации">
                    <div className={`${styles.statusBadge} ${styles.statusPending}`}>
                        <Clock size={18} />
                    </div>
                </Tooltip>
            );
    }
};

const formatSize = (bytes: number): string => {
    if (bytes === 0) return '0 B';
    const k = 1024;
    const sizes = ['B', 'KB', 'MB'];
    const i = Math.floor(Math.log(bytes) / Math.log(k));
    return parseFloat((bytes / Math.pow(k, i)).toFixed(1)) + ' ' + sizes[i];
};

const formatDate = (dateValue?: string | number): string => {
    if (!dateValue) return '-';
    
    let timestamp: number;
    
    if (typeof dateValue === 'number') {
        timestamp = dateValue;
    } else if (/^\d+$/.test(dateValue)) {
        timestamp = parseInt(dateValue, 10);
    } else {
        const date = new Date(dateValue);
        return isNaN(date.getTime()) ? '-' : date.toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric' });
    }

    if (timestamp < 10000000000) {
        timestamp = timestamp * 1000;
    }

    const date = new Date(timestamp);
    return isNaN(date.getTime()) ? '-' : date.toLocaleDateString('ru-RU', { day: '2-digit', month: '2-digit', year: 'numeric' });
};

const naturalCompare = (a: string, b: string): number => {
    return a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' });
};

const UnifiedRow: FC<{
    item: UnifiedItem;
    isSelected: boolean;
    onSelect: (e: React.MouseEvent) => void;
    onClick: () => void;
    onEdit: () => void;
    onDelete: () => void;
    onView?: () => void;
}> = ({ item, isSelected, onSelect, onClick, onEdit, onDelete, onView }) => {
    const [isMenuOpen, setIsMenuOpen] = useState(false);
    const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
    const [isDropdownOpen, setIsDropdownOpen] = useState(false);
    const [dropdownPosition, setDropdownPosition] = useState({ top: 0, left: 0 });
    const [isDownloading, setIsDownloading] = useState(false);

    const clickCountRef = useRef(0);
    const clickTimerRef = useRef<NodeJS.Timeout | null>(null);
    const dropdownButtonRef = useRef<HTMLButtonElement>(null);

    useEffect(() => {
        const handleClickOutside = (event: MouseEvent) => {
            const target = event.target as HTMLElement;
            if (!target.closest('.action-menu-root')) setIsMenuOpen(false);
            if (!target.closest('.dropdown-menu-root')) setIsDropdownOpen(false);
        };
        if (isMenuOpen || isDropdownOpen) document.addEventListener('mousedown', handleClickOutside);
        return () => {
            document.removeEventListener('mousedown', handleClickOutside);
            if (clickTimerRef.current) clearTimeout(clickTimerRef.current);
        };
    }, [isMenuOpen, isDropdownOpen]);

    const handleContextMenu = (e: React.MouseEvent) => {
        e.preventDefault();
        e.stopPropagation();
        clickCountRef.current += 1;
        if (clickCountRef.current === 1) {
            setMenuPosition({ top: e.clientY, left: e.clientX });
            setIsMenuOpen(true);
            clickTimerRef.current = setTimeout(() => { clickCountRef.current = 0; }, 500);
        } else if (clickCountRef.current >= 2) {
            if (clickTimerRef.current) { clearTimeout(clickTimerRef.current); clickTimerRef.current = null; }
            clickCountRef.current = 0;
            setIsMenuOpen(false);
        }
    };

    const handleDropdownToggle = (e: React.MouseEvent) => {
        e.stopPropagation();
        if (!isDropdownOpen && dropdownButtonRef.current) {
            const rect = dropdownButtonRef.current.getBoundingClientRect();
            setDropdownPosition({ top: rect.bottom + 4, left: rect.right - 140 });
        }
        setIsDropdownOpen(!isDropdownOpen);
    };

    const handleDownload = async (e: React.MouseEvent) => {
        e.stopPropagation();
        if (isDownloading) return;

        let content = item.content;
        const fileName = item.type === 'file'
            ? item.title
            : `${item.title.replace(/[<>"/\\|?*]/g, '_')}.txt`;

        try {
            setIsDownloading(true);
            if (item.type === 'file' && !content) {
                toast.loading('Загрузка файла...', { id: 'download-file' });
                content = await api.getFileContent(item.id);
                toast.success('Файл загружен', { id: 'download-file' });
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
            } else {
                toast.error('Пустой файл');
            }
        } catch (error) {
            toast.error('Ошибка скачивания файла');
            console.error(error);
        } finally {
            setIsDownloading(false);
        }
    };

    const contextMenu = isMenuOpen ? (
        <div className={`${styles.actionMenuDropdown} action-menu-root`} style={{ top: menuPosition.top, left: menuPosition.left }}>
            <button className={styles.actionMenuItem} onClick={(e) => { e.stopPropagation(); onEdit(); setIsMenuOpen(false); }}>
                <Pencil size={14} /><span>Правка</span>
            </button>
            <button className={styles.actionMenuItem} onClick={(e) => { handleDownload(e); setIsMenuOpen(false); }} disabled={isDownloading}>
                {isDownloading ? <Loader2 size={14} className="animate-spin" /> : <Download size={14} />}
                <span>Скачать</span>
            </button>
            <button className={`${styles.actionMenuItem} ${styles.actionMenuItemDanger}`} onClick={(e) => { e.stopPropagation(); onDelete(); setIsMenuOpen(false); }}>
                <Trash2 size={14} /><span>Удалить</span>
            </button>
        </div>
    ) : null;

    const dropdownMenu = isDropdownOpen ? (
        <div className={`${styles.actionMenuDropdown} dropdown-menu-root`} style={{ top: dropdownPosition.top, left: dropdownPosition.left }}>
            <button className={styles.actionMenuItem} onClick={(e) => { e.stopPropagation(); onEdit(); setIsDropdownOpen(false); }}>
                <Pencil size={14} /><span>Правка</span>
            </button>
            <button className={styles.actionMenuItem} onClick={(e) => { handleDownload(e); setIsDropdownOpen(false); }} disabled={isDownloading}>
                {isDownloading ? <Loader2 size={14} className="animate-spin" /> : <Download size={14} />}
                <span>Скачать</span>
            </button>
            <button className={`${styles.actionMenuItem} ${styles.actionMenuItemDanger}`} onClick={(e) => { e.stopPropagation(); onDelete(); setIsDropdownOpen(false); }}>
                <Trash2 size={14} /><span>Удалить</span>
            </button>
        </div>
    ) : null;

    const preview = item.type === 'page'
        ? (item.content?.substring(0, 100) || '')
        : (item.mimeType || 'Файл');

    const displayDate = item.updatedAt || item.createdAt;

    return (
        <>
            <div role="row" className={styles.row} onClick={onClick} onContextMenu={handleContextMenu}>
                <div role="gridcell" className={styles.checkboxCell} onClick={onSelect}>
                    <input type="checkbox" className={styles.checkbox} checked={isSelected} onChange={() => {}} />
                </div>
                <div role="gridcell" className={styles.titleCell}>
                    <div className={styles.iconWrapper}>
                        {item.type === 'page' ? <Book size={16} /> : <FileText size={16} />}
                    </div>
                    <span className={styles.mainTitle}>{item.title}</span>
                </div>
                <div role="gridcell" className={styles.previewCell}>{preview}</div>
                <div role="gridcell" className={styles.sizeCell}>{formatSize(item.size)}</div>
                <div role="gridcell" className={styles.metaCell}>{formatDate(displayDate)}</div>
                <div role="gridcell"><StatusBadge status={item.status} error={item.errorMessage} /></div>
                <div role="gridcell" className={styles.actionsCell} onClick={(e) => e.stopPropagation()}>
                    <div className={styles.actionMenu}>
                        <button ref={dropdownButtonRef} className={styles.actionMenuBtn} onClick={handleDropdownToggle} title="Действия">
                            <MoreVertical size={16} />
                        </button>
                    </div>
                </div>
            </div>
            {contextMenu && ReactDOM.createPortal(contextMenu, document.body)}
            {dropdownMenu && ReactDOM.createPortal(dropdownMenu, document.body)}
        </>
    );
};

export const KnowledgeBasePage: FC = () => {
    const queryClient = useQueryClient();
    const [editingId, setEditingId] = useState<string | null>(null);
    const [editingType, setEditingType] = useState<ItemType | null>(null);
    const [title, setTitle] = useState('');
    const [content, setContent] = useState('');
    const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
    const [typeFilter, setTypeFilter] = useState<'ALL' | 'page' | 'file'>('ALL');
    const [dateFilter, setDateFilter] = useState<'ALL' | 'today' | '7days' | '30days'>('ALL');
    const [statusFilter, setStatusFilter] = useState<string>('ALL');
    const [sortBy, setSortBy] = useState<'name' | 'size' | 'date'>('name');
    const [sortDirection, setSortDirection] = useState<'asc' | 'desc'>('asc');
    const [isConfigOpen, setIsConfigOpen] = useState(false);
    const [viewingFile, setViewingFile] = useState<FileDto | null>(null);
    const [filePagination, setFilePagination] = useState({ page: 0, size: 20 });
    const [reindexingIds, setReindexingIds] = useState<Set<string>>(new Set());

    const { searchTerm } = useKnowledgeStore();
    const { isDragging, setIsDragging } = useFileManagerStore();
    const setPageTitle = usePageTitleStore(s => s.setTitle);
    const setToolbar = usePageTitleStore(s => s.setToolbar);
    const contentLayout = useThemeStore(s => s.contentLayout);

    const { uploads, uploadFilesAsync } = useFileUpload();

    const { data: knowledgePages = [], isLoading: isLoadingPages } = useQuery<KnowledgePage[]>({
        queryKey: ['knowledge-pages'],
        queryFn: api.getKnowledgePages,
        refetchInterval: (query) => query.state.data?.some(p => p.status === 'INDEXING') ? 3000 : false
    });

    const { data: filesPage, isLoading: isLoadingFiles } = useQuery({
        queryKey: ['files', filePagination.page, filePagination.size, searchTerm],
        queryFn: () => api.getFiles({
            page: filePagination.page,
            size: filePagination.size,
            sort: 'createdAt',
            direction: 'DESC',
            query: searchTerm
        })
    });

    const { data: fileContent, isLoading: isContentLoading } = useQuery({
        queryKey: ['fileContent', viewingFile?.id],
        queryFn: () => viewingFile ? api.getFileContent(viewingFile.id) : Promise.resolve(''),
        enabled: !!viewingFile,
    });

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
            if (sortBy === 'name') comparison = naturalCompare(a.title, b.title);
            else if (sortBy === 'size') comparison = a.size - b.size;
            else if (sortBy === 'date') {
                const dateA = (a.updatedAt || a.createdAt) ? new Date(a.updatedAt || a.createdAt!).getTime() : 0;
                const dateB = (b.updatedAt || b.createdAt) ? new Date(b.updatedAt || b.createdAt!).getTime() : 0;
                comparison = dateA - dateB;
            }
            return sortDirection === 'asc' ? comparison : -comparison;
        });

        return sorted;
    }, [unifiedItems, typeFilter, dateFilter, statusFilter, sortBy, sortDirection]);

    const stats = useMemo(() => {
        const pages = unifiedItems.filter(i => i.type === 'page');
        const files = unifiedItems.filter(i => i.type === 'file');
        return {
            totalPages: pages.length,
            totalFiles: files.length,
            indexedCount: pages.filter(p => p.status === 'SUCCESS').length + files.length,
            errorCount: pages.filter(p => p.status === 'FAILED').length,
            totalSize: (unifiedItems.reduce((acc, i) => acc + i.size, 0) / 1024).toFixed(2)
        };
    }, [unifiedItems]);

    const handleSort = (column: 'name' | 'size' | 'date') => {
        if (sortBy === column) setSortDirection(sortDirection === 'asc' ? 'desc' : 'asc');
        else { setSortBy(column); setSortDirection('asc'); }
    };

    const saveMutation = useMutation({
        mutationFn: (data: KnowledgePage) => api.saveKnowledgePage(data),
        onSuccess: () => { queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }); setEditingId(null); toast.success('Страница сохранена'); },
        onError: (e: Error) => toast.error(`Ошибка: ${e.message}`)
    });

    const updateFileMutation = useMutation({
        mutationFn: ({ fileId, content }: { fileId: string; content: string }) => api.updateFileContent(fileId, content),
        onSuccess: () => { queryClient.invalidateQueries({ queryKey: ['files'] }); setEditingId(null); toast.success('Файл сохранен'); },
        onError: (e: Error) => toast.error(`Ошибка: ${e.message}`)
    });

    const reindexFileMutation = useMutation({
        mutationFn: (fileId: string) => api.reindexFile(fileId),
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
        mutationFn: (id: string) => api.deleteKnowledgePage(id),
        onSuccess: () => { queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }); toast.success('Страница удалена'); }
    });

    const deleteFileMutation = useMutation({
        mutationFn: (ids: string[]) => api.deleteFiles(ids),
        onSuccess: () => { queryClient.invalidateQueries({ queryKey: ['files'] }); toast.success('Файл удален'); }
    });

    const handleBulkDelete = useCallback(() => {
        if (selectedIds.size === 0) { toast('Выберите элементы для удаления'); return; }
        if (confirm(`Удалить ${selectedIds.size} выбранных элементов?`)) {
            const pageIds = unifiedItems.filter(i => selectedIds.has(i.id) && i.type === 'page').map(i => i.id);
            const fileIds = unifiedItems.filter(i => selectedIds.has(i.id) && i.type === 'file').map(i => i.id);

            Promise.all([
                ...pageIds.map(id => api.deleteKnowledgePage(id)),
                fileIds.length > 0 ? api.deleteFiles(fileIds) : Promise.resolve()
            ])
                .then(() => {
                    queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
                    queryClient.invalidateQueries({ queryKey: ['files'] });
                    setSelectedIds(new Set());
                    toast.success(`${selectedIds.size} элементов удалено`);
                })
                .catch(() => toast.error('Ошибка при удалении'));
        }
    }, [selectedIds, unifiedItems, queryClient]);

    const handleBulkDownload = useCallback(async () => {
        const selectedItems = unifiedItems.filter(i => selectedIds.has(i.id));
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
                } else if (item.type === 'file') {
                    if (!content) {
                        content = await api.getFileContent(item.id);
                    }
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
                    // Небольшая задержка, чтобы браузер не блокировал множественные скачивания
                    await new Promise(r => setTimeout(r, 200));
                }
            } catch (e) {
                console.error(`Failed to download ${item.title}`, e);
            }
        }

        toast.success(`Скачано ${downloadedCount} файлов`, { id: toastId });
    }, [selectedIds, unifiedItems]);

    const handleBulkReindex = useCallback(() => {
        const pageIds = unifiedItems.filter(i => selectedIds.has(i.id) && i.type === 'page').map(i => i.id);
        const fileIds = unifiedItems.filter(i => selectedIds.has(i.id) && i.type === 'file').map(i => i.id);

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

            const promises = [];

            if (pageIds.length > 0) {
                promises.push(api.reindexKnowledgePages(pageIds));
            }

            fileIds.forEach(id => promises.push(api.reindexFile(id)));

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
    }, [selectedIds, unifiedItems, queryClient]);

    const handleReindexFailed = useCallback(() => {
        const failedIds = unifiedItems.filter(i => selectedIds.has(i.id) && i.type === 'page' && i.status === 'FAILED').map(i => i.id);
        if (failedIds.length === 0) { toast('Среди выбранных нет записей со статусом "Ошибка"'); return; }
        if (confirm(`Переиндексировать ${failedIds.length} записей со статусом "Ошибка"?`)) {
            api.reindexKnowledgePages(failedIds)
                .then(() => { queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }); setSelectedIds(new Set()); toast.success(`${failedIds.length} элементов поставлено в очередь`); })
                .catch(() => toast.error('Ошибка при переиндексации'));
        }
    }, [selectedIds, unifiedItems, queryClient]);

    const hasSelectedFailed = useMemo(() =>
        unifiedItems.filter(i => selectedIds.has(i.id) && i.type === 'page').some(i => i.status === 'FAILED'),
        [selectedIds, unifiedItems]
    );

    const isIndeterminate = selectedIds.size > 0 && selectedIds.size < filteredAndSortedItems.length;
    const isAllSelected = filteredAndSortedItems.length > 0 && selectedIds.size === filteredAndSortedItems.length;
    const headerCheckboxRef = useCallback((node: HTMLInputElement | null) => { if (node) node.indeterminate = isIndeterminate; }, [isIndeterminate]);

    const handleSelectAll = useCallback(() => {
        if (selectedIds.size === filteredAndSortedItems.length) setSelectedIds(new Set());
        else setSelectedIds(new Set(filteredAndSortedItems.map(i => i.id)));
    }, [selectedIds.size, filteredAndSortedItems]);

    const handleSelectRow = useCallback((id: string) => {
        const newSelected = new Set(selectedIds);
        if (newSelected.has(id)) newSelected.delete(id);
        else newSelected.add(id);
        setSelectedIds(newSelected);
    }, [selectedIds]);

    const fileInputRef = useRef<HTMLInputElement>(null);

    const handleCreatePage = useCallback(() => { setEditingId('new'); setEditingType('page'); setTitle(''); setContent(''); }, []);

    const handleUploadFile = useCallback(() => {
        fileInputRef.current?.click();
    }, []);

    const handleFileInputChange = useCallback((e: React.ChangeEvent<HTMLInputElement>) => {
        if (e.target.files && e.target.files.length > 0) {
            uploadFilesAsync(Array.from(e.target.files));
            e.target.value = '';
        }
    }, [uploadFilesAsync]);

    const handleEdit = useCallback(async (item: UnifiedItem) => {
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
                const content = await api.getFileContent(file.id);
                setContent(content);
            } catch (error) {
                toast.error('Ошибка при загрузке содержимого файла');
                setContent('');
            }
        }
    }, []);

    const handleView = useCallback((item: UnifiedItem) => {
        if (item.type === 'file') {
            setViewingFile(item.originalItem as FileDto);
        }
    }, []);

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

    const handleSave = () => {
        if (!title.trim()) return toast.error('Пожалуйста, введите заголовок');
        if (editingType === 'file' && editingId !== 'new') {
            updateFileMutation.mutate({ fileId: editingId!, content });
        } else {
            saveMutation.mutate({ id: editingId === 'new' ? undefined : editingId!, title, content });
        }
    };

    const handleCloseConfig = useCallback(() => setIsConfigOpen(false), []);

    const handleDragEnter = (e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();
        setIsDragging(true);
    };

    const handleDragLeave = (e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();
        setIsDragging(false);
    };

    const handleDrop = (e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();
        setIsDragging(false);
        if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
            uploadFilesAsync(Array.from(e.dataTransfer.files));
        }
    };

    useEffect(() => {
        if (!editingId) {
            setPageTitle('База знаний');
            setToolbar(
                <KnowledgePageToolbar
                    onCreatePage={handleCreatePage}
                    onUploadFile={handleUploadFile}
                />
            );
        } else { setPageTitle(null); setToolbar(null); }
        return () => { setToolbar(null); setPageTitle(null); };
    }, [editingId, setPageTitle, setToolbar, handleCreatePage, handleUploadFile]);

    const typeOptions = [
        { value: 'ALL', label: 'Все типы' },
        { value: 'page', label: 'Страницы' },
        { value: 'file', label: 'Файлы' }
    ];

    const statusOptions = [
        { value: 'ALL', label: 'Все статусы' },
        { value: 'SUCCESS', label: 'Готов' },
        { value: 'INDEXING', label: 'Индексация' },
        { value: 'FAILED', label: 'Ошибка' },
        { value: 'PENDING', label: 'Ожидание' }
    ];

    const dateOptions = [
        { value: 'ALL', label: 'За все время' },
        { value: 'today', label: 'Сегодня' },
        { value: '7days', label: 'За последние 7 дней' },
        { value: '30days', label: 'За последние 30 дней' }
    ];

    if (editingId !== null) {
        const isEditingFile = editingType === 'file';
        const isPending = saveMutation.isPending || updateFileMutation.isPending;
        return (
            <div className={styles.editorContainer}>
                <div className={styles.editorHeader}>
                    <button className={styles.iconBtn} onClick={() => setEditingId(null)} title="Назад"><ArrowLeft size={20}/></button>
                    <input
                        className={styles.titleInput}
                        value={title}
                        onChange={e => setTitle(e.target.value)}
                        placeholder={isEditingFile ? "Имя файла..." : "Назовите вашу страницу..."}
                        autoFocus
                        disabled={isEditingFile}
                        title={isEditingFile ? "Имя файла нельзя изменить" : ""}
                    />
                    <button className={styles.saveBtn} onClick={handleSave} disabled={isPending}>
                        {isPending ? <Loader2 size={18} className="animate-spin" /> : <Save size={18}/>}
                        <span>Сохранить</span>
                    </button>
                </div>
                <textarea
                    className={`${styles.markdownArea} customScrollbar`}
                    value={content}
                    onChange={e => setContent(e.target.value)}
                    placeholder={isEditingFile ? "Содержимое файла..." : "Текст в формате Markdown..."}
                />
            </div>
        );
    }

    const containerClass = `${styles.pageContainer} ${contentLayout === 'centered' ? styles.centeredLayout : ''}`;
    const isLoading = isLoadingPages || isLoadingFiles;

    return (
        <div
            className={containerClass}
            onDragEnter={handleDragEnter}
            onDragOver={handleDragEnter}
            onDragLeave={handleDragLeave}
            onDrop={handleDrop}
        >
            {uploads.length > 0 && <FileUploadProgress uploads={uploads} />}

            {isDragging && (
                <div className={fileManagerStyles.dragOverlay} style={{
                    position: 'absolute',
                    top: 0, left: 0, right: 0, bottom: 0,
                    backgroundColor: 'hsl(var(--primary) / 0.1)',
                    border: '2px dashed hsl(var(--primary))',
                    display: 'flex',
                    flexDirection: 'column',
                    alignItems: 'center',
                    justifyContent: 'center',
                    zIndex: 100,
                    pointerEvents: 'none'
                }}>
                    <UploadCloud size={48} style={{ color: 'hsl(var(--primary))', marginBottom: '1rem' }} />
                    <span style={{ color: 'hsl(var(--primary))', fontSize: '1.2rem' }}>Отпустите файлы для загрузки</span>
                </div>
            )}

            <div className={styles.filterBar}>
                <div className={styles.filterLeft}>
                    <select className={styles.statusFilter} value={typeFilter} onChange={(e) => setTypeFilter(e.target.value as 'ALL' | 'page' | 'file')}>
                        {typeOptions.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                    </select>
                    <select className={styles.statusFilter} value={dateFilter} onChange={(e) => setDateFilter(e.target.value as any)}>
                        {dateOptions.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                    </select>
                    <select className={styles.statusFilter} value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
                        {statusOptions.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                    </select>
                    <Tooltip content={selectedIds.size > 0 ? `Скачать ${selectedIds.size} выбранных` : 'Выберите элементы для скачивания'} position="top">
                        <button className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${styles.bulkDownloadBtn} ${selectedIds.size > 0 ? styles.bulkDownloadActive : ''}`} onClick={handleBulkDownload}>
                            <Download size={18} />
                        </button>
                    </Tooltip>
                    <Tooltip content={selectedIds.size > 0 ? `Переиндексировать ${selectedIds.size} выбранных` : 'Выберите элементы для переиндексации'} position="top">
                        <button className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${selectedIds.size > 0 ? styles.bulkActionActive : ''}`} onClick={handleBulkReindex}>
                            <RefreshCw size={18} />
                        </button>
                    </Tooltip>
                    <Tooltip content="Переиндексировать записи с ошибками" position="top">
                        <button className={`${styles.bulkActionBtn} ${styles.bulkWarningBtn} ${hasSelectedFailed ? styles.bulkWarningActive : ''}`} onClick={handleReindexFailed}>
                            <AlertTriangle size={18} />
                        </button>
                    </Tooltip>
                    <Tooltip content={selectedIds.size > 0 ? `Удалить ${selectedIds.size} выбранных` : 'Выберите элементы для удаления'} position="top">
                        <button className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${styles.bulkDeleteBtn} ${selectedIds.size > 0 ? styles.bulkDeleteActive : ''}`} onClick={handleBulkDelete}>
                            <Trash size={18} />
                        </button>
                    </Tooltip>
                </div>
                <div className={styles.filterRight}>
                    <button className={styles.configBtn} onClick={() => setIsConfigOpen(true)}>
                        <Settings size={18} />
                        <span>Конфигурация</span>
                    </button>
                </div>
            </div>

            <div className={`${styles.listWrapper} customScrollbar`}>
                <div role="grid" className={styles.grid} style={{ gridTemplateColumns: '44px minmax(100px, 1fr) minmax(150px, 2fr) 100px 120px 60px 50px' }}>
                    <div role="row" className={styles.headerRow}>
                        <div role="columnheader" className={`${styles.headerCell} ${styles.checkboxCell}`}>
                            <input ref={headerCheckboxRef} type="checkbox" className={styles.checkbox} checked={isAllSelected} onChange={handleSelectAll} />
                        </div>
                        <div role="columnheader" className={`${styles.headerCell} ${styles.sortableHeader}`} onClick={() => handleSort('name')}>
                            <span>Название</span>{sortBy === 'name' && (sortDirection === 'asc' ? <ChevronUp size={14} /> : <ChevronDown size={14} />)}
                        </div>
                        <div role="columnheader" className={styles.headerCell}>Содержимое / Тип</div>
                        <div role="columnheader" className={`${styles.headerCell} ${styles.sortableHeader}`} onClick={() => handleSort('size')}>
                            <span>Размер</span>{sortBy === 'size' && (sortDirection === 'asc' ? <ChevronUp size={14} /> : <ChevronDown size={14} />)}
                        </div>
                        <div role="columnheader" className={`${styles.headerCell} ${styles.sortableHeader}`} onClick={() => handleSort('date')}>
                            <span>Изменен</span>{sortBy === 'date' && (sortDirection === 'asc' ? <ChevronUp size={14} /> : <ChevronDown size={14} />)}
                        </div>
                        <div role="columnheader" className={styles.headerCell}>Статус</div>
                        <div role="columnheader" className={styles.headerCell}></div>
                    </div>
                    {isLoading ? <div className={styles.centered}><Loader2 className="animate-spin" size={32} /></div> :
                        filteredAndSortedItems.length > 0 ? filteredAndSortedItems.map(item => (
                            <UnifiedRow
                                key={`${item.type}-${item.id}`}
                                item={item}
                                isSelected={selectedIds.has(item.id)}
                                onSelect={(e) => { e.stopPropagation(); handleSelectRow(item.id); }}
                                onClick={() => item.type === 'page' ? handleEdit(item) : handleView(item)}
                                onEdit={() => handleEdit(item)}
                                onDelete={() => handleDelete(item)}
                                onView={() => handleView(item)}
                            />
                        )) : <div className={styles.centered}>{searchTerm ? 'Ничего не найдено' : 'База знаний пуста'}</div>}
                </div>
            </div>

            {filesPage && filesPage.totalPages > 1 && (
                <PaginationControls
                    page={filePagination.page}
                    totalPages={filesPage.totalPages}
                    onPageChange={(p) => setFilePagination(prev => ({...prev, page: p}))}
                />
            )}

            <div className={styles.footer}>
                <span className={styles.footerItem}>Размер: {stats.totalSize} KB</span>
                <div className={styles.footerRight}>
                    <span className={styles.footerItem}>Страницы: {stats.totalPages}</span>
                    <span className={styles.footerItem}>Файлы: {stats.totalFiles}</span>
                    <span className={styles.footerItem}>Индексировано: {stats.indexedCount}</span>
                    <span className={styles.footerItem}>Ошибка: {stats.errorCount}</span>
                </div>
            </div>

            <KnowledgeConfigPanel isOpen={isConfigOpen} onClose={handleCloseConfig} />

            <input
                ref={fileInputRef}
                type="file"
                style={{ display: 'none' }}
                onChange={handleFileInputChange}
                multiple
            />

            <Modal isOpen={!!viewingFile} onClose={() => setViewingFile(null)} title={viewingFile?.fileName || ''}>
                {isContentLoading
                    ? <div className={fileManagerStyles.centered}><div className={fileManagerStyles.spinner}/></div>
                    : <CodeBlock language={viewingFile?.mimeType.includes('java') ? 'java' : 'text'}>{fileContent || ""}</CodeBlock>
                }
            </Modal>
        </div>
    );
};
