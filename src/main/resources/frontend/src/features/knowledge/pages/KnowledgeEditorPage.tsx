/**
 * Страница редактора страницы/файла Базы знаний
 */
import React, { FC, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { ArrowLeft, Save, Loader2, Edit, Sparkles } from 'lucide-react';
import { Button } from '../../../components';
import { KnowledgeEditor } from '../components/editor';
import { useKnowledgeEditor } from '../hooks/useKnowledgeEditor';
import { useKnowledgeTree } from '../hooks/useKnowledgeTree';
import { useKnowledgeRouteTransition } from '../hooks/useKnowledgeRouteTransition';
import { KnowledgeTreeSidebar } from '../components/KnowledgeTreeSidebar';
import { KnowledgeArtifactAgentPanel } from '../components/KnowledgeArtifactAgentPanel';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { UnifiedItem } from '../types';
import { getClassificationConfidenceLabel, getRequirementPriorityLabel, getRequirementTypeLabel } from '../utils/requirementMetadata';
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
    const { navigateWithTransition } = useKnowledgeRouteTransition();
    const [showSaveConfirmation, setShowSaveConfirmation] = useState(false);
    const [isArtifactAgentOpen, setIsArtifactAgentOpen] = useState(false);
    const handleSaveRef = useRef<(contentOverride?: string) => Promise<void>>(async () => undefined);
    
    const selectedSpaceId = useKnowledgeStore((state) => state.selectedSpaceId);
    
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
    const { items: treeItems, isLoading: isTreeLoading } = useKnowledgeTree(selectedSpaceId);
    const isNewPage = currentItemType === 'page' && !pageId && !fileId;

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
                navigateWithTransition(`/knowledge/${newId}/edit`);
            }
        }
    }, [pageId, fileId, itemType, readOnly, save, create, navigateWithTransition]);

    useLayoutEffect(() => {
        handleSaveRef.current = handleSave;
    }, [handleSave]);
    
    // Мемоизируем колбэки для предотвращения ре-рендера редактора
    const handleContentChange = useCallback((newContent: string) => {
        setContent(newContent);
    }, [setContent]);

    const handleTitleChange = useCallback((event: React.ChangeEvent<HTMLInputElement>) => {
        setTitle(event.currentTarget.value);
    }, [setTitle]);
    
    const handleEditorSave = useCallback((markdown: string) => {
        handleSaveRef.current(markdown);
    }, []);

    const canLeaveDocument = useCallback(() => {
        if (readOnly || !isDirty) {
            return true;
        }

        return window.confirm(
            'У вас есть несохранённые изменения. Вы уверены, что хотите покинуть страницу?'
        );
    }, [isDirty, readOnly]);

    const backPath = useMemo(() => {
        if (!readOnly) {
            if (currentItemType === 'file' && fileId) {
                return `/knowledge/files/${fileId}`;
            }

            if (pageId) {
                return `/knowledge/${pageId}`;
            }
        }

        return '/knowledge';
    }, [currentItemType, fileId, pageId, readOnly]);
    
    // Обработчик возврата со страницы документа
    const handleBack = useCallback(() => {
        if (!readOnly && isDirty) {
            const confirmLeave = window.confirm(
                'У вас есть несохранённые изменения. Вы уверены, что хотите покинуть страницу?'
            );
            if (!confirmLeave) return;
        }
        navigateWithTransition(backPath);
    }, [backPath, isDirty, navigateWithTransition, readOnly]);

    const handleEdit = useCallback(() => {
        if (currentItemType === 'file' && fileId) {
            navigateWithTransition(`/knowledge/files/${fileId}/edit`);
        } else if (currentItemType === 'page' && pageId) {
            navigateWithTransition(`/knowledge/${pageId}/edit`);
        }
    }, [currentItemType, fileId, pageId, navigateWithTransition]);
    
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
    
    const handleOpenTreeItem = useCallback((item: UnifiedItem) => {
        if (!readOnly && isDirty) {
            const confirmLeave = window.confirm(
                'У вас есть несохранённые изменения. Вы уверены, что хотите покинуть страницу?'
            );
            if (!confirmLeave) return;
        }

        if (item.type === 'file') {
            const importedPages = treeItems.filter(candidate =>
                candidate.type === 'page' && candidate.sourceFileId === item.id
            );
            const importedPage = importedPages.find(candidate => candidate.sourceFragmentType === 'FULL_FILE') ?? importedPages[0];
            navigateWithTransition(importedPage ? `/knowledge/${importedPage.id}` : `/knowledge/files/${item.id}`);
            return;
        }

        navigateWithTransition(`/knowledge/${item.id}`);
    }, [isDirty, navigateWithTransition, readOnly, treeItems]);
    
    const editorIdentity = useMemo(
        () => `${readOnly ? 'view' : 'edit'}:${isNewPage ? 'page:new' : `${currentItemType}:${pageId || fileId || 'new'}`}`,
        [currentItemType, pageId, fileId, isNewPage, readOnly]
    );
    const editorInitialContent = useMemo(() => {
        if (isNewPage) {
            return '';
        }

        if (currentItemType === 'page' && page) {
            return page.content ?? '';
        }

        return content ?? '';
    }, [content, currentItemType, isNewPage, page]);
    const documentHeaderTitle = isNewPage
        ? 'Название страницы'
        : title || (currentItemType === 'file' ? fileName || 'Файл' : 'Название страницы');
    const documentTitlePlaceholder = currentItemType === 'file' ? 'Файл' : 'Название страницы';
    const showEditorPageTitle = currentItemType === 'file' && !readOnly;
    const editorPageTitle = showEditorPageTitle ? title : undefined;
    const editorPageTitlePlaceholder = showEditorPageTitle ? documentTitlePlaceholder : undefined;
    const fragmentMetadata = useMemo(() => {
        if (!page?.testModelSource) {
            return [];
        }
        const confidence = getClassificationConfidenceLabel(page.classificationConfidence);
        return [
            getRequirementTypeLabel(page.requirementType),
            getRequirementPriorityLabel(page.requirementPriority),
            confidence ? `AI ${confidence}` : null,
        ].filter((value): value is string => Boolean(value));
    }, [page?.classificationConfidence, page?.requirementPriority, page?.requirementType, page?.testModelSource]);
    return (
        <div className={sharedStyles.pageContainer}>
            <div className={sharedStyles.layout}>
                {/* Left Sidebar */}
                <KnowledgeTreeSidebar
                    className={sharedStyles.knowledgeTransitionSidebar}
                    currentSpaceId={selectedSpaceId}
                    items={treeItems}
                    isTreeLoading={isTreeLoading}
                    activeItemId={pageId ?? fileId ?? null}
                    onOpenItem={handleOpenTreeItem}
                    showEditActions={!readOnly || currentItemType === 'file'}
                />
                
                {/* Right Content */}
                <div
                    className={`${sharedStyles.content} ${sharedStyles.knowledgeTransitionContent}`}
                    data-knowledge-transition-content="true"
                >
                    <div className={styles.pageContainer}>
                        <div className={`${styles.documentHeader} ${!readOnly ? styles.documentHeaderEditing : ''}`}>
                            <div className={styles.headerTitle}>
                                {readOnly ? (
                                    <div className={styles.documentTitleStack}>
                                        <h1 className={styles.documentTitle}>{documentHeaderTitle}</h1>
                                        {fragmentMetadata.length > 0 && (
                                            <div className={styles.fragmentMetadata} aria-label="Классификация требования">
                                                {fragmentMetadata.map(metadata => (
                                                    <span key={metadata}>{metadata}</span>
                                                ))}
                                            </div>
                                        )}
                                    </div>
                                ) : currentItemType === 'page' ? (
                                    <input
                                        className={styles.documentTitleInput}
                                        value={title}
                                        onChange={handleTitleChange}
                                        placeholder={documentTitlePlaceholder}
                                        aria-label={documentTitlePlaceholder}
                                    />
                                ) : (
                                    <h1 className={styles.documentTitle}>{documentHeaderTitle}</h1>
                                )}
                            </div>
                            {!readOnly && isDirty && (
                                <div className={styles.documentStatusBubble} role="status" aria-live="polite">
                                    Несохранённые изменения
                                </div>
                            )}
                            <div className={styles.headerActions}>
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
                                    {readOnly && currentItemType === 'page' && pageId && (
                                        <Button
                                            variant="secondary"
                                            icon={<Sparkles size={16} />}
                                            onClick={() => setIsArtifactAgentOpen(true)}
                                            disabled={isLoading}
                                        >
                                            Артефактный агент
                                        </Button>
                                    )}
                                    {readOnly && ((currentItemType === 'file' && fileId) || (currentItemType === 'page' && pageId)) && (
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
                        </div>
                        <div className={styles.documentBody}>
                            {isLoading ? (
                                <div className={styles.editorLoadingState}>
                                    <Loader2 className={sharedStyles.spinner} size={32} />
                                    <span>{itemType === 'file' ? 'Загрузка файла...' : 'Загрузка страницы...'}</span>
                                </div>
                            ) : (
                                <>
                                    {error && (
                                        <div className={styles.errorBanner}>
                                            {error}
                                        </div>
                                    )}

                                    <div className={styles.editorWorkspace}>
                                        <div className={styles.editorMain}>
                                            <div className={styles.editorContainer}>
                                                <KnowledgeEditor
                                            key={editorIdentity}
                                            initialContent={editorInitialContent}
                                            onChange={handleContentChange}
                                            onSave={readOnly ? undefined : handleEditorSave}
                                            editable={!readOnly}
                                            showTableOfContents={readOnly}
                                            showPageTitle={showEditorPageTitle}
                                            pageTitle={editorPageTitle}
                                            pageTitlePlaceholder={editorPageTitlePlaceholder}
                                            canEditTitle={false}
                                                    className={styles.editor}
                                                />
                                            </div>
                                        </div>

                                        {readOnly && currentItemType === 'page' && pageId && (
                                            <KnowledgeArtifactAgentPanel
                                                pageId={pageId}
                                                isOpen={isArtifactAgentOpen}
                                                onClose={() => setIsArtifactAgentOpen(false)}
                                            />
                                        )}
                                    </div>
                                </>
                            )}
                        </div>
                    </div>
                </div>
            </div>
        </div>
    );
};

export default KnowledgeEditorPage;
