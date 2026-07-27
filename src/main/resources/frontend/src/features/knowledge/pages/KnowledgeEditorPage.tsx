/**
 * Страница редактора страницы/файла Базы знаний
 */
import React, { FC, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { ArrowLeft, Save, Loader2, Edit, Share2, Trash2, X, ArrowRightLeft } from 'lucide-react';
import { Button, SidebarToggleButton } from '../../../components';
import { SidebarLayoutShell } from '../../../components/containers';
import { api } from '../../../api';
import type { KnowledgeSourceGrant } from '../types/knowledgeApiTypes';
import { KnowledgeEditor } from '../components/editor';
import { useKnowledgeEditor } from '../hooks/useKnowledgeEditor';
import { useKnowledgeTree } from '../hooks/useKnowledgeTree';
import { useKnowledgeRouteTransition } from '../hooks/useKnowledgeRouteTransition';
import { useRouter } from '../../../hooks/useRouter';
import { confirmAction } from '@/components/confirmation/confirmAction';
import { KnowledgeTreeSidebar } from '../components/KnowledgeTreeSidebar';
import { KnowledgeTraceabilityPanel } from '../components/KnowledgeTraceabilityPanel';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { UnifiedItem } from '../types';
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
    const { search } = useRouter();
    const isAttachmentView = readOnly && new URLSearchParams(search).get('view') === 'attachment';
    const [showSaveConfirmation, setShowSaveConfirmation] = useState(false);
    const [isShareOpen, setIsShareOpen] = useState(false);
    const [grantUsername, setGrantUsername] = useState('');
    const [grants, setGrants] = useState<KnowledgeSourceGrant[]>([]);
    const [isGrantLoading, setIsGrantLoading] = useState(false);
    const [grantError, setGrantError] = useState<string | null>(null);
    const [transferUsername, setTransferUsername] = useState('');
    const [pendingTransferUsername, setPendingTransferUsername] = useState<string | null>(null);
    const [isTransferLoading, setIsTransferLoading] = useState(false);
    const [transferError, setTransferError] = useState<string | null>(null);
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
        hasLoadFailure,
        itemType: currentItemType,
        setTitle,
        setContent,
        save,
        create,
    } = useKnowledgeEditor({ pageId, fileId, itemType, fileName });
    const effectiveReadOnly = readOnly || hasLoadFailure || Boolean(page && page.editable === false);
    const { items: treeItems, isLoading: isTreeLoading } = useKnowledgeTree(
        isAttachmentView ? null : selectedSpaceId
    );
    const isNewPage = currentItemType === 'page' && !pageId && !fileId;

    // Обработчик сохранения
    const handleSave = useCallback(async (contentOverride?: string) => {
        if (effectiveReadOnly) {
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
    }, [pageId, fileId, itemType, effectiveReadOnly, save, create, navigateWithTransition]);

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

    const backPath = useMemo(() => {
        if (!effectiveReadOnly) {
            if (currentItemType === 'file' && fileId) {
                return `/knowledge/files/${fileId}`;
            }

            if (pageId) {
                return `/knowledge/${pageId}`;
            }
        }

        return '/knowledge';
    }, [currentItemType, effectiveReadOnly, fileId, pageId]);
    
    // Обработчик возврата со страницы документа
    const handleBack = useCallback(async () => {
        if (!effectiveReadOnly && isDirty) {
            const confirmLeave = await confirmAction(
                'У вас есть несохранённые изменения. Вы уверены, что хотите покинуть страницу?'
            );
            if (!confirmLeave) return;
        }
        navigateWithTransition(backPath);
    }, [backPath, effectiveReadOnly, isDirty, navigateWithTransition]);

    const handleEdit = useCallback(() => {
        if (currentItemType === 'file' && fileId) {
            navigateWithTransition(`/knowledge/files/${fileId}/edit`);
        } else if (currentItemType === 'page' && pageId) {
            navigateWithTransition(`/knowledge/${pageId}/edit`);
        }
    }, [currentItemType, fileId, pageId, navigateWithTransition]);

    const loadGrants = useCallback(async () => {
        if (!pageId) return;
        setIsGrantLoading(true);
        setGrantError(null);
        try {
            setGrants(await api.getKnowledgePageGrants(pageId));
        } catch (grantLoadError) {
            setGrantError(grantLoadError instanceof Error ? grantLoadError.message : 'Не удалось загрузить доступы');
        } finally {
            setIsGrantLoading(false);
        }
    }, [pageId]);

    useEffect(() => {
        if (isShareOpen) {
            void loadGrants();
        }
    }, [isShareOpen, loadGrants]);

    const handleGrantRead = useCallback(async () => {
        if (!pageId || !grantUsername.trim()) return;
        setIsGrantLoading(true);
        setGrantError(null);
        try {
            await api.grantKnowledgePageRead(pageId, grantUsername.trim());
            setGrantUsername('');
            setGrants(await api.getKnowledgePageGrants(pageId));
        } catch (grantCreateError) {
            setGrantError(grantCreateError instanceof Error ? grantCreateError.message : 'Не удалось выдать доступ');
        } finally {
            setIsGrantLoading(false);
        }
    }, [grantUsername, pageId]);

    const handleRevokeRead = useCallback(async (granteeUserId: string) => {
        if (!pageId) return;
        setIsGrantLoading(true);
        setGrantError(null);
        try {
            await api.revokeKnowledgePageRead(pageId, granteeUserId);
            setGrants(await api.getKnowledgePageGrants(pageId));
        } catch (grantRevokeError) {
            setGrantError(grantRevokeError instanceof Error ? grantRevokeError.message : 'Не удалось отозвать доступ');
        } finally {
            setIsGrantLoading(false);
        }
    }, [pageId]);

    const closeShareDialog = useCallback(() => {
        if (isTransferLoading) return;
        setIsShareOpen(false);
        setTransferUsername('');
        setPendingTransferUsername(null);
        setTransferError(null);
    }, [isTransferLoading]);

    const handlePrepareOwnershipTransfer = useCallback(() => {
        const normalizedTarget = transferUsername.trim();
        if (!normalizedTarget) return;
        setTransferError(null);
        setPendingTransferUsername(normalizedTarget);
    }, [transferUsername]);

    const handleTransferOwnership = useCallback(async () => {
        if (!pageId || !pendingTransferUsername) return;
        setIsTransferLoading(true);
        setTransferError(null);
        try {
            await api.transferKnowledgePageOwnership(pageId, pendingTransferUsername);
            setIsShareOpen(false);
            navigateWithTransition('/knowledge');
        } catch (ownershipTransferError) {
            setTransferError(
                ownershipTransferError instanceof Error
                    ? ownershipTransferError.message
                    : 'Не удалось передать владение'
            );
        } finally {
            setIsTransferLoading(false);
        }
    }, [navigateWithTransition, pageId, pendingTransferUsername]);
    
    // Предупреждение при закрытии страницы с несохранёнными изменениями
    useEffect(() => {
        const handleBeforeUnload = (e: BeforeUnloadEvent) => {
            if (!effectiveReadOnly && isDirty) {
                e.preventDefault();
                e.returnValue = '';
            }
        };
        
        window.addEventListener('beforeunload', handleBeforeUnload);
        return () => window.removeEventListener('beforeunload', handleBeforeUnload);
    }, [effectiveReadOnly, isDirty]);
    
    // Горячие клавиши
    useEffect(() => {
        const handleKeyDown = (e: KeyboardEvent) => {
            // Ctrl/Cmd + S
            if (!effectiveReadOnly && (e.ctrlKey || e.metaKey) && e.key === 's') {
                e.preventDefault();
                handleSave();
            }
            // Escape
            if (e.key === 'Escape') {
                void handleBack();
            }
        };
        
        window.addEventListener('keydown', handleKeyDown);
        return () => window.removeEventListener('keydown', handleKeyDown);
    }, [effectiveReadOnly, handleSave, handleBack]);
    
    const handleOpenTreeItem = useCallback(async (item: UnifiedItem) => {
        if (!effectiveReadOnly && isDirty) {
            const confirmLeave = await confirmAction(
                'У вас есть несохранённые изменения. Вы уверены, что хотите покинуть страницу?'
            );
            if (!confirmLeave) return;
        }

        if (item.type === 'file') {
            const importedPages = treeItems.filter(candidate =>
                candidate.type === 'page' && candidate.sourceFileId === item.id
            );
            const importedPage = importedPages[0];
            navigateWithTransition(importedPage ? `/knowledge/${importedPage.id}` : `/knowledge/files/${item.id}`);
            return;
        }

        navigateWithTransition(`/knowledge/${item.id}`);
    }, [effectiveReadOnly, isDirty, navigateWithTransition, treeItems]);
    
    const editorIdentity = useMemo(
        () => `${effectiveReadOnly ? 'view' : 'edit'}:${isNewPage ? 'page:new' : `${currentItemType}:${pageId || fileId || 'new'}`}`,
        [currentItemType, effectiveReadOnly, pageId, fileId, isNewPage]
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
    const authoritativeFileName = useMemo(() => {
        if (currentItemType !== 'file' || !fileId) {
            return undefined;
        }

        const fileItem = treeItems.find(item => item.type === 'file' && item.id === fileId);
        return fileItem?.fileName || fileItem?.title;
    }, [currentItemType, fileId, treeItems]);
    const documentHeaderTitle = hasLoadFailure
        ? (currentItemType === 'file' ? 'Файл недоступен' : 'Страница недоступна')
        : isNewPage
        ? 'Название страницы'
        : currentItemType === 'file'
            ? authoritativeFileName || fileName || title || 'Файл'
            : title || 'Название страницы';
    const documentTitlePlaceholder = currentItemType === 'file' ? 'Файл' : 'Название страницы';
    const showEditorPageTitle = currentItemType === 'file' && !effectiveReadOnly;
    const editorPageTitle = showEditorPageTitle ? title : undefined;
    const editorPageTitlePlaceholder = showEditorPageTitle ? documentTitlePlaceholder : undefined;
    return (
        <div className={sharedStyles.pageContainer}>
            <SidebarLayoutShell
                header={(
                    <div
                        data-app-page-header="true"
                        data-page-header-layout="compact"
                        className={`${styles.documentHeader} ${!effectiveReadOnly ? styles.documentHeaderEditing : ''}`}
                    >
                        <div
                            data-app-page-header-leading="true"
                            className={styles.headerTitle}
                        >
                            <SidebarToggleButton sidebarLabel="дерево базы знаний" />
                            {effectiveReadOnly ? (
                                <div className={styles.documentTitleStack}>
                                    <h1
                                        data-app-page-header-title="true"
                                        className={styles.documentTitle}
                                    >
                                        {documentHeaderTitle}
                                    </h1>
                                </div>
                            ) : currentItemType === 'page' ? (
                                <input
                                    data-app-page-header-title="true"
                                    className={styles.documentTitleInput}
                                    value={title}
                                    onChange={handleTitleChange}
                                    placeholder={documentTitlePlaceholder}
                                    aria-label={documentTitlePlaceholder}
                                />
                            ) : (
                                <h1
                                    data-app-page-header-title="true"
                                    className={styles.documentTitle}
                                >
                                    {documentHeaderTitle}
                                </h1>
                            )}
                        </div>
                        {!effectiveReadOnly && isDirty && (
                            <div className={styles.documentStatusBubble} role="status" aria-live="polite">
                                Несохранённые изменения
                            </div>
                        )}
                        <div
                            data-app-page-header-actions="true"
                            className={styles.headerActions}
                        >
                            {!effectiveReadOnly && showSaveConfirmation && (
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
                            {!hasLoadFailure && page?.shareManageable && pageId && (
                                <Button
                                    variant="secondary"
                                    icon={<Share2 size={16} />}
                                    onClick={() => setIsShareOpen(true)}
                                >
                                    Поделиться
                                </Button>
                            )}
                            {effectiveReadOnly && !hasLoadFailure && page?.editable !== false && !isAttachmentView && ((currentItemType === 'file' && fileId) || (currentItemType === 'page' && pageId)) && (
                                <Button
                                    variant="primary"
                                    icon={<Edit size={16} />}
                                    onClick={handleEdit}
                                >
                                    Редактировать
                                </Button>
                            )}
                            {!effectiveReadOnly && (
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
                )}
                sidebar={(
                    <KnowledgeTreeSidebar
                        className={sharedStyles.knowledgeTransitionSidebar}
                        currentSpaceId={selectedSpaceId}
                        items={treeItems}
                        isTreeLoading={isTreeLoading}
                        activeItemId={pageId ?? fileId ?? null}
                        onOpenItem={handleOpenTreeItem}
                        showEditActions={!effectiveReadOnly || (currentItemType === 'file' && !isAttachmentView)}
                    />
                )}
                persistenceKey="knowledge-tree"
                workspaceClassName={sharedStyles.layout}
                contentClassName={`${sharedStyles.content} ${sharedStyles.knowledgeTransitionContent}`}
                contentProps={{ 'data-knowledge-transition-content': 'true' }}
            >
                    <div className={styles.pageContainer}>
                        <div className={styles.documentBody}>
                            {isLoading ? (
                                <div className={styles.editorLoadingState}>
                                    <Loader2 className={sharedStyles.spinner} size={32} />
                                    <span>{itemType === 'file' ? 'Загрузка файла...' : 'Загрузка страницы...'}</span>
                                </div>
                            ) : hasLoadFailure ? (
                                <div className={styles.errorBanner} role="alert">
                                    {currentItemType === 'file'
                                        ? 'Файл недоступен или у вас больше нет права его просматривать.'
                                        : 'Страница недоступна или у вас больше нет права её просматривать.'}
                                </div>
                            ) : (
                                <>
                                    {error && (
                                        <div className={styles.errorBanner} role="alert">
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
                                            onSave={effectiveReadOnly ? undefined : handleEditorSave}
                                            editable={!effectiveReadOnly}
                                            showTableOfContents={effectiveReadOnly}
                                            showPageTitle={showEditorPageTitle}
                                            pageTitle={editorPageTitle}
                                            pageTitlePlaceholder={editorPageTitlePlaceholder}
                                            canEditTitle={false}
                                                    className={styles.editor}
                                                />
                                            </div>
                                        </div>
                                    </div>
                                    {currentItemType === 'page' && pageId && (
                                        <div className={styles.traceabilitySection}>
                                            <KnowledgeTraceabilityPanel knowledgePageId={pageId} />
                                        </div>
                                    )}
                                </>
                            )}
                        </div>
                    </div>
            </SidebarLayoutShell>
            {isShareOpen && (
                <div className={styles.shareOverlay} role="presentation" onMouseDown={closeShareDialog}>
                    <section
                        className={styles.shareDialog}
                        role="dialog"
                        aria-modal="true"
                        aria-labelledby="knowledge-share-title"
                        onMouseDown={(event) => event.stopPropagation()}
                    >
                        <div className={styles.shareHeader}>
                            <div>
                                <h2 id="knowledge-share-title">Доступ к источнику</h2>
                                <p>Управляйте чтением страницы или передайте источник другому владельцу.</p>
                            </div>
                            <button
                                type="button"
                                className={styles.shareClose}
                                aria-label="Закрыть управление доступом"
                                onClick={closeShareDialog}
                            >
                                <X size={18} />
                            </button>
                        </div>
                        <div className={styles.grantForm}>
                            <label htmlFor="knowledge-grant-username">Имя пользователя</label>
                            <div className={styles.grantFormRow}>
                                <input
                                    id="knowledge-grant-username"
                                    value={grantUsername}
                                    onChange={(event) => setGrantUsername(event.currentTarget.value)}
                                    placeholder="username"
                                    autoComplete="off"
                                />
                                <Button
                                    variant="primary"
                                    onClick={() => void handleGrantRead()}
                                    disabled={isGrantLoading || !grantUsername.trim()}
                                >
                                    Выдать чтение
                                </Button>
                            </div>
                        </div>
                        {grantError && <div className={styles.grantError} role="alert">{grantError}</div>}
                        <div className={styles.grantList} aria-busy={isGrantLoading}>
                            {isGrantLoading && grants.length === 0 ? (
                                <div className={styles.grantEmpty}>Загрузка доступов…</div>
                            ) : grants.length === 0 ? (
                                <div className={styles.grantEmpty}>Явных доступов пока нет.</div>
                            ) : grants.map((grant) => (
                                <div className={styles.grantRow} key={grant.granteeUserId}>
                                    <div>
                                        <strong>{grant.displayName}</strong>
                                        <span>{grant.username}</span>
                                    </div>
                                    <button
                                        type="button"
                                        className={styles.revokeButton}
                                        aria-label={`Отозвать доступ у ${grant.username}`}
                                        onClick={() => void handleRevokeRead(grant.granteeUserId)}
                                        disabled={isGrantLoading}
                                    >
                                        <Trash2 size={16} />
                                    </button>
                                </div>
                            ))}
                        </div>
                        <div className={styles.transferSection}>
                            <div className={styles.transferHeading}>
                                <ArrowRightLeft size={17} />
                                <div>
                                    <h3>Передача владения</h3>
                                    <p>Новый владелец получит полный доступ. Ваш доступ завершится сразу после передачи.</p>
                                </div>
                            </div>
                            <label htmlFor="knowledge-transfer-username">Новый владелец</label>
                            <div className={styles.grantFormRow}>
                                <input
                                    id="knowledge-transfer-username"
                                    value={transferUsername}
                                    onChange={(event) => {
                                        setTransferUsername(event.currentTarget.value);
                                        setPendingTransferUsername(null);
                                        setTransferError(null);
                                    }}
                                    placeholder="username"
                                    autoComplete="off"
                                    disabled={isTransferLoading}
                                />
                                <Button
                                    variant="secondary"
                                    onClick={handlePrepareOwnershipTransfer}
                                    disabled={isTransferLoading || !transferUsername.trim()}
                                >
                                    Продолжить
                                </Button>
                            </div>
                            {pendingTransferUsername && (
                                <div className={styles.transferConfirmation} role="group" aria-label="Подтверждение передачи владения">
                                    <p>
                                        Передать источник пользователю <strong>{pendingTransferUsername}</strong>?
                                        История чата сохранится, но новые чтения этого источника для вас будут запрещены.
                                    </p>
                                    <div className={styles.transferActions}>
                                        <Button
                                            variant="secondary"
                                            onClick={() => setPendingTransferUsername(null)}
                                            disabled={isTransferLoading}
                                        >
                                            Отмена
                                        </Button>
                                        <Button
                                            variant="danger"
                                            onClick={() => void handleTransferOwnership()}
                                            loading={isTransferLoading}
                                        >
                                            Подтвердить передачу
                                        </Button>
                                    </div>
                                </div>
                            )}
                            {transferError && <div className={styles.grantError} role="alert">{transferError}</div>}
                        </div>
                    </section>
                </div>
            )}
        </div>
    );
};

export default KnowledgeEditorPage;

