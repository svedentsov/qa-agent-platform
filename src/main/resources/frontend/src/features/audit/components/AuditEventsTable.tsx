import { useMemo } from 'react';
import { Button, Spinner } from '@fluentui/react-components';
import { ChevronRight20Regular } from '@fluentui/react-icons';
import {
  AppDataGrid,
  AppStatusBadge,
  type AppDataGridColumn,
  type AppStatusTone,
} from '../../../components/fluent';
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

const outcomeTone = (outcome: string): AppStatusTone => {
  if (outcome === 'SUCCESS') return 'success';
  if (outcome === 'FAILURE') return 'danger';
  if (outcome === 'DENIED' || outcome === 'PARTIAL') return 'warning';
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
  const columns = useMemo<AppDataGridColumn<AuditEventListItem>[]>(() => [
    {
      columnId: 'occurredAt',
      label: 'Время',
      ariaSort: 'descending',
      minWidth: 156,
      idealWidth: 176,
      renderCell: (event) => <time dateTime={event.occurredAt}>{formatLocalTime(event.occurredAt)}</time>,
    },
    {
      columnId: 'category',
      label: 'Категория',
      minWidth: 142,
      idealWidth: 170,
      renderCell: (event) => (
        <AppStatusBadge tone="informative" title={event.category}>
          {CATEGORY_LABELS[event.category] || event.category}
        </AppStatusBadge>
      ),
    },
    {
      columnId: 'actor',
      label: 'Исполнитель',
      minWidth: 156,
      idealWidth: 200,
      renderCell: (event) => (
        <span className={styles.cellValue} title={principalLabel(event.actor)}>{principalLabel(event.actor)}</span>
      ),
    },
    {
      columnId: 'actorType',
      label: 'Тип исполнителя',
      minWidth: 120,
      idealWidth: 140,
      renderCell: (event) => <span className={styles.cellValue}>{event.actor?.type || '—'}</span>,
    },
    {
      columnId: 'eventType',
      label: 'Действие',
      minWidth: 210,
      idealWidth: 260,
      renderCell: (event) => (
        <span className={styles.cellValue} title={eventTypeLabel(event.eventType)}>{eventTypeLabel(event.eventType)}</span>
      ),
    },
    {
      columnId: 'eventCode',
      label: 'Код действия',
      minWidth: 180,
      idealWidth: 220,
      renderCell: (event) => <code className={styles.cellValue} title={event.eventType}>{event.eventType}</code>,
    },
    {
      columnId: 'target',
      label: 'Объект',
      minWidth: 150,
      idealWidth: 200,
      renderCell: (event) => (
        <span className={styles.cellValue} title={targetLabel(event.target)}>{targetLabel(event.target)}</span>
      ),
    },
    {
      columnId: 'targetId',
      label: 'ID объекта',
      minWidth: 110,
      idealWidth: 140,
      renderCell: (event) => (
        <code className={styles.cellValue} title={event.target?.id || undefined}>{shortId(event.target?.id)}</code>
      ),
    },
    {
      columnId: 'outcome',
      label: 'Результат',
      minWidth: 116,
      idealWidth: 132,
      renderCell: (event) => (
        <AppStatusBadge tone={outcomeTone(event.outcome)} title={event.outcome}>
          {OUTCOME_LABELS[event.outcome] || event.outcome}
        </AppStatusBadge>
      ),
    },
    {
      columnId: 'context',
      label: 'Контекст',
      minWidth: 110,
      idealWidth: 140,
      renderCell: (event) => (
        <code title={event.scope.projectId || event.correlation.runId || undefined}>
          {shortId(event.scope.projectId || event.correlation.runId || event.correlation.requestId)}
        </code>
      ),
    },
    {
      columnId: 'details',
      label: <span className={styles.srOnly}>Детали</span>,
      minWidth: 52,
      idealWidth: 52,
      renderCell: (event) => (
        <span className={styles.rowChevron} aria-hidden="true">
          <ChevronRight20Regular />
        </span>
      ),
    },
  ], [onOpen]);

  return (
    <div className={styles.tableRegion}>
      <AppDataGrid
        className={styles.auditGrid}
        items={events}
        columns={columns}
        getRowId={(event) => event.eventId}
        getRowLabel={(event) => `${eventTypeLabel(event.eventType)}, ${formatLocalTime(event.occurredAt)}`}
        getRowProps={(event) => ({
          'data-event-id': event.eventId,
          'aria-current': event.eventId === selectedEventId ? 'true' : undefined,
          className: event.eventId === selectedEventId ? styles.auditGridRowSelected : undefined,
        })}
        onRowClick={onOpen}
        ariaLabel="События аудита в порядке от новых к старым"
        responsiveCards
      />
      {hasMore && (
        <div className={styles.loadMoreRow}>
          <Button
            appearance="secondary"
            icon={loadingMore ? <Spinner size="tiny" /> : undefined}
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
