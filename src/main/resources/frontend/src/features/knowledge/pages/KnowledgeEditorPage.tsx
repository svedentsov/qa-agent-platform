/**
 * Страница редактора страницы/файла Базы знаний
 */
import React, { FC, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { ArrowLeft, Save, FileText, Loader2, Edit } from 'lucide-react';
import { useRouter } from '../../../hooks/useRouter';
import { Button, SectionHeader } from '../../../components';
import { KnowledgeEditor } from '../components/editor';
import { useKnowledgeEditor } from '../hooks/useKnowledgeEditor';
import { CollectionListSidebar } from '../components/CollectionListSidebar';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { KnowledgeCollection } from '../types/collection.types';
import sharedStyles from '../styles/shared.module.css';
import styles from './KnowledgeEditorPage.module.css';

interface KnowledgeEditorPageProps {
    pageId?: string;
    fileId?: string;
    itemType?: 'page' | 'file';
    fileName?: string;
    readOnly?: boolean;
}

const KnowledgeEditorPage: FC<KnowledgeEditorPageProps> = ({ pageId, fileId, itemType = 'page', fileName, readOnly = false }) => {
    const { navigate } = useRouter();
    const [showSaveConfirmation, setShowSaveConfirmation] = useState(false);
    const titleInputRef = useRef<HTMLInputElement | null>(null);
    const titleInputIdentityRef = useRef<string | null>(null);
    const handleSaveRef = useRef<(contentOverride?: string) => Promise<void>>(async () => undefined);
    
    // Collection store
    const selectedCollectionId = useKnowledgeStore((state) => state.selectedCollectionId);
    const setSelectedCollectionId = useKnowledgeStore((state) => state.setSelectedCollectionId);
    const setIsCollectionPanelOpen = useKnowledgeStore((state) => state.setIsCollectionPanelOpen);
    const setCollectionPanelMode = useKnowledgeStore((state) => state.setCollectionPanelMode);
    const setEditingCollectionId = useKnowledgeStore((state) => state.setEditingCollectionId);
    
    const {
        page,
        content,
        title,
        isLoading,
        isSaving,
        isDirty,
        error,
        itemType: currentItemType,
        setTitle,
        setContent,
        save,
        create,
    } = useKnowledgeEditor({ pageId, fileId, itemType, fileName });
    
    // Обработчик сохранения
    const handleSave = useCallback(async (contentOverride?: string) => {
        if (readOnly) {
            return;
        }

        if (pageId || fileId) {
            await save(contentOverride);
            setShowSaveConfirmation(true);
            setTimeout(() => setShowSaveConfirmation(false), 2000);
        } else if (itemType === 'page') {
            const newId = await create();
            if (newId) {
                navigate(`/knowledge/${newId}/edit`);
            }
        }
    }, [pageId, fileId, itemType, readOnly, save, create, navigate]);

    useLayoutEffect(() => {
        handleSaveRef.current = handleSave;
    }, [handleSave]);
    
    // Мемоизируем колбэки для предотвращения ре-рендера редактора
    const handleContentChange = useCallback((newContent: string) => {
        setContent(newContent);
    }, [setContent]);
    
    const handleEditorSave = useCallback((markdown: string) => {
        handleSaveRef.current(markdown);
    }, []);

    const handleTitleChange = useCallback((event: React.ChangeEvent<HTMLInputElement>) => {
        setTitle(event.currentTarget.value);
    }, [setTitle]);
    
    // Обработчик возврата к списку
    const handleBack = useCallback(() => {
        if (!readOnly && isDirty) {
            const confirmLeave = window.confirm(
                'У вас есть несохранённые изменения. Вы уверены, что хотите покинуть страницу?'
            );
            if (!confirmLeave) return;
        }
        navigate('/knowledge');
    }, [isDirty, navigate, readOnly]);

    const handleEdit = useCallback(() => {
        if (currentItemType === 'file' && fileId) {
            navigate(`/knowledge/files/${fileId}/edit`);
        } else if (pageId) {
            navigate(`/knowledge/${pageId}/edit`);
        }
    }, [currentItemType, fileId, pageId, navigate]);
    
    // Предупреждение при закрытии страницы с несохранёнными изменениями
    useEffect(() => {
        const handleBeforeUnload = (e: BeforeUnloadEvent) => {
            if (!readOnly && isDirty) {
                e.preventDefault();
                e.returnValue = '';
            }
        };
        
        window.addEventListener('beforeunload', handleBeforeUnload);
        return () => window.removeEventListener('beforeunload', handleBeforeUnload);
    }, [isDirty, readOnly]);
    
    // Горячие клавиши
    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            // Ctrl/Cmd + S
            if (!readOnly && (e.ctrlKey || e.metaKey) && e.key === 's') {
                e.preventDefault();
                handleSave();
            }
            // Escape
            if (e.key === 'Escape') {
                handleBack();
            }
        };
        
        window.addEventListener('keydown', handleKeyDown);
        return () => window.removeEventListener('keydown', handleKeyDown);
    }, [handleSave, handleBack, readOnly]);
    
    // Collection handlers
    const handleSelectCollection = useCallback((collectionId: string | null) => {
        setSelectedCollectionId(collectionId);
    }, [setSelectedCollectionId]);
    
    const handleCreateCollection = useCallback(() => {
        setCollectionPanelMode('create');
        setIsCollectionPanelOpen(true);
    }, [setCollectionPanelMode, setIsCollectionPanelOpen]);
    
    const handleEditCollection = useCallback((collection: KnowledgeCollection) => {
        setEditingCollectionId(collection.id);
        setCollectionPanelMode('edit');
        setIsCollectionPanelOpen(true);
    }, [setEditingCollectionId, setCollectionPanelMode, setIsCollectionPanelOpen]);
    
    // Определяем, можно ли редактировать заголовок (только для страниц)
    const canEditTitle = !readOnly && currentItemType === 'page';
    const titleInputIdentity = useMemo(
        () => `${currentItemType}:${pageId || fileId || 'new'}`,
        [currentItemType, pageId, fileId]
    );

    useLayoutEffect(() => {
        const input = titleInputRef.current;
        if (!input || !canEditTitle) {
            return;
        }

        const isSameDocument = titleInputIdentityRef.current === titleInputIdentity;
        const isEditingTitle = document.activeElement === input;

        if (!isSameDocument || !isEditingTitle) {
            input.value = title;
            titleInputIdentityRef.current = titleInputIdentity;
        }
    }, [canEditTitle, title, titleInputIdentity]);

    const handleTitleInputEvent = useCallback((event: React.SyntheticEvent<HTMLInputElement>) => {
        event.stopPropagation();
    }, []);

    const handleTitleKeyDown = useCallback((event: React.KeyboardEvent<HTMLInputElement>) => {
        const isSaveShortcut = (event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 's';
        if (event.key === 'Escape' || isSaveShortcut) {
            event.stopPropagation();
        }
    }, []);
    
    if (isLoading) {
        return (
            <div className={sharedStyles.pageContainer}>
                <div className={sharedStyles.loadingState}>
                    <Loader2 className={sharedStyles.spinner} size={32} />
                    <span>{itemType === 'file' ? 'Загрузка файла...' : 'Загрузка страницы...'}</span>
                </div>
            </div>
        );
    }
    
    return (
        <div className={sharedStyles.pageContainer}>
            <div className={sharedStyles.layout}>
                {/* Left Sidebar - Collection List */}
                <CollectionListSidebar
                    currentCollectionId={selectedCollectionId}
                    onSelectCollection={handleSelectCollection}
                    onCreateCollection={handleCreateCollection}
                    onEditCollection={handleEditCollection}
                />
                
                {/* Right Content */}
                <div className={sharedStyles.content}>
                    <div className={styles.pageContainer}>
                        <SectionHeader
                            isPageHeader
                            title={
                                <div className={styles.headerTitle}>
                                    <FileText size={24} />
                                    {canEditTitle ? (
                                        <input
                                            ref={titleInputRef}
                                            type="text"
                                            aria-label="Название страницы"
                                            defaultValue={title}
                                            onChange={handleTitleChange}
                                            onPointerDown={handleTitleInputEvent}
                                            onMouseDown={handleTitleInputEvent}
                                            onClick={handleTitleInputEvent}
                                            onKeyDown={handleTitleKeyDown}
                                            placeholder="Название страницы"
                                            className={styles.titleInput}
                                        />
                                    ) : (
                                        <span className={styles.titleStatic}>{title || (itemType === 'file' ? 'Файл' : 'Новая страница')}</span>
                                    )}
                                </div>
                            }
                            actions={
                                <div className={styles.headerActions}>
                                    {!readOnly && isDirty && (
                                        <span className={styles.dirtyIndicator}>
                                            Несохранённые изменения
                                        </span>
                                    )}
                                    {!readOnly && showSaveConfirmation && (
                                        <span className={styles.saveConfirmation}>
                                            ✓ Сохранено
                                        </span>
                                    )}
                                    <Button
                                        variant="secondary"
                                        icon={<ArrowLeft size={16} />}
                                        onClick={handleBack}
                                    >
                                        Назад
                                    </Button>
                                    {readOnly && (pageId || fileId) && (
                                        <Button
                                            variant="primary"
                                            icon={<Edit size={16} />}
                                            onClick={handleEdit}
                                        >
                                            Редактировать
                                        </Button>
                                    )}
                                    {!readOnly && (
                                        <Button
                                            variant="primary"
                                            icon={isSaving ? <Loader2 size={16} className={styles.spinner} /> : <Save size={16} />}
                                            onClick={() => handleSave()}
                                            disabled={isSaving || (!isDirty && !!(pageId || fileId))}
                                        >
                                        {isSaving ? 'Сохранение...' : 'Сохранить'}
                                        </Button>
                                    )}
                                </div>
                            }
                        />
                        
                        {error && (
                            <div className={styles.errorBanner}>
                                {error}
                            </div>
                        )}
                        
                        <div className={styles.editorContainer}>
                            <KnowledgeEditor
                                initialContent={page?.content || content || ''}
                                onChange={handleContentChange}
                                onSave={readOnly ? undefined : handleEditorSave}
                                editable={!readOnly}
                                showTableOfContents={readOnly}
                                className={styles.editor}
                            />
                        </div>
                    </div>
                </div>
            </div>
        </div>
    );
};

export default KnowledgeEditorPage;
