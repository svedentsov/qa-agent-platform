import { ChevronRight, LoaderCircle } from 'lucide-react';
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

export const AuditEventsTable = ({
  events,
  onOpen,
  onLoadMore,
  hasMore,
  loadingMore,
}: {
  events: AuditEventListItem[];
  onOpen: (event: AuditEventListItem, trigger: HTMLButtonElement) => void;
  onLoadMore: () => void;
  hasMore: boolean;
  loadingMore: boolean;
}) => (
  <div className={styles.tableRegion}>
    <div className={styles.tableScroll}>
      <table className={styles.eventsTable}>
        <caption className={styles.srOnly}>События в порядке от новых к старым; порядок задаётся сервером.</caption>
        <thead>
          <tr>
            <th scope="col" aria-sort="descending">Время</th>
            <th scope="col">Категория</th>
            <th scope="col">Исполнитель</th>
            <th scope="col">Действие</th>
            <th scope="col">Объект</th>
            <th scope="col">Результат</th>
            <th scope="col">Контекст</th>
            <th scope="col"><span className={styles.srOnly}>Детали</span></th>
          </tr>
        </thead>
        <tbody>
          {events.map((event) => (
            <tr key={event.eventId} data-event-id={event.eventId}>
              <td data-label="Время"><time dateTime={event.occurredAt}>{formatLocalTime(event.occurredAt)}</time></td>
              <td data-label="Категория"><span className={styles.categoryBadge}>{CATEGORY_LABELS[event.category] || event.category}</span></td>
              <td data-label="Исполнитель">
                <span className={styles.primaryCell}>{principalLabel(event.actor)}</span>
                <span className={styles.secondaryCell}>{event.actor?.type || '—'}</span>
              </td>
              <td data-label="Действие">
                <span className={styles.primaryCell}>{eventTypeLabel(event.eventType)}</span>
                <code className={styles.secondaryCell}>{event.eventType}</code>
              </td>
              <td data-label="Объект" title={event.target?.id || undefined}>
                <span className={styles.primaryCell}>{targetLabel(event.target)}</span>
                {event.target?.id && <code className={styles.secondaryCell}>{shortId(event.target.id)}</code>}
              </td>
              <td data-label="Результат">
                <span className={`${styles.outcome} ${styles[`outcome${event.outcome}`] || ''}`}>
                  {OUTCOME_LABELS[event.outcome] || event.outcome}
                </span>
              </td>
              <td data-label="Контекст" title={event.scope.projectId || event.correlation.runId || undefined}>
                <code>{shortId(event.scope.projectId || event.correlation.runId || event.correlation.requestId)}</code>
              </td>
              <td className={styles.openCell}>
                <button
                  type="button"
                  className={styles.iconButton}
                  aria-label={`Открыть событие: ${eventTypeLabel(event.eventType)}`}
                  onClick={(clickEvent) => onOpen(event, clickEvent.currentTarget)}
                >
                  <ChevronRight size={18} aria-hidden="true" />
                </button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
    {hasMore && (
      <div className={styles.loadMoreRow}>
        <button type="button" className={styles.secondaryButton} onClick={onLoadMore} disabled={loadingMore}>
          {loadingMore && <LoaderCircle className={styles.spinner} size={16} aria-hidden="true" />}
          {loadingMore ? 'Загружаем…' : 'Загрузить ещё'}
        </button>
      </div>
    )}
  </div>
);

