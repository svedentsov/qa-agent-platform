import React, { FC, useState, useEffect, useMemo, useCallback, useRef } from 'react';
import * as ReactDOM from 'react-dom';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Book, Pencil, Trash2, ArrowLeft, Save, Loader2, CheckCircle2, AlertCircle, Clock, Trash, RefreshCw, AlertTriangle, Download, MoreVertical } from 'lucide-react';
import { api } from '../../api';
import { KnowledgePage } from '../../types';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useKnowledgeStore } from './useKnowledgeStore';
import { KnowledgePageToolbar } from './components/KnowledgePageToolbar';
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

// Компонент строки с поддержкой ПКМ на всей строке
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

    useEffect(() => {
        const handleClickOutside = (event: MouseEvent) => {
            const target = event.target as HTMLElement;
            if (!target.closest('.action-menu-root')) {
                setIsMenuOpen(false);
            }
            if (!target.closest('.dropdown-menu-root')) {
                setIsDropdownOpen(false);
            }
        };
        if (isMenuOpen || isDropdownOpen) {
            document.addEventListener('mousedown', handleClickOutside);
        }
        return () => {
            document.removeEventListener('mousedown', handleClickOutside);
            if (clickTimerRef.current) {
                clearTimeout(clickTimerRef.current);
            }
        };
    }, [isMenuOpen, isDropdownOpen]);

    const handleContextMenu = (e: React.MouseEvent) => {
        e.preventDefault();
        e.stopPropagation();

        clickCountRef.current += 1;

        if (clickCountRef.current === 1) {
            setMenuPosition({ top: e.clientY, left: e.clientX });
            setIsMenuOpen(true);
            clickTimerRef.current = setTimeout(() => {
                clickCountRef.current = 0;
            }, 500);
        } else if (clickCountRef.current >= 2) {
            if (clickTimerRef.current) {
                clearTimeout(clickTimerRef.current);
                clickTimerRef.current = null;
            }
            clickCountRef.current = 0;
            setIsMenuOpen(false);
        }
    };

    const handleDropdownToggle = (e: React.MouseEvent) => {
        e.stopPropagation();
        if (!isDropdownOpen && dropdownButtonRef.current) {
            const rect = dropdownButtonRef.current.getBoundingClientRect();
            setDropdownPosition({
                top: rect.bottom + 4,
                left: rect.right - 140
            });
        }
        setIsDropdownOpen(!isDropdownOpen);
    };

    const contextMenu = isMenuOpen ? (
        <div
            className={`${styles.actionMenuDropdown} action-menu-root`}
            style={{ top: menuPosition.top, left: menuPosition.left }}
        >
            <button
                className={styles.actionMenuItem}
                onClick={(e) => { e.stopPropagation(); onEdit(); setIsMenuOpen(false); }}
            >
                <Pencil size={14} />
                <span>Правка</span>
            </button>
            <button
                className={`${styles.actionMenuItem} ${styles.actionMenuItemDanger}`}
                onClick={(e) => { e.stopPropagation(); onDelete(); setIsMenuOpen(false); }}
            >
                <Trash2 size={14} />
                <span>Удалить</span>
            </button>
        </div>
    ) : null;

    const dropdownMenu = isDropdownOpen ? (
        <div
            className={`${styles.actionMenuDropdown} dropdown-menu-root`}
            style={{ top: dropdownPosition.top, left: dropdownPosition.left }}
        >
            <button
                className={styles.actionMenuItem}
                onClick={(e) => { e.stopPropagation(); onEdit(); setIsDropdownOpen(false); }}
            >
                <Pencil size={14} />
                <span>Правка</span>
            </button>
            <button
                className={`${styles.actionMenuItem} ${styles.actionMenuItemDanger}`}
                onClick={(e) => { e.stopPropagation(); onDelete(); setIsDropdownOpen(false); }}
            >
                <Trash2 size={14} />
                <span>Удалить</span>
            </button>
        </div>
    ) : null;

    return (
        <>
            <div
                role="row"
                className={styles.row}
                onClick={onClick}
                onContextMenu={handleContextMenu}
            >
                <div role="gridcell" className={styles.checkboxCell} onClick={onSelect}>
                    <input
                        type="checkbox"
                        className={styles.checkbox}
                        checked={isSelected}
                        onChange={() => {}}
                    />
                </div>
                <div role="gridcell" className={styles.titleCell}>
                    <div className={styles.iconWrapper}><Book size={16} /></div>
                    <span className={styles.mainTitle}>{page.title}</span>
                </div>
                <div role="gridcell" className={styles.previewCell}>{page.content}</div>
                <div role="gridcell"><StatusBadge status={page.status} error={page.errorMessage} /></div>
                <div role="gridcell" className={styles.actionsCell} onClick={(e) => e.stopPropagation()}>
                    <div className={styles.actionMenu}>
                        <button
                            ref={dropdownButtonRef}
                            className={styles.actionMenuBtn}
                            onClick={handleDropdownToggle}
                            title="Действия"
                        >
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

    const { searchTerm } = useKnowledgeStore();
    const setPageTitle = usePageTitleStore(s => s.setTitle);
    const setToolbar = usePageTitleStore(s => s.setToolbar);
    const contentLayout = useThemeStore(s => s.contentLayout);

    const { data: pages = [], isLoading } = useQuery<KnowledgePage[]>({
        queryKey: ['knowledge-pages'],
        queryFn: api.getKnowledgePages,
        refetchInterval: (query) => {
            const hasProcessing = query.state.data?.some(p => p.status === 'INDEXING');
            return hasProcessing ? 3000 : false;
        }
    });

    const filteredPages = useMemo(() => {
        const term = searchTerm.toLowerCase();
        return pages.filter(p => {
            const matchesSearch = p.title.toLowerCase().includes(term) ||
                p.content.toLowerCase().includes(term);
            const matchesStatus = statusFilter === 'ALL' || p.status === statusFilter ||
                (statusFilter === 'PENDING' && !p.status);
            return matchesSearch && matchesStatus;
        });
    }, [pages, searchTerm, statusFilter]);

    // Статистика по файлам
    const stats = useMemo(() => {
        const totalFiles = pages.length;
        const indexedCount = pages.filter(p => p.status === 'SUCCESS').length;
        const errorCount = pages.filter(p => p.status === 'FAILED').length;
        // Примерный подсчет размера (в KB)
        const totalSize = pages.reduce((acc, p) => acc + (p.content?.length || 0), 0);
        const sizeInKB = (totalSize / 1024).toFixed(2);

        return {
            totalFiles,
            indexedCount,
            errorCount,
            sizeInKB
        };
    }, [pages]);

    const saveMutation = useMutation({
        mutationFn: (data: KnowledgePage) => api.saveKnowledgePage(data),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
            setEditingId(null);
            toast.success('Страница сохранена');
        },
        onError: (e: Error) => toast.error(`Ошибка: ${e.message}`)
    });

    const deleteMutation = useMutation({
        mutationFn: (id: string) => api.deleteKnowledgePage(id),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
            toast.success('Страница удалена');
        }
    });

    const handleBulkDelete = useCallback(() => {
        if (selectedIds.size === 0) {
            toast.info('Выберите элементы для удаления');
            return;
        }
        if (confirm(`Удалить ${selectedIds.size} выбранных страниц?`)) {
            const deletePromises = Array.from(selectedIds).map(id =>
                api.deleteKnowledgePage(id)
            );
            Promise.all(deletePromises)
                .then(() => {
                    queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
                    setSelectedIds(new Set());
                    toast.success(`${selectedIds.size} страниц удалено`);
                })
                .catch(() => {
                    toast.error('Ошибка при удалении');
                });
        }
    }, [selectedIds, queryClient]);

    const handleBulkReindex = useCallback(() => {
        if (selectedIds.size === 0) {
            toast.info('Выберите элементы для переиндексации');
            return;
        }
        if (confirm(`Переиндексировать ${selectedIds.size} выбранных страниц?`)) {
            api.reindexKnowledgePages(Array.from(selectedIds))
                .then(() => {
                    queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
                    setSelectedIds(new Set());
                    toast.success(`${selectedIds.size} страниц поставлено в очередь на переиндексацию`);
                })
                .catch(() => {
                    toast.error('Ошибка при переиндексации');
                });
        }
    }, [selectedIds, queryClient]);

    const handleDownloadSelected = useCallback(() => {
        if (selectedIds.size === 0) {
            toast.info('Выберите элементы для скачивания');
            return;
        }

        const selectedPages = pages.filter(p => selectedIds.has(p.id!));

        selectedPages.forEach(page => {
            const safeTitle = page.title.replace(/[<>"/\\|?*]/g, '_');
            const blob = new Blob([page.content], { type: 'text/plain' });
            const url = URL.createObjectURL(blob);
            const link = document.createElement('a');
            link.href = url;
            link.download = `${safeTitle}.txt`;
            document.body.appendChild(link);
            link.click();
            document.body.removeChild(link);
            URL.revokeObjectURL(url);
        });

        toast.success(`${selectedIds.size} страниц скачано`);
    }, [selectedIds, pages]);

    const handleReindexFailed = useCallback(() => {
        const selectedPages = pages.filter(p => selectedIds.has(p.id!));
        const failedPages = selectedPages.filter(p => p.status === 'FAILED');
        const failedIds = failedPages.map(p => p.id!);

        if (failedIds.length === 0) {
            toast.info('Среди выбранных элементов нет записей со статусом "Ошибка"');
            return;
        }

        if (confirm(`Переиндексировать ${failedIds.length} записей со статусом "Ошибка"?`)) {
            api.reindexKnowledgePages(failedIds)
                .then(() => {
                    queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] });
                    setSelectedIds(new Set());
                    toast.success(`${failedIds.length} записей с ошибками поставлено в очередь на переиндексацию`);
                })
                .catch(() => {
                    toast.error('Ошибка при переиндексации');
                });
        }
    }, [selectedIds, pages, queryClient]);

    const hasSelectedFailed = useMemo(() => {
        const selectedPages = pages.filter(p => selectedIds.has(p.id!));
        return selectedPages.some(p => p.status === 'FAILED');
    }, [selectedIds, pages]);

    const isIndeterminate = selectedIds.size > 0 && selectedIds.size < filteredPages.length;
    const isAllSelected = filteredPages.length > 0 && selectedIds.size === filteredPages.length;

    const headerCheckboxRef = useCallback((node: HTMLInputElement | null) => {
        if (node) {
            node.indeterminate = isIndeterminate;
        }
    }, [isIndeterminate]);

    const handleCreate = useCallback(() => {
        setEditingId('new');
        setTitle('');
        setContent('');
    }, []);

    const handleSelectAll = useCallback(() => {
        if (selectedIds.size === filteredPages.length) {
            setSelectedIds(new Set());
        } else {
            setSelectedIds(new Set(filteredPages.map(p => p.id!)));
        }
    }, [selectedIds.size, filteredPages]);

    const handleSelectRow = useCallback((id: string) => {
        const newSelected = new Set(selectedIds);
        if (newSelected.has(id)) {
            newSelected.delete(id);
        } else {
            newSelected.add(id);
        }
        setSelectedIds(newSelected);
    }, [selectedIds]);

    const statusOptions = [
        { value: 'ALL', label: 'Все статусы' },
        { value: 'SUCCESS', label: 'Готов' },
        { value: 'INDEXING', label: 'Индексация' },
        { value: 'FAILED', label: 'Ошибка' },
        { value: 'PENDING', label: 'Ожидание' }
    ];

    useEffect(() => {
        if (!editingId) {
            setPageTitle('База знаний');
            setToolbar(<KnowledgePageToolbar onCreate={handleCreate} />);
        } else {
            setPageTitle(null);
            setToolbar(null);
        }
        return () => { setToolbar(null); setPageTitle(null); };
    }, [editingId, setPageTitle, setToolbar, handleCreate]);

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
                <select
                    className={styles.statusFilter}
                    value={statusFilter}
                    onChange={(e) => setStatusFilter(e.target.value)}
                >
                    {statusOptions.map(option => (
                        <option key={option.value} value={option.value}>{option.label}</option>
                    ))}
                </select>
                <button
                    className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${styles.bulkDownloadBtn} ${selectedIds.size > 0 ? styles.bulkDownloadActive : ''}`}
                    onClick={handleDownloadSelected}
                    title={selectedIds.size > 0 ? `Скачать ${selectedIds.size} выбранных` : 'Выберите элементы для скачивания'}
                >
                    <Download size={18} />
                </button>
                <button
                    className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${selectedIds.size > 0 ? styles.bulkActionActive : ''}`}
                    onClick={handleBulkReindex}
                    title={selectedIds.size > 0 ? `Переиндексировать ${selectedIds.size} выбранных` : 'Выберите элементы для переиндексации'}
                >
                    <RefreshCw size={18} />
                </button>
                <button
                    className={`${styles.bulkActionBtn} ${styles.bulkWarningBtn} ${hasSelectedFailed ? styles.bulkWarningActive : ''}`}
                    onClick={handleReindexFailed}
                    title="Переиндексировать записи с ошибками"
                >
                    <AlertTriangle size={18} />
                </button>
                <button
                    className={`${styles.bulkActionBtn} ${styles.bulkActionAlwaysEnabled} ${styles.bulkDeleteBtn} ${selectedIds.size > 0 ? styles.bulkDeleteActive : ''}`}
                    onClick={handleBulkDelete}
                    title={selectedIds.size > 0 ? `Удалить ${selectedIds.size} выбранных` : 'Выберите элементы для удаления'}
                >
                    <Trash size={18} />
                </button>
            </div>
            <div className={`${styles.listWrapper} customScrollbar`}>
                <div role="grid" className={styles.grid}>
                    <div role="row" className={styles.headerRow}>
                        <div role="columnheader" className={`${styles.headerCell} ${styles.checkboxCell}`}>
                            <input
                                ref={headerCheckboxRef}
                                type="checkbox"
                                className={styles.checkbox}
                                checked={isAllSelected}
                                onChange={handleSelectAll}
                            />
                        </div>
                        <div role="columnheader" className={styles.headerCell}>Имя</div>
                        <div role="columnheader" className={styles.headerCell}>Содержимое</div>
                        <div role="columnheader" className={styles.headerCell}>Статус</div>
                        <div role="columnheader" className={styles.headerCell}></div>
                    </div>

                    {isLoading ? (
                        <div className={styles.centered}><Loader2 className="animate-spin" size={32} /></div>
                    ) : filteredPages.length > 0 ? (
                        filteredPages.map(p => (
                            <KnowledgeRow
                                key={p.id}
                                page={p}
                                isSelected={selectedIds.has(p.id!)}
                                onSelect={(e) => { e.stopPropagation(); handleSelectRow(p.id!); }}
                                onClick={() => { setEditingId(p.id!); setTitle(p.title); setContent(p.content); }}
                                onEdit={() => { setEditingId(p.id!); setTitle(p.title); setContent(p.content); }}
                                onDelete={() => { if(confirm(`Удалить страницу "${p.title}"?`)) deleteMutation.mutate(p.id!); }}
                            />
                        ))
                    ) : (
                        <div className={styles.centered}>
                            {searchTerm ? 'Ничего не найдено' : 'База знаний пуста'}
                        </div>
                    )}
                </div>
            </div>
            <div className={styles.footer}>
                <span className={styles.footerItem}>Размер: {stats.sizeInKB} KB</span>
                <span className={styles.footerItem}>Файлы: {stats.totalFiles}</span>
                <span className={styles.footerItem}>Индексировано: {stats.indexedCount}</span>
                <span className={styles.footerItem}>Ошибка: {stats.errorCount}</span>
            </div>
        </div>
    );
};
