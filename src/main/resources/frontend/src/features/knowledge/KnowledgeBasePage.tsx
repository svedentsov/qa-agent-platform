import React, { FC, useState, useEffect, useMemo, useCallback } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Book, Pencil, Trash2, ArrowLeft, Save, Loader2, User, CheckCircle2, AlertCircle, Clock } from 'lucide-react';
import { api } from '../../api';
import { KnowledgePage } from '../../types';
import { usePageTitleStore } from '../../state/usePageTitleStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useKnowledgeStore } from './useKnowledgeStore';
import { KnowledgePageToolbar } from './components/KnowledgePageToolbar';
import { formatDate } from '../../utils/formatters';
import toast from 'react-hot-toast';
import styles from './KnowledgeBase.module.css';

const StatusBadge: FC<{ status?: string; error?: string }> = ({ status, error }) => {
    switch (status) {
        case 'SUCCESS':
            return <div className={`${styles.statusBadge} ${styles.statusSuccess}`} title="Страница проиндексирована и доступна AI"><CheckCircle2 size={12} /> Готов</div>;
        case 'INDEXING':
            return <div className={`${styles.statusBadge} ${styles.statusIndexing}`} title="Идет обработка текста и создание эмбеддингов"><Loader2 size={12} className="animate-spin" /> Индекс</div>;
        case 'FAILED':
            return <div className={`${styles.statusBadge} ${styles.statusFailed}`} title={error || 'Ошибка индексации'}><AlertCircle size={12} /> Ошибка</div>;
        default:
            return <div className={`${styles.statusBadge} ${styles.statusPending}`}><Clock size={12} /> Ждет</div>;
    }
};

export const KnowledgeBasePage: FC = () => {
    const queryClient = useQueryClient();
    const [editingId, setEditingId] = useState<string | null>(null);
    const [title, setTitle] = useState('');
    const [content, setContent] = useState('');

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
        return pages.filter(p =>
            p.title.toLowerCase().includes(term) ||
            p.content.toLowerCase().includes(term)
        );
    }, [pages, searchTerm]);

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

    const handleCreate = useCallback(() => {
        setEditingId('new');
        setTitle('');
        setContent('');
    }, []);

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
            <div className={`${styles.listWrapper} customScrollbar`}>
                <div role="grid" className={styles.grid}>
                    <div role="row" className={styles.headerRow}>
                        <div role="columnheader" className={styles.headerCell}>Имя</div>
                        <div role="columnheader" className={styles.headerCell}>Содержимое</div>
                        <div role="columnheader" className={styles.headerCell}>Статус</div>
                        <div role="columnheader" className={styles.headerCell}>Автор</div>
                        <div role="columnheader" className={styles.headerCell}>Дата</div>
                        <div role="columnheader" className={styles.headerCell}>Действия</div>
                    </div>

                    {isLoading ? (
                        <div className={styles.centered}><Loader2 className="animate-spin" size={32} /></div>
                    ) : filteredPages.length > 0 ? (
                        filteredPages.map(p => (
                            <div key={p.id} role="row" className={styles.row} onClick={() => { setEditingId(p.id!); setTitle(p.title); setContent(p.content); }}>
                                <div role="gridcell" className={styles.titleCell}>
                                    <div className={styles.iconWrapper}><Book size={16} /></div>
                                    <span className={styles.mainTitle}>{p.title}</span>
                                </div>
                                <div role="gridcell" className={styles.previewCell}>{p.content}</div>
                                <div role="gridcell"><StatusBadge status={p.status} error={p.errorMessage} /></div>
                                <div role="gridcell" className={styles.metaCell}><User size={14} /> {p.createdBy}</div>
                                <div role="gridcell" className={styles.metaCell}>{formatDate(p.updatedAt)}</div>
                                <div role="gridcell" className={styles.actionsCell}>
                                    <button className={styles.actionBtn} onClick={(e) => { e.stopPropagation(); setEditingId(p.id!); setTitle(p.title); setContent(p.content); }} title="Правка"><Pencil size={14}/></button>
                                    <button className={`${styles.actionBtn} ${styles.deleteBtn}`} onClick={(e) => { e.stopPropagation(); if(confirm(`Удалить страницу "${p.title}"?`)) deleteMutation.mutate(p.id!); }} title="Удалить"><Trash2 size={14}/></button>
                                </div>
                            </div>
                        ))
                    ) : (
                        <div className={styles.centered}>
                            {searchTerm ? 'Ничего не найдено' : 'База знаний пуста'}
                        </div>
                    )}
                </div>
            </div>
        </div>
    );
};
