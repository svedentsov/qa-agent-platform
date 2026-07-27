import { useCallback, useState, type FormEvent } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { useKnowledgeRouteTransition } from '../hooks/useKnowledgeRouteTransition';
import type { UnifiedItem } from '../types';
import * as knowledgeApi from '../api/knowledgeApi';
import { confirmAction } from '@/components/confirmation/confirmAction';

const MAX_PAGE_TITLE_LENGTH = 255;
const PAGE_TITLE_TOO_LONG_MESSAGE = 'Название не должно быть длиннее 255 символов';

interface UseKnowledgeTreePageActionsOptions {
  currentSpaceId?: string | null;
  activeItemId?: string | null;
}

export function useKnowledgeTreePageActions({
  currentSpaceId,
  activeItemId,
}: UseKnowledgeTreePageActionsOptions) {
  const queryClient = useQueryClient();
  const { navigateWithTransition } = useKnowledgeRouteTransition();
  const [creatingSubpageNodeId, setCreatingSubpageNodeId] = useState<string | null>(null);
  const [renamingPage, setRenamingPage] = useState<UnifiedItem | null>(null);
  const [renameTitle, setRenameTitle] = useState('');
  const [renameError, setRenameError] = useState('');
  const [isRenamingPage, setIsRenamingPage] = useState(false);
  const [movingPage, setMovingPage] = useState<UnifiedItem | null>(null);
  const [deletingPageId, setDeletingPageId] = useState<string | null>(null);

  const refreshKnowledgeQueries = useCallback(async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }),
      queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] }),
      queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] }),
      queryClient.invalidateQueries({ queryKey: ['space-pages'] }),
    ]);
  }, [queryClient]);

  const handleCreateSubpage = useCallback(async (parentItem: UnifiedItem) => {
    if (!parentItem.treeNodeId || parentItem.type === 'file') {
      return;
    }

    setCreatingSubpageNodeId(parentItem.treeNodeId);
    try {
      const page = await knowledgeApi.saveKnowledgePage({
        title: 'Новая подстраница',
        content: '',
        spaceId: parentItem.spaceId ?? currentSpaceId ?? undefined,
      });

      if (!page.id) {
        throw new Error('Не удалось получить ID созданной страницы.');
      }

      await knowledgeApi.createKnowledgePageTreeNode({
        spaceId: page.spaceId ?? parentItem.spaceId ?? currentSpaceId ?? null,
        parentId: parentItem.treeNodeId,
        itemType: 'PAGE',
        itemId: page.id,
        title: page.title,
      });

      await refreshKnowledgeQueries();

      toast.success('Подстраница создана');
      navigateWithTransition(`/knowledge/${page.id}/edit`);
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Не удалось создать подстраницу';
      toast.error(message);
    } finally {
      setCreatingSubpageNodeId(null);
    }
  }, [currentSpaceId, navigateWithTransition, refreshKnowledgeQueries]);

  const handleOpenRenamePageModal = useCallback((item: UnifiedItem) => {
    if (item.type !== 'page') {
      return;
    }

    setRenamingPage(item);
    setRenameTitle(item.title);
    setRenameError('');
  }, []);

  const handleOpenMovePageModal = useCallback((item: UnifiedItem) => {
    if (item.type !== 'page') {
      return;
    }

    setMovingPage(item);
  }, []);

  const handleCloseRenamePageModal = useCallback(() => {
    if (isRenamingPage) {
      return;
    }

    setRenamingPage(null);
    setRenameTitle('');
    setRenameError('');
  }, [isRenamingPage]);

  const handleRenameTitleChange = useCallback((nextTitle: string) => {
    setRenameTitle(nextTitle);
    setRenameError(nextTitle.trim().length > MAX_PAGE_TITLE_LENGTH ? PAGE_TITLE_TOO_LONG_MESSAGE : '');
  }, []);

  const handleRenamePageSubmit = useCallback(async (event?: FormEvent) => {
    event?.preventDefault();

    if (!renamingPage || renamingPage.type !== 'page') {
      return;
    }

    const trimmedTitle = renameTitle.trim();
    if (!trimmedTitle) {
      setRenameError('Название страницы обязательно');
      return;
    }

    if (trimmedTitle.length > MAX_PAGE_TITLE_LENGTH) {
      setRenameError(PAGE_TITLE_TOO_LONG_MESSAGE);
      return;
    }

    if (trimmedTitle === renamingPage.title.trim()) {
      handleCloseRenamePageModal();
      return;
    }

    setIsRenamingPage(true);
    setRenameError('');

    try {
      const updatedPage = await knowledgeApi.updateKnowledgePageTitle(renamingPage.id, { title: trimmedTitle });

      queryClient.setQueryData(['knowledgePage', renamingPage.id], updatedPage);
      await refreshKnowledgeQueries();

      toast.success('Название страницы обновлено');
      setRenamingPage(null);
      setRenameTitle('');
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Не удалось переименовать страницу';
      setRenameError(message);
      toast.error(message);
    } finally {
      setIsRenamingPage(false);
    }
  }, [handleCloseRenamePageModal, queryClient, refreshKnowledgeQueries, renameTitle, renamingPage]);

  const handleDeletePage = useCallback(async (item: UnifiedItem) => {
    if (item.type !== 'page') {
      return;
    }

    const shouldDelete = await confirmAction(`Удалить страницу "${item.title}"?`);
    if (!shouldDelete) {
      return;
    }

    setDeletingPageId(item.id);
    try {
      await knowledgeApi.deleteKnowledgePage(item.id);
      queryClient.removeQueries({ queryKey: ['knowledgePage', item.id] });
      await refreshKnowledgeQueries();
      toast.success('Страница удалена');

      if (activeItemId === item.id) {
        navigateWithTransition('/knowledge');
      }
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Не удалось удалить страницу';
      toast.error(message);
    } finally {
      setDeletingPageId(null);
    }
  }, [activeItemId, navigateWithTransition, queryClient, refreshKnowledgeQueries]);

  const handleCloseMovePageModal = useCallback(() => {
    setMovingPage(null);
  }, []);

  return {
    creatingSubpageNodeId,
    deletingPageId,
    handleCloseMovePageModal,
    handleCloseRenamePageModal,
    handleCreateSubpage,
    handleDeletePage,
    handleOpenMovePageModal,
    handleOpenRenamePageModal,
    handleRenamePageSubmit,
    handleRenameTitleChange,
    isRenamingPage,
    maxPageTitleLength: MAX_PAGE_TITLE_LENGTH,
    movingPage,
    renameError,
    renameTitle,
    renamingPage,
  };
}
