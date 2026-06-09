/**
 * Страница редактора страницы/файла Базы знаний
 */
import React, { FC, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { ArrowLeft, Save, Loader2, Edit, GitBranch, SlidersHorizontal, Sparkles } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Button } from '../../../components';
import type { StartKnowledgeDecompositionRunRequest } from '../../../types';
import { KnowledgeEditor } from '../components/editor';
import { useKnowledgeEditor } from '../hooks/useKnowledgeEditor';
import { useKnowledgeTree } from '../hooks/useKnowledgeTree';
import { useKnowledgeRouteTransition } from '../hooks/useKnowledgeRouteTransition';
import { useFileUpload } from '../hooks/useFileUpload';
import { KnowledgeTreeSidebar } from '../components/KnowledgeTreeSidebar';
import { KnowledgeDecompositionConstructorPanel } from '../components/KnowledgeDecompositionConstructorPanel';
import { KnowledgeArtifactAgentPanel } from '../components/KnowledgeArtifactAgentPanel';
import { KnowledgePageHeader } from '../components/KnowledgePageHeader';
import { FileUploadProgress } from '../components/FileUploadProgress';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { UnifiedItem } from '../types';
import { getClassificationConfidenceLabel, getRequirementPriorityLabel, getRequirementTypeLabel } from '../utils/requirementMetadata';
import * as knowledgeApi from '../api/knowledgeApi';
import sharedStyles from '../styles/shared.module.css';
import styles from './KnowledgeEditorPage.module.css';

interface KnowledgeEditorPageProps {
    pageId?: string;
    fileId?: string;
    itemType?: 'page' | 'file';
    fileName?: string;
    readOnly?: boolean;
}

const DECOMPOSITION_FINAL_STATUSES = new Set(['COMPLETED', 'FAILED', 'CANCELLED']);
const DECOMPOSITION_POLL_INTERVAL_MS = 2500;
const DECOMPOSITION_MAX_POLLS = 60;
const DECOMPOSITION_STATUS_LABELS: Record<string, string> = {
    QUEUED: 'в очереди',
    RUNNING: 'выполняется',
    COMPLETED: 'завершена',
    FAILED: 'ошибка',
    CANCELLED: 'отменена',
};

const formatDecompositionStatus = (status: string) => DECOMPOSITION_STATUS_LABELS[status] ?? status;
const wait = (ms: number) => new Promise(resolve => window.setTimeout(resolve, ms));

const KnowledgeEditorPage: FC<KnowledgeEditorPageProps> = ({ pageId, fileId, itemType = 'page', fileName, readOnly = false }) => {
    const { navigateWithTransition } = useKnowledgeRouteTransition();
    const queryClient = useQueryClient();
    const [showSaveConfirmation, setShowSaveConfirmation] = useState(false);
    const [isStartingDecomposition, setIsStartingDecomposition] = useState(false);
    const [decompositionStatus, setDecompositionStatus] = useState<string | null>(null);
    const [isConstructorOpen, setIsConstructorOpen] = useState(false);
    const [isArtifactAgentOpen, setIsArtifactAgentOpen] = useState(false);
    const fileInputRef = useRef<HTMLInputElement | null>(null);
    const handleSaveRef = useRef<(contentOverride?: string) => Promise<void>>(async () => undefined);
    const [toolbarPortalTarget, setToolbarPortalTarget] = useState<HTMLDivElement | null>(null);
    
    const selectedSpaceId = useKnowledgeStore((state) => state.selectedSpaceId);
    const setSelectedSpaceId = useKnowledgeStore((state) => state.setSelectedSpaceId);
    const { uploads, uploadFilesAsync } = useFileUpload();
    
    const {
        page,
        content,
        title,
        isLoading,
        isSaving,
        isDirty,
        error,
        itemType: currentItemType,
        setContent,
        save,
        create,
    } = useKnowledgeEditor({ pageId, fileId, itemType, fileName });
    const { items: treeItems, isLoading: isTreeLoading } = useKnowledgeTree(selectedSpaceId);
    const isNewPage = currentItemType === 'page' && !pageId && !fileId;

    const refreshKnowledgeQueries = useCallback(async () => {
        await Promise.all([
            queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }),
            queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] }),
            queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] }),
            queryClient.invalidateQueries({ queryKey: ['space-pages'] }),
        ]);
    }, [queryClient]);

    const hasGeneratedFragments = useMemo(() => {
        if (currentItemType === 'file' && fileId) {
            return treeItems.some(item => (
                item.type === 'page'
                && item.sourceFileId === fileId
                && item.testModelSource
            ));
        }

        if (currentItemType === 'page' && pageId) {
            return treeItems.some(item => (
                item.type === 'page'
                && item.sourcePageId === pageId
                && item.testModelSource
            ));
        }

        return false;
    }, [currentItemType, fileId, pageId, treeItems]);

    const pollDecompositionRun = useCallback(async (runId: string) => {
        for (let attempt = 0; attempt < DECOMPOSITION_MAX_POLLS; attempt += 1) {
            await wait(DECOMPOSITION_POLL_INTERVAL_MS);
            const run = await knowledgeApi.getKnowledgeDecompositionRun(runId);
            setDecompositionStatus(run.status);
            if (!DECOMPOSITION_FINAL_STATUSES.has(run.status)) {
                continue;
            }

            await refreshKnowledgeQueries();
            if (run.status === 'COMPLETED') {
                toast.success(`Декомпозиция завершена. Создано ${run.createdCount}, обновлено ${run.updatedCount}, ошибок ${run.errorCount}`);
            } else {
                toast.error(run.errorMessage || 'Декомпозиция завершилась с ошибкой');
            }
            return;
        }
    }, [refreshKnowledgeQueries]);

    const handleStartDecomposition = useCallback(async (overrideRequest?: StartKnowledgeDecompositionRunRequest) => {
        if ((currentItemType === 'file' && !fileId) || (currentItemType === 'page' && !pageId)) {
            return;
        }

        if (hasGeneratedFragments) {
            const shouldContinue = window.confirm(
                'У источника уже есть дочерние страницы требований. Повторный запуск обновит или дополнит их без создания дубликатов.'
            );
            if (!shouldContinue) {
                return;
            }
        }

        setIsStartingDecomposition(true);
        setDecompositionStatus('QUEUED');
        try {
            const request: StartKnowledgeDecompositionRunRequest = {
                ...overrideRequest,
                spaceId: overrideRequest?.spaceId ?? page?.spaceId ?? selectedSpaceId ?? null,
            };
            const run = currentItemType === 'file'
                ? await knowledgeApi.startFileDecompositionRun(fileId!, request)
                : await knowledgeApi.startPageDecompositionRun(pageId!, request);

            setDecompositionStatus(run.status);
            toast.success('Декомпозиция запущена');
            await refreshKnowledgeQueries();
            void pollDecompositionRun(run.id);
        } catch (error) {
            const message = error instanceof Error ? error.message : 'Не удалось запустить декомпозицию';
            setDecompositionStatus(null);
            toast.error(message);
        } finally {
            setIsStartingDecomposition(false);
        }
    }, [currentItemType, fileId, hasGeneratedFragments, page?.spaceId, pageId, pollDecompositionRun, refreshKnowledgeQueries, selectedSpaceId]);
    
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

    const handleSelectSpace = useCallback((spaceId: string | null) => {
        setSelectedSpaceId(spaceId);
    }, [setSelectedSpaceId]);

    const handleOpenSpaceList = useCallback((spaceId: string | null) => {
        if (!canLeaveDocument()) return;

        setSelectedSpaceId(spaceId);
        navigateWithTransition('/knowledge');
    }, [canLeaveDocument, navigateWithTransition, setSelectedSpaceId]);

    const handleOpenAnalytics = useCallback(() => {
        if (!canLeaveDocument()) return;
        navigateWithTransition('/knowledge?view=dashboard');
    }, [canLeaveDocument, navigateWithTransition]);

    const handleCreatePage = useCallback(() => {
        if (!canLeaveDocument()) return;
        navigateWithTransition('/knowledge/new');
    }, [canLeaveDocument, navigateWithTransition]);

    const handleUploadFile = useCallback(() => {
        fileInputRef.current?.click();
    }, []);

    const handleFileInputChange = useCallback((event: React.ChangeEvent<HTMLInputElement>) => {
        if (event.target.files && event.target.files.length > 0) {
            uploadFilesAsync(Array.from(event.target.files), selectedSpaceId);
            event.target.value = '';
        }
    }, [selectedSpaceId, uploadFilesAsync]);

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
    
    const titleInputIdentity = useMemo(
        () => isNewPage ? 'page:new' : `${currentItemType}:${pageId || fileId || 'new'}`,
        [currentItemType, pageId, fileId, isNewPage]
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
        : title || (itemType === 'file' ? fileName || 'Файл' : 'Название страницы');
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
    const showKnowledgePageHeader = !readOnly;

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
                    {uploads.length > 0 && <FileUploadProgress uploads={uploads} />}

                    {showKnowledgePageHeader && (
                        <KnowledgePageHeader
                            currentSpaceId={selectedSpaceId}
                            onSelectSpace={handleSelectSpace}
                            onOpenSpace={handleOpenSpaceList}
                            onAnalyticsClick={handleOpenAnalytics}
                            onCreatePage={handleCreatePage}
                            onUploadFiles={handleUploadFile}
                        />
                    )}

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
                                ) : (
                                    <div
                                        ref={setToolbarPortalTarget}
                                        className={styles.toolbarSlot}
                                    />
                                )}
                            </div>
                            {!readOnly && isDirty && (
                                <div className={styles.documentStatusBubble} role="status" aria-live="polite">
                                    Несохранённые изменения
                                </div>
                            )}
                            {readOnly && decompositionStatus && !DECOMPOSITION_FINAL_STATUSES.has(decompositionStatus) && (
                                <div className={styles.documentStatusBubble} role="status" aria-live="polite">
                                    Декомпозиция: {formatDecompositionStatus(decompositionStatus)}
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
                                    {readOnly && currentItemType === 'page' && pageId && (
                                        <Button
                                            variant="secondary"
                                            icon={<SlidersHorizontal size={16} />}
                                            onClick={() => setIsConstructorOpen(true)}
                                            disabled={isLoading}
                                        >
                                            Декомпозировать
                                        </Button>
                                    )}
                                    {readOnly && currentItemType === 'file' && fileId && (
                                        <Button
                                            variant="secondary"
                                            icon={isStartingDecomposition ? <Loader2 size={16} className={styles.spinner} /> : <GitBranch size={16} />}
                                            onClick={() => void handleStartDecomposition()}
                                            disabled={isStartingDecomposition || isLoading}
                                        >
                                            {isStartingDecomposition ? 'Запуск...' : 'Декомпозировать'}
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
                                            key={titleInputIdentity}
                                            initialContent={editorInitialContent}
                                            onChange={handleContentChange}
                                            onSave={readOnly ? undefined : handleEditorSave}
                                            editable={!readOnly}
                                            showTableOfContents={readOnly && !isConstructorOpen}
                                            showPageTitle={currentItemType === 'file' && !readOnly}
                                            pageTitle={title}
                                            pageTitlePlaceholder={itemType === 'file' ? 'Файл' : 'Название страницы'}
                                            canEditTitle={false}
                                            toolbarPortalTarget={readOnly ? undefined : toolbarPortalTarget}
                                                    className={styles.editor}
                                                />
                                            </div>
                                        </div>

                                        {readOnly && currentItemType === 'page' && pageId && (
                                            <KnowledgeDecompositionConstructorPanel
                                                pageId={pageId}
                                                spaceId={page?.spaceId ?? selectedSpaceId ?? null}
                                                isOpen={isConstructorOpen}
                                                isPersisting={isStartingDecomposition}
                                                onClose={() => setIsConstructorOpen(false)}
                                                onPersist={handleStartDecomposition}
                                                onPersistedPreview={refreshKnowledgeQueries}
                                            />
                                        )}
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

                    <input
                        ref={fileInputRef}
                        type="file"
                        style={{ display: 'none' }}
                        onChange={handleFileInputChange}
                        multiple
                    />
                </div>
            </div>
        </div>
    );
};

export default KnowledgeEditorPage;
