import { useCallback, useMemo, useRef } from 'react';
import { AppIcon, Badge, Button, type BadgeVariant } from '../../../components';
import { DataTable, type ColumnDef } from '../../../components/table';
import type { AuditEventListItem } from '../api/auditApiTypes';
import {
  CATEGORY_LABELS,
  OUTCOME_LABELS,
  eventTypeLabel,
  formatLocalTime,
  principalLabel,
  shortId,
  targetLabel,
} from '../utils/auditPresentation';
import styles from '../pages/AuditPage.module.css';

const outcomeVariant = (outcome: string): BadgeVariant => {
  if (outcome === 'SUCCESS') return 'success';
  if (outcome === 'FAILURE' || outcome === 'TIMEOUT') return 'danger';
  if (outcome === 'DENIED' || outcome === 'PARTIAL' || outcome === 'CANCELLED') return 'warning';
  return 'neutral';
};

export const AuditEventsTable = ({
  events,
  selectedEventId,
  onOpen,
  onLoadMore,
  hasMore,
  loadingMore,
}: {
  events: AuditEventListItem[];
  selectedEventId?: string;
  onOpen: (event: AuditEventListItem, trigger: HTMLElement) => void;
  onLoadMore: () => void;
  hasMore: boolean;
  loadingMore: boolean;
}) => {
  const regionRef = useRef<HTMLDivElement>(null);
  const eventById = useMemo(
    () => new Map(events.map((event) => [event.eventId, event])),
    [events],
  );
  const selectedIds = useMemo(
    () => selectedEventId ? new Set([selectedEventId]) : new Set<string>(),
    [selectedEventId],
  );

  const resolveRowTrigger = useCallback((eventId: string): HTMLElement | null => {
    const row = Array.from(regionRef.current?.querySelectorAll<HTMLElement>('[data-table-row="true"]') ?? [])
      .find((candidate) => candidate.dataset.rowId === eventId);
    return row?.querySelector<HTMLElement>('[tabindex="0"]') ?? row ?? null;
  }, []);

  const openEvent = useCallback((event: AuditEventListItem) => {
    onOpen(event, resolveRowTrigger(event.eventId) ?? regionRef.current ?? document.body);
  }, [onOpen, resolveRowTrigger]);

  const columns = useMemo<ColumnDef<AuditEventListItem>[]>(() => [
    {
      key: 'occurredAt',
      label: 'Время (сначала новые)',
      width: 'minmax(156px, 176px)',
      sortable: false,
      visible: true,
      order: 0,
      render: (event) => <time dateTime={event.occurredAt}>{formatLocalTime(event.occurredAt)}</time>,
    },
    {
      key: 'category',
      label: 'Категория',
      width: 'minmax(142px, 170px)',
      sortable: false,
      visible: true,
      order: 1,
      render: (event) => (
        <Badge variant="info" title={event.category}>
          {CATEGORY_LABELS[event.category] || event.category}
        </Badge>
      ),
    },
    {
      key: 'actor',
      label: 'Исполнитель',
      width: 'minmax(156px, 200px)',
      sortable: false,
      visible: true,
      order: 2,
      render: (event) => (
        <span className={styles.cellValue} title={principalLabel(event.actor)}>{principalLabel(event.actor)}</span>
      ),
    },
    {
      key: 'actorType',
      label: 'Тип исполнителя',
      width: 'minmax(120px, 140px)',
      sortable: false,
      visible: true,
      order: 3,
      render: (event) => <span className={styles.cellValue}>{event.actor?.type || '—'}</span>,
    },
    {
      key: 'eventType',
      label: 'Действие',
      width: 'minmax(210px, 260px)',
      sortable: false,
      visible: true,
      order: 4,
      render: (event) => (
        <span className={styles.cellValue} title={eventTypeLabel(event.eventType)}>{eventTypeLabel(event.eventType)}</span>
      ),
    },
    {
      key: 'eventCode',
      label: 'Код действия',
      width: 'minmax(180px, 220px)',
      sortable: false,
      visible: true,
      order: 5,
      render: (event) => <code className={styles.cellValue} title={event.eventType}>{event.eventType}</code>,
    },
    {
      key: 'target',
      label: 'Объект',
      width: 'minmax(150px, 200px)',
      sortable: false,
      visible: true,
      order: 6,
      render: (event) => (
        <span className={styles.cellValue} title={targetLabel(event.target)}>{targetLabel(event.target)}</span>
      ),
    },
    {
      key: 'targetId',
      label: 'ID объекта',
      width: 'minmax(110px, 140px)',
      sortable: false,
      visible: true,
      order: 7,
      render: (event) => (
        <code className={styles.cellValue} title={event.target?.id || undefined}>{shortId(event.target?.id)}</code>
      ),
    },
    {
      key: 'outcome',
      label: 'Результат',
      width: 'minmax(116px, 132px)',
      sortable: false,
      visible: true,
      order: 8,
      render: (event) => (
        <Badge variant={outcomeVariant(event.outcome)} title={event.outcome}>
          {OUTCOME_LABELS[event.outcome] || event.outcome}
        </Badge>
      ),
    },
    {
      key: 'context',
      label: 'Контекст',
      width: 'minmax(110px, 140px)',
      sortable: false,
      visible: true,
      order: 9,
      render: (event) => (
        <code title={event.scope.projectId || event.correlation.runId || undefined}>
          {shortId(event.scope.projectId || event.correlation.runId || event.correlation.requestId)}
        </code>
      ),
    },
    {
      key: 'details',
      label: 'Детали',
      width: '52px',
      sortable: false,
      visible: true,
      order: 10,
      stretch: false,
      render: () => (
        <span className={styles.rowChevron} aria-hidden="true">
          <AppIcon name="chevron-right" size={20} />
        </span>
      ),
    },
  ], []);

  return (
    <div
      ref={regionRef}
      className={styles.tableRegion}
      onClickCapture={(event) => {
        const target = event.target as HTMLElement;
        if (target.closest('button, a, input, select, textarea')) return;
        const row = target.closest<HTMLElement>('[data-table-row="true"]');
        const rowEvent = row?.dataset.rowId ? eventById.get(row.dataset.rowId) : undefined;
        if (!row || !rowEvent) return;
        event.stopPropagation();
        onOpen(rowEvent, row.querySelector<HTMLElement>('[tabindex="0"]') ?? row);
      }}
    >
      <DataTable
        className={styles.auditGrid}
        data={events}
        columns={columns}
        getItemId={(event) => event.eventId}
        getRowLabel={(event) => `${eventTypeLabel(event.eventType)}, ${formatLocalTime(event.occurredAt)}`}
        onRowClick={openEvent}
        selectedIds={selectedIds}
        ariaLabel="События аудита в порядке от новых к старым"
        pagination={false}
        responsiveCards
        routeVerticalWheelToAncestor
      />
      {hasMore && (
        <div className={styles.loadMoreRow}>
          <Button
            variant="secondary"
            loading={loadingMore}
            onClick={onLoadMore}
            disabled={loadingMore}
          >
            {loadingMore ? 'Загружаем…' : 'Загрузить ещё'}
          </Button>
        </div>
      )}
    </div>
  );
};
