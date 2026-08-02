import { Spinner } from '@fluentui/react-components';
import React, { useMemo } from 'react';
import {
  type ColumnDef,
  DataTable,
  type DataTableProps,
  useTableSettings,
} from '../../components/table';
import styles from './PushQualityPage.module.css';

type Props<T> = Omit<DataTableProps<T>, 'ariaLabel' | 'columns'> & {
  ariaLabel: string;
  defaultColumns: ColumnDef<T>[];
  tableId: string;
  configurable?: boolean;
  framed?: boolean;
};

export const PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD = 10;

export const PushDataTable = <T,>({
  ariaLabel,
  className = '',
  compact = true,
  defaultColumns,
  configurable = defaultColumns.length
    >= PUSH_DATA_TABLE_CONFIGURABLE_COLUMN_THRESHOLD,
  framed = true,
  onRowClick,
  routeVerticalWheelToAncestor = true,
  tableId,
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

  if (!isLoaded) {
    return <Spinner size="small" label="Загрузка таблицы" />;
  }

  return (
    <DataTable<T>
      {...dataTableProps}
      ariaLabel={ariaLabel}
      className={`${framed ? 'data-table-frame' : ''} ${styles.pushDataTable} ${
        onRowClick ? styles.pushDataTableInteractive : ''
      } ${className}`}
      compact={compact}
      columns={displayedColumns}
      onRowClick={onRowClick}
      routeVerticalWheelToAncestor={routeVerticalWheelToAncestor}
      columnSettings={configurable ? {
        allColumns: columns,
        onToggleVisibility: toggleColumnVisibility,
        onMoveColumn: moveColumn,
        onReset: resetSettings,
      } : undefined}
    />
  );
};
