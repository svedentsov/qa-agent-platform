/* Local Operate extension: predict applicability on saved project inputs without dispatch.
 * Inherits paper/graphite controls; explicit selection, bounded sample and unknown states.
 * Finish: bounded desktop/mobile review and local design documentation.
 */
import React, { useEffect, useId, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can, PERMISSIONS } from '../iam/permissions/permissionSelectors';
import { PushButton, PushField, PushInput, PushPageState, PushSelect, PushStatusBadge } from './PushQualityPlatformUi';
import { PushQualityNavigationLink } from './PushQualityNavigationLink';
import { mappingUuid } from './pushEvaluatorMappingApi';
import { PUSH_PROFILE_ROOT, pushProfileFamilyHref, pushProfileWithProject } from './pushProfileModel';
import { forecastBindingMatches, forecastDraft, forecastFailureText, forecastFamilies, readEvaluatorForecast,
  type EvaluatorForecast } from './pushEvaluatorForecastApi';
import styles from './PushEvaluatorForecastPanel.module.css';

type Props = { projectId: string; evaluatorCode: string; evaluatorVersionId: string; active: boolean; dirty: boolean;
  forecastDraftId: string; forecastFrom: string; forecastTo: string;
  onContextChange: (updates: Record<string, string | null>) => void; onClose: () => void };
const policy = { retry: false, staleTime: 0, gcTime: 0, refetchOnWindowFocus: false, placeholderData: undefined } as const;
const number = (value: number) => new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 6 }).format(value);
const date = (value: Date) => `${value.getFullYear()}-${String(value.getMonth() + 1).padStart(2, '0')}-${String(value.getDate()).padStart(2, '0')}`;
const timestamp = (value: string) => new Date(value).toLocaleString('ru-RU', { timeZoneName: 'short' });
const stateLabels = { NO_DATA: 'Нет данных', PARTIAL: 'Неполная оценка', ZERO_COVERAGE: 'Нулевой охват', READY: 'Охват рассчитан' };
const range = (from: string, through: string) => {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(from) || !/^\d{4}-\d{2}-\d{2}$/.test(through)) return null;
  const start = new Date(`${from}T00:00:00`), end = new Date(`${through}T00:00:00`);
  if (!Number.isFinite(+start) || !Number.isFinite(+end) || date(start) !== from || date(end) !== through || from > through || through > date(new Date())) return null;
  end.setDate(end.getDate() + 1);
  if (+end - +start > 90 * 86400_000) return null;
  return { from: start.toISOString(), to: end.toISOString() };
};

export const PushEvaluatorForecastPanel = (props: Props) => {
  const user = useUserStore(state => state.user);
  if (!props.active) return null;
  if (!can(user, PERMISSIONS.PUSH_QUALITY_PROFILE_READ)) return <PushPageState kind="empty" title="Нет доступа к прогнозу" />;
  if (!mappingUuid(props.projectId) || !mappingUuid(props.evaluatorVersionId))
    return <PushPageState kind="empty" title="Выберите сохранённую версию проверки" />;
  const identity = JSON.stringify([user?.id, user?.authorizationStamp, [...user?.roles ?? []].sort(), [...user?.permissions ?? []].sort()]);
  return <ForecastSession key={JSON.stringify([identity, props.projectId, props.evaluatorCode, props.evaluatorVersionId])} {...props} identity={identity} />;
};

const ForecastSession = (props: Props & { identity: string }) => {
  const { projectId, evaluatorCode, evaluatorVersionId, forecastDraftId, identity } = props;
  const today = date(new Date()), week = new Date(); week.setDate(week.getDate() - 6);
  const routePeriod = { from: props.forecastFrom || date(week), through: props.forecastTo || today };
  const routePeriodKey = JSON.stringify(routePeriod);
  const [period, setPeriod] = useState(routePeriod);
  const periodRef = useRef(period);
  const observedRoutePeriod = useRef(routePeriodKey);
  const pendingPeriods = useRef(new Set<string>());
  const { from, through } = period;
  // Router preparation is asynchronous. Keep native date inputs controlled by
  // synchronous local state, and publish a complete pair so adjacent edits compose.
  const publishPeriod = (next: typeof period) => {
    if (!next.from || !next.through) return;
    pendingPeriods.current.add(JSON.stringify(next));
    props.onContextChange({ forecastFrom: next.from, forecastTo: next.through });
  };
  const changePeriod = (field: keyof typeof period, value: string) => {
    const next = { ...periodRef.current, [field]: value };
    periodRef.current = next;
    setPeriod(next);
    publishPeriod(next);
  };
  useEffect(() => {
    if (observedRoutePeriod.current === routePeriodKey) return;
    observedRoutePeriod.current = routePeriodKey;
    if (pendingPeriods.current.delete(routePeriodKey)) {
      if (routePeriodKey === JSON.stringify(periodRef.current)) pendingPeriods.current.clear();
      // An earlier replace may commit after the next field was edited. Keep the
      // newer pair and republish it; an acknowledged current pair needs no write.
      else publishPeriod(periodRef.current);
      return;
    }
    // Back/Forward or an external URL selection becomes the new form state.
    pendingPeriods.current.clear();
    periodRef.current = routePeriod;
    setPeriod(routePeriod);
  }, [routePeriodKey, props.onContextChange]);
  const selectedRange = range(from, through);
  const [offset, setOffset] = useState(0), [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null), [result, setResult] = useState<EvaluatorForecast | null>(null);
  const [expired, setExpired] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null), flight = useRef<AbortController | null>(null);
  const contextKey = JSON.stringify([forecastDraftId, from, through]);
  const current = useRef(contextKey); current.current = contextKey;
  const id = useId(), queryClient = useQueryClient();
  const draftKey = ['forecast-draft', identity, projectId, forecastDraftId];
  const families = useQuery({ ...policy, queryKey: ['forecast-profiles', identity, projectId, offset],
    queryFn: ({ signal }) => forecastFamilies(projectId, offset, signal) });
  const draft = useQuery({ ...policy, queryKey: draftKey, enabled: mappingUuid(forecastDraftId),
    queryFn: ({ signal }) => forecastDraft(projectId, forecastDraftId, signal) });
  useEffect(() => { heading.current?.focus(); }, []);
  useEffect(() => {
    flight.current?.abort(); flight.current = null; setBusy(false); setResult(null); setError(null);
    return () => { flight.current?.abort(); };
  }, [contextKey]);
  useEffect(() => {
    setExpired(false);
    if (!result) return;
    const timer = window.setTimeout(() => setExpired(true), Math.max(0, Date.parse(result.expiresAt) - Date.now()));
    return () => window.clearTimeout(timer);
  }, [result]);
  const matches = draft.data && !draft.isError && forecastBindingMatches(draft.data, evaluatorCode, evaluatorVersionId);
  const calculate = async () => {
    if (flight.current || !selectedRange || !mappingUuid(forecastDraftId)) return;
    const controller = new AbortController(); flight.current = controller;
    setBusy(true); setError(null); setResult(null);
    try {
      // Always read a fresh revision; a stale cached profile is not an execution context.
      const fresh = await forecastDraft(projectId, forecastDraftId, controller.signal);
      if (controller.signal.aborted || current.current !== contextKey) return;
      queryClient.setQueryData(draftKey, fresh);
      if (!forecastBindingMatches(fresh, evaluatorCode, evaluatorVersionId)) {
        setError('В черновике нет выбранной версии проверки. Измените привязку профиля или выберите другой черновик.'); return;
      }
      const value = await readEvaluatorForecast({ projectId, evaluatorCode, evaluatorVersionId, profileDraftId: forecastDraftId,
        draftRevision: fresh.revision, ...selectedRange, limit: 100 }, controller.signal);
      if (!controller.signal.aborted && current.current === contextKey) setResult(value);
    } catch (caught) { if (!controller.signal.aborted && current.current === contextKey) setError(forecastFailureText(caught)); }
    finally { if (flight.current === controller) { flight.current = null; setBusy(false); } }
  };
  const selectedFamilyId = families.data?.find(item => item.draftId === forecastDraftId)?.profileFamilyId
    ?? draft.data?.profileFamilyId;
  const profilesHref = mappingUuid(forecastDraftId) && selectedFamilyId
    ? pushProfileFamilyHref(selectedFamilyId, projectId, { draftId: forecastDraftId })
    : pushProfileWithProject(PUSH_PROFILE_ROOT, projectId);
  // Compare parsed instants too: serializers may preserve or omit zero milliseconds.
  const samePeriod = result && selectedRange && Date.parse(result.from) === Date.parse(selectedRange.from) && Date.parse(result.to) === Date.parse(selectedRange.to);
  return <section className={styles.panel} aria-label="Прогноз проверки">
    <header className={styles.heading}><h2 tabIndex={-1} ref={heading}>Прогноз на данных проекта</h2>
      <PushButton appearance="subtle" onClick={props.onClose}>Свернуть прогноз</PushButton></header>
    <p className={styles.notice}>Оценка выбранной версии на исходных строках прошлых аудитов. Модель не вызывается, бюджет не резервируется. Это не подтверждение готовности к выпуску.</p>
    {props.dirty && <p className={styles.warning} role="status">Изменения редактора не учтены. Прогноз относится только к сохранённой версии проверки.</p>}
    <div className={styles.fields}>
      <div><PushField label="Черновик профиля"><PushSelect id={`${id}-profile`} value={forecastDraftId}
        onChange={(_, data) => props.onContextChange({ forecastDraftId: data.value || null })}>
        <option value="">Выберите профиль</option>
        {forecastDraftId && !families.data?.some(item => item.draftId === forecastDraftId)
          && <option value={forecastDraftId}>{draft.data?.form.name || 'Выбранный черновик'}</option>}
        {families.data?.filter(item => item.draftId).map(item => <option key={item.profileFamilyId} value={item.draftId!}>{item.name}</option>)}
      </PushSelect></PushField>
        <div className={styles.paging}><PushButton appearance="subtle" disabled={offset === 0 || families.isFetching}
          onClick={() => setOffset(value => Math.max(0, value - 25))}>Предыдущие профили</PushButton>
          <PushButton appearance="subtle" disabled={families.isFetching || families.data?.length !== 25}
            onClick={() => setOffset(value => value + 25)}>Следующие профили</PushButton></div>
      </div>
      <PushField label="С даты"><PushInput id={`${id}-from`} type="date" value={from} max={today}
        onChange={(_, data) => changePeriod('from', data.value)} /></PushField>
      <PushField label="По дату включительно"><PushInput id={`${id}-to`} type="date" value={through} max={today}
        onChange={(_, data) => changePeriod('through', data.value)} /></PushField>
    </div>
    <p className={styles.notice}>До 90 дней, в часовом поясе браузера. Проверяем до 100 исходных строк по времени загрузки; тестовые запуски и повторные проверки не включаются. Используем сохранённый нормализованный текст, без различения пустых и отсутствующих ячеек исходного файла.</p>
    {families.isPending && <p role="status">Загружаем профили…</p>}
    {families.isError && <p role="alert">{forecastFailureText(families.error)} <PushButton appearance="subtle" onClick={() => void families.refetch()}>Обновить профили</PushButton></p>}
    {families.isSuccess && !families.data.some(item => item.draftId) && <p>На этой странице нет профилей с черновиком. <PushQualityNavigationLink href={profilesHref}>Открыть профили</PushQualityNavigationLink></p>}
    {forecastDraftId && draft.isFetching && <p role="status">Читаем черновик профиля…</p>}
    {forecastDraftId && draft.isError && <p role="alert">{forecastFailureText(draft.error)} <PushButton appearance="subtle" onClick={() => void draft.refetch()}>Обновить черновик</PushButton></p>}
    {draft.data && !draft.isError && !matches && <p role="status">В черновике нет выбранной сохранённой версии проверки. <PushQualityNavigationLink href={profilesHref}>Настроить профиль</PushQualityNavigationLink></p>}
    {!selectedRange && <p role="alert">Выберите период от 1 до 90 дней, не позднее сегодняшнего дня.</p>}
    <div className={styles.actions}><PushButton disabled={busy || !selectedRange || !matches || draft.isFetching} onClick={() => void calculate()}>
      {busy ? 'Рассчитываем прогноз…' : 'Рассчитать прогноз'}</PushButton>
      {draft.data && matches && <span>Черновик: ревизия {draft.data.revision}</span>}
      {forecastDraftId && <PushButton appearance="subtle" disabled={busy} onClick={() => { setResult(null); void draft.refetch(); }}>Обновить настройки</PushButton>}
    </div>
    {busy && <p role="status">Проверяем применимость и оцениваем расход без обращения к модели…</p>}
    {error && <p role="alert">{error}</p>}
    <p className={styles.srOnly} role="status" aria-live="polite" aria-atomic="true" data-forecast-announcement>
      {result && samePeriod && result.selection.profileDraftId === forecastDraftId
        ? expired || Date.parse(result.expiresAt) <= Date.now() ? 'Прогноз устарел. Рассчитайте его заново.'
          : `${stateLabels[result.coverage.state]}. Подходящих строк: ${number(result.coverage.applicableRows)}. Проверено на применимость: ${number(result.coverage.scannedRows)} из ${number(result.coverage.totalRows)}.`
        : ''}
    </p>
    {result && samePeriod && result.selection.profileDraftId === forecastDraftId && (expired || Date.parse(result.expiresAt) <= Date.now()
      ? <p role="status">Прогноз от {timestamp(result.observedAt)} устарел. Рассчитайте его заново.</p>
      : <ForecastResult value={result} />)}
  </section>;
};

const reasonLabels: Record<string, string> = {
  SOURCE_UNAVAILABLE: 'Исходные данные недоступны', SOURCE_OR_REFERENCE_UNAVAILABLE: 'Не удалось прочитать исходные данные или справочник',
  REFERENCE_UNAVAILABLE: 'Точная версия справочника недоступна', NOT_APPLICABLE: 'Условия применимости не выполнены',
  BLOCKED_REQUIRED: 'Не заполнены обязательные входные данные', NO_EVIDENCE_WINDOWS: 'Нет фрагментов для проверки',
  INVALID_INPUT: 'Некорректные входные данные', UNAVAILABLE_SOURCE: 'Источник недоступен', TOKEN_ESTIMATE_UNAVAILABLE: 'Не удалось оценить токены',
};
const ForecastResult = ({ value }: { value: EvaluatorForecast }) => {
  const { coverage: c, calls, tokens, cost, selection } = value;
  return <div className={styles.result} aria-label="Результат прогноза">
    <div className={styles.heading}><h3>{stateLabels[c.state]}</h3><PushStatusBadge tone="neutral">Сохранённая версия v{selection.evaluatorVersion}</PushStatusBadge></div>
    <p className={styles.notice}>Снимок {timestamp(value.observedAt)}. Ревизия черновика {selection.draftRevision}. Актуален до {timestamp(value.expiresAt)}, либо до изменения настроек или источников.</p>
    {c.state === 'NO_DATA' ? <p>В выбранном периоде нет исходных строк аудитов. Выберите другой период; это не нулевой охват.</p> : <>
      <dl className={styles.ledger}>
        <dt>Исходных строк в периоде</dt><dd>{number(c.totalRows)}</dd>
        <dt>Проверено на применимость</dt><dd>{number(c.scannedRows)}</dd>
        <dt>Подходят для проверки</dt><dd>{number(c.applicableRows)}</dd>
        <dt>Не подходят</dt><dd>{number(c.ineligibleRows)}</dd>
        <dt>Применимость неизвестна</dt><dd>{number(c.unknownRows)}</dd>
        <dt>Не вошли в выборку</dt><dd>{number(c.unscannedRows)}</dd>
        <dt>Охват всего периода</dt><dd>{c.minimumPercent === c.maximumPercent ? number(c.minimumPercent!)
          : `${number(c.minimumPercent!)}–${number(c.maximumPercent!)}`} %</dd>
      </dl>
      {c.state === 'PARTIAL' && <p className={styles.notice}>Диапазон охвата включает строки с неизвестной применимостью и строки вне выборки. Результат выборки не переносится на весь период.</p>}
      {c.state === 'ZERO_COVERAGE' && <p>Ни одна исходная строка не подходит под выбранные входы и условия проверки.</p>}
      <section><h3>Расход на подходящих строках выборки</h3>
        <dl className={styles.ledger}>
          <dt>Логических проверок</dt><dd>{number(calls.logicalInvocations)}</dd>
          <dt>Вызовов модели, не более</dt><dd>{number(calls.physicalCallsUpperBound)}</dd>
          <dt>Входных токенов, примерно</dt><dd>{tokens.estimatedInputTokens === null ? 'Неизвестно' : number(tokens.estimatedInputTokens)}</dd>
          <dt>Выходных токенов</dt><dd>{tokens.maximumOutputTokens === null ? 'Неизвестно' : `0–${number(tokens.maximumOutputTokens)}`}</dd>
          <dt>Стоимость</dt><dd>{cost.state === 'NO_MODEL_CALL' ? 'Без вызова модели — расхода на модель нет'
            : cost.state === 'ESTIMATED' ? `Около ${number(cost.estimatedMinimum!)}–${number(cost.estimatedMaximum!)} ${cost.currency}`
              : cost.state === 'NO_APPLICABLE_ROWS_IN_SAMPLE' ? 'Нет подходящих строк в выборке'
                : cost.state === 'PRICE_UNAVAILABLE' ? 'Неизвестна: нет актуального тарифа'
                  : 'Неизвестна: не удалось оценить токены'}</dd>
        </dl>
        <p className={styles.notice}>{calls.mechanism === 'DETERMINISTIC'
          ? 'Проверка выполняется по заданным правилам без модели. Вызовы, токены и расходы на модель не требуются.'
          : 'Один отдельный вызов на подходящую строку — верхняя оценка без повторов. Общие вызовы и кэш могут уменьшить расход; повторы могут увеличить его. Выход оценивается от нуля до лимита ответа. Токенизация приблизительная, доступность модели и достаточность контекстного окна не проверяются.'}</p>
      </section>
    </>}
    {value.reasons.length > 0 && <section><h3>Что ограничивает оценку</h3><dl className={styles.ledger}>
      {value.reasons.map(reason => <React.Fragment key={reason.code}><dt>{reasonLabels[reason.code] || 'Причина не распознана'}</dt><dd>{number(reason.rows)}</dd></React.Fragment>)}
    </dl></section>}
    <details className={styles.details}><summary>Точные настройки и тариф</summary><dl className={styles.ledger}>
      <dt>Версия проверки</dt><dd><code>{selection.evaluatorVersionId}</code></dd>
      <dt>Черновик профиля</dt><dd><code>{selection.profileDraftId}</code></dd>
      <dt>Отпечаток настроек</dt><dd><code>{selection.configurationFingerprint}</code></dd>
      <dt>Отпечаток выборки</dt><dd><code>{value.populationFingerprint}</code></dd>
      <dt>Правила выполнения</dt><dd><code>{selection.runtimePolicyVersion}</code></dd>
      <dt>Справочники</dt><dd>{selection.references.length === 0 ? 'Не требуются' : selection.references.map(reference => <div key={`${reference.type}:${reference.versionId}`}>
        <code>{reference.type} · {reference.versionId}</code> · {reference.entryIds.length ? `Выбрано записей: ${reference.entryIds.length}` : 'Все записи версии'}
      </div>)}</dd>
      <dt>Модель / поставщик</dt><dd>{cost.model ? `${cost.model} / ${cost.provider}` : 'Модель не требуется'}</dd>
      <dt>Версия тарифа</dt><dd>{cost.rateCardVersionId || (calls.mechanism === 'LLM' ? 'Не определена' : 'Не требуется')}</dd>
      {cost.rateEffectiveFrom && <><dt>Тариф действует</dt><dd>С {timestamp(cost.rateEffectiveFrom)}{cost.rateEffectiveUntil ? ` до ${timestamp(cost.rateEffectiveUntil)}` : ', без указанной даты окончания'}</dd></>}
    </dl></details>
  </div>;
};
