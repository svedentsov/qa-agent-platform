import React, { FC, useState, useEffect, useMemo, useCallback, useRef } from 'react';
import * as ReactDOM from 'react-dom';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Book, Pencil, Trash2, ArrowLeft, Save, Loader2, CheckCircle2, AlertCircle, Clock, Trash, RefreshCw, AlertTriangle, Download, MoreVertical, ChevronUp, ChevronDown, Settings } from 'lucide-react';
import { api } from '../../api';
import { KnowledgePage } from '../../types';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useKnowledgeStore } from './useKnowledgeStore';
import { KnowledgePageToolbar } from './components/KnowledgePageToolbar';
import { KnowledgeConfigPanel } from './components/KnowledgeConfigPanel';
import { Tooltip } from '../../components/Tooltip';
import toast from 'react-hot-toast';
import styles from './KnowledgeBase.module.css';

const StatusBadge: FC<{ status?: string; error?: string }> = ({ status, error }) => {
    switch (status) {
        case 'SUCCESS':
            return (
                <Tooltip content="Страница проиндексирована и доступна AI">
                    <div className={`${styles.statusBadge} ${styles.statusSuccess}`}>
                        <CheckCircle2 size={18} />
                    </div>
                </Tooltip>
            );
        case 'INDEXING':
            return (
                <Tooltip content="Идет обработка текста и создание эмбеддингов">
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

const naturalCompare = (a: string, b: string): number => {
    return a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' });
};

const KnowledgeRow: FC<{
    page: KnowledgePage;
    isSelected: boolean;
    onSelect: (e: React.MouseEvent) => void;
    onClick: () => void;
    onEdit: () => void;
    onDelete: () => void;
}> = ({ page, isSelected, onSelect, onClick, onEdit, onDelete }) => {
    const [isMenuOpen, setIsMenuOpen] = useState(false);
    const [menuPosition, setMenuPosition] = useState({ top: 0, left: 0 });
    const [isDropdownOpen, setIsDropdownOpen] = useState(false);
    const [dropdownPosition, setDropdownPosition] = useState({ top: 0, left: 0 });
    const clickCountRef = useRef(0);
    const clickTimerRef = useRef<NodeJS.Timeout | null>(null);
    const dropdownButtonRef = useRef<HTMLButtonElement>(null);

    const size = useMemo(() => formatSize(page.content?.length || 0), [page.content]);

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

    const contextMenu = isMenuOpen ? (
        <div className={`${styles.actionMenuDropdown} action-menu-root`} style={{ top: menuPosition.top, left: menuPosition.left }}>
            <button className={styles.actionMenuItem} onClick={(e) => { e.stopPropagation(); onEdit(); setIsMenuOpen(false); }}>
                <Pencil size={14} /><span>Правка</span>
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
            <button className={`${styles.actionMenuItem} ${styles.actionMenuItemDanger}`} onClick={(e) => { e.stopPropagation(); onDelete(); setIsDropdownOpen(false); }}>
                <Trash2 size={14} /><span>Удалить</span>
            </button>
        </div>
    ) : null;

    return (
        <>
            <div role="row" className={styles.row} onClick={onClick} onContextMenu={handleContextMenu}>
                <div role="gridcell" className={styles.checkboxCell} onClick={onSelect}>
                    <input type="checkbox" className={styles.checkbox} checked={isSelected} onChange={() => {}} />
                </div>
                <div role="gridcell" className={styles.titleCell}>
                    <div className={styles.iconWrapper}><Book size={16} /></div>
                    <span className={styles.mainTitle}>{page.title}</span>
                </div>
                <div role="gridcell" className={styles.previewCell}>{page.content}</div>
                <div role="gridcell" className={styles.sizeCell}>{size}</div>
                <div role="gridcell"><StatusBadge status={page.status} error={page.errorMessage} /></div>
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
    const [title, setTitle] = useState('');
    const [content, setContent] = useState('');
    const [selectedIds, setSelectedIds] = useState<Set<string>>(new Set());
    const [statusFilter, setStatusFilter] = useState<string>('ALL');
    const [sortBy, setSortBy] = useState<'name' | 'size'>('name');
    const [sortDirection, setSortDirection] = useState<'asc' | 'desc'>('asc');
    const [isConfigOpen, setIsConfigOpen] = useState(false);

    const { searchTerm } = useKnowledgeStore();
    const setPageTitle = usePageTitleStore(s => s.setTitle);
    const setToolbar = usePageTitleStore(s => s.setToolbar);
    const contentLayout = useThemeStore(s => s.contentLayout);

    const { data: pages = [], isLoading } = useQuery<KnowledgePage[]>({
        queryKey: ['knowledge-pages'],
        queryFn: api.getKnowledgePages,
        refetchInterval: (query) => query.state.data?.some(p => p.status === 'INDEXING') ? 3000 : false
    });

    const handleSort = (column: 'name' | 'size') => {
        if (sortBy === column) setSortDirection(sortDirection === 'asc' ? 'desc' : 'asc');
        else { setSortBy(column); setSortDirection('asc'); }
    };

    const sortedAndFilteredPages = useMemo(() => {
        const term = searchTerm.toLowerCase();
        let filtered = pages.filter(p => {
            const matchesSearch = p.title.toLowerCase().includes(term) || p.content.toLowerCase().includes(term);
            const matchesStatus = statusFilter === 'ALL' || p.status === statusFilter || (statusFilter === 'PENDING' && !p.status);
            return matchesSearch && matchesStatus;
        });
        filtered = [...filtered].sort((a, b) => {
            let comparison = 0;
            if (sortBy === 'name') comparison = naturalCompare(a.title, b.title);
            else if (sortBy === 'size') comparison = (a.content?.length || 0) - (b.content?.length || 0);
            return sortDirection === 'asc' ? comparison : -comparison;
        });
        return filtered;
    }, [pages, searchTerm, statusFilter, sortBy, sortDirection]);

    const stats = useMemo(() => ({
        totalFiles: pages.length,
        indexedCount: pages.filter(p => p.status === 'SUCCESS').length,
        errorCount: pages.filter(p => p.status === 'FAILED').length,
        sizeInKB: (pages.reduce((acc, p) => acc + (p.content?.length || 0), 0) / 1024).toFixed(2)
    }), [pages]);

    const saveMutation = useMutation({
        mutationFn: (data: KnowledgePage) => api.saveKnowledgePage(data),
        onSuccess: () => { queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }); setEditingId(null); toast.success('Страница сохранена'); },
        onError: (e: Error) => toast.error(`Ошибка: ${e.message}`)
    });

    const deleteMutation = useMutation({
        mutationFn: (id: string) => api.deleteKnowledgePage(id),
        onSuccess: () => { queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }); toast.success('Страница удалена'); }
    });

    const handleBulkDelete = useCallback(() => {
        if (selectedIds.size === 0) { toast('Выберите элементы для удаления'); return; }
        if (confirm(`Удалить ${selectedIds.size} выбранных страниц?`)) {
            Promise.all(Array.from(selectedIds).map(id => api.deleteKnowledgePage(id)))
                .then(() => { queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }); setSelectedIds(new Set()); toast.success(`${selectedIds.size} страниц удалено`); })
                .catch(() => toast.error('Ошибка при удалении'));
        }
    }, [selectedIds, queryClient]);

    const handleBulkReindex = useCallback(() => {
        if (selectedIds.size === 0) { toast('Выберите элементы для переиндексации'); return; }
        if (confirm(`Переиндексировать ${selectedIds.size} выбранных страниц?`)) {
            api.reindexKnowledgePages(Array.from(selectedIds))
                .then(() => { queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }); setSelectedIds(new Set()); toast.success(`${selectedIds.size} страниц поставлено в очередь`); })
                .catch(() => toast.error('Ошибка при переиндексации'));
        }
    }, [selectedIds, queryClient]);

    const handleDownloadSelected = useCallback(() => {
        if (selectedIds.size === 0) { toast('Выберите элементы для скачивания'); return; }
        pages.filter(p => selectedIds.has(p.id!)).forEach(page => {
            const blob = new Blob([page.content], { type: 'text/plain' });
            const url = URL.createObjectURL(blob);
            const link = document.createElement('a');
            link.href = url;
            link.download = `${page.title.replace(/[<>"/\\|?*]/g, '_')}.txt`;
            document.body.appendChild(link);
            link.click();
            document.body.removeChild(link);
            URL.revokeObjectURL(url);
        });
        toast.success(`${selectedIds.size} страниц скачано`);
    }, [selectedIds, pages]);

    const handleReindexFailed = useCallback(() => {
        const failedIds = pages.filter(p => selectedIds.has(p.id!) && p.status === 'FAILED').map(p => p.id!);
        if (failedIds.length === 0) { toast('Среди выбранных нет записей со статусом "Ошибка"'); return; }
        if (confirm(`Переиндексировать ${failedIds.length} записей со статусом "Ошибка"?`)) {
            api.reindexKnowledgePages(failedIds)
                .then(() => { queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }); setSelectedIds(new Set()); toast.success(`${failedIds.length} записей поставлено в очередь`); })
                .catch(() => toast.error('Ошибка при переиндексации'));
        }
    }, [selectedIds, pages, queryClient]);

    const hasSelectedFailed = useMemo(() => pages.filter(p => selectedIds.has(p.id!)).some(p => p.status === 'FAILED'), [selectedIds, pages]);
    const isIndeterminate = selectedIds.size > 0 && selectedIds.size < sortedAndFilteredPages.length;
    const isAllSelected = sortedAndFilteredPages.length > 0 && selectedIds.size === sortedAndFilteredPages.length;
    const headerCheckboxRef = useCallback((node: HTMLInputElement | null) => { if (node) node.indeterminate = isIndeterminate; }, [isIndeterminate]);

    const handleCreate = useCallback(() => { setEditingId('new'); setTitle(''); setContent(''); }, []);
    const handleSelectAll = useCallback(() => {
        if (selectedIds.size === sortedAndFilteredPages.length) setSelectedIds(new Set());
        else setSelectedIds(new Set(sortedAndFilteredPages.map(p => p.id!)));
    }, [selectedIds.size, sortedAndFilteredPages]);
    const handleSelectRow = useCallback((id: string) => {
        const newSelected = new Set(selectedIds);
        if (newSelected.has(id)) newSelected.delete(id);
        else newSelected.add(id);
        setSelectedIds(newSelected);
    }, [selectedIds]);

    const statusOptions = [
        { value: 'ALL', label: 'Все статусы' },
        { value: 'SUCCESS', label: 'Готов' },
        { value: 'INDEXING', label: 'Индексация' },
        { value: 'FAILED', label: 'Ошибка' },
        { value: 'PENDING', label: 'Ожидание' }
    ];

    const handleOpenConfig = useCallback(() => setIsConfigOpen(true), []);
    const handleCloseConfig = useCallback(() => setIsConfigOpen(false), []);

    useEffect(() => {
        if (!editingId) {
            setPageTitle('База знаний');
            setToolbar(<KnowledgePageToolbar onCreate={handleCreate} />);
        } else { setPageTitle(null); setToolbar(null); }
        return () => { setToolbar(null); setPageTitle(null); };
    }, [editingId, setPageTitle, setToolbar, handleCreate, handleOpenConfig]);

    const handleSave = () => {
        if (!title.trim()) return toast.error('Пожалуйста, введите заголовок');
        saveMutation.mutate({ id: editingId === 'new' ? undefined : editingId!, title, content });
    };

    if (editingId !== null) {
        return (
            <div className={styles.editorContainer}>
                <div className={styles.editorHeader}>
                    <button className={styles.iconBtn} onClick={() => setEditingId(null)} title="Назад"><ArrowLeft size={20}/></button>
                    <input className={styles.titleInput} value={title} onChange={e => setTitle(e.target.value)} placeholder="Назовите вашу страницу..." autoFocus />
                    <button className={styles.saveBtn} onClick={handleSave} disabled={saveMutation.isPending}>
                        {saveMutation.isPending ? <Loader2 size={18} className="animate-spin" /> : <Save size={18}/>}
                        <span>Сохранить</span>
                    </button>
                </div>
                <textarea className={`${styles.markdownArea} customScrollbar`} value={content} onChange={e => setContent(e.target.value)} placeholder="Текст в формате Markdown..." />
            </div>
        );
    }

    const containerClass = `${styles.pageContainer} ${contentLayout === 'centered' ? styles.centeredLayout : ''}`;

    return (
        <div className={containerClass}>
            <div className={styles.filterBar}>
                <div className={styles.filterLeft}>
                    <select className={styles.statusFilter} value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
                        {statusOptions.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                    </select>
                    <Tooltip content={selectedIds.size > 0 ? `Скачать ${selectedIds.size} выбранных` : 'Выберите элементы для скачивания'} position="top">
                        <button className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${styles.bulkDownloadBtn} ${selectedIds.size > 0 ? styles.bulkDownloadActive : ''}`} onClick={handleDownloadSelected}>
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
                    <button className={styles.configBtn} onClick={handleOpenConfig}>
                        <Settings size={18} />
                        <span>Конфигурация</span>
                    </button>
                </div>
            </div>
            <div className={`${styles.listWrapper} customScrollbar`}>
                <div role="grid" className={styles.grid}>
                    <div role="row" className={styles.headerRow}>
                        <div role="columnheader" className={`${styles.headerCell} ${styles.checkboxCell}`}>
                            <input ref={headerCheckboxRef} type="checkbox" className={styles.checkbox} checked={isAllSelected} onChange={handleSelectAll} />
                        </div>
                        <div role="columnheader" className={`${styles.headerCell} ${styles.sortableHeader}`} onClick={() => handleSort('name')}>
                            <span>Имя</span>{sortBy === 'name' && (sortDirection === 'asc' ? <ChevronUp size={14} /> : <ChevronDown size={14} />)}
                        </div>
                        <div role="columnheader" className={styles.headerCell}>Содержимое</div>
                        <div role="columnheader" className={`${styles.headerCell} ${styles.sortableHeader}`} onClick={() => handleSort('size')}>
                            <span>Размер</span>{sortBy === 'size' && (sortDirection === 'asc' ? <ChevronUp size={14} /> : <ChevronDown size={14} />)}
                        </div>
                        <div role="columnheader" className={styles.headerCell}>Статус</div>
                        <div role="columnheader" className={styles.headerCell}></div>
                    </div>
                    {isLoading ? <div className={styles.centered}><Loader2 className="animate-spin" size={32} /></div> :
                        sortedAndFilteredPages.length > 0 ? sortedAndFilteredPages.map(p => (
                            <KnowledgeRow key={p.id} page={p} isSelected={selectedIds.has(p.id!)} onSelect={(e) => { e.stopPropagation(); handleSelectRow(p.id!); }}
                                onClick={() => { setEditingId(p.id!); setTitle(p.title); setContent(p.content); }}
                                onEdit={() => { setEditingId(p.id!); setTitle(p.title); setContent(p.content); }}
                                onDelete={() => { if(confirm(`Удалить страницу "${p.title}"?`)) deleteMutation.mutate(p.id!); }} />
                        )) : <div className={styles.centered}>{searchTerm ? 'Ничего не найдено' : 'База знаний пуста'}</div>}
                </div>
            </div>
            <div className={styles.footer}>
                <span className={styles.footerItem}>Размер: {stats.sizeInKB} KB</span>
                <div className={styles.footerRight}>
                    <span className={styles.footerItem}>Файлы: {stats.totalFiles}</span>
                    <span className={styles.footerItem}>Индексировано: {stats.indexedCount}</span>
                    <span className={styles.footerItem}>Ошибка: {stats.errorCount}</span>
                </div>
            </div>
            <KnowledgeConfigPanel isOpen={isConfigOpen} onClose={handleCloseConfig} />
        </div>
    );
};
