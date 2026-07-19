import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AlertCircle, Clock3, RefreshCw, ScrollText, ShieldX } from 'lucide-react';
import { useRouter } from '../../../hooks/useRouter';
import { useAuthStore } from '../../../state/useUserStore';
import { useSettingsDialogStore } from '../../../state/useSettingsDialogStore';
import { AuditApiError } from '../api/auditApi';
import type { AuditEventListItem } from '../api/auditApiTypes';
import { AuditEventDetailPanel } from '../components/AuditEventDetailPanel';
import { AuditEventsTable } from '../components/AuditEventsTable';
import { AuditExportPanel } from '../components/AuditExportPanel';
import { AuditFiltersBar } from '../components/AuditFiltersBar';
import { AuditSourceHealth } from '../components/AuditSourceHealth';
import { useAuditQueries } from '../hooks/useAuditQueries';
import {
  EMPTY_AUDIT_URL_STATE,
  hasAuditFilters,
  parseAuditUrl,
  serializeAuditUrl,
  toAuditListFilters,
  type AuditUrlState,
} from '../utils/auditFilterQuery';
import { formatLocalTime, formatUtcTime } from '../utils/auditPresentation';
import styles from './AuditPage.module.css';

const queryErrorMessage = (error: unknown): string => {
  if (error instanceof AuditApiError) {
    if (error.code === 'AUDIT_FILTER_INVALID') return 'Сервер отклонил параметры фильтра. Проверьте период и точные идентификаторы.';
    if (error.code === 'AUDIT_SOURCE_INCOMPLETE') return 'Источник не может гарантировать полноту выдачи. Повторите запрос позже.';
    return error.message;
  }
  return 'Не удалось получить события аудита.';
};

const ErrorState = ({ error, onRetry }: { error: unknown; onRetry: () => void }) => (
  <section className={styles.stateCard} role="alert">
    <AlertCircle size={36} aria-hidden="true" />
    <h2>Не удалось загрузить аудит</h2>
    <p>{queryErrorMessage(error)}</p>
    {error instanceof AuditApiError && error.diagnosticReference && (
      <p>Диагностическая ссылка: <code>{error.diagnosticReference}</code></p>
    )}
    <button type="button" className={styles.secondaryButton} onClick={onRetry}>Повторить</button>
  </section>
);

const LoadingTable = () => (
  <div className={styles.tableSkeleton} role="status" aria-label="Загружаем события аудита">
    {Array.from({ length: 8 }, (_, index) => <span key={index} />)}
  </div>
);

let auditDrawerOriginEventId: string | undefined;
let auditPendingFocusEventId: string | undefined;

export const AuditPage = () => {
  const { search, navigate, replace } = useRouter();
  const openSettings = useSettingsDialogStore((store) => store.openSettings);
  const profile = useAuthStore((state) => state.user);
  const parsed = useMemo(() => parseAuditUrl(search), [search]);
  const state = parsed.state;
  const filters = useMemo(() => toAuditListFilters(state), [state]);
  const [snapshotEpoch, setSnapshotEpoch] = useState(0);
  const openerRef = useRef<HTMLElement | null>(null);
  const queries = useAuditQueries({
    profile,
    filters,
    eventId: state.eventId,
    snapshotEpoch,
  });

  useEffect(() => {
    if (parsed.ignoredUnsafeParameters) replace(serializeAuditUrl(state));
  }, [parsed.ignoredUnsafeParameters, replace, state]);

  useEffect(() => {
    if (state.eventId || !queries.events.data) return;
    const focusEventId = auditPendingFocusEventId;
    if (!focusEventId) {
      auditDrawerOriginEventId = undefined;
      return;
    }
    const focusFrame = window.requestAnimationFrame(() => {
      const target = Array.from(document.querySelectorAll<HTMLElement>('[data-event-id]'))
        .find((row) => row.dataset.eventId === focusEventId)
        ?.querySelector<HTMLElement>('button');
      if (!target) return;
      target.focus({ preventScroll: true });
      auditPendingFocusEventId = undefined;
      auditDrawerOriginEventId = undefined;
    });
    return () => window.cancelAnimationFrame(focusFrame);
  }, [queries.events.data, state.eventId]);

  useEffect(() => () => {
    if (window.location.pathname !== '/audit') {
      auditDrawerOriginEventId = undefined;
      auditPendingFocusEventId = undefined;
    }
  }, []);

  const applyState = useCallback((next: AuditUrlState) => {
    setSnapshotEpoch((current) => current + 1);
    navigate(serializeAuditUrl({ ...next, eventId: undefined }));
  }, [navigate]);

  const openEvent = useCallback((event: AuditEventListItem, trigger: HTMLButtonElement) => {
    auditDrawerOriginEventId = event.eventId;
    openerRef.current = trigger;
    navigate(serializeAuditUrl({ ...state, eventId: event.eventId }));
  }, [navigate, state]);

  const closeDetail = useCallback(() => {
    auditPendingFocusEventId = auditDrawerOriginEventId || state.eventId;
    navigate(serializeAuditUrl({ ...state, eventId: undefined }));
  }, [navigate, state]);

  const showRelated = useCallback((related: Partial<AuditUrlState>) => {
    applyState({
      ...EMPTY_AUDIT_URL_STATE,
      from: state.from,
      to: state.to,
      ...related,
    });
  }, [applyState, state.from, state.to]);

  const refreshSnapshot = useCallback(() => {
    setSnapshotEpoch((current) => current + 1);
  }, []);

  if (queries.capabilities.isPending) {
    return (
      <section className={styles.page}>
        <div className={styles.stateCard} role="status"><Clock3 size={34} /><h1>Проверяем доступ к аудиту…</h1></div>
      </section>
    );
  }

  if (queries.capabilities.isError) {
    return <section className={styles.page}><ErrorState error={queries.capabilities.error} onRetry={() => void queries.capabilities.refetch()} /></section>;
  }

  if (!queries.capabilities.data?.uiEnabled) {
    return (
      <section className={styles.page}>
        <section className={styles.stateCard} role="status">
          <ScrollText size={38} aria-hidden="true" />
          <h1>Раздел аудита отключён</h1>
          <p>Интерфейс находится за серверным rollout-флагом. Backend authorization остаётся обязательной после включения.</p>
        </section>
      </section>
    );
  }

  if (!queries.capabilities.data?.view) {
    return (
      <section className={styles.page}>
        <section className={styles.stateCard} role="alert">
          <ShieldX size={38} aria-hidden="true" />
          <h1>Недостаточно прав</h1>
          <p>Для раздела требуется право <code>AUDIT_VIEW</code> и роль администратора.</p>
          <button type="button" className={styles.secondaryButton} onClick={openSettings}>Вернуться к личным настройкам</button>
        </section>
      </section>
    );
  }

  const pages = queries.events.data?.pages || [];
  const events = pages.flatMap((page) => page.items);
  const firstPage = pages[0];
  const lastPage = pages[pages.length - 1];
  const cursorError = queries.events.error instanceof AuditApiError
    && queries.events.error.code === 'AUDIT_CURSOR_INVALID';
  const filtered = hasAuditFilters(state);

  return (
    <section className={styles.page}>
      <header className={styles.pageHeader}>
        <div>
          <p className={styles.eyebrow}><ScrollText size={15} aria-hidden="true" /> Контроль и расследование</p>
          <h1>Аудит</h1>
          <p>Хронология действий пользователей, агентов, интеграций и системных процессов.</p>
        </div>
        <div className={styles.scopeBadge} title="MVP использует серверную instance-level область администратора">
          Область: {queries.capabilities.data.instanceScopeOnly ? 'вся система' : 'разрешённые проекты'}
        </div>
      </header>

      <AuditFiltersBar
        value={state}
        eventTypes={queries.eventTypes.data || []}
        maxRangeDays={queries.capabilities.data.maxRangeDays}
        onApply={applyState}
      />

      {queries.capabilities.data.export && <AuditExportPanel filters={filters} />}

      {queries.eventTypes.isError && (
        <div className={styles.staleBanner} role="status">
          <AlertCircle size={18} aria-hidden="true" />
          <div><strong>Каталог типов временно недоступен</strong><p>Список событий остаётся доступен, но фильтр по типу ограничен.</p></div>
        </div>
      )}

      {firstPage && <AuditSourceHealth sources={firstPage.sourceHealth || []} />}

      {firstPage && (
        <div className={styles.snapshotBar} role="status">
          <span>
            Snapshot зафиксирован {formatLocalTime(firstPage.snapshotAt)}
            <span className={styles.srOnly}>; UTC {formatUtcTime(firstPage.snapshotAt)}</span>.
            Новые события не меняют уже открытую выдачу.
          </span>
          <button type="button" className={styles.linkButton} onClick={refreshSnapshot}>
            <RefreshCw size={15} aria-hidden="true" /> Обновить выдачу
          </button>
        </div>
      )}

      {queries.newEvents.data?.hasNewEvents && (
        <div className={styles.newEventsBanner} role="status" aria-live="polite">
          <span>После текущего snapshot появились новые события. Открытая выдача не изменена.</span>
          <button type="button" className={styles.primaryButton} onClick={refreshSnapshot}>
            Показать новые события
          </button>
        </div>
      )}

      {queries.newEvents.isError && firstPage && (
        <div className={styles.probeWarning} role="status">
          Не удалось проверить наличие новых событий. Текущий snapshot остаётся доступен.
        </div>
      )}

      {cursorError && events.length > 0 && (
        <div className={styles.staleBanner} role="alert">
          <Clock3 size={18} aria-hidden="true" />
          <div>
            <strong>Snapshot устарел</strong>
            <p>Продолжить эту выдачу нельзя. Обновите её, чтобы не смешивать старые и новые строки.</p>
            <button type="button" className={styles.linkButton} onClick={refreshSnapshot}>Начать с нового snapshot</button>
          </div>
        </div>
      )}

      {queries.events.isPending && <LoadingTable />}
      {queries.events.isError && events.length === 0 && <ErrorState error={queries.events.error} onRetry={refreshSnapshot} />}
      {!queries.events.isPending && !queries.events.isError && events.length === 0 && (
        <section className={styles.emptyState}>
          <ScrollText size={34} aria-hidden="true" />
          <h2>{filtered ? 'По фильтрам событий не найдено' : 'Событий за последние 24 часа нет'}</h2>
          <p>{filtered ? 'Измените период или снимите часть фильтров.' : 'Новые события появятся после действий в системе.'}</p>
          {filtered && <button type="button" className={styles.secondaryButton} onClick={() => applyState({ ...EMPTY_AUDIT_URL_STATE })}>Сбросить фильтры</button>}
        </section>
      )}
      {events.length > 0 && (
        <AuditEventsTable
          events={events}
          onOpen={openEvent}
          onLoadMore={() => void queries.events.fetchNextPage()}
          hasMore={Boolean(lastPage?.hasMore && !cursorError)}
          loadingMore={queries.events.isFetchingNextPage}
        />
      )}
      {queries.events.isFetchNextPageError && !cursorError && (
        <div className={styles.inlineError} role="alert">
          Не удалось загрузить следующую страницу. Текущие строки сохранены.
          <button type="button" className={styles.linkButton} onClick={() => void queries.events.fetchNextPage()}>Повторить</button>
        </div>
      )}

      {state.eventId && (
        <AuditEventDetailPanel
          eventId={state.eventId}
          data={queries.detail.data}
          loading={queries.detail.isPending}
          error={queries.detail.error}
          related={queries.related.data}
          relatedLoading={queries.related.isPending}
          relatedError={queries.related.error}
          canViewSensitive={queries.capabilities.data.viewSensitive}
          opener={openerRef.current}
          onClose={closeDetail}
          onOpenRelated={(eventId) => navigate(serializeAuditUrl({ ...state, eventId }))}
          onRelated={showRelated}
        />
      )}
    </section>
  );
};
