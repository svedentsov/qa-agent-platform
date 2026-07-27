import React, { useState, useCallback, useRef, memo, useMemo, useEffect } from 'react';
import { useSlidingHighlight } from '../../../hooks/useSlidingHighlight';
import { NavigationListItem } from './NavigationListItem';
import type { NavigationListSelectionMode, NavigationSelectionModifierState } from './NavigationListItem';
import { NavigationListEmpty, NavigationListLoading } from '../molecules';
import type { NavigationListEntry } from '../types';
import styles from './NavigationList.module.css';

const EMPTY_ID_SET = new Set<string>();

const haveSameItemReferencesInOrder = (
  currentItems: NavigationListEntry[],
  nextItems: NavigationListEntry[]
) => (
  currentItems.length === nextItems.length
  && currentItems.every((item, index) => item === nextItems[index])
);

export interface NavigationListProps {
  items: NavigationListEntry[];
  isLoading: boolean;
  activeItemId: string | null;
  activeProgressIds?: Set<string>;
  notificationIds?: Set<string>;
  searchTerm: string;
  density?: 'default' | 'compact';
  titleTypography?: 'default' | 'compact';
  showItemActions?: boolean;
  showItemContextMenu?: boolean;
  emptyLabel?: string;
  emptySearchLabel?: string;
  fallbackDescription?: string;
  loadingLabel?: string;
  highlightCacheKey?: string;
  filterItem?: (item: NavigationListEntry, searchTerm: string) => boolean;
  getItemUrl?: (item: NavigationListEntry) => string | undefined;
  onNavigate: (itemId: string) => void;
  onItemIntent?: (itemId: string) => void;
  onDelete?: (itemIds: string[]) => boolean | void;
  onRename?: (itemId: string, newTitle: string) => void;
  onReorder?: (itemIds: string[]) => void;
  onClearNotification?: (itemId: string) => void;
}

export const NavigationList: React.FC<NavigationListProps> = memo(({
  items,
  isLoading,
  activeItemId,
  activeProgressIds = EMPTY_ID_SET,
  notificationIds = EMPTY_ID_SET,
  searchTerm,
  density = 'default',
  titleTypography,
  showItemActions = true,
  showItemContextMenu = true,
  emptyLabel,
  emptySearchLabel,
  fallbackDescription,
  loadingLabel,
  highlightCacheKey = 'navigation-list',
  filterItem,
  getItemUrl,
  onNavigate,
  onItemIntent,
  onDelete,
  onRename,
  onReorder,
  onClearNotification,
}) => {
  const listRef = useRef<HTMLUListElement>(null);
  const selectionAnchorIdRef = useRef<string | null>(null);
  const selectionModifierStateRef = useRef<NavigationSelectionModifierState>({
    range: false,
    toggle: false,
  });

  const [draggedIndex, setDraggedIndex] = useState<number | null>(null);
  const [dragOverIndex, setDragOverIndex] = useState<number | null>(null);
  const [isDragging, setIsDragging] = useState(false);
  const [selectedItemIds, setSelectedItemIds] = useState<Set<string>>(() => new Set());
  const [selectionModifierState, setSelectionModifierState] = useState({
    range: false,
    toggle: false,
  });
  const [orderedItems, setOrderedItems] = useState<NavigationListEntry[]>(() => [...items]);
  const canReorder = Boolean(onReorder) && !searchTerm.trim();

  const updateSelectionModifierState = useCallback((nextState: NavigationSelectionModifierState) => {
    selectionModifierStateRef.current = nextState;
    setSelectionModifierState(nextState);
  }, []);

  const getSelectionModifierState = useCallback(() => selectionModifierStateRef.current, []);

  useEffect(() => {
    const syncModifierState = (event: KeyboardEvent) => {
      updateSelectionModifierState({
        range: event.shiftKey,
        toggle: event.ctrlKey || event.metaKey,
      });
    };

    const clearModifierState = () => {
      updateSelectionModifierState({ range: false, toggle: false });
    };

    window.addEventListener('keydown', syncModifierState);
    window.addEventListener('keyup', syncModifierState);
    window.addEventListener('blur', clearModifierState);
    document.addEventListener('visibilitychange', clearModifierState);

    return () => {
      window.removeEventListener('keydown', syncModifierState);
      window.removeEventListener('keyup', syncModifierState);
      window.removeEventListener('blur', clearModifierState);
      document.removeEventListener('visibilitychange', clearModifierState);
    };
  }, [updateSelectionModifierState]);

  useEffect(() => {
    if (isDragging) {
      return;
    }

    setOrderedItems((currentItems) => {
      if (!onReorder) {
        return haveSameItemReferencesInOrder(currentItems, items) ? currentItems : [...items];
      }

      if (items.length === 0) {
        return currentItems.length === 0 ? currentItems : [];
      }

      if (currentItems.length === 0) {
        return [...items];
      }

      const latestById = new Map(items.map(item => [item.id, item]));
      const hasDifferentMembership =
        currentItems.length !== items.length ||
        currentItems.some(item => !latestById.has(item.id));

      if (hasDifferentMembership) {
        return [...items];
      }

      let hasUpdates = false;
      const mergedItems = currentItems.map((item) => {
        const latestItem = latestById.get(item.id);

        if (latestItem && latestItem !== item) {
          hasUpdates = true;
          return latestItem;
        }

        return item;
      });

      return hasUpdates ? mergedItems : currentItems;
    });
  }, [isDragging, items, onReorder]);

  const displayItems = useMemo(() => {
    const source = orderedItems.length > 0 ? orderedItems : items;
    const normalizedSearchTerm = searchTerm.trim().toLowerCase();

    if (!normalizedSearchTerm) {
      return source;
    }

    return source.filter((item) => {
      if (filterItem) {
        return filterItem(item, searchTerm);
      }

      const searchableValues = [
        item.title,
        item.searchText ?? '',
        typeof item.description === 'string' ? item.description : '',
      ];

      return searchableValues.some(value => value.toLowerCase().includes(normalizedSearchTerm));
    });
  }, [filterItem, orderedItems, items, searchTerm]);

  const displayItemIds = useMemo(
    () => displayItems.map(item => item.id),
    [displayItems]
  );

  useEffect(() => {
    const visibleIds = new Set(displayItemIds);

    setSelectedItemIds((currentSelection) => {
      let hasHiddenSelection = false;
      const nextSelection = new Set<string>();

      currentSelection.forEach((itemId) => {
        if (visibleIds.has(itemId)) {
          nextSelection.add(itemId);
        } else {
          hasHiddenSelection = true;
        }
      });

      return hasHiddenSelection ? nextSelection : currentSelection;
    });

    if (selectionAnchorIdRef.current && !visibleIds.has(selectionAnchorIdRef.current)) {
      selectionAnchorIdRef.current = null;
    }
  }, [displayItemIds]);

  const activeHighlightStyle = useSlidingHighlight(
    listRef,
    activeItemId,
    { direction: 'vertical', cacheKey: highlightCacheKey, animate: false },
    [displayItems.length, searchTerm, isDragging, draggedIndex, dragOverIndex]
  );

  const getSelectionAnchorId = useCallback((fallbackId: string) => {
    if (selectionAnchorIdRef.current && displayItemIds.includes(selectionAnchorIdRef.current)) {
      return selectionAnchorIdRef.current;
    }

    return displayItemIds.find(itemId => selectedItemIds.has(itemId)) ?? fallbackId;
  }, [displayItemIds, selectedItemIds]);

  const selectItemRange = useCallback((fromId: string, toId: string) => {
    const fromIndex = displayItemIds.indexOf(fromId);
    const toIndex = displayItemIds.indexOf(toId);

    if (fromIndex === -1 || toIndex === -1) {
      setSelectedItemIds((currentSelection) => {
        const nextSelection = new Set(currentSelection);
        nextSelection.add(toId);
        return nextSelection;
      });
      return;
    }

    const startIndex = Math.min(fromIndex, toIndex);
    const endIndex = Math.max(fromIndex, toIndex);
    const rangeIds = displayItemIds.slice(startIndex, endIndex + 1);

    setSelectedItemIds((currentSelection) => {
      const nextSelection = new Set(currentSelection);
      rangeIds.forEach(itemId => nextSelection.add(itemId));
      return nextSelection;
    });
  }, [displayItemIds]);

  const handleSelectItem = useCallback((itemId: string, mode: NavigationListSelectionMode) => {
    if (mode === 'range') {
      const anchorId = getSelectionAnchorId(itemId);
      selectItemRange(anchorId, itemId);

      if (!selectionAnchorIdRef.current) {
        selectionAnchorIdRef.current = anchorId;
      }
      return;
    }

    setSelectedItemIds((currentSelection) => {
      const nextSelection = new Set(currentSelection);

      if (nextSelection.has(itemId)) {
        nextSelection.delete(itemId);
      } else {
        nextSelection.add(itemId);
      }

      return nextSelection;
    });
    selectionAnchorIdRef.current = itemId;
  }, [getSelectionAnchorId, selectItemRange]);

  const handleDragStart = useCallback((e: React.DragEvent, index: number) => {
    if (!canReorder) {
      return;
    }

    setDraggedIndex(index);
    setIsDragging(true);
    e.dataTransfer.effectAllowed = 'move';
    e.dataTransfer.setData('text/plain', index.toString());
  }, [canReorder]);

  const handleDragOver = useCallback((e: React.DragEvent, index: number) => {
    if (!canReorder) {
      return;
    }

    e.preventDefault();
    e.dataTransfer.dropEffect = 'move';
    if (draggedIndex !== null && draggedIndex !== index) {
      setDragOverIndex(index);
    }
  }, [canReorder, draggedIndex]);

  const handleDragEnter = useCallback((e: React.DragEvent, index: number) => {
    if (!canReorder) {
      return;
    }

    e.preventDefault();
    if (draggedIndex !== null && draggedIndex !== index) {
      setDragOverIndex(index);
    }
  }, [canReorder, draggedIndex]);

  const handleDragLeave = useCallback((e: React.DragEvent) => {
    const relatedTarget = e.relatedTarget as HTMLElement;
    if (!relatedTarget || !e.currentTarget.contains(relatedTarget)) {
      setDragOverIndex(null);
    }
  }, []);

  const commitReorder = useCallback((fromIndex: number, toIndex: number) => {
    if (
      !canReorder
      || !onReorder
      || fromIndex === toIndex
      || fromIndex < 0
      || fromIndex >= orderedItems.length
      || toIndex < 0
      || toIndex > orderedItems.length
    ) {
      return false;
    }

    const nextOrderedItems = [...orderedItems];
    const [movedItem] = nextOrderedItems.splice(fromIndex, 1);
    nextOrderedItems.splice(Math.min(toIndex, nextOrderedItems.length), 0, movedItem);

    setOrderedItems(nextOrderedItems);
    onReorder(nextOrderedItems.map(item => item.id));
    return true;
  }, [canReorder, onReorder, orderedItems]);

  const handleDrop = useCallback((e: React.DragEvent, dropIndex: number) => {
    e.preventDefault();
    if (draggedIndex !== null) {
      commitReorder(draggedIndex, dropIndex);
    }

    setDraggedIndex(null);
    setDragOverIndex(null);
    setIsDragging(false);
  }, [commitReorder, draggedIndex]);

  const handleKeyboardReorder = useCallback((event: React.KeyboardEvent, index: number) => {
    if (!event.altKey || (event.key !== 'ArrowUp' && event.key !== 'ArrowDown')) {
      return;
    }

    const nextIndex = event.key === 'ArrowUp' ? index - 1 : index + 1;
    if (nextIndex < 0 || nextIndex >= orderedItems.length) {
      return;
    }

    event.preventDefault();
    event.stopPropagation();
    commitReorder(index, nextIndex);
  }, [commitReorder, orderedItems.length]);

  const handleDragEnd = useCallback(() => {
    setDraggedIndex(null);
    setDragOverIndex(null);
    setIsDragging(false);
  }, []);

  const handleNavigate = useCallback((itemId: string) => {
    if (notificationIds.has(itemId) && onClearNotification) {
      onClearNotification(itemId);
    }
    onNavigate(itemId);
  }, [onNavigate, notificationIds, onClearNotification]);

  const handleDeleteItem = useCallback((itemId: string) => {
    if (!onDelete) {
      return;
    }

    const selectedIdsInDisplayOrder = displayItemIds.filter(displayItemId =>
      selectedItemIds.has(displayItemId)
    );
    const shouldDeleteSelection =
      selectedItemIds.has(itemId) && selectedIdsInDisplayOrder.length > 1;
    const itemIdsToDelete = shouldDeleteSelection ? selectedIdsInDisplayOrder : [itemId];
    const deleteAccepted = onDelete(itemIdsToDelete);

    if (deleteAccepted === false) {
      return;
    }

    const deletedIds = new Set(itemIdsToDelete);

    setSelectedItemIds((currentSelection) => {
      let hasDeletedSelection = false;
      const nextSelection = new Set<string>();

      currentSelection.forEach((selectedItemId) => {
        if (deletedIds.has(selectedItemId)) {
          hasDeletedSelection = true;
          return;
        }

        nextSelection.add(selectedItemId);
      });

      return hasDeletedSelection ? nextSelection : currentSelection;
    });

    if (selectionAnchorIdRef.current && deletedIds.has(selectionAnchorIdRef.current)) {
      selectionAnchorIdRef.current = null;
    }
  }, [displayItemIds, onDelete, selectedItemIds]);

  if (isLoading) {
    return <NavigationListLoading label={loadingLabel} />;
  }

  if (items.length === 0) {
    return <NavigationListEmpty hasSearchTerm={!!searchTerm} emptyLabel={emptyLabel} emptySearchLabel={emptySearchLabel} />;
  }

  if (displayItems.length === 0) {
    return <NavigationListEmpty hasSearchTerm={!!searchTerm} emptyLabel={emptyLabel} emptySearchLabel={emptySearchLabel} />;
  }

  return (
    <div className={styles.wrapper}>
      <ul
        ref={listRef}
        className={`${styles.list} ${isDragging ? styles.dragging : ''}`}
        onDragOver={(e) => {
          e.preventDefault();
          e.dataTransfer.dropEffect = 'move';
        }}
        onDragLeave={handleDragLeave}
        onDrop={(e) => {
          e.preventDefault();
          handleDrop(e, displayItems.length);
        }}
      >
        <li className={styles.highlight} style={activeHighlightStyle} aria-hidden="true" />
        {displayItems.map((item, index) => (
          <li
            key={item.id}
            data-highlight-id={item.id}
            draggable={canReorder}
            aria-keyshortcuts={canReorder ? 'Alt+ArrowUp Alt+ArrowDown' : undefined}
            onKeyDown={(event) => handleKeyboardReorder(event, index)}
            onDragStart={(e) => handleDragStart(e, index)}
            onDragOver={(e) => handleDragOver(e, index)}
            onDragEnter={(e) => handleDragEnter(e, index)}
            onDrop={(e) => {
              e.stopPropagation();
              handleDrop(e, index);
            }}
            onDragEnd={handleDragEnd}
            className={`
              ${styles.draggable}
              ${draggedIndex === index ? styles.draggingItem : ''}
              ${dragOverIndex === index ? styles.dragOver : ''}
            `}
          >
            <NavigationListItem
              item={item}
              isActive={item.id === activeItemId}
              isSelected={selectedItemIds.has(item.id)}
              isRangeSelectionActive={selectionModifierState.range}
              isToggleSelectionActive={selectionModifierState.toggle}
              hasNotification={notificationIds.has(item.id)}
              isInProgress={activeProgressIds.has(item.id)}
              density={density}
              titleTypography={titleTypography}
              showItemActions={showItemActions}
              showItemContextMenu={showItemContextMenu}
              fallbackDescription={fallbackDescription}
              getItemUrl={getItemUrl}
              onNavigate={handleNavigate}
              onItemIntent={onItemIntent}
              getSelectionModifierState={getSelectionModifierState}
              onSelect={handleSelectItem}
              onDelete={onDelete ? () => handleDeleteItem(item.id) : undefined}
              onRename={onRename}
            />
          </li>
        ))}
      </ul>
    </div>
  );
});

NavigationList.displayName = 'NavigationList';

export default NavigationList;
