import React, { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Home, Loader2, Save } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import { Button, ModalOverlay } from '../../../components';
import { NavigationList } from '../../../components/navigation-list';
import type { NavigationListEntry } from '../../../components/navigation-list';
import { ScrollOverlay } from '../../../components/scroll';
import { ProjectSidebarHeader } from '../../../components/project-sidebar/molecules/ProjectSidebarHeader';
import { useKnowledgeRouteTransition } from '../hooks/useKnowledgeRouteTransition';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { UnifiedItem } from '../types';
import * as knowledgeApi from '../api/knowledgeApi';
import { MovePageToSpaceModal } from './MovePageToSpaceModal';
import { KnowledgeSpacesNav } from './KnowledgeSpacesNav';
import { buildKnowledgeSidebarItems } from './knowledgeTreeSidebarItems';
import { useKnowledgeTreePageActions } from './useKnowledgeTreePageActions';
import {
  TREE_COLLAPSED_STORAGE_PREFIX,
  TREE_SCROLL_STORAGE_PREFIX,
  buildDisplayedKnowledgeTreeItems,
  buildPageBySourceFileId,
  buildPageNodeIdsWithChildren,
  buildParentByTreeNodeId,
  buildVisibleKnowledgeTreeItems,
  readCollapsedTreeNodeIds,
  saveCollapsedTreeNodeIds,
  toSidebarId,
} from './knowledgeTreeSidebarModel';
import projectSidebarStyles from '../../../components/project-sidebar/styles/ProjectSidebar.module.css';
import styles from './KnowledgeTreeSidebar.module.css';
import { getKnowledgeItemEditHref } from '../utils/knowledgeItemRoutes';

interface KnowledgeTreeSidebarProps {
  currentSpaceId?: string | null;
  items?: UnifiedItem[];
  isTreeLoading?: boolean;
  activeItemId?: string | null;
  className?: string;
  onOpenItem?: (item: UnifiedItem) => void;
  onSelectSpace?: (spaceId: string | null) => void;
  showEditActions?: boolean;
}

export const KnowledgeTreeSidebar: React.FC<KnowledgeTreeSidebarProps> = ({
  currentSpaceId,
  items = [],
  isTreeLoading = false,
  activeItemId,
  className,
  onOpenItem,
  onSelectSpace,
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
  const [contentScrollEdges, setContentScrollEdges] = useState({ top: false, bottom: false });
  const titleId = `knowledge-tree-sidebar-title-${React.useId().replace(/:/g, '')}`;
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
    return getKnowledgeItemEditHref(item);
  }, []);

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

  const sidebarItems = useMemo<NavigationListEntry[]>(() => {
    return buildKnowledgeSidebarItems({
      displayedItems,
      pageNodeIdsWithChildren,
      collapsedTreeNodeIds,
      creatingSubpageNodeId,
      deletingPageId,
      showEditActions,
      spinnerClassName: styles.spinner,
      treeToggleClassName: styles.treeToggle,
      treeToggleSpacerClassName: styles.treeToggleSpacer,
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

  const activeProgressIds = useMemo(() => {
    const progressIds = new Set<string>();

    visibleItems.forEach((item) => {
      if (item.id === deletingPageId || (item.treeNodeId && item.treeNodeId === creatingSubpageNodeId)) {
        progressIds.add(toSidebarId(item));
      }
    });

    return progressIds;
  }, [creatingSubpageNodeId, deletingPageId, visibleItems]);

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
      && visibleItems.every((item) => Boolean(item.treeNodeId) && !item.parentTreeNodeId);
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

  const filterItem = useCallback((item: NavigationListEntry, searchValue: string) => {
    const normalizedSearch = searchValue.trim().toLowerCase();
    const sourceItem = itemBySidebarId.get(item.id);
    return [
      item.title,
      typeof item.description === 'string' ? item.description : '',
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

  const updateContentScrollEdges = useCallback(() => {
    const scrollElement = contentRef.current;

    if (!scrollElement) {
      setContentScrollEdges((current) => (
        current.top || current.bottom ? { top: false, bottom: false } : current
      ));
      return;
    }

    const maxScrollTop = scrollElement.scrollHeight - scrollElement.clientHeight;
    const hasOverflow = maxScrollTop > 1;
    const nextEdges = {
      top: hasOverflow && scrollElement.scrollTop > 1,
      bottom: hasOverflow && scrollElement.scrollTop < maxScrollTop - 1,
    };

    setContentScrollEdges((current) => (
      current.top === nextEdges.top && current.bottom === nextEdges.bottom
        ? current
        : nextEdges
    ));
  }, []);

  const handleContentScroll = useCallback(() => {
    saveTreeScrollPosition();
    updateContentScrollEdges();
  }, [saveTreeScrollPosition, updateContentScrollEdges]);

  useLayoutEffect(() => {
    const frameId = window.requestAnimationFrame(() => {
      restoreTreeScrollPosition();
      updateContentScrollEdges();
    });
    return () => {
      saveTreeScrollPosition();
      window.cancelAnimationFrame(frameId);
    };
  }, [displayedItems.length, restoreTreeScrollPosition, saveTreeScrollPosition, updateContentScrollEdges]);

  useLayoutEffect(() => {
    updateContentScrollEdges();

    const scrollElement = contentRef.current;
    if (!scrollElement || typeof ResizeObserver === 'undefined') {
      return undefined;
    }

    const resizeObserver = new ResizeObserver(updateContentScrollEdges);
    resizeObserver.observe(scrollElement);
    if (scrollElement.firstElementChild instanceof Element) {
      resizeObserver.observe(scrollElement.firstElementChild);
    }

    return () => resizeObserver.disconnect();
  }, [displayedItems.length, isTreeLoading, itemSearchTerm, updateContentScrollEdges]);

  const sidebarClasses = [
    projectSidebarStyles.sidebar,
    styles.sidebar,
    className ?? '',
  ].filter(Boolean).join(' ');
  const contentFrameClasses = [
    styles.sidebarContentFrame,
    contentScrollEdges.top ? styles.sidebarContentScrolledTop : '',
    contentScrollEdges.bottom ? styles.sidebarContentScrolledBottom : '',
  ].filter(Boolean).join(' ');

  return (
    <>
      <aside className={sidebarClasses} aria-labelledby={titleId}>
        <ProjectSidebarHeader
          title="Страницы"
          titleId={titleId}
          layout="searchAction"
          searchValue={itemSearchTerm}
          onSearchChange={setItemSearchTerm}
          searchPlaceholder="Поиск страниц и файлов..."
          searchAriaLabel="Поиск в базе знаний"
          createActionLabel="Создать страницу"
          onCreate={() => navigateWithTransition('/knowledge/new')}
        />

        {onSelectSpace && (
          <div className={styles.spacesNavigation}>
            <Button
              type="button"
              variant={currentSpaceId ? 'secondary' : 'black'}
              icon={<Home size={16} />}
              iconOnly
              aria-label="Показать все страницы и файлы"
              title="Показать все страницы и файлы"
              className={styles.showAllButton}
              onClick={() => onSelectSpace(null)}
            />
            <KnowledgeSpacesNav
              currentSpaceId={currentSpaceId ?? null}
              onSelectSpace={onSelectSpace}
            />
          </div>
        )}

        <div className={contentFrameClasses}>
          <ScrollOverlay
            ref={contentRef}
            className={`${projectSidebarStyles.content} ${styles.sidebarContent}`}
            hideHorizontalScrollbar
            hideScrollbarsWhenIdle
            verticalOverlayOffsetX={0}
            verticalOverlayScope="parent"
            onScroll={handleContentScroll}
          >
            <NavigationList
              items={sidebarItems}
              isLoading={isTreeLoading}
              activeItemId={activeSidebarId}
              activeProgressIds={activeProgressIds}
              searchTerm={itemSearchTerm}
              density="compact"
              showItemActions={false}
              showItemContextMenu
              emptyLabel="Нет страниц и файлов."
              emptySearchLabel="Ничего не найдено."
              fallbackDescription="Нет описания"
              loadingLabel="Загрузка страниц"
              highlightCacheKey="knowledge-tree-sidebar"
              filterItem={filterItem}
              getItemUrl={(item) => item.href}
              onNavigate={handleSelect}
              onItemIntent={handleItemIntent}
              onReorder={canPersistTreeOrder ? handleReorder : undefined}
            />
          </ScrollOverlay>
        </div>
      </aside>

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

