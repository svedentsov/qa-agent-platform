import type { ProjectSidebarDropPlacement } from '../../../components/project-sidebar';
import type { UnifiedItem } from '../types';
import { naturalCompare } from '../utils';

export const TREE_SCROLL_STORAGE_PREFIX = 'knowledge-tree-scroll:';
export const TREE_COLLAPSED_STORAGE_PREFIX = 'knowledge-tree-collapsed:';

const TREE_SORT_STEP = 10;

export type SourceFilePageMap = Map<string, UnifiedItem & { sourceFileId: string }>;
export interface KnowledgeTreeSiblingOrder {
  nodeIds: string[];
  sortOrder: number;
}
export type KnowledgeTreeMovePlan =
  | { status: 'skip' }
  | { status: 'invalid-file-parent' }
  | { status: 'inside-own-branch' }
  | {
    status: 'ready';
    draggedNodeId: string;
    parentId: string | null;
    siblingOrder: KnowledgeTreeSiblingOrder;
  };

export const toSidebarId = (item: UnifiedItem) => (
  item.treeNodeId ? `tree:${item.treeNodeId}` : `${item.type}:${item.id}`
);

export const getNodeParentId = (item?: UnifiedItem | null) => item?.parentTreeNodeId ?? null;

export const readCollapsedTreeNodeIds = (storageKey: string) => {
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

export const saveCollapsedTreeNodeIds = (storageKey: string, collapsedIds: Set<string>) => {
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

export const buildVisibleKnowledgeTreeItems = (items: UnifiedItem[]) => {
  if (items.some((item) => item.treeNodeId)) {
    return items;
  }

  return [...items].sort((a, b) => {
    if (a.type !== b.type) {
      return a.type === 'page' ? -1 : 1;
    }
    return naturalCompare(a.title, b.title);
  });
};

export const buildPageBySourceFileId = (visibleItems: UnifiedItem[]): SourceFilePageMap => {
  const pages = visibleItems.filter(
    (item): item is UnifiedItem & { sourceFileId: string } => item.type === 'page' && Boolean(item.sourceFileId),
  );
  const byFileId: SourceFilePageMap = new Map();
  pages.forEach((item) => {
    if (!byFileId.has(item.sourceFileId)) {
      byFileId.set(item.sourceFileId, item);
    }
  });
  return byFileId;
};

export const buildPageNodeIdsWithChildren = (visibleItems: UnifiedItem[]) => {
  const parentNodeIds = new Set<string>();

  visibleItems.forEach((item) => {
    if (item.type === 'page' && item.parentTreeNodeId) {
      parentNodeIds.add(item.parentTreeNodeId);
    }
  });

  return parentNodeIds;
};

export const buildParentByTreeNodeId = (visibleItems: UnifiedItem[]) => {
  return new Map(
    visibleItems
      .filter((item) => item.treeNodeId)
      .map((item) => [item.treeNodeId!, item.parentTreeNodeId ?? null]),
  );
};

export const buildDisplayedKnowledgeTreeItems = (
  visibleItems: UnifiedItem[],
  collapsedTreeNodeIds: Set<string>,
  parentByTreeNodeId: Map<string, string | null>,
) => {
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
};

export const isTreeNodeInsideBranch = (
  candidateParentId: string | null,
  branchRootId: string,
  parentByTreeNodeId: Map<string, string | null>,
) => {
  let currentParentId = candidateParentId;

  while (currentParentId) {
    if (currentParentId === branchRootId) {
      return true;
    }
    currentParentId = parentByTreeNodeId.get(currentParentId) ?? null;
  }

  return false;
};

export const buildSiblingNodeOrder = (
  items: UnifiedItem[],
  parentId: string | null,
  draggedNodeId: string,
  insertIndex: number,
): KnowledgeTreeSiblingOrder => {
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

export const buildTreeMovePlan = (
  visibleItems: UnifiedItem[],
  draggedItem: UnifiedItem | undefined,
  targetItem: UnifiedItem | null,
  placement: ProjectSidebarDropPlacement,
  parentByTreeNodeId: Map<string, string | null>,
): KnowledgeTreeMovePlan => {
  const draggedNodeId = draggedItem?.treeNodeId;

  if (!draggedItem || !draggedNodeId) {
    return { status: 'skip' };
  }

  let parentId: string | null = null;
  let siblingInsertIndex = 0;

  if (placement === 'inside') {
    if (!targetItem?.treeNodeId || targetItem.type === 'file') {
      return { status: 'invalid-file-parent' };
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

  if (parentId === draggedNodeId || isTreeNodeInsideBranch(parentId, draggedNodeId, parentByTreeNodeId)) {
    return { status: 'inside-own-branch' };
  }

  return {
    status: 'ready',
    draggedNodeId,
    parentId,
    siblingOrder: buildSiblingNodeOrder(visibleItems, parentId, draggedNodeId, siblingInsertIndex),
  };
};

