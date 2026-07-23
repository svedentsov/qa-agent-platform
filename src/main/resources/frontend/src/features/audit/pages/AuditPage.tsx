import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Button,
  MessageBar,
  MessageBarActions,
  MessageBarBody,
  MessageBarTitle,
} from '@fluentui/react-components';
import { ArrowClockwise20Regular } from '@fluentui/react-icons';
import { AppPageHeader, AppPageState, AppStatusBadge } from '../../../components/fluent';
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
  <AppPageState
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
    actionLabel="Повторить"
    onAction={onRetry}
  />
);

const AuditHeader = ({ scope }: { scope?: string }) => (
  <AppPageHeader
    className={styles.headerWithoutDivider}
    title="Аудит"
    description="Хронология действий пользователей, агентов, интеграций и системных процессов."
    actions={scope ? (
      <AppStatusBadge tone="informative" title="Область серверной авторизации аудита">
        Область: {scope}
      </AppStatusBadge>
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
        <AuditHeader />
        <div className={styles.content}>
          <AppPageState kind="loading" title="Проверяем доступ к аудиту…" />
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
          <AppPageState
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
          <AppPageState
            kind="error"
            title="Недостаточно прав"
            description={<>Для раздела требуется право <code>AUDIT_VIEW</code> и роль администратора.</>}
            actionLabel="Вернуться к личным настройкам"
            onAction={openSettings}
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
        <MessageBar intent="warning">
          <MessageBarBody>
            <MessageBarTitle>Каталог типов временно недоступен</MessageBarTitle>
            Список событий остаётся доступен, но фильтр по типу ограничен.
          </MessageBarBody>
        </MessageBar>
      )}

      {firstPage && <AuditSourceHealth sources={firstPage.sourceHealth || []} />}

      {firstPage && (
        <MessageBar intent="info">
          <MessageBarBody>
            Snapshot зафиксирован {formatLocalTime(firstPage.snapshotAt)}
            <span className={styles.srOnly}>; UTC {formatUtcTime(firstPage.snapshotAt)}</span>.
            Новые события не меняют уже открытую выдачу.
          </MessageBarBody>
          <MessageBarActions>
            <Button appearance="subtle" icon={<ArrowClockwise20Regular />} onClick={refreshSnapshot}>
              Обновить выдачу
            </Button>
          </MessageBarActions>
        </MessageBar>
      )}

      {queries.newEvents.data?.hasNewEvents && (
        <MessageBar intent="info" aria-live="polite">
          <MessageBarBody>После текущего snapshot появились новые события. Открытая выдача не изменена.</MessageBarBody>
          <MessageBarActions>
            <Button appearance="primary" onClick={refreshSnapshot}>Показать новые события</Button>
          </MessageBarActions>
        </MessageBar>
      )}

      {queries.newEvents.isError && firstPage && (
        <MessageBar intent="warning">
          <MessageBarBody>Не удалось проверить наличие новых событий. Текущий snapshot остаётся доступен.</MessageBarBody>
        </MessageBar>
      )}

      {cursorError && events.length > 0 && (
        <MessageBar intent="warning">
          <MessageBarBody>
            <MessageBarTitle>Snapshot устарел</MessageBarTitle>
            Продолжить эту выдачу нельзя. Обновите её, чтобы не смешивать старые и новые строки.
          </MessageBarBody>
          <MessageBarActions>
            <Button appearance="subtle" onClick={refreshSnapshot}>Начать с нового snapshot</Button>
          </MessageBarActions>
        </MessageBar>
      )}

      {queries.events.isPending && <AppPageState kind="loading" title="Загружаем события аудита…" />}
      {queries.events.isError && events.length === 0 && <ErrorState error={queries.events.error} onRetry={refreshSnapshot} />}
      {!queries.events.isPending && !queries.events.isError && events.length === 0 && (
        <AppPageState
          kind={filtered ? 'no-results' : 'empty'}
          title={filtered ? 'По фильтрам событий не найдено' : 'Событий за последние 24 часа нет'}
          description={filtered ? 'Измените период или снимите часть фильтров.' : 'Новые события появятся после действий в системе.'}
          actionLabel={filtered ? 'Сбросить фильтры' : undefined}
          onAction={filtered ? () => applyState({ ...EMPTY_AUDIT_URL_STATE }) : undefined}
        />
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
          <MessageBar intent="error">
            <MessageBarBody>Не удалось загрузить следующую страницу. Текущие строки сохранены.</MessageBarBody>
            <MessageBarActions>
              <Button appearance="subtle" onClick={() => void queries.events.fetchNextPage()}>Повторить</Button>
            </MessageBarActions>
          </MessageBar>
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
