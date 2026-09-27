import {
    useMemo,
    useState,
    type HTMLAttributes,
    type ReactNode,
} from 'react';
import {
    Badge,
    DateField,
    DetailsDrawer,
    Modal,
    PageState,
    type IsoDate,
} from '../../../components';
import { DataTable, type ColumnDef, type SortState } from '../../../components/table';
import styles from './ScheduleUi.module.css';

export type ScheduleStatusTone = 'neutral' | 'brand' | 'success' | 'warning' | 'danger' | 'informative';

const statusVariant: Record<ScheduleStatusTone, 'neutral' | 'primary' | 'success' | 'warning' | 'danger' | 'info'> = {
    neutral: 'neutral',
    brand: 'primary',
    success: 'success',
    warning: 'warning',
    danger: 'danger',
    informative: 'info',
};

export const ScheduleStatusBadge = ({
    children,
    tone = 'neutral',
    title,
}: {
    children: ReactNode;
    tone?: ScheduleStatusTone;
    title?: string;
}) => (
    <Badge
        variant={statusVariant[tone]}
        title={title}
        data-schedule-status-badge="true"
        data-tone={tone}
    >
        {children}
    </Badge>
);

type SchedulePageStateKind = 'loading' | 'empty' | 'no-results' | 'error';

export const SchedulePageState = ({
    kind,
    title,
    description,
    actionLabel,
    onAction,
    action,
    className = '',
}: {
    kind: SchedulePageStateKind;
    title?: string;
    description?: ReactNode;
    actionLabel?: string;
    onAction?: () => void;
    action?: ReactNode;
    className?: string;
}) => (
    <div className={[styles.pageState, className].filter(Boolean).join(' ')}>
        <PageState
            kind={kind === 'no-results' ? 'empty' : kind}
            title={title}
            description={description}
            primaryAction={actionLabel && onAction ? {
                label: actionLabel,
                onClick: onAction,
            } : undefined}
        />
        {action ? <div className={styles.pageStateAction}>{action}</div> : null}
    </div>
);

export const ScheduleFilterBar = ({
    label,
    children,
    actions,
    resultCount,
    resultLabel = 'результатов',
    appliedFilters,
    className = '',
}: {
    label: string;
    children: ReactNode;
    actions?: ReactNode;
    resultCount?: number;
    resultLabel?: string;
    appliedFilters?: ReactNode;
    className?: string;
}) => (
    <section
        data-app-filter-bar="true"
        className={[styles.filterBar, className].filter(Boolean).join(' ')}
        aria-label={label}
    >
        <div className={styles.filterContent}>{children}</div>
        {actions ? <div className={styles.filterActions}>{actions}</div> : null}
        {typeof resultCount === 'number' || appliedFilters ? (
            <div className={styles.filterMeta} aria-live="polite">
                {typeof resultCount === 'number' ? (
                    <span data-app-filter-result-count="true">{resultCount} {resultLabel}</span>
                ) : null}
                {appliedFilters}
            </div>
        ) : null}
    </section>
);

export interface ScheduleDataTableColumn<T> {
    columnId: string;
    label: string;
    renderCell: (item: T) => ReactNode;
    compare?: (left: T, right: T) => number;
    minWidth?: number;
    idealWidth?: number;
    ariaSort?: 'ascending' | 'descending' | 'none';
}

type ScheduleDataTableRowProps = HTMLAttributes<HTMLDivElement> & {
    'data-event-id'?: string;
};

export interface ScheduleDataTableProps<T> {
    items: T[];
    columns: ScheduleDataTableColumn<T>[];
    getRowId: (item: T) => string | number;
    ariaLabel: string;
    loading?: boolean;
    emptyTitle?: string;
    emptyDescription?: ReactNode;
    emptyAction?: ReactNode;
    selectedItems?: Set<string | number>;
    onSelectionChange?: (selectedItems: Set<string | number>) => void;
    onRowClick?: (item: T, trigger?: HTMLElement) => void;
    getRowLabel?: (item: T) => string;
    getRowProps?: (item: T) => ScheduleDataTableRowProps;
    pageSize?: number;
    pageResetKey?: string;
    responsiveCards?: boolean;
    className?: string;
}

export const ScheduleDataTable = <T,>({
    items,
    columns,
    getRowId,
    ariaLabel,
    loading = false,
    emptyTitle,
    emptyDescription,
    emptyAction,
    selectedItems,
    onSelectionChange,
    onRowClick,
    getRowLabel,
    getRowProps,
    pageSize,
    pageResetKey,
    responsiveCards = false,
    className = '',
}: ScheduleDataTableProps<T>) => {
    const [sortState, setSortState] = useState<SortState>({ field: '', desc: false });
    const idsByString = useMemo(
        () => new Map(items.map((item) => [String(getRowId(item)), getRowId(item)] as const)),
        [getRowId, items],
    );
    const sortIndexByColumn = useMemo(() => new Map(columns.map((column) => {
        if (!column.compare) return [column.columnId, null] as const;
        const sorted = [...items].sort(column.compare);
        return [
            column.columnId,
            new Map(sorted.map((item, index) => [String(getRowId(item)), index])),
        ] as const;
    })), [columns, getRowId, items]);
    const tableColumns = useMemo<ColumnDef<T>[]>(() => columns.map((column, index) => ({
        key: column.columnId,
        label: column.label,
        width: `${column.idealWidth ?? column.minWidth ?? 120}px`,
        sortable: Boolean(column.compare),
        visible: true,
        order: index,
        sortValue: column.compare
            ? (item) => sortIndexByColumn.get(column.columnId)?.get(String(getRowId(item))) ?? 0
            : undefined,
        render: (item) => column.renderCell(item),
    })), [columns, getRowId, sortIndexByColumn]);
    const actionsColumn = columns.find((column) => column.columnId === 'actions');
    const rowSelectedIds = useMemo(() => {
        if (selectedItems) return new Set(Array.from(selectedItems, String));
        if (!getRowProps) return undefined;
        return new Set(items
            .filter((item) => Boolean(getRowProps(item)['aria-selected']))
            .map((item) => String(getRowId(item))));
    }, [getRowId, getRowProps, items, selectedItems]);

    return (
        <DataTable
            key={pageResetKey}
            data={items}
            columns={tableColumns}
            getItemId={(item) => String(getRowId(item))}
            getRowLabel={getRowLabel}
            ariaLabel={ariaLabel}
            isLoading={loading}
            sortState={sortState}
            onSort={(field) => setSortState((current) => ({
                field,
                desc: current.field === field ? !current.desc : false,
            }))}
            selectedIds={rowSelectedIds}
            onSelectIds={onSelectionChange ? (ids) => onSelectionChange(new Set(
                Array.from(ids, (id) => idsByString.get(id) ?? id),
            )) : undefined}
            onRowClick={onRowClick ? (item) => onRowClick(item) : undefined}
            renderActions={actionsColumn ? (item) => actionsColumn.renderCell(item) : undefined}
            pagination={pageSize && items.length > pageSize ? {
                initialPageSize: pageSize,
                pageSizeOptions: [pageSize],
                showSummary: true,
            } : false}
            responsiveCards={responsiveCards}
            className={className}
            renderEmptyState={() => (
                <div className={styles.tableEmptyState}>
                    <PageState
                        kind="empty"
                        variant="compact"
                        title={emptyTitle}
                        description={emptyDescription}
                    />
                    {emptyAction ? <div className={styles.pageStateAction}>{emptyAction}</div> : null}
                </div>
            )}
        />
    );
};

export const ScheduleDialog = ({
    open,
    onOpenChange,
    title,
    children,
    actions,
    width = 640,
}: {
    open: boolean;
    onOpenChange: (open: boolean) => void;
    title: string;
    children: ReactNode;
    actions?: ReactNode;
    width?: number | string;
    modalType?: 'modal' | 'non-modal' | 'alert';
    ariaLabel?: string;
}) => (
    <Modal
        isOpen={open}
        onClose={() => onOpenChange(false)}
        title={title}
        maxWidth={typeof width === 'number' ? `${width}px` : width}
        footer={actions}
    >
        {children}
    </Modal>
);

const drawerWidths = {
    small: '400px',
    medium: '560px',
    large: '760px',
    full: '100%',
} as const;

export const ScheduleDrawer = ({
    open,
    onOpenChange,
    title,
    children,
    actions,
    position = 'end',
    size = 'medium',
    ariaLabel,
    closeLabel,
}: {
    open: boolean;
    onOpenChange: (open: boolean) => void;
    title: ReactNode;
    children: ReactNode;
    actions?: ReactNode;
    position?: 'start' | 'end';
    size?: keyof typeof drawerWidths;
    closeLabel?: string;
    ariaLabel?: string;
}) => (
    <DetailsDrawer
        open={open}
        onOpenChange={onOpenChange}
        title={title}
        ariaLabel={ariaLabel}
        closeLabel={closeLabel}
        actions={actions}
        position={position}
        modalType="modal"
        width={drawerWidths[size]}
    >
        {children}
    </DetailsDrawer>
);

const toIsoDate = (date: Date | null | undefined): IsoDate | null => {
    if (!date || Number.isNaN(date.getTime())) return null;
    const year = String(date.getFullYear()).padStart(4, '0');
    const month = String(date.getMonth() + 1).padStart(2, '0');
    const day = String(date.getDate()).padStart(2, '0');
    return `${year}-${month}-${day}` as IsoDate;
};

const fromIsoDate = (value: IsoDate | null): Date | null => {
    if (!value) return null;
    const [year, month, day] = value.split('-').map(Number);
    return new Date(year, month - 1, day);
};

export const ScheduleDateField = ({
    value,
    onChange,
    minDate,
    maxDate,
    timezone = 'Europe/Moscow',
    showTimezoneHint = true,
    hint,
    validationMessage,
    ...props
}: {
    label: string;
    value: Date | null;
    onChange: (value: Date | null) => void;
    id?: string;
    name?: string;
    required?: boolean;
    disabled?: boolean;
    minDate?: Date;
    maxDate?: Date;
    hint?: string;
    validationMessage?: string;
    timezone?: string;
    showTimezoneHint?: boolean;
    placeholder?: string;
}) => (
    <DateField
        {...props}
        value={toIsoDate(value)}
        min={toIsoDate(minDate) ?? undefined}
        max={toIsoDate(maxDate) ?? undefined}
        hint={hint ?? (showTimezoneHint ? `Часовой пояс: ${timezone}` : undefined)}
        error={validationMessage}
        onChange={(nextValue) => onChange(fromIsoDate(nextValue))}
    />
);
