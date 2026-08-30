import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AppIcon, Badge, Button, FeedbackBanner, PageState } from '../../../components';
import { PageHeader } from '../../../components/containers/PageHeader';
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
  <PageState
    kind="error"
    title="Не удалось загрузить аудит"
    description={(
      <span>
        {queryErrorMessage(error)}
        {error instanceof AuditApiError && error.diagnosticReference && (
          <> Диагностическая ссылка: <code>{error.diagnosticReference}</code>.</>
        )}
      </span>
    )}
    retryLabel="Повторить"
    onRetry={onRetry}
  />
);

const AuditHeader = ({ scope }: { scope?: string }) => (
  <PageHeader
    sticky
    title="Аудит"
    subtitle="Хронология действий пользователей, агентов, интеграций и системных процессов."
    badges={scope ? (
      <Badge variant="info" title="Область серверной авторизации аудита">
        Область: {scope}
      </Badge>
    ) : undefined}
  />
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
      const row = Array.from(document.querySelectorAll<HTMLElement>('[data-row-id]'))
        .find((candidate) => candidate.dataset.rowId === focusEventId);
      const target = row?.querySelector<HTMLElement>('[tabindex="0"]') ?? row ?? null;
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

  const openEvent = useCallback((event: AuditEventListItem, trigger: HTMLElement) => {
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
        <AuditHeader />
        <div className={styles.content}>
          <PageState kind="loading" title="Проверяем доступ к аудиту…" />
        </div>
      </section>
    );
  }

  if (queries.capabilities.isError) {
    return (
      <section className={styles.page}>
        <AuditHeader />
        <div className={styles.content}>
          <ErrorState error={queries.capabilities.error} onRetry={() => void queries.capabilities.refetch()} />
        </div>
      </section>
    );
  }

  if (!queries.capabilities.data?.uiEnabled) {
    return (
      <section className={styles.page}>
        <AuditHeader />
        <div className={styles.content}>
          <PageState
            kind="empty"
            title="Раздел аудита отключён"
            description="Интерфейс находится за серверным rollout-флагом. Серверная авторизация останется обязательной после включения."
          />
        </div>
      </section>
    );
  }

  if (!queries.capabilities.data?.view) {
    return (
      <section className={styles.page}>
        <AuditHeader />
        <div className={styles.content}>
          <PageState
            kind="denied"
            title="Недостаточно прав"
            description={<>Для раздела требуется право <code>AUDIT_VIEW</code> и роль администратора.</>}
            primaryAction={{ label: 'Вернуться к личным настройкам', onClick: openSettings }}
          />
        </div>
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
      <AuditHeader scope={queries.capabilities.data.instanceScopeOnly ? 'вся система' : 'разрешённые проекты'} />

      <AuditFiltersBar
        value={state}
        eventTypes={queries.eventTypes.data || []}
        maxRangeDays={queries.capabilities.data.maxRangeDays}
        onApply={applyState}
      />

      <div className={styles.content}>
        {queries.capabilities.data.export && <AuditExportPanel filters={filters} />}

        {queries.eventTypes.isError && (
          <FeedbackBanner
            tone="warning"
            title="Каталог типов временно недоступен"
            body="Список событий остаётся доступен, но фильтр по типу ограничен."
          />
        )}

        {firstPage && <AuditSourceHealth sources={firstPage.sourceHealth || []} />}

        {firstPage && (
          <FeedbackBanner
            tone="info"
            body={(
              <>
                Snapshot зафиксирован {formatLocalTime(firstPage.snapshotAt)}
                <span className={styles.srOnly}>; UTC {formatUtcTime(firstPage.snapshotAt)}</span>.
                {' '}Новые события не меняют уже открытую выдачу.
              </>
            )}
            actions={(
              <Button variant="ghost" icon={<AppIcon name="refresh" size={16} />} onClick={refreshSnapshot}>
                Обновить выдачу
              </Button>
            )}
          />
        )}

        {queries.newEvents.data?.hasNewEvents && (
          <FeedbackBanner
            tone="info"
            body="После текущего snapshot появились новые события. Открытая выдача не изменена."
            actions={<Button variant="primary" onClick={refreshSnapshot}>Показать новые события</Button>}
          />
        )}

        {queries.newEvents.isError && firstPage && (
          <FeedbackBanner
            tone="warning"
            body="Не удалось проверить наличие новых событий. Текущий snapshot остаётся доступен."
          />
        )}

        {cursorError && events.length > 0 && (
          <FeedbackBanner
            tone="warning"
            title="Snapshot устарел"
            body="Продолжить эту выдачу нельзя. Обновите её, чтобы не смешивать старые и новые строки."
            actions={<Button variant="ghost" onClick={refreshSnapshot}>Начать с нового snapshot</Button>}
          />
        )}

        {queries.events.isPending && <PageState kind="loading" title="Загружаем события аудита…" />}
        {queries.events.isError && events.length === 0 && (
          <ErrorState error={queries.events.error} onRetry={refreshSnapshot} />
        )}
        {!queries.events.isPending && !queries.events.isError && events.length === 0 && (
          <PageState
            kind="empty"
            title={filtered ? 'По фильтрам событий не найдено' : 'Событий за последние 24 часа нет'}
            description={filtered ? 'Измените период или снимите часть фильтров.' : 'Новые события появятся после действий в системе.'}
            primaryAction={filtered ? {
              label: 'Сбросить фильтры',
              onClick: () => applyState({ ...EMPTY_AUDIT_URL_STATE }),
            } : undefined}
          />
        )}
        {events.length > 0 && (
          <AuditEventsTable
            events={events}
            selectedEventId={state.eventId}
            onOpen={openEvent}
            onLoadMore={() => void queries.events.fetchNextPage()}
            hasMore={Boolean(lastPage?.hasMore && !cursorError)}
            loadingMore={queries.events.isFetchingNextPage}
          />
        )}
        {queries.events.isFetchNextPageError && !cursorError && (
          <FeedbackBanner
            tone="error"
            body="Не удалось загрузить следующую страницу. Текущие строки сохранены."
            actions={<Button variant="ghost" onClick={() => void queries.events.fetchNextPage()}>Повторить</Button>}
          />
        )}
      </div>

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
