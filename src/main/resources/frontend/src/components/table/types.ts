import React from 'react';

import type { ContextMenuItem } from '../menu/molecules';

export const DEFAULT_TABLE_PAGE_SIZE = 50;
export const TABLE_PAGE_SIZE_OPTIONS = [10, 20, 50, 100, 200];
export const DATE_COLUMN_WIDTH = '104px';
export const DATE_TIME_COLUMN_WIDTH = '152px';
export const TIME_COLUMN_WIDTH = '80px';

export type TablePaginationVariant = 'default' | 'numbered' | 'compact';
export type TablePaginationPlacement = 'footer' | 'header';
export type DataTableFooterPlacement = 'inside' | 'outside';
export type TableCellScalarValue = string | number | null | undefined;

export interface SortState {
  field: string;
  desc: boolean;
}

export interface DataTablePaginationOptions {
  /** Use `all` when the table must start with every loaded row visible. */
  initialPageSize?: number | 'all';
  pageSizeOptions?: number[];
  /** Persist the selected page size for this table in local storage. */
  storageKey?: string;
  /** Render the row range summary in the pagination instance. */
  showSummary?: boolean;
  /** Render the lower table footer. Defaults to true; header pagination is unaffected. */
  showFooter?: boolean;
  /** Hide the descriptive "Показано" prefix in the visible row range summary. */
  showSummaryLabel?: boolean;
  /** Hide page navigation in the configured pagination instance while keeping its range summary. */
  showNavigation?: boolean;
  /** Hide the page-size menu when the visible page size is determined by the result set. */
  showPageSizeSelector?: boolean;
  /** Hide the selection summary while keeping row-range pagination available. */
  showSelectionSummary?: boolean;
  /** Choose between the legacy, compact-footer, and numbered page navigation. */
  variant?: TablePaginationVariant;
  /** Render pagination below the table or in an external heading target. */
  placement?: TablePaginationPlacement;
  /** Keep the row-range navigation in the header and the selection summary below the table. */
  splitSummary?: boolean;
  /** Configure the secondary footer rendered when splitSummary is enabled. */
  splitFooter?: {
    variant?: TablePaginationVariant;
    showNavigation?: boolean;
    showSummaryLabel?: boolean;
    showSelectionSummary?: boolean;
  };
}

export interface DataTableGroupingOptions<T = unknown> {
  /** Controlled switch. When false, the table renders the same flat row list. */
  enabled: boolean;
  /** Stable group identity for an item. */
  getGroupKey: (item: T) => string;
  /**
   * Resolve the aggregate value used to order groups for an active column.
   * Rows inside every group are ordered by the active columns and directions.
   */
  getGroupSortValue?: (
    groupKey: string,
    items: T[],
    field: string,
  ) => string | number | null | undefined;
  /** Optional accessible group heading. Defaults to the group key and row count. */
  renderGroupHeader?: (groupKey: string, items: T[]) => React.ReactNode;
}

export interface ColumnDef<T = unknown> {
  key: string;
  label: string;
  /** Explanation of the column's values, shown on header hover. */
  headerTooltip?: string;
  /** Optional presentation label used in column visibility and sort controls. */
  settingsLabel?: string;
  width: string;
  sortable: boolean;
  visible: boolean;
  order: number;
  /** Колонка отображается в настройках, но её видимость нельзя изменить. */
  hideable?: boolean;
  align?: 'left' | 'center' | 'right';
  hideSortIcon?: boolean;
  /** Keep the declared width instead of consuming free table width. */
  stretch?: boolean;
  /** Allow the user to resize this ordinary column from the header edge. */
  resizable?: boolean;
  /** Smallest user-selected width in pixels. Defaults to one positive CSS pixel. */
  minResizeWidth?: number;
  /** Optional product-specific upper bound. Ordinary columns have no practical default cap. */
  maxResizeWidth?: number;
  /** Preferred width applied by double-click/Enter instead of measuring content. */
  autoFitWidth?: number;
  /** Resolve a sortable primitive when the displayed value is computed. */
  sortValue?: (item: T) => string | number | null | undefined;
  /** Keep unavailable values after present values in both sort directions. */
  sortMissingLast?: boolean;
  /**
   * Render one ordinary scalar through the shared TableCellValue atom.
   * Independent values must use separate columns.
   */
  renderValue?: (item: T, column: ColumnDef<T>) => TableCellScalarValue;
  /**
   * Render one semantic value with a rich presentation such as a link, badge,
   * or progress indicator. Do not combine independent fields in one cell.
   */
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
  /** Shared mutable CSS class used by both the header and table body grids. */
  gridClassName?: string;
  columnWidths?: Readonly<Record<string, number>>;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  onSelectAll?: () => void;
  onSort?: (field: string) => void;
  sortState?: SortState;
  renderColumnSettings?: () => React.ReactNode;
  onReorderColumns?: (activeKey: string, overKey: string) => void;
  onResizeColumn?: (key: string, width: number) => void;
  onAutoFitColumn?: (key: string, minimum: number, maximum: number) => void;
  onResetColumnWidth?: (key: string) => void;
  /** Custom content for the shared checkbox-column header. */
  renderCheckboxHeader?: () => React.ReactNode;
}

export const TABLE_SCORE_COLUMN_WIDTH_PX = 56;

/** Shared compact contract for numeric score columns in operational tables. */
export const TABLE_SCORE_COLUMN_PRESET = {
  width: `${TABLE_SCORE_COLUMN_WIDTH_PX}px`,
  stretch: false,
  autoFitWidth: TABLE_SCORE_COLUMN_WIDTH_PX,
} as const satisfies Pick<
  ColumnDef<unknown>,
  'autoFitWidth' | 'stretch' | 'width'
>;

export const TABLE_STATUS_COLUMN_WIDTH_PX = 82;

/** Shared compact contract for generic status columns in operational tables. */
export const TABLE_STATUS_COLUMN_PRESET = {
  width: `${TABLE_STATUS_COLUMN_WIDTH_PX}px`,
  stretch: false,
  autoFitWidth: TABLE_STATUS_COLUMN_WIDTH_PX,
} as const satisfies Pick<
  ColumnDef<unknown>,
  'autoFitWidth' | 'stretch' | 'width'
>;

export const TABLE_WEIGHT_COLUMN_WIDTH_PX = 72;

/** Shared compact contract for percentage weight columns in operational tables. */
export const TABLE_WEIGHT_COLUMN_PRESET = {
  width: `${TABLE_WEIGHT_COLUMN_WIDTH_PX}px`,
  stretch: false,
  autoFitWidth: TABLE_WEIGHT_COLUMN_WIDTH_PX,
} as const satisfies Pick<
  ColumnDef<unknown>,
  'autoFitWidth' | 'stretch' | 'width'
>;

export const TABLE_RUN_COUNT_COLUMN_WIDTH_PX = 80;

/** Shared compact contract for run-count columns in operational tables. */
export const TABLE_RUN_COUNT_COLUMN_PRESET = {
  width: `${TABLE_RUN_COUNT_COLUMN_WIDTH_PX}px`,
  stretch: false,
  autoFitWidth: TABLE_RUN_COUNT_COLUMN_WIDTH_PX,
} as const satisfies Pick<
  ColumnDef<unknown>,
  'autoFitWidth' | 'stretch' | 'width'
>;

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
  /**
   * Opt into selection from an ordinary data-cell click. By default rows are
   * opened through onRowClick, while Ctrl/Shift clicks still select rows with
   * a visible checkbox column.
   */
  selectOnRowClick?: boolean;
  // Drag selection props
  isDragSelecting?: boolean;
  onMouseDown?: (e: React.MouseEvent) => void;
  onMouseEnter?: () => void;
  // Middle click handler
  onAuxClick?: (e: React.MouseEvent) => void;
  // Selected items for bulk operations
  selectedIds?: Set<string>;
  selectedItems?: T[];
  /** Accessible name for the row, used by row navigation and action controls. */
  getRowLabel?: (item: T) => string;
  /** Custom content for the shared checkbox column. */
  renderCheckbox?: (item: T) => React.ReactNode;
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
  /** Accessible row name. Falls back to the visible cell contents when omitted. */
  getRowLabel?: (item: T) => string;
  /** Custom content for rows that use the shared checkbox column. */
  renderCheckbox?: (item: T) => React.ReactNode;
  /** Custom content for the shared checkbox-column header. */
  renderCheckboxHeader?: () => React.ReactNode;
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
  /**
   * Opt into selection from an ordinary data-cell click. By default rows are
   * opened through onRowClick, while Ctrl/Shift clicks still select rows with
   * a visible checkbox column.
   */
  selectOnRowClick?: boolean;
  onSelectRow?: (id: string) => void;
  onSelectAll?: () => void;
  /** Массовое обновление выделения (для drag selection) */
  onSelectIds?: (ids: Set<string>) => void;
  isAllSelected?: boolean;
  isIndeterminate?: boolean;
  sortState?: SortState;
  /** Ordered client-side sort rules. The first rule has the highest priority. */
  sortStates?: readonly SortState[];
  onSort?: (field: string) => void;
  /** Reorder ordinary columns by dragging their headers. */
  onMoveColumn?: (key: string, direction: 'up' | 'down') => void;
  /** Enable shared hover-only resize handles for ordinary columns. */
  enableColumnResizing?: boolean;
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
  /** Optional DOM target for rendering the shared pagination outside the table. */
  paginationTarget?: HTMLElement | null;
  /** Render the shared lower footer inside the table frame or as its sibling. */
  footerPlacement?: DataTableFooterPlacement;
  /** Shared lower-footer content rendered in the configured table slot. */
  footer?: React.ReactNode;
  /** Controls visibility of the shared lower footer. Defaults to true. */
  showFooter?: boolean;
  isLoading?: boolean;
  /** Default loading copy; ignored when `renderLoadingState` is supplied. */
  loadingMessage?: React.ReactNode;
  /** Error value or custom content. `Error` instances are reduced to their message. */
  error?: Error | React.ReactNode;
  /** State render hooks keep recovery actions owned by the consuming feature. */
  renderLoadingState?: () => React.ReactNode;
  renderEmptyState?: () => React.ReactNode;
  renderErrorState?: (error: Error | React.ReactNode) => React.ReactNode;
  emptyMessage?: React.ReactNode;
  className?: string;
  compact?: boolean;
  /** Transform rows into labelled cards below the shared mobile breakpoint. */
  responsiveCards?: boolean;
  /** Keep the table body in a bounded vertical viewport while retaining its footer. */
  verticalScroll?: boolean;
  /** Route ordinary vertical wheel gestures to the nearest scrollable page. */
  routeVerticalWheelToAncestor?: boolean;
  /** Keep the table viewport height tied to the selected page size. */
  stablePaginationHeight?: boolean;
  /** Page size to use for the stable viewport when pagination is owned by a parent. */
  stablePageSize?: number;
  detailingIds?: Set<string>;
  processingIds?: Set<string>;
}

// Square checkbox cell: 18px checkbox + 7px inset on each side.
export const CHECKBOX_COLUMN_WIDTH = '32px';
