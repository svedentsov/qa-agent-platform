/* Operate extension: same dataset tab, platform table and exact exchange viewer.
 * Stored outcomes remain distinct from quality approval. Payloads live in RAM only.
 */
import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { ApiError } from '../../api';
import type { ColumnDef } from '../../components/table';
import { PushDataTable } from './PushDataTable';
import { PushLlmExchangeViewer } from './PushLlmExchangeViewer';
import {
  PushButton, PushFeedbackBanner, PushPageState, PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import {
  GOLDEN_INFERENCE_PAGE_SIZE,
  listPushGoldenInferences,
  readPushGoldenInferencePayload,
  type PushGoldenInference,
} from './pushGoldenInferenceApi';
import styles from './PushDatasetPreparationHistory.module.css';

const STATES: Record<PushGoldenInference['state'], { label: string; tone: PushStatusTone }> = {
  PREPARED: { label: 'Подготовлен', tone: 'neutral' },
  IN_FLIGHT: { label: 'Выполняется', tone: 'neutral' },
  SUCCEEDED: { label: 'Вызов выполнен', tone: 'neutral' },
  RECORDED: { label: 'Ответ сохранён', tone: 'neutral' },
  REJECTED: { label: 'Ошибка вызова', tone: 'danger' },
  UNKNOWN: { label: 'Исход неизвестен', tone: 'warning' },
};
const STAGES: Record<string, string> = {
  SOURCE: 'Подготовка источника', DIRECT_SOURCE: 'Подготовка источника', IMPORT: 'Импорт',
  ANNOTATION: 'Разметка', ADJUDICATION: 'Арбитраж', READINESS: 'Готовность',
  CONTROL: 'Контроль', DECISION: 'Решение', GENERATION: 'Подготовка примеров',
};
const ROLES: Record<string, string> = {
  REVIEWER_A: 'Разметчик А', REVIEWER_B: 'Разметчик Б', ADJUDICATOR: 'Арбитр',
  SOURCE_GENERATOR: 'Генератор', GENERATOR: 'Генератор', INDEPENDENT_CONTROL: 'Независимый контроль',
};
const dateTime = (value: string) => new Intl.DateTimeFormat('ru-RU', {
  dateStyle: 'short', timeStyle: 'medium', timeZone: 'Europe/Moscow',
}).format(new Date(value));
const stateInfo = (entry: PushGoldenInference) => STATES[entry.state]
  ?? { label: entry.state, tone: 'neutral' as const };
export const preparationStageLabel = (entry: Pick<PushGoldenInference, 'stage'>) => (
  STAGES[entry.stage] ?? entry.stage
);
export const preparationRoleLabel = (entry: Pick<PushGoldenInference, 'role'>) => (
  entry.role ? ROLES[entry.role] ?? entry.role : 'Не сохранена'
);

function payloadError(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.status === 401) return 'Сессия завершилась. Войдите в систему и повторите загрузку.';
    if (error.status === 403) return 'Недостаточно прав для просмотра содержимого вызова.';
    if (error.status === 404) return 'Точный текст не сохранён в БД. Он не восстанавливается из текущих настроек.';
  }
  return 'Не удалось загрузить содержимое. Повторите загрузку.';
}

export function PreparationCallDetail({ projectId, entry, canReadPayloads, onClose, embedded = false }: {
  projectId: string;
  entry: PushGoldenInference;
  canReadPayloads: boolean;
  onClose?: () => void;
  embedded?: boolean;
}) {
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    heading.current?.focus({ preventScroll: true });
    heading.current?.scrollIntoView?.({ block: 'nearest' });
  }, [entry.id]);
  const request = useQuery({
    queryKey: ['push-golden-inference-request', projectId, entry.goldenDatasetId, entry.id],
    queryFn: ({ signal }) => readPushGoldenInferencePayload(projectId, entry.id, 'request', signal),
    enabled: canReadPayloads && entry.requestAvailable,
    retry: false, gcTime: 0, staleTime: 0, placeholderData: undefined, refetchOnWindowFocus: false,
  });
  const response = useQuery({
    queryKey: ['push-golden-inference-response', projectId, entry.goldenDatasetId, entry.id, entry.revision],
    queryFn: ({ signal }) => readPushGoldenInferencePayload(projectId, entry.id, 'response', signal),
    enabled: canReadPayloads && entry.responseAvailable !== false,
    retry: false, gcTime: 0, staleTime: 0, placeholderData: undefined, refetchOnWindowFocus: false,
  });
  const unavailable = (kind: 'request' | 'response') => {
    if (!canReadPayloads) return 'Для просмотра содержимого требуется право куратора Golden-наборов.';
    if (kind === 'request' && !entry.requestAvailable)
      return 'Точный запрос не был сохранён. Настройки текущей модели не подставляются вместо исторического запроса.';
    if (kind === 'response' && entry.responseAvailable === false)
      return 'Ответ не сохранён. Это не означает успешное выполнение вызова.';
    const query = kind === 'request' ? request : response;
    return query.isError ? payloadError(query.error) : 'Загружаем точный текст из БД…';
  };
  const state = stateInfo(entry);
  return <section className={styles.detail} aria-label="Подробности вызова подготовки" data-operation-id={entry.id}>
    {!embedded && <div className={styles.heading}>
      <h3 ref={heading} tabIndex={-1}>{preparationStageLabel(entry)} · {preparationRoleLabel(entry)}</h3>
      {onClose && <PushButton appearance="subtle" size="small" onClick={onClose}>Закрыть подробности</PushButton>}
    </div>}
    <dl className={styles.facts}>
      <div><dt>Состояние</dt><dd><PushStatusBadge tone={state.tone}>{state.label}</PushStatusBadge></dd></div>
      <div><dt>Начат, МСК</dt><dd>{dateTime(entry.createdAt)}</dd></div>
      <div><dt>Обновлён, МСК</dt><dd>{dateTime(entry.updatedAt)}</dd></div>
      <div><dt>Попытка</dt><dd>{entry.attempt}</dd></div>
      <div><dt>Этап</dt><dd>{preparationStageLabel(entry)}</dd></div>
      <div><dt>Роль</dt><dd>{preparationRoleLabel(entry)}</dd></div>
      <div><dt>Источник записи</dt><dd>{entry.origin === 'RECORDED_CALL' ? 'Перенесённая история' : 'Вызов платформы'}</dd></div>
      <div><dt>Модель</dt><dd>{entry.settings?.model ?? 'Не сохранена'}</dd></div>
      <div><dt>Версия проверки</dt><dd>{entry.evaluatorVersionId ?? 'Не сохранена'}</dd></div>
      {entry.settings && <>
        <div><dt>Провайдер</dt><dd>{entry.settings.provider}</dd></div>
        <div><dt>Температура</dt><dd>{entry.settings.temperature}</dd></div>
        <div><dt>Контекст, токенов</dt><dd>{entry.settings.contextTokens}</dd></div>
        <div><dt>Лимит ответа, токенов</dt><dd>{entry.settings.maximumOutputTokens}</dd></div>
      </>}
      <div><dt>Идентификатор вызова</dt><dd><code>{entry.id}</code></dd></div>
      {entry.failureCode && <div><dt>Код ошибки</dt><dd><code>{entry.failureCode}</code></dd></div>}
    </dl>
    {entry.state === 'UNKNOWN' && <PushFeedbackBanner intent="warning" title="Исход вызова неизвестен">
      Сервер не получил подтверждённый результат. Просмотр истории не запускает вызов повторно.
    </PushFeedbackBanner>}
    {canReadPayloads && (request.isError || response.isError) && <div className={styles.errors}>
      {request.isError && <PushFeedbackBanner intent="error" title="Запрос недоступен">
        {payloadError(request.error)}{' '}
        <PushButton appearance="subtle" size="small" onClick={() => void request.refetch()}>Повторить загрузку запроса</PushButton>
      </PushFeedbackBanner>}
      {response.isError && <PushFeedbackBanner intent="error" title="Ответ недоступен">
        {payloadError(response.error)}{' '}
        <PushButton appearance="subtle" size="small" onClick={() => void response.refetch()}>Повторить загрузку ответа</PushButton>
      </PushFeedbackBanner>}
    </div>}
    <PushLlmExchangeViewer exchangeKey={entry.id} layout="history"
      request={{ value: canReadPayloads && !request.isError ? request.data : undefined,
        available: canReadPayloads && request.isSuccess && !request.isError, unavailableMessage: unavailable('request') }}
      response={{ value: canReadPayloads && !response.isError ? response.data : undefined,
        available: canReadPayloads && response.isSuccess && !response.isError, unavailableMessage: unavailable('response') }} />
  </section>;
}

export function PushDatasetPreparationHistory({
  projectId,
  datasetId,
  canReadPayloads,
  onSelectionChange,
  renderSelectedDetail = true,
  selectionResetToken = 0,
}: {
  projectId: string;
  datasetId: string;
  canReadPayloads: boolean;
  onSelectionChange?: (entry: PushGoldenInference | null) => void;
  renderSelectedDetail?: boolean;
  selectionResetToken?: number;
}) {
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const hadSelection = useRef(false);
  const history = useInfiniteQuery({
    queryKey: ['push-golden-inference-history', projectId, datasetId],
    queryFn: ({ pageParam, signal }) => listPushGoldenInferences(projectId, datasetId, pageParam, signal),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: page => page.length === GOLDEN_INFERENCE_PAGE_SIZE ? page.at(-1)?.id : undefined,
    refetchInterval: query => query.state.data?.pages.some(page => page.some(entry =>
      entry.state === 'PREPARED' || entry.state === 'IN_FLIGHT')) ? 5000 : false,
    retry: false, gcTime: 0, staleTime: 0, placeholderData: undefined, refetchOnWindowFocus: false,
  });
  const entries = history.data?.pages.flat() ?? [];
  const selected = entries.find(entry => entry.id === selectedId);
  useEffect(() => {
    if (selected) {
      hadSelection.current = true;
      onSelectionChange?.(selected);
    } else if (hadSelection.current) {
      hadSelection.current = false;
      onSelectionChange?.(null);
    }
  }, [onSelectionChange, selected]);
  useEffect(() => {
    setSelectedId(null);
  }, [selectionResetToken]);
  const columns = useMemo<ColumnDef<PushGoldenInference>[]>(() => [
    { key: 'createdAt', label: 'Дата и время, МСК', width: '176px', visible: true, sortable: false, order: 0,
      render: entry => <PushButton appearance="subtle" size="small" className={styles.openCall}
        aria-label={`Открыть вызов ${entry.id}`} aria-pressed={selectedId === entry.id}
        data-dataset-selection-trigger="preparation"
        data-dataset-selection-id={entry.id}
        onClick={() => setSelectedId(entry.id)}>{dateTime(entry.createdAt)}</PushButton> },
    { key: 'stage', label: 'Этап', width: 'minmax(140px, 1fr)', visible: true, sortable: false, order: 1, renderValue: preparationStageLabel },
    { key: 'role', label: 'Роль', width: '140px', visible: true, sortable: false, order: 2, renderValue: preparationRoleLabel },
    { key: 'state', label: 'Состояние', width: '160px', visible: true, sortable: false, order: 3,
      render: entry => <PushStatusBadge tone={stateInfo(entry).tone}>{stateInfo(entry).label}</PushStatusBadge> },
    { key: 'attempt', label: 'Попытка', width: '88px', visible: true, sortable: false, order: 4, renderValue: entry => entry.attempt },
    { key: 'origin', label: 'Источник записи', width: '176px', visible: true, sortable: false, order: 5,
      renderValue: entry => entry.origin === 'RECORDED_CALL' ? 'Перенесённая история' : 'Вызов платформы' },
  ], [selectedId]);

  return <section className={styles.history} aria-label="История подготовки датасета">
    <div className={styles.heading}>
      <div><h2>Вызовы подготовки</h2><p>Разметка, арбитраж и другие этапы. Сохранённый ответ не означает одобрение качества набора.</p></div>
      <PushButton appearance="subtle" size="small" disabled={history.isFetching}
        onClick={() => void history.refetch()}>Обновить вызовы</PushButton>
    </div>
    {history.isError && <PushFeedbackBanner intent="error" title="История подготовки недоступна">
      {entries.length ? 'Показана ранее загруженная часть истории. ' : ''}
      Повторите загрузку. Отсутствие ответа API не означает отсутствие вызовов.
      <PushButton appearance="subtle" size="small" onClick={() => void (history.isFetchNextPageError
        ? history.fetchNextPage() : history.refetch())}>Повторить загрузку истории</PushButton>
    </PushFeedbackBanner>}
    {history.isPending ? <PushPageState kind="loading" variant="compact" title="Загружаем вызовы подготовки" />
      : entries.length ? <>
        <PushDataTable ariaLabel="Вызовы подготовки датасета" tableId="push-dataset-preparation-history"
          data={entries} defaultColumns={columns} configurable={false} pagination={false} contained
          getItemId={entry => entry.id} getRowLabel={entry => `${preparationStageLabel(entry)}, ${dateTime(entry.createdAt)}`}
          onRowClick={entry => setSelectedId(entry.id)} />
        <div className={styles.pagination}>
          <span role="status">Загружено вызовов: {entries.length}{history.hasNextPage ? ' · есть более ранние' : ' · история загружена полностью'}</span>
          {history.hasNextPage && <PushButton appearance="secondary" size="small" disabled={history.isFetching}
            onClick={() => void history.fetchNextPage()}>{history.isFetchingNextPage ? 'Загружаем…' : 'Загрузить более ранние вызовы'}</PushButton>}
        </div>
      </> : !history.isError && <PushPageState kind="empty" variant="compact" title="Вызовов подготовки пока нет"
        description="Здесь появятся сохранённые сервером вызовы подготовки этого набора." />}
    {selected && renderSelectedDetail && <PreparationCallDetail key={selected.id} projectId={projectId} entry={selected}
      canReadPayloads={canReadPayloads} onClose={() => {
        setSelectedId(null);
        document.querySelector<HTMLButtonElement>(`button[aria-label="Открыть вызов ${selected.id}"]`)?.focus();
      }} />}
  </section>;
}
