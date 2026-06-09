import React, { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { ExternalLink, GitBranch, Loader2, Pencil, Plus, Save, TextCursorInput, Trash2 } from 'lucide-react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Button, ModalOverlay } from '../../../components';
import { ProjectSidebar } from '../../../components/project-sidebar';
import type { ProjectSidebarFilter, ProjectSidebarItem, ProjectSidebarMoveHandler } from '../../../components/project-sidebar';
import { useKnowledgeRouteTransition } from '../hooks/useKnowledgeRouteTransition';
import { useKnowledgeStore } from '../store/useKnowledgeStore';
import { UnifiedItem } from '../types';
import { naturalCompare } from '../utils';
import { getRequirementPriorityLabel, getRequirementTypeLabel } from '../utils/requirementMetadata';
import * as knowledgeApi from '../api/knowledgeApi';
import styles from './KnowledgeTreeSidebar.module.css';

const TREE_SCROLL_STORAGE_PREFIX = 'knowledge-tree-scroll:';
const TREE_COLLAPSED_STORAGE_PREFIX = 'knowledge-tree-collapsed:';
const TREE_SORT_STEP = 10;
const MAX_PAGE_TITLE_LENGTH = 255;
const PAGE_TITLE_TOO_LONG_MESSAGE = 'Название не должно быть длиннее 255 символов';
const DECOMPOSITION_FINAL_STATUSES = new Set(['COMPLETED', 'FAILED', 'CANCELLED']);
const DECOMPOSITION_POLL_INTERVAL_MS = 2500;
const DECOMPOSITION_MAX_POLLS = 60;

interface KnowledgeTreeSidebarProps {
  currentSpaceId?: string | null;
  items?: UnifiedItem[];
  isTreeLoading?: boolean;
  activeItemId?: string | null;
  className?: string;
  onOpenItem?: (item: UnifiedItem) => void;
  showEditActions?: boolean;
}

const toSidebarId = (item: UnifiedItem) => item.treeNodeId ? `tree:${item.treeNodeId}` : `${item.type}:${item.id}`;
const getNodeParentId = (item?: UnifiedItem | null) => item?.parentTreeNodeId ?? null;
const wait = (ms: number) => new Promise(resolve => window.setTimeout(resolve, ms));

const readCollapsedTreeNodeIds = (storageKey: string) => {
  try {
    const storedValue = sessionStorage.getItem(storageKey);
    if (!storedValue) {
      return new Set<string>();
    }

    const parsedValue: unknown = JSON.parse(storedValue);
    if (!Array.isArray(parsedValue)) {
      return new Set<string>();
    }

    return new Set(parsedValue.filter((value): value is string => typeof value === 'string'));
  } catch {
    return new Set<string>();
  }
};

const saveCollapsedTreeNodeIds = (storageKey: string, collapsedIds: Set<string>) => {
  try {
    if (collapsedIds.size === 0) {
      sessionStorage.removeItem(storageKey);
      return;
    }

    sessionStorage.setItem(storageKey, JSON.stringify(Array.from(collapsedIds)));
  } catch {
    // Ignore unavailable storage.
  }
};

const buildSiblingNodeOrder = (
  items: UnifiedItem[],
  parentId: string | null,
  draggedNodeId: string,
  insertIndex: number,
) => {
  const siblingNodeIds = items
    .filter((item) => item.treeNodeId && getNodeParentId(item) === parentId && item.treeNodeId !== draggedNodeId)
    .sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0))
    .map((item) => item.treeNodeId!);

  const normalizedIndex = Math.max(0, Math.min(insertIndex, siblingNodeIds.length));
  siblingNodeIds.splice(normalizedIndex, 0, draggedNodeId);

  return {
    nodeIds: siblingNodeIds,
    sortOrder: normalizedIndex * TREE_SORT_STEP,
  };
};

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
  const [creatingSubpageNodeId, setCreatingSubpageNodeId] = useState<string | null>(null);
  const [renamingPage, setRenamingPage] = useState<UnifiedItem | null>(null);
  const [renameTitle, setRenameTitle] = useState('');
  const [renameError, setRenameError] = useState('');
  const [isRenamingPage, setIsRenamingPage] = useState(false);
  const [decomposingItemId, setDecomposingItemId] = useState<string | null>(null);
  const [deletingPageId, setDeletingPageId] = useState<string | null>(null);
  const contentRef = useRef<HTMLDivElement>(null);
  const treeStorageScope = currentSpaceId ?? 'all';
  const treeScrollStorageKey = `${TREE_SCROLL_STORAGE_PREFIX}${treeStorageScope}`;
  const treeCollapsedStorageKey = `${TREE_COLLAPSED_STORAGE_PREFIX}${treeStorageScope}`;
  const [collapsedTreeState, setCollapsedTreeState] = useState(() => ({
    storageKey: treeCollapsedStorageKey,
    ids: readCollapsedTreeNodeIds(treeCollapsedStorageKey),
  }));
  const collapsedTreeNodeIds = collapsedTreeState.ids;

  const visibleItems = useMemo(() => {
    if (items.some((item) => item.treeNodeId)) {
      return items;
    }

    return [...items].sort((a, b) => {
      if (a.type !== b.type) {
        return a.type === 'page' ? -1 : 1;
      }
      return naturalCompare(a.title, b.title);
    });
  }, [items]);

  const pageBySourceFileId = useMemo(() => {
    const pages = visibleItems.filter(
      (item): item is UnifiedItem & { sourceFileId: string } => item.type === 'page' && Boolean(item.sourceFileId)
    );
    const byFileId = new Map<string, UnifiedItem & { sourceFileId: string }>();
    pages.forEach((item) => {
      const existing = byFileId.get(item.sourceFileId);
      if (!existing || item.sourceFragmentType === 'FULL_FILE') {
        byFileId.set(item.sourceFileId, item);
      }
    });
    return byFileId;
  }, [visibleItems]);

  const pageNodeIdsWithChildren = useMemo(() => {
    const parentNodeIds = new Set<string>();

    visibleItems.forEach((item) => {
      if (item.type === 'page' && item.parentTreeNodeId) {
        parentNodeIds.add(item.parentTreeNodeId);
      }
    });

    return parentNodeIds;
  }, [visibleItems]);

  const parentByTreeNodeId = useMemo(() => {
    return new Map(
      visibleItems
        .filter((item) => item.treeNodeId)
        .map((item) => [item.treeNodeId!, item.parentTreeNodeId ?? null])
    );
  }, [visibleItems]);

  const displayedItems = useMemo(() => {
    if (collapsedTreeNodeIds.size === 0) {
      return visibleItems;
    }

    return visibleItems.filter((item) => {
      let parentId = item.parentTreeNodeId ?? null;

      while (parentId) {
        if (collapsedTreeNodeIds.has(parentId)) {
          return false;
        }
        parentId = parentByTreeNodeId.get(parentId) ?? null;
      }

      return true;
    });
  }, [collapsedTreeNodeIds, parentByTreeNodeId, visibleItems]);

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

  const refreshKnowledgeQueries = useCallback(async () => {
    await Promise.all([
      queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }),
      queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] }),
      queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] }),
      queryClient.invalidateQueries({ queryKey: ['space-pages'] }),
    ]);
  }, [queryClient]);

  const hasGeneratedFragments = useCallback((item: UnifiedItem) => {
    if (item.type === 'file') {
      return visibleItems.some(candidate => (
        candidate.type === 'page'
        && candidate.sourceFileId === item.id
        && candidate.testModelSource
      ));
    }

    if (item.type === 'page') {
      return visibleItems.some(candidate => (
        candidate.type === 'page'
        && candidate.sourcePageId === item.id
        && candidate.testModelSource
      ));
    }

    return false;
  }, [visibleItems]);

  const pollDecompositionRun = useCallback(async (runId: string, title: string) => {
    for (let attempt = 0; attempt < DECOMPOSITION_MAX_POLLS; attempt += 1) {
      await wait(DECOMPOSITION_POLL_INTERVAL_MS);
      const run = await knowledgeApi.getKnowledgeDecompositionRun(runId);
      if (!DECOMPOSITION_FINAL_STATUSES.has(run.status)) {
        continue;
      }

      await refreshKnowledgeQueries();
      if (run.status === 'COMPLETED') {
        toast.success(`Декомпозиция завершена: ${title}. Создано ${run.createdCount}, обновлено ${run.updatedCount}, ошибок ${run.errorCount}`);
      } else {
        toast.error(run.errorMessage || `Декомпозиция не завершилась: ${title}`);
      }
      return;
    }
  }, [refreshKnowledgeQueries]);

  const handleStartDecomposition = useCallback(async (item: UnifiedItem) => {
    if (item.type === 'folder') {
      return;
    }

    if (hasGeneratedFragments(item)) {
      const shouldContinue = window.confirm(
        'У источника уже есть дочерние страницы требований. Повторный запуск обновит или дополнит их без создания дубликатов.'
      );
      if (!shouldContinue) {
        return;
      }
    }

    setDecomposingItemId(item.id);
    try {
      const request = { spaceId: item.spaceId ?? currentSpaceId ?? null };
      const run = item.type === 'file'
        ? await knowledgeApi.startFileDecompositionRun(item.id, request)
        : await knowledgeApi.startPageDecompositionRun(item.id, request);

      toast.success('Декомпозиция запущена');
      await refreshKnowledgeQueries();
      void pollDecompositionRun(run.id, item.title);
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Не удалось запустить декомпозицию';
      toast.error(message);
    } finally {
      setDecomposingItemId(null);
    }
  }, [currentSpaceId, hasGeneratedFragments, pollDecompositionRun, refreshKnowledgeQueries]);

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

      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }),
        queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] }),
        queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] }),
        queryClient.invalidateQueries({ queryKey: ['space-pages'] }),
      ]);

      toast.success('Подстраница создана');
      navigateWithTransition(`/knowledge/${page.id}/edit`);
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Не удалось создать подстраницу';
      toast.error(message);
    } finally {
      setCreatingSubpageNodeId(null);
    }
  }, [currentSpaceId, navigateWithTransition, queryClient]);

  const handleOpenRenamePageModal = useCallback((item: UnifiedItem) => {
    if (item.type !== 'page') {
      return;
    }

    setRenamingPage(item);
    setRenameTitle(item.title);
    setRenameError('');
  }, []);

  const handleCloseRenamePageModal = useCallback(() => {
    if (isRenamingPage) {
      return;
    }

    setRenamingPage(null);
    setRenameTitle('');
    setRenameError('');
  }, [isRenamingPage]);

  const handleRenamePageSubmit = useCallback(async (event?: React.FormEvent) => {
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
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ['knowledge-pages'] }),
        queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree'] }),
        queryClient.invalidateQueries({ queryKey: ['knowledgeSpaces'] }),
        queryClient.invalidateQueries({ queryKey: ['space-pages'] }),
      ]);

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
  }, [handleCloseRenamePageModal, queryClient, renameTitle, renamingPage]);

  const handleDeletePage = useCallback(async (item: UnifiedItem) => {
    if (item.type !== 'page') {
      return;
    }

    const shouldDelete = window.confirm(`Удалить страницу "${item.title}"?`);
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

  const sidebarItems = useMemo<ProjectSidebarItem[]>(() => {
    return displayedItems.map((item) => {
      const hasNestedItems = item.type === 'page'
        && Boolean(item.treeNodeId && pageNodeIdsWithChildren.has(item.treeNodeId));
      const isCollapsed = Boolean(item.treeNodeId && collapsedTreeNodeIds.has(item.treeNodeId));
      const isStartingDecomposition = decomposingItemId === item.id;
      const isDeletingPage = deletingPageId === item.id;
      const itemActions = item.type === 'folder'
        ? []
        : [
          {
            key: 'open',
            label: 'Открыть',
            icon: <ExternalLink size={14} />,
            onClick: () => handleOpenTreeItem(item),
          },
          ...(item.type === 'page'
            ? [
              {
                key: 'rename',
                label: 'Переименовать',
                icon: <TextCursorInput size={14} />,
              onClick: () => handleOpenRenamePageModal(item),
            },
          ]
            : []),
          {
            key: 'decompose',
            label: isStartingDecomposition ? 'Запуск...' : 'Декомпозировать',
            icon: isStartingDecomposition
              ? <Loader2 size={14} className={styles.spinner} />
              : <GitBranch size={14} />,
            onClick: () => {
              void handleStartDecomposition(item);
            },
            disabled: isStartingDecomposition,
          },
          {
            key: 'edit',
            label: 'Редактировать',
            icon: <Pencil size={14} />,
            onClick: () => {
              warmTreeItem(item);
              navigateWithTransition(getEditHref(item));
            },
          },
          ...(item.type === 'page'
            ? [
              {
                key: 'delete',
                label: isDeletingPage ? 'Удаление...' : 'Удалить',
                icon: isDeletingPage
                  ? <Loader2 size={14} className={styles.spinner} />
                  : <Trash2 size={14} />,
                onClick: () => {
                  void handleDeletePage(item);
                },
                variant: 'danger' as const,
                disabled: isDeletingPage,
              },
            ]
            : []),
        ];
      const actions = [
        ...(item.treeNodeId && item.type !== 'file'
          ? [
            {
              key: 'create-subpage',
              label: 'Создать подстраницу',
              icon: <Plus size={14} />,
              onClick: () => {
                void handleCreateSubpage(item);
              },
              disabled: creatingSubpageNodeId === item.treeNodeId,
            },
          ]
          : []),
        ...(showEditActions ? itemActions : itemActions.filter((action) => action.key === 'open' || action.key === 'rename' || action.key === 'delete')),
      ];

      return {
        id: toSidebarId(item),
        title: item.title,
        href: getOpenHref(item),
        showIcon: false,
        depth: item.treeDepth ?? 0,
        canHaveChildren: item.type !== 'file',
        treeToggleLabel: hasNestedItems ? (isCollapsed ? 'Показать вложения' : 'Скрыть вложения') : undefined,
        treeToggleExpanded: hasNestedItems ? !isCollapsed : undefined,
        onTreeToggle: hasNestedItems && item.treeNodeId
          ? () => toggleTreeNodeCollapsed(item.treeNodeId!)
          : undefined,
        actions,
      };
    });
  }, [collapsedTreeNodeIds, creatingSubpageNodeId, decomposingItemId, deletingPageId, displayedItems, getEditHref, getOpenHref, handleCreateSubpage, handleDeletePage, handleOpenRenamePageModal, handleOpenTreeItem, handleStartDecomposition, navigateWithTransition, pageNodeIdsWithChildren, showEditActions, toggleTreeNodeCollapsed, warmTreeItem]);

  const itemBySidebarId = useMemo(() => {
    return new Map(visibleItems.map((item) => [toSidebarId(item), item]));
  }, [visibleItems]);

  const isNodeInsideBranch = useCallback((candidateParentId: string | null, branchRootId: string) => {
    let currentParentId = candidateParentId;

    while (currentParentId) {
      if (currentParentId === branchRootId) {
        return true;
      }
      currentParentId = parentByTreeNodeId.get(currentParentId) ?? null;
    }

    return false;
  }, [parentByTreeNodeId]);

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
    const draggedNodeId = draggedItem?.treeNodeId;

    if (!draggedItem || !draggedNodeId) {
      return;
    }

    let parentId: string | null = null;
    let siblingInsertIndex = 0;

    if (placement === 'inside') {
      if (!targetItem?.treeNodeId || targetItem.type === 'file') {
        toast.error('Нельзя создать дочерний узел для файла');
        return;
      }

      parentId = targetItem.treeNodeId;
      siblingInsertIndex = visibleItems.filter((item) => (
        item.treeNodeId
        && getNodeParentId(item) === parentId
        && item.treeNodeId !== draggedNodeId
      )).length;
    } else if (targetItem?.treeNodeId) {
      parentId = getNodeParentId(targetItem);
      const siblings = visibleItems
        .filter((item) => (
          item.treeNodeId
          && getNodeParentId(item) === parentId
          && item.treeNodeId !== draggedNodeId
        ))
        .sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0));
      const targetIndex = siblings.findIndex((item) => item.treeNodeId === targetItem.treeNodeId);
      siblingInsertIndex = targetIndex === -1
        ? siblings.length
        : targetIndex + (placement === 'after' ? 1 : 0);
    } else {
      parentId = null;
      siblingInsertIndex = visibleItems.filter((item) => (
        item.treeNodeId
        && getNodeParentId(item) === null
        && item.treeNodeId !== draggedNodeId
      )).length;
    }

    if (parentId === draggedNodeId || isNodeInsideBranch(parentId, draggedNodeId)) {
      toast.error('Нельзя переместить узел внутрь собственной ветки');
      return;
    }

    const siblingOrder = buildSiblingNodeOrder(visibleItems, parentId, draggedNodeId, siblingInsertIndex);

    try {
      await knowledgeApi.moveKnowledgePageTreeNode(draggedNodeId, {
        parentId,
        sortOrder: siblingOrder.sortOrder,
      });
      await knowledgeApi.reorderKnowledgePageTree(siblingOrder.nodeIds);
      await queryClient.invalidateQueries({ queryKey: ['knowledge-page-tree', currentSpaceId ?? null] });
    } catch (error) {
      const message = error instanceof Error ? error.message : 'Не удалось переместить страницу';
      toast.error(message);
    }
  }, [currentSpaceId, isNodeInsideBranch, itemBySidebarId, queryClient, visibleItems]);

  const filterItem = useCallback<ProjectSidebarFilter>((item, searchValue) => {
    const normalizedSearch = searchValue.trim().toLowerCase();
    const sourceItem = itemBySidebarId.get(item.id);
    return [
      item.title,
      item.description ?? '',
      sourceItem?.type === 'page' ? 'страница' : sourceItem?.type === 'file' ? 'файл' : 'раздел',
      sourceItem?.requirementType ? getRequirementTypeLabel(sourceItem.requirementType) : '',
      sourceItem?.requirementPriority ? getRequirementPriorityLabel(sourceItem.requirementPriority) : '',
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
              onChange={(event) => {
                const nextTitle = event.target.value;
                setRenameTitle(nextTitle);
                setRenameError(nextTitle.trim().length > MAX_PAGE_TITLE_LENGTH ? PAGE_TITLE_TOO_LONG_MESSAGE : '');
              }}
              maxLength={MAX_PAGE_TITLE_LENGTH}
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
    </>
  );
};
