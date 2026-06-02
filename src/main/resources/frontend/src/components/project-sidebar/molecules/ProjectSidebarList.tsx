import type { DragEvent, FC, ReactNode } from 'react';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { ProjectSidebarItem } from './ProjectSidebarItem';
import type {
  ProjectSidebarFilter,
  ProjectSidebarItemIntentHandler,
  ProjectSidebarItem as ProjectSidebarItemModel,
  ProjectSidebarMoveHandler,
  ProjectSidebarReorderHandler,
  ProjectSidebarDropPlacement,
} from '../types';
import styles from '../styles/ProjectSidebar.module.css';

const END_DROP_TARGET_ID = '__project-sidebar-drop-end__';

interface ProjectSidebarListProps {
  items: ProjectSidebarItemModel[];
  activeId?: string | null;
  searchValue: string;
  emptyText: ReactNode;
  emptySearchText: ReactNode;
  onSelect: (id: string) => void;
  onItemIntent?: ProjectSidebarItemIntentHandler;
  onReorder?: ProjectSidebarReorderHandler;
  onMoveItem?: ProjectSidebarMoveHandler;
  allowDropInto?: boolean;
  filterItem?: ProjectSidebarFilter;
}

const reorderIds = (ids: string[], draggedId: string, dropTargetId: string | null) => {
  const nextIds = [...ids];
  const fromIndex = nextIds.indexOf(draggedId);

  if (fromIndex === -1) {
    return nextIds;
  }

  nextIds.splice(fromIndex, 1);

  if (!dropTargetId) {
    nextIds.push(draggedId);
    return nextIds;
  }

  const toIndex = nextIds.indexOf(dropTargetId);
  if (toIndex === -1) {
    nextIds.push(draggedId);
    return nextIds;
  }

  nextIds.splice(toIndex, 0, draggedId);
  return nextIds;
};

const getDropPlacement = (
  event: DragEvent<HTMLElement>,
  canDropInside: boolean
): ProjectSidebarDropPlacement => {
  const rect = event.currentTarget.getBoundingClientRect();

  if (rect.height === 0) {
    return 'before';
  }

  const offset = event.clientY - rect.top;

  if (!canDropInside) {
    return offset > rect.height / 2 ? 'after' : 'before';
  }

  if (offset < rect.height / 3) {
    return 'before';
  }

  if (offset > (rect.height * 2) / 3) {
    return 'after';
  }

  return 'inside';
};

const toInsertionTargetId = (
  visibleIds: string[],
  draggedId: string,
  targetId: string | null,
  placement: ProjectSidebarDropPlacement
) => {
  if (!targetId || placement === 'inside') {
    return null;
  }

  if (placement === 'before') {
    return targetId;
  }

  const reorderIds = visibleIds.filter((id) => id !== draggedId);
  const targetIndex = reorderIds.indexOf(targetId);

  if (targetIndex === -1) {
    return null;
  }

  return reorderIds[targetIndex + 1] ?? null;
};

export const ProjectSidebarList: FC<ProjectSidebarListProps> = ({
  items,
  activeId = null,
  searchValue,
  emptyText,
  emptySearchText,
  onSelect,
  onItemIntent,
  onReorder,
  onMoveItem,
  allowDropInto = false,
  filterItem,
}) => {
  const [draggedId, setDraggedId] = useState<string | null>(null);
  const [dragOverId, setDragOverId] = useState<string | null>(null);
  const [dragOverPlacement, setDragOverPlacement] = useState<ProjectSidebarDropPlacement | null>(null);
  const [isDragging, setIsDragging] = useState(false);
  const [orderedIds, setOrderedIds] = useState<string[]>(() => items.map((item) => item.id));

  const itemsSignature = useMemo(() => items.map((item) => item.id).join('|'), [items]);
  useEffect(() => {
    setOrderedIds(items.map((item) => item.id));
  }, [itemsSignature]);

  const orderedItems = useMemo(() => {
    const itemMap = new Map(items.map((item) => [item.id, item]));
    return orderedIds
      .map((id) => itemMap.get(id))
      .filter((item): item is ProjectSidebarItemModel => Boolean(item));
  }, [items, orderedIds]);

  const isSearchActive = Boolean(searchValue.trim());
  const canReorder = Boolean(onReorder || onMoveItem) && !isSearchActive;
  const displayedItems = useMemo(() => {
    if (!isSearchActive) {
      return orderedItems;
    }

    const normalizedSearch = searchValue.trim().toLowerCase();
    return orderedItems.filter((item) => {
      if (filterItem) {
        return filterItem(item, searchValue);
      }

      return [
        item.title,
        item.description ?? '',
      ].some((value) => value.toLowerCase().includes(normalizedSearch));
    });
  }, [filterItem, isSearchActive, orderedItems, searchValue]);

  const resetDrag = useCallback(() => {
    setDraggedId(null);
    setDragOverId(null);
    setDragOverPlacement(null);
    setIsDragging(false);
  }, []);

  const handleDragStart = useCallback((event: DragEvent<HTMLLIElement>, itemId: string) => {
    if (!canReorder) {
      return;
    }

    setDraggedId(itemId);
    setIsDragging(true);
    event.dataTransfer.effectAllowed = 'move';
    event.dataTransfer.setData('text/plain', itemId);
  }, [canReorder]);

  const handleDragOver = useCallback((event: DragEvent, itemId: string | null) => {
    if (!canReorder || !draggedId) {
      return;
    }

    event.preventDefault();
    event.dataTransfer.dropEffect = 'move';
    setDragOverId(itemId === draggedId ? null : itemId);
    setDragOverPlacement(itemId === draggedId ? null : 'after');
  }, [canReorder, draggedId]);

  const getMovePayload = useCallback((
    targetId: string | null,
    placement: ProjectSidebarDropPlacement,
  ) => {
    if (!draggedId || targetId === draggedId) {
      return null;
    }

    const previousIds = [...orderedIds];
    const displayedIds = displayedItems.map((item) => item.id);
    const insertionTargetId = toInsertionTargetId(displayedIds, draggedId, targetId, placement);
    const nextIds = placement === 'inside'
      ? previousIds
      : reorderIds(previousIds, draggedId, insertionTargetId);

    return {
      draggedId,
      targetId,
      placement,
      insertionTargetId,
      nextIds,
      previousIds,
    };
  }, [displayedItems, draggedId, orderedIds]);

  const resolveItemDrop = useCallback((event: DragEvent<HTMLLIElement>, item: ProjectSidebarItemModel) => {
    if (!draggedId || item.id === draggedId) {
      return null;
    }

    const placement = getDropPlacement(
      event,
      allowDropInto && Boolean(item.canHaveChildren)
    );
    return getMovePayload(item.id, placement);
  }, [allowDropInto, draggedId, getMovePayload]);

  const handleItemDragOver = useCallback((event: DragEvent<HTMLLIElement>, item: ProjectSidebarItemModel) => {
    if (!canReorder || !draggedId) {
      return;
    }

    event.stopPropagation();
    event.preventDefault();
    event.dataTransfer.dropEffect = 'move';

    const payload = resolveItemDrop(event, item);
    if (!payload) {
      setDragOverId(null);
      setDragOverPlacement(null);
      return;
    }

    setDragOverId(payload.placement === 'after' && !payload.insertionTargetId ? END_DROP_TARGET_ID : item.id);
    setDragOverPlacement(payload.placement);
  }, [canReorder, draggedId, resolveItemDrop]);

  const handleMove = useCallback(async (
    event: DragEvent,
    targetId: string | null,
    placement: ProjectSidebarDropPlacement,
  ) => {
    if (!canReorder || !draggedId) {
      resetDrag();
      return;
    }

    event.preventDefault();
    const payload = getMovePayload(targetId, placement);
    if (!payload) {
      resetDrag();
      return;
    }

    resetDrag();

    if (onMoveItem) {
      await onMoveItem({
        itemId: payload.draggedId,
        targetId: payload.targetId,
        placement: payload.placement,
        nextItemIds: payload.nextIds,
        previousItemIds: payload.previousIds,
      });
      return;
    }

    if (payload.nextIds.join('|') === payload.previousIds.join('|')) {
      return;
    }

    setOrderedIds(payload.nextIds);

    try {
      await onReorder?.(payload.nextIds, payload.previousIds);
    } catch {
      setOrderedIds(payload.previousIds);
    }
  }, [canReorder, draggedId, getMovePayload, onMoveItem, onReorder, resetDrag]);

  const handleItemDrop = useCallback((event: DragEvent<HTMLLIElement>, item: ProjectSidebarItemModel) => {
    event.stopPropagation();
    const payload = resolveItemDrop(event, item);
    if (!payload) {
      resetDrag();
      return;
    }
    void handleMove(event, payload.targetId, payload.placement);
  }, [handleMove, resetDrag, resolveItemDrop]);

  const handleDragLeave = useCallback((event: DragEvent) => {
    const relatedTarget = event.relatedTarget as HTMLElement | null;
    if (!relatedTarget || !event.currentTarget.contains(relatedTarget)) {
      setDragOverId(null);
      setDragOverPlacement(null);
    }
  }, []);

  if (displayedItems.length === 0) {
    return (
      <div className={styles.emptyState}>
        <small>{isSearchActive ? emptySearchText : emptyText}</small>
      </div>
    );
  }

  return (
    <div className={styles.listWrapper}>
      <ul
        className={[
          styles.list,
          isDragging ? styles.dragging : '',
          dragOverId === END_DROP_TARGET_ID ? styles.dragOverEnd : '',
        ].filter(Boolean).join(' ')}
        onDragOver={(event) => handleDragOver(event, END_DROP_TARGET_ID)}
        onDragLeave={handleDragLeave}
        onDrop={(event) => handleMove(event, null, 'after')}
      >
        {displayedItems.map((item) => (
          <li
            key={item.id}
            data-highlight-id={item.id}
            draggable={canReorder}
            onDragStart={(event) => handleDragStart(event, item.id)}
            onDragOver={(event) => handleItemDragOver(event, item)}
            onDrop={(event) => handleItemDrop(event, item)}
            onDragEnd={resetDrag}
            className={[
              styles.draggable,
              draggedId === item.id ? styles.draggingItem : '',
              dragOverId === item.id && dragOverPlacement === 'before' ? styles.dropIndicatorBefore : '',
              dragOverId === item.id && dragOverPlacement === 'after' ? styles.dropIndicatorAfter : '',
              dragOverId === item.id && dragOverPlacement === 'inside' ? styles.dropIndicatorInside : '',
            ].filter(Boolean).join(' ')}
          >
            <ProjectSidebarItem
              item={item}
              isActive={item.id === activeId}
              onSelect={onSelect}
              onItemIntent={onItemIntent}
            />
          </li>
        ))}
      </ul>
    </div>
  );
};
