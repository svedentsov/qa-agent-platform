import React, { useState, useCallback, memo, useRef } from 'react';
import type { CSSProperties } from 'react';
import { Edit, Trash } from 'lucide-react';
import { ContextMenu } from '../../menu';
import type { ContextMenuItem } from '../../menu';
import { NavigationItemHeader, NavigationItemActions, NavigationItemRenameForm } from '../molecules';
import type { NavigationListEntry } from '../types';
import styles from './NavigationListItem.module.css';

export type NavigationListSelectionMode = 'toggle' | 'range';
export type NavigationSelectionModifierState = {
  range: boolean;
  toggle: boolean;
};

export interface NavigationListItemProps {
  item: NavigationListEntry;
  isActive: boolean;
  isSelected?: boolean;
  isRangeSelectionActive?: boolean;
  isToggleSelectionActive?: boolean;
  hasNotification: boolean;
  isInProgress?: boolean;
  density?: 'default' | 'compact';
  titleTypography?: 'default' | 'compact';
  showItemActions?: boolean;
  showItemContextMenu?: boolean;
  fallbackDescription?: string;
  getItemUrl?: (item: NavigationListEntry) => string | undefined;
  onNavigate: (itemId: string) => void;
  onItemIntent?: (itemId: string) => void;
  getSelectionModifierState?: () => NavigationSelectionModifierState;
  onSelect?: (itemId: string, mode: NavigationListSelectionMode) => void;
  onDelete?: () => void;
  onRename?: (itemId: string, newTitle: string) => void;
}

const useHover = () => {
  const [isHovered, setIsHovered] = useState(false);

  const onMouseEnter = useCallback(() => setIsHovered(true), []);
  const onMouseLeave = useCallback(() => setIsHovered(false), []);

  return { isHovered, onMouseEnter, onMouseLeave };
};

const getMenuItemIdentity = (item: ContextMenuItem) => {
  if (item.key) {
    return item.key;
  }

  return `${item.type ?? 'item'}:${item.sectionTitle ?? item.label}`;
};

const dedupeMenuItems = (items: ContextMenuItem[]) => {
  const seenItems = new Set<string>();

  return items.filter((item) => {
    const identity = getMenuItemIdentity(item);

    if (seenItems.has(identity)) {
      return false;
    }

    seenItems.add(identity);
    return true;
  });
};

export const NavigationListItem: React.FC<NavigationListItemProps> = memo(({
  item,
  isActive,
  isSelected = false,
  isRangeSelectionActive = false,
  isToggleSelectionActive = false,
  hasNotification,
  isInProgress = false,
  density = 'default',
  titleTypography,
  showItemActions = true,
  showItemContextMenu = true,
  fallbackDescription,
  getItemUrl,
  onNavigate,
  onItemIntent,
  getSelectionModifierState,
  onSelect,
  onDelete,
  onRename,
}) => {
  const [isEditing, setIsEditing] = useState(false);
  const [editingTitle, setEditingTitle] = useState(item.title);
  const selectionClickRef = useRef(false);
  const { isHovered, onMouseEnter, onMouseLeave } = useHover();

  const handleRename = useCallback(() => {
    if (!onRename) {
      return;
    }

    setIsEditing(true);
    setEditingTitle(item.title);
  }, [item.title, onRename]);

  const handleRenameSubmit = useCallback(() => {
    setIsEditing(false);
    if (editingTitle.trim() && editingTitle !== item.title && onRename) {
      onRename(item.id, editingTitle.trim());
    } else {
      setEditingTitle(item.title);
    }
  }, [editingTitle, item.id, item.title, onRename]);

  const handleRenameCancel = useCallback(() => {
    setEditingTitle(item.title);
    setIsEditing(false);
  }, [item.title]);

  const getSelectionMode = useCallback((e: React.MouseEvent): NavigationListSelectionMode | null => {
    const modifierState = getSelectionModifierState?.();

    if (e.shiftKey || isRangeSelectionActive || modifierState?.range) {
      return 'range';
    }

    if (e.ctrlKey || e.metaKey || isToggleSelectionActive || modifierState?.toggle) {
      return 'toggle';
    }

    return null;
  }, [getSelectionModifierState, isRangeSelectionActive, isToggleSelectionActive]);

  const handleMouseDown = useCallback((e: React.MouseEvent) => {
    if (e.button !== 0) {
      return;
    }

    const selectionMode = getSelectionMode(e);

    if (!selectionMode) {
      return;
    }

    e.preventDefault();
    e.stopPropagation();
    selectionClickRef.current = true;
    onSelect?.(item.id, selectionMode);
  }, [getSelectionMode, item.id, onSelect]);

  const handleClick = useCallback((e: React.MouseEvent) => {
    if (selectionClickRef.current) {
      e.preventDefault();
      e.stopPropagation();
      selectionClickRef.current = false;
      return;
    }

    const selectionMode = getSelectionMode(e);

    if (selectionMode) {
      e.preventDefault();
      e.stopPropagation();
      onSelect?.(item.id, selectionMode);
      return;
    }

    onNavigate(item.id);
  }, [getSelectionMode, item.id, onNavigate, onSelect]);

  const handleAuxClick = useCallback((e: React.MouseEvent) => {
    if (e.button !== 1) {
      return;
    }

    const itemUrl = item.href ?? getItemUrl?.(item);
    if (!itemUrl) {
      return;
    }

    e.preventDefault();
    window.open(itemUrl, '_blank');
  }, [getItemUrl, item]);

  const isInteractiveTarget = useCallback((target: EventTarget | null) => (
    target instanceof Element
    && Boolean(target.closest('button, input, textarea, select, a, [role="menuitem"]'))
  ), []);

  const handleContainerMouseDown = useCallback((e: React.MouseEvent) => {
    if (!isInteractiveTarget(e.target)) {
      handleMouseDown(e);
    }
  }, [handleMouseDown, isInteractiveTarget]);

  const handleContainerClick = useCallback((e: React.MouseEvent) => {
    if (!isInteractiveTarget(e.target)) {
      handleClick(e);
    }
  }, [handleClick, isInteractiveTarget]);

  const handleContainerAuxClick = useCallback((e: React.MouseEvent) => {
    if (!isInteractiveTarget(e.target)) {
      handleAuxClick(e);
    }
  }, [handleAuxClick, isInteractiveTarget]);

  const handleMouseEnter = useCallback(() => {
    onMouseEnter();
    onItemIntent?.(item.id);
  }, [item.id, onItemIntent, onMouseEnter]);

  const defaultMenuItems: ContextMenuItem[] = [];

  if (onRename) {
    defaultMenuItems.push({
      key: 'rename',
      label: 'Переименовать',
      icon: <Edit size={16} />,
      onClick: handleRename,
    });
  }

  if (onDelete) {
    defaultMenuItems.push({
      key: 'delete',
      label: 'Удалить',
      icon: <Trash size={16} />,
      onClick: onDelete,
      variant: 'danger',
    });
  }
  const menuItems = dedupeMenuItems([...defaultMenuItems, ...(item.actions ?? [])]);
  const visibleActionItems = showItemActions ? menuItems : [];
  const contextMenuItems = showItemContextMenu ? menuItems : [];

  const itemClasses = [
    styles.navigationItem,
    density === 'compact' ? styles.compact : '',
    isActive && !isEditing ? styles.active : '',
    isSelected ? styles.selected : '',
    isInProgress ? styles.inProgress : '',
    item.isMuted ? styles.muted : '',
    item.details ? styles.withDetails : '',
  ].filter(Boolean).join(' ');
  const description = item.description || fallbackDescription;
  const accessibleName = typeof description === 'string' && description.trim()
    ? `${item.title}. ${description.trim()}`
    : item.title;
  const indentLevel = Math.max(0, item.indentLevel ?? 0);
  const itemStyle = {
    '--navigation-list-item-indent': `${indentLevel * 14}px`,
    '--navigation-list-item-body-offset': item.leadingControl || item.leadingIcon ? '24px' : '0px',
  } as CSSProperties;
  const content = (
    <div
      onMouseEnter={handleMouseEnter}
      onMouseLeave={onMouseLeave}
      onMouseDown={handleContainerMouseDown}
      onClick={handleContainerClick}
      onAuxClick={handleContainerAuxClick}
      className={itemClasses}
      style={itemStyle}
      data-selected={isSelected ? 'true' : undefined}
      data-navigation-list-item="true"
      data-muted={item.isMuted ? 'true' : undefined}
    >
      {!isEditing && (
        <button
          type="button"
          className={styles.navigationTarget}
          aria-label={accessibleName}
          aria-pressed={isSelected ? true : undefined}
          aria-current={isActive ? 'page' : undefined}
          data-button-height="auto"
          onMouseDown={handleMouseDown}
          onClick={handleClick}
          onAuxClick={handleAuxClick}
        />
      )}
      {isEditing ? (
        <NavigationItemRenameForm
          value={editingTitle}
          onChange={setEditingTitle}
          onSubmit={handleRenameSubmit}
          onCancel={handleRenameCancel}
        />
      ) : (
        <>
          {density === 'compact' ? (
            <>
              <div className={`${styles.compactHeader} ${!showItemActions ? styles.compactHeaderFull : ''}`}>
                <NavigationItemHeader
                  title={item.title}
                  timestamp={item.timestamp}
                  density="compact"
                  titleTypography={titleTypography}
                  leadingControl={item.leadingControl}
                  leadingIcon={item.leadingIcon}
                  badge={item.badge}
                  trailing={item.trailing}
                />
              </div>

              {showItemActions && (
                <NavigationItemActions
                  className={styles.compactActions}
                  isInProgress={isInProgress}
                  hasNotification={hasNotification}
                  isHovered={isHovered}
                  items={visibleActionItems}
                />
              )}
            </>
          ) : (
            <>
              <NavigationItemHeader
                title={item.title}
                timestamp={item.timestamp}
                density={density}
                titleTypography={titleTypography}
                leadingControl={item.leadingControl}
                leadingIcon={item.leadingIcon}
                badge={item.badge}
                trailing={item.trailing}
              />

              <div className={styles.body}>
                <div className={styles.content}>
                  {description && (
                    <span className={styles.preview}>
                      {description}
                    </span>
                  )}
                  {item.details && (
                    <div className={styles.details}>
                      {item.details}
                    </div>
                  )}
                </div>

                {showItemActions && (
                  <NavigationItemActions
                    isInProgress={isInProgress}
                    hasNotification={hasNotification}
                    isHovered={isHovered}
                    items={visibleActionItems}
                  />
                )}
              </div>
            </>
          )}
        </>
      )}
    </div>
  );

  if (contextMenuItems.length === 0) {
    return content;
  }

  return (
    <ContextMenu items={contextMenuItems}>
      {content}
    </ContextMenu>
  );
});

NavigationListItem.displayName = 'NavigationListItem';

export default NavigationListItem;
