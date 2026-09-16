/* THESIS: read one permitted physical exchange only after the user's explicit request.
 * OWN-WORLD: inherited paper/graphite Operate history and the row's shared payload viewer.
 * STORY: exact member result, explicit disclosure, saved request/response, then optional technical facts.
 * FIRST VIEWPORT: a single disclosure after the result; no automatic trace payload.
 * FORM: local extension of the existing diagnostic history.
 * FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md.
 */
import React, { useEffect, useId, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can } from '../iam/permissions/permissionSelectors';
import { readEvaluatorAttemptExchange, type AttemptExchangeContext } from './pushEvaluatorAttemptExchangeApi';
import type { PushEvaluatorAttemptExchangePartV1 as Part } from './pushQualityAuditApiContract.generated';
import { PushLlmExchangeViewer } from './PushLlmExchangeViewer';
import { PushButton, PushPageState } from './PushQualityPlatformUi';
import { pushQualityKeys } from './pushQualityQueryKeys';
import { pushMachineValueLabel } from './pushQualityLabels';
import styles from './PushEvaluatorAttemptExchangeInspector.module.css';

const number = (value: number | null | undefined) => value == null ? 'Нет данных'
  : new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 3 }).format(value);
const duration = (value: number | null | undefined) => value == null ? 'Нет данных' : `${number(value / 1_000_000)} мс`;
const money = (value: number | null | undefined, currency: string | null | undefined) => value == null || !currency
  ? 'Не подтверждена' : value > 0 && value < 0.00000001 ? `Менее 0,00000001 ${currency}`
    : `${new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 8 }).format(value)} ${currency}`;
const settingsSource = (value: string | undefined) => value === 'PROJECT_DEFAULT'
  ? 'Настройки проекта' : value === 'EVALUATOR_OVERRIDE' ? 'Настройки проверки'
    : value === 'PINNED_RUNTIME_POLICY' ? 'Системная закреплённая политика' : 'Не зафиксировано';
const settingsRevision = (value: { projectDefaultModelRevision: string | null; projectDefaultModelRevisionStatus: string } | null | undefined) => {
  if (!value) return 'Не зафиксировано';
  if (value.projectDefaultModelRevision) return value.projectDefaultModelRevision;
  return value.projectDefaultModelRevisionStatus === 'NOT_USED_BY_PINNED_RUNTIME'
    ? 'Не применяется: системная закреплённая политика' : 'Не зафиксировано';
};
const partMessage = (part: Part, name: string) => {
  if (part.state === 'PENDING') return `${name} ещё не сохранён. Повторное чтение не запускает модель.`;
  if (part.state === 'EXPIRED') return 'Срок хранения запроса и ответа истёк.';
  if (part.state === 'DELETED') return 'Источник участника общего вызова удалён. Текст вызова недоступен.';
  if (part.unavailableReason === 'TRACE_SOURCE_UNAVAILABLE') return 'Доступность всех источников общего вызова не подтверждена.';
  return `${name} не сохранён или недоступен. Текст из другой попытки не подставляется.`;
};
type Props = { context: AttemptExchangeContext; authScope: string[]; enabled: boolean };

/** Synchronous permission/identity boundary: a new selection always starts closed. */
export function PushEvaluatorAttemptExchangeInspector({ context, authScope, enabled }: Props) {
  const user = useUserStore(state => state.user);
  if (!enabled || !can(user, 'PUSH_QUALITY_PROFILE_READ')) return null;
  if (!can(user, 'PUSH_QUALITY_LLM_TRACE_READ')) return <p className={styles.note}>
    Запрос и ответ доступны только с правом просмотра запросов и ответов модели. Сохранённый результат остаётся доступным.
  </p>;
  return <ExchangeDisclosure key={JSON.stringify([...pushQualityKeys.evaluatorAttemptExchange(context, authScope), context.subject.sourceState])}
    context={context} authScope={authScope} />;
}

function ExchangeDisclosure({ context, authScope }: Omit<Props, 'enabled'>) {
  const [opened, setOpened] = useState(false), [expired, setExpired] = useState(false);
  const trigger = useRef<HTMLButtonElement>(null), regionId = useId();
  return <section className={styles.disclosure} aria-label="Запрос и ответ выбранной попытки">
    <PushButton ref={trigger} data-button-height="auto" aria-expanded={opened} aria-controls={regionId} onClick={() => {
      setOpened(value => !value); setExpired(false); trigger.current?.focus();
    }}>{opened ? 'Скрыть запрос и ответ' : 'Показать запрос и ответ'}</PushButton>
    <div id={regionId} hidden={!opened}>
      {opened && (expired ? <p role="status" className={styles.note}>Срок хранения запроса и ответа истёк. Текст убран с экрана.</p>
        : <ExchangeReader context={context} authScope={authScope} onExpire={() => setExpired(true)} />)}
    </div>
  </section>;
}

function ExchangeReader({ context, authScope, onExpire }: Omit<Props, 'enabled'> & { onExpire: () => void }) {
  const [refreshing, setRefreshing] = useState(false);
  const query = useQuery({
    queryKey: pushQualityKeys.evaluatorAttemptExchange(context, authScope),
    queryFn: ({ signal }) => readEvaluatorAttemptExchange(context, signal),
    // Sensitive text is never a keep-last-good snapshot. Closing cancels the read and discards it.
    gcTime: 0, staleTime: 0, placeholderData: undefined, retry: false,
    refetchOnMount: 'always', refetchOnWindowFocus: false, refetchOnReconnect: false,
  });
  const refresh = () => { setRefreshing(true); void query.refetch().finally(() => setRefreshing(false)); };
  const data = query.isError || query.isFetching || refreshing ? undefined : query.data;
  // Retention still applies to the old cached snapshot while a refresh is pending or fails.
  const deadline = query.data ? Date.parse(query.data.expiresAt) : null;
  useEffect(() => {
    if (deadline === null) return;
    let timer: ReturnType<typeof setTimeout>;
    const checkExpiry = () => {
      clearTimeout(timer);
      const remaining = deadline - Date.now();
      if (remaining <= 0) onExpire();
      else timer = setTimeout(checkExpiry, Math.min(remaining, 2_147_483_647));
    };
    checkExpiry();
    document.addEventListener('visibilitychange', checkExpiry);
    return () => { clearTimeout(timer); document.removeEventListener('visibilitychange', checkExpiry); };
  }, [deadline, onExpire]);
  const visible = data && deadline !== null && deadline > Date.now() ? data : undefined;
  return <div className={styles.reader} aria-busy={query.isFetching || refreshing}>
    {(query.isFetching || refreshing) && <p role="status">Загружаются сохранённые запрос и ответ выбранной попытки…</p>}
    {query.isError && <PushPageState kind="error" title="Запрос и ответ недоступны"
      description="Сервер не подтвердил точную связь вызова или право доступа. Ранее загруженный текст скрыт. Повторное чтение не запускает модель."
      actionLabel="Повторить чтение запроса и ответа" onAction={refresh} />}
    {visible && <>
      <p className={styles.note}>{visible.subjectCount > 1
        ? `Общий физический вызов · участников: ${visible.subjectCount}. Запрос и ответ содержат весь сохранённый обмен, а не только выбранного участника.`
        : 'Точный сохранённый обмен этой попытки. Текущая инструкция проверки не подставляется.'}</p>
      <PushLlmExchangeViewer layout="history" exchangeKey={visible.physicalExchangeId}
        request={{ title: 'Запрос к модели', value: visible.request.text, available: visible.request.state === 'SAVED', unavailableMessage: partMessage(visible.request, 'Запрос') }}
        response={{ title: 'Ответ модели', value: visible.response.text, available: visible.response.state === 'SAVED', unavailableMessage: partMessage(visible.response, 'Ответ') }} />
      {visible.metadata && <dl className={styles.facts}>
        <div><dt>Запрошенная модель</dt><dd>{visible.metadata.inferenceManifest?.modelName ?? 'Не зафиксировано'}</dd></div>
        <div><dt>Запрошенная температура</dt><dd>{visible.metadata.inferenceManifest ? number(visible.metadata.inferenceManifest.options.temperature) : 'Не зафиксировано'}</dd></div>
        <div><dt>Источник запрошенной настройки</dt><dd>{settingsSource(visible.metadata.inferenceManifest?.modelSource)}</dd></div>
        <div><dt>Ревизия запрошенной настройки</dt><dd>{settingsRevision(visible.metadata.inferenceManifest)}</dd></div>
        <div><dt>Digest модели и параметров из manifest</dt><dd>{visible.metadata.inferenceManifest?.manifestDigest ?? 'Не зафиксировано'}</dd></div>
        <div><dt>Отправленная модель</dt><dd>{visible.metadata.modelName}</dd></div>
        <div><dt>Температура в локальном request builder</dt><dd>{visible.metadata.inferenceManifest ? number(visible.metadata.inferenceManifest.options.temperature) : 'Не зафиксировано'}</dd></div>
        <div><dt>Версия инструкции модели</dt><dd>{visible.metadata.promptVersion}</dd></div>
        <div><dt>Токены всего вызова: вход / выход</dt><dd>{number(visible.usage?.inputTokens)} / {number(visible.usage?.outputTokens)}</dd></div>
        <div><dt>Общее время провайдера</dt><dd>{duration(visible.usage?.providerTotalDurationNanos)}</dd></div>
      </dl>}
      {visible.metadata && <p className={styles.note}>«Отправленная» описывает сохранённый локальный request builder. Он не подтверждает, что провайдер применил температуру или иной параметр.</p>}
      {visible.metadata?.inferenceManifest?.runtimeObservation ? <section aria-label="Наблюдение runtime для сохранённого вызова">
        <dl className={styles.facts}>
          <div><dt>Наблюдавшаяся модель runtime</dt><dd>{visible.metadata.inferenceManifest.runtimeObservation.modelName}</dd></div>
          <div><dt>Версия runtime</dt><dd>{visible.metadata.inferenceManifest.runtimeObservation.runtimeVersion}</dd></div>
          <div><dt>Digest модели, сообщённый runtime</dt><dd>{visible.metadata.inferenceManifest.runtimeObservation.reportedManifestDigest}</dd></div>
          <div><dt>Контекст runtime</dt><dd>{number(visible.metadata.inferenceManifest.runtimeObservation.nativeContextTokens)}</dd></div>
        </dl>
        <p className={styles.note}>Наблюдение runtime зафиксировано до запуска и подтверждает только свойства runtime. Оно не подтверждает применение провайдером температуры или иных параметров запроса.</p>
      </section> : visible.metadata && <p className={styles.note}>Наблюдение runtime не зафиксировано. Текущие сведения runtime не подставляются.</p>}
      {visible.usage && <p className={styles.note}>Расход относится ко всему физическому вызову, а не к одной строке или проверке.
        {!visible.usage.tokenUsageConfirmed && ' Расход токенов не подтверждён; это не нулевой расход.'}</p>}
      {visible.usage && <section aria-label="Стоимость физического вызова">
        <dl className={styles.facts}>
          <div><dt>Стоимость всего вызова</dt><dd>{money(visible.usage.cost?.physicalCost, visible.usage.cost?.currency)}</dd></div>
          <div><dt>Доля выбранной проверки</dt><dd>{money(visible.usage.cost?.selectedEvaluatorCost, visible.usage.cost?.currency)}
            {visible.usage.cost?.allocationFraction != null && ` · ${number(visible.usage.cost.allocationFraction * 100)}%`}</dd></div>
        </dl>
        <p className={styles.note}>{visible.usage.cost?.status === 'EXACT'
          ? 'Рассчитано по сохранённому тарифу. Общая стоимость учитывается один раз; доля проверки не добавляется к ней повторно.'
          : visible.usage.cost?.status === 'NOT_CONFIGURED' ? 'Для этого вызова тариф не был сохранён. Стоимость неизвестна.'
            : 'Цена или распределение этого вызова не подтверждены. Текущий тариф не подставляется.'}
          {visible.usage.cost?.allocationMethod === 'EQUAL_BY_BOUND_EVALUATOR_V1'
            && ` Распределено поровну между проверками: ${visible.usage.cost.evaluatorCount}.`}</p>
      </section>}
      <details className={styles.details}>
        <summary>Сохранённые параметры и связь вызова</summary>
        <dl className={styles.facts}>
          <div><dt>Физический вызов</dt><dd><code>{visible.physicalExchangeId}</code></dd></div>
          <div><dt>Тип задачи</dt><dd>{pushMachineValueLabel(visible.taskType)}</dd></div>
          <div><dt>Состояние попытки</dt><dd>{pushMachineValueLabel(visible.attemptStatus)}</dd></div>
          <div><dt>Источник истории</dt><dd>{visible.source === 'PROFILE' ? 'Запуск профиля' : 'Пробный запуск'}</dd></div>
          <div><dt>Участник</dt><dd><code>{visible.selection.memberId}</code></dd></div>
          <div><dt>Поставщик модели (сохранённые сведения)</dt><dd>{visible.metadata?.providerName ?? 'Не сохранён'}</dd></div>
          <div><dt>Обработка входа / выхода</dt><dd>{duration(visible.usage?.inputProcessingNanos)} / {duration(visible.usage?.outputProcessingNanos)}</dd></div>
          <div><dt>Загрузка модели</dt><dd>{duration(visible.usage?.providerLoadDurationNanos)}</dd></div>
          <div><dt>Хранение до</dt><dd>{new Date(visible.expiresAt).toLocaleString('ru-RU')}</dd></div>
        </dl>
        {visible.metadata?.inferenceManifest ? <pre tabIndex={0} role="region" aria-label="Сохранённые параметры модели">{JSON.stringify(visible.metadata.inferenceManifest, null, 2)}</pre>
          : <p className={styles.note}>Снимок параметров модели не сохранён или недоступен. Текущие настройки не подставляются.</p>}
        <section aria-label="Сохранённые HTTP-настройки вызова">
          <p className={styles.note}>HTTP-настройки на момент отправки запроса</p>
          {visible.metadata?.transportSnapshot ? <>
            <dl className={styles.facts}>
              <div><dt>Ожидание ответа</dt><dd>{number(visible.metadata.transportSnapshot.responseTimeoutNanos / 1_000_000_000)} с</dd></div>
              <div><dt>Установка соединения</dt><dd>{number(visible.metadata.transportSnapshot.connectTimeoutMillis)} мс</dd></div>
              <div><dt>Максимальный размер ответа</dt><dd>{number(visible.metadata.transportSnapshot.maxResponseBytes)} байт</dd></div>
            </dl>
            <pre tabIndex={0} role="region" aria-label="Сохранённый снимок HTTP-транспорта">{JSON.stringify(visible.metadata.transportSnapshot, null, 2)}</pre>
            <p className={styles.note}>Это сохранённые настройки адаптера при вызове. Изменения текущей конфигурации их не меняют.</p>
          </> : <p className={styles.note}>HTTP-настройки этого вызова не сохранены. Значения из текущей конфигурации не подставляются.</p>}
        </section>
      </details>
      <PushButton appearance="subtle" data-button-height="auto" onClick={refresh}>Обновить запрос и ответ</PushButton>
    </>}
  </div>;
}
