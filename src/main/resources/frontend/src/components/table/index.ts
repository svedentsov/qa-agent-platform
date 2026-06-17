// Table Components - Atomic Design
// Organisms
export { DataTable } from './DataTable';
export type { DataTableProps, ColumnDef, SortState, GenerationRowConfig } from './types';

// Molecules
export { TableHeader } from './molecules/TableHeader';
export { TableRow } from './molecules/TableRow';
export { TableColumnSettings } from './molecules/TableColumnSettings';
export { ActionsMenu } from './molecules/ActionsMenu';
export { MiniProgress } from './molecules/MiniProgress';
export type { MiniProgressProps, EnrichmentStatus } from './molecules/MiniProgress';
export { InlineEditableSelect } from './molecules/InlineEditableSelect';
export type { InlineEditableSelectOption, InlineEditableSelectProps } from './molecules/InlineEditableSelect';

// Atoms
export { TableCheckbox } from './atoms/TableCheckbox';
export { TableSortIcon } from './atoms/TableSortIcon';
export { TableCell } from './atoms/TableCell';
export { TableHeaderCell } from './atoms/TableHeaderCell';
export { TitleCell } from './atoms/TitleCell';
export type { TitleCellProps } from './atoms/TitleCell';
export { DateCell } from './atoms/DateCell';
export type { DateCellProps } from './atoms/DateCell';
export { StepsCell } from './atoms/StepsCell';
export type { StepsCellProps } from './atoms/StepsCell';
export { TokensCell } from './atoms/TokensCell';
export type { TokensCellProps } from './atoms/TokensCell';
export { AuthorCell } from './atoms/AuthorCell';
export type { AuthorCellProps } from './atoms/AuthorCell';
export { SelectionRect } from './atoms/SelectionRect';
export type { SelectionRectProps } from './atoms/SelectionRect';

// Menu components (re-exported from menu module for backward compatibility)
export { ContextMenu } from '../menu/molecules';
export type { ContextMenuItem } from '../menu/molecules';
export { RowActionsMenu } from '../menu/organisms';
export type { RowActionItem } from '../menu/organisms';

// Hooks
export { useTableSettings, useTableSelection } from './hooks/useTableSettings';
export { useDragSelection } from './hooks/useDragSelection';
export type { DragSelectionOptions, DragSelectionState } from './hooks/useDragSelection';
export { useSelectionHandlers } from './hooks/useSelectionHandlers';
export type { UseSelectionHandlersOptions, SelectionHandlers } from './hooks/useSelectionHandlers';

// Constants
export { CHECKBOX_COLUMN_WIDTH } from './types';
