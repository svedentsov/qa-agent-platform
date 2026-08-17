import React from 'react';

import type { ContextMenuItem } from '../menu/molecules';

export const DEFAULT_TABLE_PAGE_SIZE = 50;
export const TABLE_PAGE_SIZE_OPTIONS = [10, 20, 50, 100, 200];
export const DATE_COLUMN_WIDTH = '104px';
export const DATE_TIME_COLUMN_WIDTH = '152px';
export const TIME_COLUMN_WIDTH = '80px';

export interface SortState {
  field: string;
  desc: boolean;
}

export interface DataTablePaginationOptions {
  /** Use `all` when the table must start with every loaded row visible. */
  initialPageSize?: number | 'all';
  pageSizeOptions?: number[];
}

export interface DataTableGroupingOptions<T = unknown> {
  /** Controlled switch. When false, the table renders the same flat row list. */
  enabled: boolean;
  /** Stable group identity for an item. Groups preserve their first-seen order. */
  getGroupKey: (item: T) => string;
  /** Optional accessible group heading. Defaults to the group key and row count. */
  renderGroupHeader?: (groupKey: string, items: T[]) => React.ReactNode;
}

export interface ColumnDef<T = unknown> {
  key: string;
  label: string;
  width: string;
  sortable: boolean;
  visible: boolean;
  order: number;
  /** Колонка отображается в настройках, но её видимость нельзя изменить. */
  hideable?: boolean;
  align?: 'left' | 'center' | 'right';
  hideSortIcon?: boolean;
  /** Disable the shared full-cell tooltip for this column. */
  cellTooltip?: boolean;
  /** Keep the declared width when a table with few columns fills the viewport. */
  stretch?: boolean;
  /** Resolve a sortable primitive when the displayed value is computed. */
  sortValue?: (item: T) => string | number | null | undefined;
  render?: (item: T, column: ColumnDef<T>) => React.ReactNode;
  renderHeader?: (column: ColumnDef<T>) => React.ReactNode;
}

export interface TableSettings<T = unknown> {
  columns: ColumnDef<T>[];
}

export interface TableCheckboxProps {
  checked?: boolean;
  indeterminate?: boolean;
  disabled?: boolean;
  ariaLabel?: string;
  onChange?: (e: React.ChangeEvent<HTMLInputElement>) => void;
  onClick?: (e: React.MouseEvent<HTMLInputElement>) => void;
  className?: string;
}

export interface TableSortIconProps {
  sorted: boolean;
  desc: boolean;
  className?: string;
}

export interface TableCellProps {
  children?: React.ReactNode;
  width?: string;
  align?: 'left' | 'center' | 'right';
  className?: string;
  isFirst?: boolean;
  onClick?: () => void;
}

export interface TableHeaderCellProps {
  children?: React.ReactNode;
  width?: string;
  align?: 'left' | 'center' | 'right';
  sortable?: boolean;
  sorted?: boolean;
  desc?: boolean;
  className?: string;
  isFirst?: boolean;
  hideSortIcon?: boolean;
  onSort?: () => void;
}

export interface TableHeaderProps<T = unknown> {
  columns: ColumnDef<T>[];
  gridTemplateColumns: string;
  minTableWidth?: string;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  onSelectAll?: () => void;
  onSort?: (field: string) => void;
  sortState?: SortState;
  renderColumnSettings?: () => React.ReactNode;
  onReorderColumns?: (activeKey: string, overKey: string) => void;
}

export interface TableRowProps<T = unknown> {
  item: T;
  columns: ColumnDef<T>[];
  gridTemplateColumns: string;
  isSelected?: boolean;
  onRowClick?: (item: T) => void;
  onSelect?: (e: React.MouseEvent) => void;
  onContextMenu?: (e: React.MouseEvent) => void;
  onEdit?: (item: T) => void;
  onClone?: (item: T) => void;
  onDelete?: (item: T) => void;
  /** Массовое клонирование выбранных элементов */
  onBulkClone?: (items: T[]) => void;
  /** Массовое удаление выбранных элементов */
  onBulkDelete?: (items: T[]) => void;
  /** Дополнительные пункты контекстного меню строки */
  getAdditionalContextMenuItems?: (item: T, actionItems: T[]) => ContextMenuItem[];
  cloneDisabled?: boolean;
  deleteDisabled?: boolean;
  renderActions?: (item: T) => React.ReactNode;
  getItemId: (item: T) => string;
  isDetailing?: boolean;
  isProcessing?: boolean;
  // Drag selection props
  isDragSelecting?: boolean;
  onMouseDown?: (e: React.MouseEvent) => void;
  onMouseEnter?: () => void;
  // Middle click handler
  onAuxClick?: (e: React.MouseEvent) => void;
  // Selected items for bulk operations
  selectedIds?: Set<string>;
  selectedItems?: T[];
}

export interface TableColumnSettingsProps<T = unknown> {
  columns: ColumnDef<T>[];
  onToggleVisibility: (key: string) => void;
  onMoveColumn: (key: string, direction: 'up' | 'down') => void;
  onReset: () => void;
  trigger: React.ReactNode;
}

export interface ActionsMenuProps {
  isOpen: boolean;
  position: { top: number; left: number };
  items: Array<{
    label: string;
    icon?: React.ReactNode;
    onClick: () => void;
    danger?: boolean;
  }>;
  onClose: () => void;
}

export interface GenerationRowConfig {
  isVisible: boolean;
  content: React.ReactNode;
}

export interface DataTableProps<T = unknown> {
  data: T[];
  columns: ColumnDef<T>[];
  getItemId: (item: T) => string;
  ariaLabel?: string;
  generationRow?: GenerationRowConfig;
  onEdit?: (item: T) => void;
  onClone?: (item: T) => void;
  onDelete?: (item: T) => void;
  /** Массовое клонирование выбранных элементов */
  onBulkClone?: (items: T[]) => void;
  /** Массовое удаление выбранных элементов */
  onBulkDelete?: (items: T[]) => void;
  /** Дополнительные пункты контекстного меню строки */
  getAdditionalContextMenuItems?: (item: T, actionItems: T[]) => ContextMenuItem[];
  cloneDisabled?: boolean;
  deleteDisabled?: boolean;
  /** Обработчик клика средней кнопкой мыши (открытие в новой вкладке) */
  onAuxClick?: (item: T) => void;
  selectedIds?: Set<string>;
  onRowClick?: (item: T) => void;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  /** Массовое обновление выделения (для drag selection) */
  onSelectIds?: (ids: Set<string>) => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  sortState?: SortState;
  onSort?: (field: string) => void;
  /** Reorder ordinary columns by dragging their headers. */
  onMoveColumn?: (key: string, direction: 'up' | 'down') => void;
  renderActions?: (item: T) => React.ReactNode;
  renderColumnSettings?: () => React.ReactNode;
  columnSettings?: {
    allColumns: ColumnDef<T>[];
    onToggleVisibility: (key: string) => void;
    onMoveColumn: (key: string, direction: 'up' | 'down') => void;
    onReset: () => void;
  };
  /**
   * Client-side pagination is enabled by default. Disable it when a parent
   * already owns server-side or externally controlled pagination.
   */
  pagination?: false | DataTablePaginationOptions;
  /** Optional controlled row grouping rendered inside the shared table body. */
  grouping?: DataTableGroupingOptions<T>;
  /** Additional class for the shared pagination control rendered below the table. */
  paginationClassName?: string;
  isLoading?: boolean;
  emptyMessage?: string;
  className?: string;
  compact?: boolean;
  /** Route ordinary vertical wheel gestures to the nearest scrollable page. */
  routeVerticalWheelToAncestor?: boolean;
  detailingIds?: Set<string>;
  processingIds?: Set<string>;
}

// Square checkbox cell: 18px checkbox + 7px inset on each side.
export const CHECKBOX_COLUMN_WIDTH = '32px';
