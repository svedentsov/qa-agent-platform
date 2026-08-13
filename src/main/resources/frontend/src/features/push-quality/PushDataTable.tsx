import { Spinner } from '@fluentui/react-components';
import React, { useMemo } from 'react';
import {
  type ColumnDef,
  DataTable,
  type DataTableProps,
  TableColumnSettings,
  useTableSettings,
} from '../../components/table';
import {
  DataTableToolbar,
  TableToolbarButton,
} from '../../components/table-toolbar';
import styles from './PushQualityPage.module.css';

type PushDataTableToolbar = {
  className?: string;
  left?: React.ReactNode;
  right?: React.ReactNode;
  below?: React.ReactNode;
};

type Props<T> = Omit<DataTableProps<T>, 'ariaLabel' | 'columns'> & {
  ariaLabel: string;
  defaultColumns: ColumnDef<T>[];
  tableId: string;
  configurable?: boolean;
  contained?: boolean;
  framed?: boolean;
  toolbar?: PushDataTableToolbar;
};

export const PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD = 10;

export const PushDataTable = <T,>({
  ariaLabel,
  className = '',
  compact = true,
  defaultColumns,
  configurable = defaultColumns.length
    >= PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD,
  contained = false,
  framed = true,
  onRowClick,
  pagination,
  routeVerticalWheelToAncestor = true,
  tableId,
  toolbar,
  ...dataTableProps
}: Props<T>) => {
  const {
    columns,
    isLoaded,
    moveColumn,
    resetSettings,
    toggleColumnVisibility,
  } = useTableSettings<T>(tableId, defaultColumns);
  const displayedColumns = useMemo(
    () => configurable
      ? columns
      : defaultColumns,
    [columns, configurable, defaultColumns],
  );
  const configurableColumns = useMemo(
    () => columns.filter(column => (
      column.key !== 'checkbox' && column.key !== 'actions'
    )),
    [columns],
  );
  const visibleColumnsCount = useMemo(
    () => configurableColumns.filter(column => column.visible).length,
    [configurableColumns],
  );

  if (!isLoaded) {
    return <Spinner size="small" label="Загрузка таблицы" />;
  }

  return (
    <>
      {toolbar && (
        <DataTableToolbar
          visible
          className={toolbar.className}
          marginBottom={0}
          left={toolbar.left}
          right={(
            <>
              {toolbar.right}
              {configurable && (
                <TableColumnSettings
                  columns={columns}
                  onToggleVisibility={toggleColumnVisibility}
                  onMoveColumn={moveColumn}
                  onReset={resetSettings}
                  trigger={(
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
                  )}
                />
              )}
            </>
          )}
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
        onMoveColumn={configurable ? moveColumn : undefined}
        onRowClick={onRowClick}
        pagination={pagination === false
          ? false
          : pagination}
        routeVerticalWheelToAncestor={routeVerticalWheelToAncestor}
        columnSettings={!toolbar && configurable ? {
          allColumns: columns,
          onToggleVisibility: toggleColumnVisibility,
          onMoveColumn: moveColumn,
          onReset: resetSettings,
        } : undefined}
      />
    </>
  );
};
