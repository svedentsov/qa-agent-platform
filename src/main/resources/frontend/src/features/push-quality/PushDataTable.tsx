import {
  PushSpinner,
} from './PushQualityPlatformUi';
import React, { useCallback, useEffect, useMemo, useState } from 'react';
import {
  type ColumnDef,
  DataTable,
  type DataTableProps,
  type SortState,
  TableColumnSettings,
  useTableSettings,
} from '../../components/table';
import {
  DataTableToolbar,
  type DataTableToolbarGroupingControl,
  type DataTableToolbarLayout,
  TableSortControl,
  TableToolbarButton,
} from '../../components/table-toolbar';
import { Columns3 } from 'lucide-react';
import styles from './PushQualityPage.module.css';

type PushDataTableToolbar = {
  className?: string;
  left?: React.ReactNode;
  filtering?: React.ReactNode;
  right?: React.ReactNode;
  below?: React.ReactNode;
  grouping?: DataTableToolbarGroupingControl
    | DataTableToolbarGroupingControl[];
  layout?: DataTableToolbarLayout;
  sortStates?: readonly SortState[];
  onSortStatesChange?: (sortStates: SortState[]) => void;
};

type Props<T> = Omit<DataTableProps<T>, 'ariaLabel' | 'columns'> & {
  ariaLabel: string;
  columnOrderRevision?: number;
  columnVisibilityRevision?: number;
  defaultColumns: ColumnDef<T>[];
  defaultSortState?: SortState;
  temporarilyHiddenColumnKeys?: readonly string[];
  tableId: string;
  configurable?: boolean;
  contained?: boolean;
  framed?: boolean;
  columnSettingsIconOnly?: boolean;
  toolbar?: PushDataTableToolbar;
};

export const PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD = 10;
const EMPTY_HIDDEN_COLUMN_KEYS: readonly string[] = [];

export const PushDataTable = <T,>({
  ariaLabel,
  className = '',
  columnOrderRevision,
  columnVisibilityRevision,
  compact = true,
  defaultColumns,
  defaultSortState,
  configurable = defaultColumns.length
    >= PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD,
  contained = false,
  framed = true,
  temporarilyHiddenColumnKeys = EMPTY_HIDDEN_COLUMN_KEYS,
  columnSettingsIconOnly = false,
  footerPlacement = 'outside',
  onRowClick,
  onSort: controlledOnSort,
  pagination,
  routeVerticalWheelToAncestor = true,
  stablePaginationHeight = false,
  sortState: controlledSortState,
  sortStates: controlledSortStates,
  tableId,
  toolbar,
  ...dataTableProps
}: Props<T>) => {
  const [internalSortState, setInternalSortState] = useState<SortState>(
    () => defaultSortState ?? { field: '', desc: false },
  );
  const {
    columns,
    isLoaded,
    moveColumn,
    resetSettings,
    toggleColumnVisibility,
  } = useTableSettings<T>(tableId, defaultColumns, {
    columnOrderRevision,
    columnVisibilityRevision,
  });
  const temporarilyHiddenColumnKeySet = useMemo(
    () => new Set(temporarilyHiddenColumnKeys),
    [temporarilyHiddenColumnKeys],
  );
  const temporarilyHiddenColumnSignature = temporarilyHiddenColumnKeys
    .join('\u0001');
  const [revealedTemporaryColumnKeys, setRevealedTemporaryColumnKeys] =
    useState<Set<string>>(new Set());
  useEffect(() => {
    setRevealedTemporaryColumnKeys(new Set());
  }, [temporarilyHiddenColumnSignature]);
  const applyTemporaryVisibility = useCallback((
    sourceColumns: ColumnDef<T>[],
  ): ColumnDef<T>[] => sourceColumns.map(column => (
    temporarilyHiddenColumnKeySet.has(column.key)
      && !revealedTemporaryColumnKeys.has(column.key)
      ? { ...column, visible: false }
      : column
  )), [revealedTemporaryColumnKeys, temporarilyHiddenColumnKeySet]);
  const displayedColumns = useMemo(
    () => applyTemporaryVisibility(configurable ? columns : defaultColumns),
    [applyTemporaryVisibility, columns, configurable, defaultColumns],
  );
  const settingsColumns = useMemo(
    () => applyTemporaryVisibility(columns),
    [applyTemporaryVisibility, columns],
  );
  const configurableColumns = useMemo(
    () => settingsColumns.filter(column => (
      column.key !== 'checkbox' && column.key !== 'actions'
    )),
    [settingsColumns],
  );
  const visibleColumnsCount = useMemo(
    () => configurableColumns.filter(column => column.visible).length,
    [configurableColumns],
  );
  const handleToggleColumnVisibility = useCallback((key: string) => {
    if (!temporarilyHiddenColumnKeySet.has(key)) {
      toggleColumnVisibility(key);
      return;
    }

    if (revealedTemporaryColumnKeys.has(key)) {
      setRevealedTemporaryColumnKeys(current => {
        const next = new Set(current);
        next.delete(key);
        return next;
      });
      return;
    }

    const column = columns.find(item => item.key === key);
    if (column && !column.visible) toggleColumnVisibility(key);
    setRevealedTemporaryColumnKeys(current => new Set(current).add(key));
  }, [
    columns,
    revealedTemporaryColumnKeys,
    temporarilyHiddenColumnKeySet,
    toggleColumnVisibility,
  ]);
  const handleResetSettings = useCallback(() => {
    resetSettings();
    setRevealedTemporaryColumnKeys(new Set());
  }, [resetSettings]);
  const handleInternalSort = useCallback((field: string) => {
    setInternalSortState(current => ({
      field,
      desc: current.field === field ? !current.desc : false,
    }));
  }, []);
  const activeSortStates = toolbar?.sortStates ?? controlledSortStates;
  const activeSortState = controlledSortState
    ?? activeSortStates?.[0]
    ?? internalSortState;
  const handleSort = controlledOnSort ?? handleInternalSort;
  const hasSortControl = displayedColumns.some(column => column.sortable);
  const showToolbar = Boolean(toolbar || hasSortControl);

  if (!isLoaded) {
    return <PushSpinner size="small" label="Загрузка таблицы" />;
  }

  return (
    <>
      {showToolbar && (
        <DataTableToolbar
          visible
          className={toolbar?.className}
          layout={toolbar?.layout}
          marginBottom={0}
          left={toolbar?.left}
          filtering={toolbar?.filtering}
          sorting={hasSortControl ? (
            <TableSortControl
              columns={displayedColumns}
              sortState={activeSortState}
              onSort={handleSort}
              sortStates={activeSortStates}
              onSortStatesChange={toolbar?.onSortStatesChange}
            />
          ) : undefined}
          grouping={toolbar?.grouping}
          right={(toolbar?.right || configurable) ? (
            <>
              {toolbar?.right}
              {configurable && (
                <TableColumnSettings
                  columns={settingsColumns}
                  onToggleVisibility={handleToggleColumnVisibility}
                  onMoveColumn={moveColumn}
                  onReset={handleResetSettings}
                  trigger={(
                    columnSettingsIconOnly ? (
                      <TableToolbarButton
                        type="button"
                        icon={<Columns3 size={16} aria-hidden="true" />}
                        iconOnly
                        tooltip="Настройка колонок"
                        aria-label={`Настройка колонок: ${
                          visibleColumnsCount
                        } из ${configurableColumns.length}`}
                      />
                    ) : (
                      <TableToolbarButton
                        type="button"
                        iconOnly={false}
                        tooltip="Настройка колонок"
                        aria-label={`Настройка колонок: ${
                          visibleColumnsCount
                        } из ${configurableColumns.length}`}
                      >
                        Колонки {visibleColumnsCount}/{configurableColumns.length}
                      </TableToolbarButton>
                    )
                  )}
                />
              )}
            </>
          ) : undefined}
        />
      )}
      {toolbar?.below}
      <DataTable<T>
        {...dataTableProps}
        ariaLabel={ariaLabel}
        className={`${framed ? 'data-table-frame' : ''} ${
          framed && contained ? 'data-table-frame-contained' : ''
        } ${
          styles.pushDataTable
        } ${onRowClick ? styles.pushDataTableInteractive : ''} ${className}`}
        compact={compact}
        columns={displayedColumns}
        footerPlacement={footerPlacement}
        onMoveColumn={configurable ? moveColumn : undefined}
        onRowClick={onRowClick}
        onSort={handleSort}
        pagination={pagination === false
          ? false
          : pagination}
        routeVerticalWheelToAncestor={routeVerticalWheelToAncestor}
        stablePaginationHeight={stablePaginationHeight}
        sortState={activeSortState}
        sortStates={activeSortStates}
        columnSettings={!showToolbar && configurable ? {
          allColumns: settingsColumns,
          onToggleVisibility: handleToggleColumnVisibility,
          onMoveColumn: moveColumn,
          onReset: handleResetSettings,
        } : undefined}
      />
    </>
  );
};
