import React from 'react';

export interface SortState {
  field: string;
  desc: boolean;
}

export interface ColumnDef<T = unknown> {
  key: string;
  label: string;
  width: string;
  sortable: boolean;
  visible: boolean;
  order: number;
  align?: 'left' | 'center' | 'right';
  render?: (item: T, column: ColumnDef<T>) => React.ReactNode;
  renderHeader?: (column: ColumnDef<T>) => React.ReactNode;
}

export interface TableSettings {
  columns: ColumnDef[];
  pageSize: number;
}

export interface TableCheckboxProps {
  checked?: boolean;
  indeterminate?: boolean;
  disabled?: boolean;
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
  onSort?: () => void;
}

export interface TableHeaderProps<T = unknown> {
  columns: ColumnDef<T>[];
  gridTemplateColumns: string;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  onSelectAll?: () => void;
  onSort?: (field: string) => void;
  sortState?: SortState;
  renderColumnSettings?: () => React.ReactNode;
}

export interface TableRowProps<T = unknown> {
  item: T;
  columns: ColumnDef<T>[];
  gridTemplateColumns: string;
  isSelected?: boolean;
  onSelect?: (e: React.MouseEvent) => void;
  onContextMenu?: (e: React.MouseEvent) => void;
  onEdit?: (item: T) => void;
  onDelete?: (item: T) => void;
  renderActions?: (item: T) => React.ReactNode;
  getItemId: (item: T) => string;
}

export interface TablePaginationProps {
  currentPage: number;
  totalPages: number;
  pageSize: number;
  totalItems: number;
  pageSizeOptions: number[];
  onPageChange: (page: number) => void;
  onPageSizeChange: (size: number) => void;
}

export interface TableColumnSettingsProps {
  columns: ColumnDef[];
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

export interface DataTableProps<T = unknown> {
  data: T[];
  columns: ColumnDef<T>[];
  getItemId: (item: T) => string;
  onEdit?: (item: T) => void;
  onDelete?: (item: T) => void;
  selectedIds?: Set<string>;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  sortState?: SortState;
  onSort?: (field: string) => void;
  pageSize?: number;
  pageSizeOptions?: number[];
  onPageSizeChange?: (size: number) => void;
  renderActions?: (item: T) => React.ReactNode;
  renderColumnSettings?: () => React.ReactNode;
  columnSettings?: {
    allColumns: ColumnDef<T>[];
    onToggleVisibility: (key: string) => void;
    onMoveColumn: (key: string, direction: 'up' | 'down') => void;
    onReset: () => void;
  };
  isLoading?: boolean;
  emptyMessage?: string;
  className?: string;
}

export const DEFAULT_PAGE_SIZE_OPTIONS = [10, 25, 50, 100];
export const DEFAULT_PAGE_SIZE = 25;

// Ширина столбца с чекбоксом (18px чекбокс + 16px отступы с каждой стороны = 50px)
export const CHECKBOX_COLUMN_WIDTH = '50px';
