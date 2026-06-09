import type { ReactNode, RefObject } from 'react';
import type { DropdownItem } from '../menu';

export interface ProjectSidebarMetric {
  key: string;
  label: string;
  value: ReactNode;
  icon?: ReactNode;
}

export type ProjectSidebarVariant = 'default' | 'docsTree';

export interface ProjectSidebarItem {
  id: string;
  title: string;
  href: string;
  description?: string | null;
  icon?: ReactNode;
  showIcon?: boolean;
  iconAriaLabel?: string;
  iconAriaExpanded?: boolean;
  onIconClick?: () => void;
  actionIcon?: ReactNode;
  trailingText?: ReactNode;
  treeToggleLabel?: string;
  treeToggleExpanded?: boolean;
  onTreeToggle?: () => void;
  archived?: boolean;
  archivedLabel?: string;
  metrics?: ProjectSidebarMetric[];
  actions?: DropdownItem[];
  depth?: number;
  canHaveChildren?: boolean;
}

export type ProjectSidebarDropPlacement = 'before' | 'after' | 'inside';
export type ProjectSidebarSelectHandler = (id: string) => void;
export type ProjectSidebarItemIntentHandler = (id: string) => void;
export type ProjectSidebarReorderHandler = (itemIds: string[], previousItemIds: string[]) => Promise<void> | void;
export type ProjectSidebarMoveHandler = (event: {
  itemId: string;
  targetId: string | null;
  placement: ProjectSidebarDropPlacement;
  nextItemIds: string[];
  previousItemIds: string[];
}) => Promise<void> | void;
export type ProjectSidebarFilter = (item: ProjectSidebarItem, searchValue: string) => boolean;

export interface ProjectSidebarProps {
  title: ReactNode;
  items: ProjectSidebarItem[];
  activeId?: string | null;
  isLoading?: boolean;
  searchValue: string;
  onSearchChange: (value: string) => void;
  searchPlaceholder?: string;
  searchAriaLabel?: string;
  emptyText?: ReactNode;
  emptySearchText?: ReactNode;
  createActionLabel?: string;
  isCreating?: boolean;
  onCreate?: () => void;
  onSelect: ProjectSidebarSelectHandler;
  onItemIntent?: ProjectSidebarItemIntentHandler;
  onReorder?: ProjectSidebarReorderHandler;
  onMoveItem?: ProjectSidebarMoveHandler;
  allowDropInto?: boolean;
  filterItem?: ProjectSidebarFilter;
  ariaLabel?: string;
  className?: string;
  contentRef?: RefObject<HTMLDivElement>;
  onContentScroll?: () => void;
  variant?: ProjectSidebarVariant;
}
