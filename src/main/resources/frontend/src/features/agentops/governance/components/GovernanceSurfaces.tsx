import React, {
  useEffect,
  useMemo,
  useState,
  type HTMLAttributes,
  type ReactNode,
} from 'react';
import {
  AppHeader,
  Button,
  Checkbox,
  Drawer,
  Modal,
  PageState as PlatformPageState,
} from '../../../../components';
import { cspClassName } from '../../../../security/cspDynamicStyles';
import styles from './GovernanceSurfaces.module.css';

export interface GovernanceDataGridColumn<T> {
  columnId: string;
  label: ReactNode;
  renderCell: (item: T) => ReactNode;
  compare?: (a: T, b: T) => number;
  minWidth?: number;
  idealWidth?: number;
  ariaSort?: 'ascending' | 'descending' | 'none';
}

type RowId = string | number;
type GovernanceRowProps = HTMLAttributes<HTMLTableRowElement> & { 'data-event-id'?: string };

export interface GovernanceDataGridProps<T> {
  items: T[];
  columns: GovernanceDataGridColumn<T>[];
  getRowId: (item: T) => RowId;
  ariaLabel: string;
  loading?: boolean;
  emptyTitle?: string;
  emptyDescription?: ReactNode;
  emptyAction?: ReactNode;
  selectionMode?: 'single' | 'multiselect';
  selectedItems?: Set<RowId>;
  onSelectionChange?: (selectedItems: Set<RowId>) => void;
  onRowClick?: (item: T, trigger: HTMLElement) => void;
  getRowLabel?: (item: T) => string;
  getRowProps?: (item: T) => GovernanceRowProps;
  pageSize?: number;
  pageResetKey?: string;
  responsiveCards?: boolean;
  fillAvailableWidth?: boolean;
  className?: string;
}

export const GovernanceDataGrid = <T,>({
  items,
  columns,
  getRowId,
  ariaLabel,
  loading = false,
  emptyTitle,
  emptyDescription,
  emptyAction,
  selectionMode,
  selectedItems = new Set<RowId>(),
  onSelectionChange,
  onRowClick,
  getRowLabel,
  getRowProps,
  pageSize,
  pageResetKey,
  responsiveCards = false,
  fillAvailableWidth = false,
  className = '',
}: GovernanceDataGridProps<T>) => {
  const [page, setPage] = useState(0);
  const [sort, setSort] = useState<{ columnId?: string; direction: 'ascending' | 'descending' }>({
    direction: 'ascending',
  });
  const pageCount = pageSize ? Math.max(1, Math.ceil(items.length / pageSize)) : 1;

  useEffect(() => setPage((current) => Math.min(current, pageCount - 1)), [pageCount]);
  useEffect(() => setPage(0), [pageResetKey]);

  const sortedItems = useMemo(() => {
    const column = columns.find((candidate) => candidate.columnId === sort.columnId);
    if (!column?.compare) return items;
    const direction = sort.direction === 'ascending' ? 1 : -1;
    return [...items].sort((left, right) => column.compare!(left, right) * direction);
  }, [columns, items, sort]);

  const visibleItems = useMemo(
    () => pageSize ? sortedItems.slice(page * pageSize, (page + 1) * pageSize) : sortedItems,
    [page, pageSize, sortedItems],
  );

  if (loading) return <PageState kind="loading" title="Загрузка данных…" />;
  if (!items.length) {
    return <PageState kind="empty" title={emptyTitle} description={emptyDescription} action={emptyAction} />;
  }

  const updateSelection = (item: T, checked: boolean) => {
    const id = getRowId(item);
    const next = selectionMode === 'single' ? new Set<RowId>() : new Set(selectedItems);
    if (checked) next.add(id);
    else next.delete(id);
    onSelectionChange?.(next);
  };

  const firstItem = page * (pageSize ?? items.length) + 1;
  const lastItem = Math.min(items.length, firstItem + visibleItems.length - 1);

  return (
    <div className={className}>
      <div className={styles.dataGridShell}>
        <table
          className={[
            styles.dataGrid,
            responsiveCards ? styles.responsiveCards : '',
            fillAvailableWidth ? styles.dataGridFill : '',
          ].filter(Boolean).join(' ')}
          aria-label={ariaLabel}
        >
          <thead>
            <tr role="row">
              {selectionMode ? <th className={styles.selectionCell} aria-label="Выбор строк" /> : null}
              {columns.map((column) => {
                const active = sort.columnId === column.columnId;
                const widthClass = cspClassName({
                  width: column.idealWidth ?? column.minWidth,
                  minWidth: column.minWidth,
                });
                return (
                  <th
                    key={column.columnId}
                    className={widthClass}
                    aria-sort={active ? sort.direction : column.ariaSort ?? (column.compare ? 'none' : undefined)}
                  >
                    {column.compare ? (
                      <Button
                        type="button"
                        appearance="subtle"
                        className={styles.sortButton}
                        onClick={() => {
                          setSort((current) => ({
                            columnId: column.columnId,
                            direction: current.columnId === column.columnId && current.direction === 'ascending'
                              ? 'descending'
                              : 'ascending',
                          }));
                          setPage(0);
                        }}
                      >
                        {column.label}{active ? (sort.direction === 'ascending' ? ' ↑' : ' ↓') : ''}
                      </Button>
                    ) : column.label}
                  </th>
                );
              })}
            </tr>
          </thead>
          <tbody>
            {visibleItems.map((item) => {
              const rowId = getRowId(item);
              const rowProps = getRowProps?.(item) ?? {};
              return (
                <tr
                  {...rowProps}
                  key={rowId}
                  role="row"
                  className={[
                    rowProps.className,
                    onRowClick ? styles.interactiveRow : '',
                  ].filter(Boolean).join(' ')}
                  tabIndex={onRowClick ? 0 : rowProps.tabIndex}
                  aria-label={getRowLabel?.(item)}
                  onClick={onRowClick ? (event) => {
                    rowProps.onClick?.(event);
                    if (event.defaultPrevented) return;
                    const target = event.target as HTMLElement;
                    if (target.closest('a, button, input, select, textarea')) return;
                    onRowClick(item, event.currentTarget);
                  } : rowProps.onClick}
                  onKeyDown={onRowClick ? (event) => {
                    rowProps.onKeyDown?.(event);
                    if (event.defaultPrevented || !['Enter', ' '].includes(event.key)) return;
                    const target = event.target as HTMLElement;
                    if (target.closest('a, button, input, select, textarea')) return;
                    event.preventDefault();
                    onRowClick(item, event.currentTarget);
                  } : rowProps.onKeyDown}
                >
                  {selectionMode ? (
                    <td className={styles.selectionCell} data-label="Выбрать">
                      <Checkbox
                        checked={selectedItems.has(rowId)}
                        aria-label={`Выбрать ${getRowLabel?.(item) ?? String(rowId)}`}
                        onChange={(event) => updateSelection(item, event.currentTarget.checked)}
                      />
                    </td>
                  ) : null}
                  {columns.map((column) => (
                    <td key={column.columnId} data-label={typeof column.label === 'string' ? column.label : undefined}>
                      {column.renderCell(item)}
                    </td>
                  ))}
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      {pageSize && pageCount > 1 ? (
        <nav className={styles.pagination} aria-label={`Страницы таблицы ${ariaLabel}`}>
          <span aria-live="polite">{firstItem}–{lastItem} из {items.length}</span>
          <Button type="button" appearance="subtle" disabled={page === 0} onClick={() => setPage((value) => Math.max(0, value - 1))}>
            Назад
          </Button>
          <Button type="button" appearance="subtle" disabled={page >= pageCount - 1} onClick={() => setPage((value) => Math.min(pageCount - 1, value + 1))}>
            Далее
          </Button>
        </nav>
      ) : null}
    </div>
  );
};

interface DialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: ReactNode;
  children: ReactNode;
  actions?: ReactNode;
  width?: number | string;
  modalType?: 'modal' | 'non-modal' | 'alert';
  ariaLabel?: string;
}

export const GovernanceDialog = ({ open, onOpenChange, title, children, actions, width = 640, ariaLabel }: DialogProps) => (
  <Modal
    isOpen={open}
    onClose={() => onOpenChange(false)}
    title={typeof title === 'string' ? title : ariaLabel ?? 'Диалог'}
    maxWidth={typeof width === 'number' ? `${width}px` : width}
    footer={actions}
  >
    <div className={styles.dialogBody}>{children}</div>
  </Modal>
);

interface DetailsDrawerProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  title: ReactNode;
  children: ReactNode;
  actions?: ReactNode;
  position?: 'start' | 'end';
  size?: 'small' | 'medium' | 'large' | 'full';
  modalType?: 'modal' | 'non-modal' | 'alert';
  closeLabel?: string;
  ariaLabel?: string;
  headerActions?: ReactNode;
  headerClassName?: string;
  footerClassName?: string;
  drawerClassName?: string;
  expanded?: boolean;
  variant?: 'default' | 'peek';
  restoreFocusTarget?: () => HTMLElement | null;
  suppressRestoreFocusRingOnEscape?: boolean;
}

const DRAWER_WIDTHS: Record<NonNullable<DetailsDrawerProps['size']>, string> = {
  small: '360px',
  medium: '560px',
  large: '760px',
  full: '100vw',
};

export const GovernanceDetailsDrawer = ({
  open,
  onOpenChange,
  title,
  children,
  actions,
  position = 'end',
  size = 'medium',
  ariaLabel,
  headerActions,
  drawerClassName,
}: DetailsDrawerProps) => (
  <Drawer
    isOpen={open}
    onClose={() => onOpenChange(false)}
    title={(
      <div className={styles.drawerHeaderActions}>
        <span aria-label={ariaLabel}>{title}</span>
        {headerActions}
      </div>
    )}
    ariaLabel={ariaLabel}
    width={DRAWER_WIDTHS[size]}
    side={position === 'start' ? 'left' : 'right'}
    footer={actions}
    className={drawerClassName}
  >
    <div className={styles.drawerBody}>{children}</div>
  </Drawer>
);

interface FilterBarProps {
  label: string;
  children: ReactNode;
  actions?: ReactNode;
  resultCount?: number;
  resultLabel?: string;
  appliedFilters?: ReactNode;
  className?: string;
}

export const GovernanceFilterBar = ({
  label,
  children,
  actions,
  resultCount,
  resultLabel = 'результатов',
  appliedFilters,
  className = '',
}: FilterBarProps) => (
  <section className={[styles.filterBar, className].filter(Boolean).join(' ')} aria-label={label}>
    <div className={styles.filterContent}>{children}</div>
    {actions ? <div className={styles.filterActions}>{actions}</div> : null}
    {typeof resultCount === 'number' || appliedFilters ? (
      <div className={styles.filterMeta} aria-live="polite">
        {typeof resultCount === 'number' ? <span>{resultCount} {resultLabel}</span> : null}
        {appliedFilters}
      </div>
    ) : null}
  </section>
);

interface PageStateProps {
  kind: 'loading' | 'empty' | 'error' | 'denied';
  title?: ReactNode;
  description?: ReactNode;
  action?: ReactNode;
  actionLabel?: ReactNode;
  onAction?: React.MouseEventHandler<HTMLButtonElement>;
  className?: string;
}

export const PageState = ({ kind, title, description, action, actionLabel, onAction, className }: PageStateProps) => (
  <div className={className}>
    <PlatformPageState
      kind={kind}
      title={title}
      description={description}
      variant="compact"
      primaryAction={actionLabel && onAction ? { label: actionLabel, onClick: onAction } : undefined}
    />
    {action}
  </div>
);

interface GovernancePageHeaderProps {
  title: string;
  description?: ReactNode;
  eyebrow?: string;
  actions?: ReactNode;
  children?: ReactNode;
  className?: string;
  compact?: boolean;
  sticky?: boolean;
}

export const GovernancePageHeader = ({
  title,
  description,
  eyebrow,
  actions,
  children,
  className = '',
  compact,
  sticky,
}: GovernancePageHeaderProps) => (
  <AppHeader compact={compact} sticky={sticky} className={[styles.pageHeader, className].filter(Boolean).join(' ')}>
    <div className={styles.pageHeading} data-app-page-header-leading="true">
      {eyebrow ? <p className={styles.pageMeta}>{eyebrow}</p> : null}
      <h1 className={styles.pageTitle} data-app-page-header-title="true">{title}</h1>
      {description ? <p className={styles.pageDescription}>{description}</p> : null}
      {children}
    </div>
    {actions ? <div className={styles.pageActions} data-app-page-header-actions="true">{actions}</div> : null}
  </AppHeader>
);
