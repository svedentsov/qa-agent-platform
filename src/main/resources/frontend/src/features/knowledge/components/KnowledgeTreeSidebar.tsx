import React, { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Loader2, Save } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Button, ModalOverlay } from '../../../components';
import { ProjectSidebar } from '../../../components/project-sidebar';
import type { ProjectSidebarFilter, ProjectSidebarItem, ProjectSidebarMoveHandler } from '../../../components/project-sidebar';
import { useKnowledgeRouteTransition } from '../hooks/useKnowledgeRouteTransition';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { UnifiedItem } from '../types';
import * as knowledgeApi from '../api/knowledgeApi';
import { MovePageToSpaceModal } from './MovePageToSpaceModal';
import { buildKnowledgeSidebarItems } from './knowledgeTreeSidebarItems';
import { useKnowledgeTreePageActions } from './useKnowledgeTreePageActions';
import {
  TREE_COLLAPSED_STORAGE_PREFIX,
  TREE_SCROLL_STORAGE_PREFIX,
  buildDisplayedKnowledgeTreeItems,
  buildPageBySourceFileId,
  buildPageNodeIdsWithChildren,
  buildParentByTreeNodeId,
  buildTreeMovePlan,
  buildVisibleKnowledgeTreeItems,
  readCollapsedTreeNodeIds,
  saveCollapsedTreeNodeIds,
  toSidebarId,
} from './knowledgeTreeSidebarModel';
import styles from './KnowledgeTreeSidebar.module.css';

interface KnowledgeTreeSidebarProps {
  currentSpaceId?: string | null;
  items?: UnifiedItem[];
  isTreeLoading?: boolean;
  activeItemId?: string | null;
  className?: string;
  onOpenItem?: (item: UnifiedItem) => void;
  showEditActions?: boolean;
}

export const KnowledgeTreeSidebar: React.FC<KnowledgeTreeSidebarProps> = ({
  currentSpaceId,
  items = [],
  isTreeLoading = false,
  activeItemId,
  className,
  onOpenItem,
  showEditActions = true,
}) => {
  const queryClient = useQueryClient();
  const { navigateWithTransition } = useKnowledgeRouteTransition();
  const itemSearchTerm = useKnowledgeStore((state) => state.itemSearchTerm);
  const setItemSearchTerm = useKnowledgeStore((state) => state.setItemSearchTerm);
  const {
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
    maxPageTitleLength,
    movingPage,
    renameError,
    renameTitle,
    renamingPage,
  } = useKnowledgeTreePageActions({ currentSpaceId, activeItemId });
  const contentRef = useRef<HTMLDivElement>(null);
  const treeStorageScope = currentSpaceId ?? 'all';
  const treeScrollStorageKey = `${TREE_SCROLL_STORAGE_PREFIX}${treeStorageScope}`;
  const treeCollapsedStorageKey = `${TREE_COLLAPSED_STORAGE_PREFIX}${treeStorageScope}`;
  const [collapsedTreeState, setCollapsedTreeState] = useState(() => ({
    storageKey: treeCollapsedStorageKey,
    ids: readCollapsedTreeNodeIds(treeCollapsedStorageKey),
  }));
  const collapsedTreeNodeIds = collapsedTreeState.ids;

  const visibleItems = useMemo(() => buildVisibleKnowledgeTreeItems(items), [items]);
  const pageBySourceFileId = useMemo(() => buildPageBySourceFileId(visibleItems), [visibleItems]);
  const pageNodeIdsWithChildren = useMemo(() => buildPageNodeIdsWithChildren(visibleItems), [visibleItems]);
  const parentByTreeNodeId = useMemo(() => buildParentByTreeNodeId(visibleItems), [visibleItems]);
  const displayedItems = useMemo(() => (
    buildDisplayedKnowledgeTreeItems(visibleItems, collapsedTreeNodeIds, parentByTreeNodeId)
  ), [collapsedTreeNodeIds, parentByTreeNodeId, visibleItems]);

  const toggleTreeNodeCollapsed = useCallback((treeNodeId: string) => {
    setCollapsedTreeState((currentState) => {
      const nextIds = new Set(currentState.ids);
      if (nextIds.has(treeNodeId)) {
        nextIds.delete(treeNodeId);
      } else {
        nextIds.add(treeNodeId);
      }
      return { ...currentState, ids: nextIds };
    });
  }, []);

  const getOpenHref = useCallback((item: UnifiedItem) => {
    if (item.type === 'folder') {
      return '/knowledge';
    }
    if (item.type === 'page') {
      return `/knowledge/${item.id}`;
    }

    const importedPage = pageBySourceFileId.get(item.id);
    return importedPage ? `/knowledge/${importedPage.id}` : `/knowledge/files/${item.id}`;
  }, [pageBySourceFileId]);

  const getEditHref = useCallback((item: UnifiedItem) => {
    if (item.type === 'folder') {
      return '/knowledge';
    }
    if (item.type === 'page') {
      return `/knowledge/${item.id}/edit`;
    }

    const importedPage = pageBySourceFileId.get(item.id);
    return importedPage ? `/knowledge/${importedPage.id}/edit` : `/knowledge/files/${item.id}/edit`;
  }, [pageBySourceFileId]);

  const warmTreeItem = useCallback((item: UnifiedItem) => {
    if (item.type === 'folder') {
      return;
    }
    if (item.type === 'page') {
      queryClient.setQueryData(['knowledgePage', item.id], item.originalItem);
      void queryClient.prefetchQuery({
        queryKey: ['knowledgePage', item.id],
        queryFn: () => knowledgeApi.getKnowledgePageById(item.id),
        staleTime: 1000 * 60 * 5,
      });
      return;
    }

    void queryClient.prefetchQuery({
      queryKey: ['knowledgeFileContent', item.id],
      queryFn: () => knowledgeApi.getFileContent(item.id),
      staleTime: 1000 * 60 * 5,
    });
  }, [queryClient]);

  const handleOpenTreeItem = useCallback((item: UnifiedItem) => {
    if (item.type === 'folder') {
      return;
    }

    warmTreeItem(item);
    onOpenItem?.(item);
  }, [onOpenItem, warmTreeItem]);

  const handleEditTreeItem = useCallback((item: UnifiedItem) => {
    warmTreeItem(item);
    navigateWithTransition(getEditHref(item));
  }, [getEditHref, navigateWithTransition, warmTreeItem]);

  const sidebarItems = useMemo<ProjectSidebarItem[]>(() => {
    return buildKnowledgeSidebarItems({
      displayedItems,
      pageNodeIdsWithChildren,
      collapsedTreeNodeIds,
      creatingSubpageNodeId,
      deletingPageId,
      showEditActions,
      spinnerClassName: styles.spinner,
      getOpenHref,
      onOpenTreeItem: handleOpenTreeItem,
      onOpenRenamePageModal: handleOpenRenamePageModal,
      onOpenMovePageModal: handleOpenMovePageModal,
      onCreateSubpage: (item) => {
        void handleCreateSubpage(item);
      },
      onDeletePage: (item) => {
        void handleDeletePage(item);
      },
      onEditTreeItem: handleEditTreeItem,
      onToggleTreeNodeCollapsed: toggleTreeNodeCollapsed,
    });
  }, [collapsedTreeNodeIds, creatingSubpageNodeId, deletingPageId, displayedItems, getOpenHref, handleCreateSubpage, handleDeletePage, handleEditTreeItem, handleOpenMovePageModal, handleOpenRenamePageModal, handleOpenTreeItem, pageNodeIdsWithChildren, showEditActions, toggleTreeNodeCollapsed]);

  const itemBySidebarId = useMemo(() => {
    return new Map(visibleItems.map((item) => [toSidebarId(item), item]));
  }, [visibleItems]);

  const activeSidebarId = useMemo(() => {
    const activeItem = visibleItems.find((item) => item.id === activeItemId);
    return activeItem ? toSidebarId(activeItem) : null;
  }, [activeItemId, visibleItems]);

  const handleSelect = useCallback((sidebarId: string) => {
    const item = itemBySidebarId.get(sidebarId);
    if (item) {
      handleOpenTreeItem(item);

      if (
        sidebarId === activeSidebarId
        && item.type === 'page'
        && item.treeNodeId
        && pageNodeIdsWithChildren.has(item.treeNodeId)
      ) {
        toggleTreeNodeCollapsed(item.treeNodeId);
      }
    }
  }, [activeSidebarId, handleOpenTreeItem, itemBySidebarId, pageNodeIdsWithChildren, toggleTreeNodeCollapsed]);

  const handleItemIntent = useCallback((sidebarId: string) => {
    const item = itemBySidebarId.get(sidebarId);
    if (item) {
      warmTreeItem(item);
    }
  }, [itemBySidebarId, warmTreeItem]);

  const canPersistTreeOrder = useMemo(() => {
    return displayedItems.length === visibleItems.length
      && visibleItems.length > 0
      && visibleItems.every((item) => Boolean(item.treeNodeId));
  }, [displayedItems.length, visibleItems]);

  const handleReorder = useCallback(async (nextSidebarIds: string[]) => {
    const nodeIds = nextSidebarIds
      .map((sidebarId) => itemBySidebarId.get(sidebarId)?.treeNodeId)
      .filter((nodeId): nodeId is string => Boolean(nodeId));

    if (nodeIds.length !== nextSidebarIds.length) {
      return;
    }

    await knowledgeApi.reorderKnowledgePageTree(nodeIds);
    await queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree', currentSpaceId ?? null] });
  }, [currentSpaceId, itemBySidebarId, queryClient]);

  const handleMoveTreeItem = useCallback<ProjectSidebarMoveHandler>(async ({ itemId, targetId, placement }) => {
    const draggedItem = itemBySidebarId.get(itemId);
    const targetItem = targetId ? itemBySidebarId.get(targetId) : null;

    const movePlan = buildTreeMovePlan(visibleItems, draggedItem, targetItem, placement, parentByTreeNodeId);
    if (movePlan.status === 'skip') {
      return;
    }
    if (movePlan.status === 'invalid-file-parent') {
      toast.error('Нельзя создать дочерний узел для файла');
      return;
    }
    if (movePlan.status === 'inside-own-branch') {
      toast.error('Нельзя переместить узел внутрь собственной ветки');
      return;
    }

    try {
      await knowledgeApi.moveKnowledgePageTreeNode(movePlan.draggedNodeId, {
        parentId: movePlan.parentId,
        sortOrder: movePlan.siblingOrder.sortOrder,
      });
      await knowledgeApi.reorderKnowledgePageTree(movePlan.siblingOrder.nodeIds);
      await queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree', currentSpaceId ?? null] });
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Не удалось переместить страницу';
      toast.error(message);
    }
  }, [currentSpaceId, itemBySidebarId, parentByTreeNodeId, queryClient, visibleItems]);

  const filterItem = useCallback<ProjectSidebarFilter>((item, searchValue) => {
    const normalizedSearch = searchValue.trim().toLowerCase();
    const sourceItem = itemBySidebarId.get(item.id);
    return [
      item.title,
      item.description ?? '',
      sourceItem?.type === 'page' ? 'страница' : sourceItem?.type === 'file' ? 'файл' : 'раздел',
      sourceItem?.fileName ?? '',
    ].some((value) => value.toLowerCase().includes(normalizedSearch));
  }, [itemBySidebarId]);

  useEffect(() => {
    if (collapsedTreeState.storageKey === treeCollapsedStorageKey) {
      return;
    }

    setCollapsedTreeState({
      storageKey: treeCollapsedStorageKey,
      ids: readCollapsedTreeNodeIds(treeCollapsedStorageKey),
    });
  }, [collapsedTreeState.storageKey, treeCollapsedStorageKey]);

  useEffect(() => {
    if (collapsedTreeState.storageKey !== treeCollapsedStorageKey) {
      return;
    }

    saveCollapsedTreeNodeIds(treeCollapsedStorageKey, collapsedTreeNodeIds);
  }, [collapsedTreeNodeIds, collapsedTreeState.storageKey, treeCollapsedStorageKey]);

  const saveTreeScrollPosition = useCallback(() => {
    const element = contentRef.current;
    if (!element) return;

    try {
      sessionStorage.setItem(treeScrollStorageKey, String(element.scrollTop));
    } catch {
      // Ignore unavailable storage.
    }
  }, [treeScrollStorageKey]);

  const restoreTreeScrollPosition = useCallback(() => {
    const element = contentRef.current;
    if (!element) return;

    try {
      const storedValue = sessionStorage.getItem(treeScrollStorageKey);
      if (storedValue !== null) {
        element.scrollTop = Number(storedValue);
      }
    } catch {
      // Ignore unavailable storage.
    }
  }, [treeScrollStorageKey]);

  useLayoutEffect(() => {
    const frameId = window.requestAnimationFrame(restoreTreeScrollPosition);
    return () => {
      saveTreeScrollPosition();
      window.cancelAnimationFrame(frameId);
    };
  }, [displayedItems.length, restoreTreeScrollPosition, saveTreeScrollPosition]);

  return (
    <>
      <ProjectSidebar
      className={className}
      variant="docsTree"
      title="Страницы"
      items={sidebarItems}
      activeId={activeSidebarId}
      isLoading={isTreeLoading}
      searchValue={itemSearchTerm}
      onSearchChange={setItemSearchTerm}
      searchPlaceholder="Поиск страниц и файлов..."
      searchAriaLabel="Поиск в базе знаний"
      emptyText="Нет страниц и файлов."
      emptySearchText="Ничего не найдено."
      createActionLabel="Создать страницу"
      onCreate={() => navigateWithTransition('/knowledge/new')}
      onSelect={handleSelect}
      onItemIntent={handleItemIntent}
      onReorder={canPersistTreeOrder ? handleReorder : undefined}
      onMoveItem={canPersistTreeOrder ? handleMoveTreeItem : undefined}
      allowDropInto={canPersistTreeOrder}
      filterItem={filterItem}
      ariaLabel="Дерево базы знаний"
        contentRef={contentRef}
        onContentScroll={saveTreeScrollPosition}
      />

      <ModalOverlay
        isOpen={Boolean(renamingPage)}
        onClose={handleCloseRenamePageModal}
        title="Переименовать страницу"
      >
        <form className={styles.renameForm} onSubmit={handleRenamePageSubmit}>
          <label className={styles.formField} htmlFor="knowledge-page-title">
            <span>Название</span>
            <input
              id="knowledge-page-title"
              className={`${styles.formInput} ${renameError ? styles.formInputError : ''}`}
              value={renameTitle}
              onChange={(event) => handleRenameTitleChange(event.target.value)}
              maxLength={maxPageTitleLength}
              aria-invalid={Boolean(renameError)}
              disabled={isRenamingPage}
              autoFocus
            />
            {renameError && <small className={styles.formError}>{renameError}</small>}
          </label>

          <div className={styles.formFooter}>
            <Button
              type="button"
              variant="secondary"
              onClick={handleCloseRenamePageModal}
              disabled={isRenamingPage}
            >
              Отмена
            </Button>
            <Button
              type="submit"
              variant="primary"
              disabled={isRenamingPage || Boolean(renameError)}
              icon={isRenamingPage ? <Loader2 size={16} className={styles.spinner} /> : <Save size={16} />}
            >
              {isRenamingPage ? 'Сохранение...' : 'Сохранить'}
            </Button>
          </div>
        </form>
      </ModalOverlay>

      <MovePageToSpaceModal
        isOpen={Boolean(movingPage)}
        onClose={handleCloseMovePageModal}
        item={movingPage}
        onMoved={handleCloseMovePageModal}
      />
    </>
  );
};

