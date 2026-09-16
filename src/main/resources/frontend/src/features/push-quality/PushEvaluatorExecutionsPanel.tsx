/* THESIS: one history distinguishes profile execution from standalone diagnostics without fabricated profile metadata.
 * OWN-WORLD: inherited paper/graphite Operate surface and native filters.
 * STORY: filter origins, select exact profile or diagnostic attempt/member, read saved values before explicitly opening the exact permitted request and response without changing the draft.
 * FIRST VIEWPORT: type/status filters above a chronological list; selected results beside it, stacked on mobile.
 * FORM: existing history extension.
 * FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md.
 */
import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import React, { useEffect, useMemo, useState } from 'react';
import { useUserStore } from '../../state/useUserStore';
import { can } from '../iam/permissions/permissionSelectors';
import {
  getPushEvaluatorExecutionResults,
  type PushEvaluatorExecutionSummaryV1,
} from './pushEvaluatorApi';
import { listPushEvaluatorHistory, type EvaluatorHistoryFilters } from './pushEvaluatorHistoryApi';
import { PushEvaluatorHistoryDiagnostic } from './PushEvaluatorHistoryDiagnostic';
import { PushEvaluatorAttemptMembers } from './PushEvaluatorAttemptMembers';
import { PushEvaluatorAttemptInspector } from './PushEvaluatorAttemptInspector';
import {
  formatPushEvaluatorAttributedCost,
  pushEvaluatorAttributionStatusLabel,
} from './pushEvaluatorUsageAttributionPresentation';
import {
  PushButton, PushFeedbackBanner, PushField, PushInput, PushPageState,
  PushSelect, PushSemanticButton, PushStatusBadge,
} from './PushQualityPlatformUi';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { pushMachineValueLabel } from './pushQualityLabels';
import styles from './PushEvaluatorExecutionsPanel.module.css';

type RunStatus = NonNullable<EvaluatorHistoryFilters['status']>;
const STATUS_LABELS: Record<RunStatus, string> = {
  VALIDATING: 'Проверка входных данных', EVALUATING: 'Выполняется',
  AGGREGATING: 'Сбор результатов', COMPLETED: 'Завершён',
  FAILED: 'Ошибка выполнения', CANCELLED: 'Отменён',
  PREPARING: 'Подготовка', RUNNING: 'Выполняется пробный запуск',
  CANCEL_REQUESTED: 'Отмена запрошена', PARTIAL: 'Завершён частично',
};
const OUTCOME_LABELS: Record<PushEvaluatorExecutionSummaryV1['outcomeState'], string> = {
  NO_VIOLATIONS: 'Нарушений нет', VIOLATIONS_FOUND: 'Найдены нарушения',
  SCORED: 'Оценка получена', INCOMPLETE: 'Результат неполный',
  FAILED: 'Результат не получен', CANCELLED: 'Проверка отменена',
};
const VERDICT_LABELS = { PASS: 'Допущен', WARN: 'Предупреждение', REVIEW: 'Требует проверки', BLOCK: 'Заблокирован' };
const FILTER_KEYS = [
  'executionVersion', 'executionStatus', 'executionProfileId', 'executionRunId',
  'executionFrom', 'executionTo', 'executionType',
] as const;
type FilterKey = typeof FILTER_KEYS[number];
type FilterValues = Record<FilterKey, string>;
const valuesFrom = (search: string): FilterValues => {
  const params = new URLSearchParams(search);
  return Object.fromEntries(FILTER_KEYS.map(key => [key, params.get(key) ?? ''])) as FilterValues;
};
const positiveInteger = (value: string) => /^[1-9]\d*$/.test(value)
  && Number.isSafeInteger(Number(value));
const isStatus = (value: string): value is RunStatus => Object.prototype.hasOwnProperty.call(STATUS_LABELS, value);

const parseFilters = (values: FilterValues): {
  filters: EvaluatorHistoryFilters; error: string | null;
} => {
  const { executionVersion: version, executionStatus: status,
    executionFrom: from, executionTo: to } = values;
  const filters: EvaluatorHistoryFilters = { limit: 25 };
  if (values.executionType && !['ALL', 'PROFILE', 'EVALUATOR_TEST'].includes(values.executionType)) return { filters, error: 'Неизвестный тип запуска. Выберите тип.' };
  if (values.executionType === 'EVALUATOR_TEST' && values.executionProfileId) return { filters, error: 'У пробного запуска нет профиля. Очистите ID профиля или выберите другой тип.' };
  if (version && !positiveInteger(version)) return { filters, error: 'Укажите положительный номер версии.' };
  if (status && !isStatus(status)) return { filters, error: 'Неизвестный статус запуска в ссылке. Выберите статус.' };
  if (from && !Number.isFinite(Date.parse(from)) || to && !Number.isFinite(Date.parse(to))) {
    return { filters, error: 'Укажите корректные дату и время периода.' };
  }
  if (from && to && Date.parse(from) >= Date.parse(to)) return { filters, error: 'Начало периода должно быть раньше окончания.' };
  if (values.executionType) filters.type = values.executionType as EvaluatorHistoryFilters['type'];
  if (version) filters.version = Number(version);
  if (isStatus(status)) filters.status = status;
  if (values.executionProfileId) filters.profileId = values.executionProfileId;
  if (values.executionRunId) filters.runId = values.executionRunId;
  if (from) filters.from = new Date(from).toISOString();
  if (to) filters.to = new Date(to).toISOString();
  return { filters, error: null };
};

const localDateInput = (value: string): string => {
  if (!value || !Number.isFinite(Date.parse(value))) return '';
  const date = new Date(value);
  const pad = (part: number) => String(part).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
};
const formatDate = (value: string | null | undefined): string => value
  && Number.isFinite(Date.parse(value)) ? new Date(value).toLocaleString('ru-RU') : 'Не указано';
const count = (value: number | null | undefined): string => value != null
  && Number.isFinite(value) && value >= 0 ? value.toLocaleString('ru-RU') : 'Нет данных';

/** Only a server-provided link to this exact run in this project is navigable. */
export const safeEvaluatorRunHref = (
  href: string, projectId: string, runId: string,
): string | undefined => {
  if (!href.startsWith('/') || href.startsWith('//') || /[\\\u0000-\u0020]/.test(href)) return undefined;
  try {
    const url = new URL(href, 'https://push-quality.invalid');
    if (url.origin !== 'https://push-quality.invalid'
      || decodeURIComponent(url.pathname) !== `/ai-agent-testing/push-quality/${runId}`) return undefined;
    const linkedProject = url.searchParams.get('projectId');
    if (linkedProject && linkedProject !== projectId) return undefined;
    return href;
  } catch { return undefined; }
};

export interface PushEvaluatorExecutionsPanelProps {
  projectId: string;
  evaluatorCode: string;
  active: boolean;
  search: string;
  onParametersChange: (updates: Record<string, string | null>) => void;
}

/** Existing Operate surface: URL-backed run list, then result and permitted trace. */
export const PushEvaluatorExecutionsPanel: React.FC<PushEvaluatorExecutionsPanelProps> = ({
  projectId, evaluatorCode, active, search, onParametersChange,
}) => {
  const user = useUserStore(state => state.user);
  const canRead = can(user, 'PUSH_QUALITY_PROFILE_READ');
  const canTrace = can(user, 'PUSH_QUALITY_LLM_TRACE_READ');
  const authScope = [user?.id ?? '', user?.authorizationStamp ?? '',
    [...(user?.permissions ?? [])].sort().join(',')];
  const params = useMemo(() => new URLSearchParams(search), [search]);
  const routeFilters = useMemo(() => valuesFrom(search), [search]);
  const [form, setForm] = useState(routeFilters);
  const [advancedOpen, setAdvancedOpen] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  useEffect(() => {
    setForm(routeFilters); setFormError(null);
    setAdvancedOpen(['executionProfileId', 'executionRunId', 'executionFrom', 'executionTo'].some(key => Boolean(routeFilters[key as FilterKey])));
  }, [routeFilters]);
  const { filters, error: routeError } = useMemo(() => parseFilters(routeFilters), [routeFilters]);
  const selectedRunId = params.get('runId') ?? '';
  const selectedKind = params.get('historyRunType') || 'PROFILE';
  const diagnosticSelected = selectedKind === 'EVALUATOR_TEST';
  const profileSelected = selectedKind === 'PROFILE';
  const selectedAttemptId = params.get('attemptId') ?? '';
  const selectedMemberId = params.get('memberId') ?? '';
  const enabled = active && canRead && Boolean(projectId && evaluatorCode);
  const identityMatches = (execution: Pick<PushEvaluatorExecutionSummaryV1, 'projectId' | 'evaluatorCode'>) => (
    execution.projectId === projectId && execution.evaluatorCode === evaluatorCode
  );

  const history = useInfiniteQuery({
    // Health uses the same factory for a plain query; infinite data must not alias it.
    queryKey: ['push-evaluator-history', projectId, evaluatorCode, filters, 'infinite', authScope],
    queryFn: async ({ pageParam }) => {
      const page = await listPushEvaluatorHistory(projectId, evaluatorCode, {
        ...filters, ...(pageParam ? { cursor: pageParam } : {}),
      });
      if (page.projectId !== projectId || page.evaluatorCode !== evaluatorCode
        || page.items.some(item => !identityMatches(item.profileExecution ?? item.diagnosticRun))) throw new Error('EXECUTION_IDENTITY_MISMATCH');
      return page;
    },
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (lastPage, _allPages, lastCursor, allCursors) => (
      lastPage.nextCursor && lastPage.nextCursor !== lastCursor
        && !allCursors.includes(lastPage.nextCursor) ? lastPage.nextCursor : undefined
    ),
    enabled: enabled && !routeError,
    ...pushIdentityQuery,
    retry: false,
  });
  const items = useMemo(() => {
    const seen = new Set<string>();
    return (history.data?.pages.flatMap(page => page.items) ?? []).filter(item => {
      const key = `${item.runId}:${item.evaluatorVersionId}`;
      if (seen.has(key)) return false;
      seen.add(key); return true;
    });
  }, [history.data]);
  const selectedFromList = items.find(item => item.runId === selectedRunId)?.profileExecution ?? undefined;
  const results = useQuery({
    queryKey: [...pushQualityKeys.evaluatorExecution(projectId, evaluatorCode, selectedRunId), 'results', authScope],
    queryFn: async () => {
      const data = await getPushEvaluatorExecutionResults(projectId, evaluatorCode, selectedRunId);
      if (!identityMatches(data.execution) || data.execution.runId !== selectedRunId) throw new Error('EXECUTION_IDENTITY_MISMATCH');
      return data;
    },
    enabled: enabled && profileSelected && Boolean(selectedRunId),
    ...pushIdentityQuery,
    retry: false,
  });
  // A deep link can be outside the current page. Read only its safe usage summary, never bulk trace bodies.
  const selectedSummary = useQuery({
    queryKey: ['push-evaluator-history', projectId, evaluatorCode, selectedRunId, 'profile-summary', authScope],
    queryFn: async () => {
      const page = await listPushEvaluatorHistory(projectId, evaluatorCode, { type: 'PROFILE', runId: selectedRunId, limit: 1 });
      const item = page.items.find(value => value.entryType === 'PROFILE' && value.runId === selectedRunId)?.profileExecution;
      if (page.projectId !== projectId || page.evaluatorCode !== evaluatorCode || item && !identityMatches(item)) throw new Error('EXECUTION_IDENTITY_MISMATCH');
      return item ?? null;
    },
    enabled: enabled && profileSelected && Boolean(selectedRunId) && history.isFetched && !selectedFromList,
    ...pushIdentityQuery, retry: false,
  });
  const selected = profileSelected ? results.data?.execution ?? selectedFromList ?? selectedSummary.data : undefined;
  const summary = selectedFromList ?? selectedSummary.data;
  const usage = summary?.evaluatorVersionId === selected?.evaluatorVersionId ? summary : undefined;
  const filtersActive = FILTER_KEYS.some(key => Boolean(routeFilters[key]));

  const updateField = (key: FilterKey, value: string) => setForm(current => ({ ...current, [key]: value }));
  const clearFilters = () => onParametersChange({
    ...Object.fromEntries(FILTER_KEYS.map(key => [key, null])), runId: null, attemptId: null, memberId: null,
    historyRunType: null, historyVersionId: null, historyItemId: null,
  });
  const submitFilters = (event: React.FormEvent) => {
    event.preventDefault();
    const parsed = parseFilters(form);
    if (parsed.error) { setFormError(parsed.error); return; }
    setFormError(null);
    const updates: Record<string, string | null> = Object.fromEntries(FILTER_KEYS.map(key => [key, form[key].trim() || null]));
    updates.executionFrom = parsed.filters.from ?? null;
    updates.executionTo = parsed.filters.to ?? null;
    onParametersChange({ ...updates, runId: null, attemptId: null, memberId: null, historyRunType: null, historyVersionId: null, historyItemId: null });
  };
  const refresh = () => {
    void history.refetch();
    if (selectedRunId && profileSelected) {
      void results.refetch();
      if (!selectedFromList) void selectedSummary.refetch();
    }
  };

  if (!active) return null;
  if (!projectId) return <PushPageState kind="empty" title="Выберите проект" description="История вызовов относится к выбранному проекту." />;
  if (!canRead) return <PushPageState kind="error" title="Нет доступа к истории вызовов" description="Для просмотра требуется право чтения профилей Push Quality." />;

  return <section className={styles.panel} aria-label="История вызовов проверки">
    <header className={styles.heading}>
      <div><h2>История вызовов</h2><p>Запуски профилей и пробные запуски этой проверки. Результаты и состояние выполнения в одном списке.</p></div>
      <PushButton disabled={history.isFetching || results.isFetching || selectedSummary.isFetching || Boolean(routeError)} onClick={refresh}>Обновить историю</PushButton>
    </header>
    <form className={styles.filters} onSubmit={submitFilters} aria-label="Фильтры истории вызовов">
      <PushField label="Тип запуска"><PushSelect value={form.executionType} onChange={event => {
        const value = event.target.value;
        setForm(current => ({ ...current, executionType: value, ...(value === 'EVALUATOR_TEST' ? { executionProfileId: '' } : {}) }));
      }}><option value="">Все запуски</option><option value="PROFILE">Запуски профилей</option><option value="EVALUATOR_TEST">Пробные запуски</option></PushSelect></PushField>
      <PushField label="Версия проверки"><PushInput inputMode="numeric" value={form.executionVersion} onChange={event => updateField('executionVersion', event.target.value)} placeholder="Все версии" /></PushField>
      <PushField label="Состояние запуска"><PushSelect value={form.executionStatus} onChange={event => updateField('executionStatus', event.target.value)}><option value="">Все состояния</option>{Object.entries(STATUS_LABELS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</PushSelect></PushField>
      <details className={styles.advancedFilters} open={advancedOpen} onToggle={event => setAdvancedOpen(event.currentTarget.open)}>
        <summary>Дополнительные фильтры</summary>
        <div className={styles.additionalFields}>
      <PushField label="ID профиля"><PushInput value={form.executionProfileId} disabled={form.executionType === 'EVALUATOR_TEST'} onChange={event => updateField('executionProfileId', event.target.value)} placeholder={form.executionType === 'EVALUATOR_TEST' ? 'Без привязки к профилю' : 'Все профили'} /></PushField>
      <PushField label="ID запуска"><PushInput value={form.executionRunId} onChange={event => updateField('executionRunId', event.target.value)} placeholder="Все запуски" /></PushField>
      <PushField label="С даты"><PushInput type="datetime-local" value={localDateInput(form.executionFrom)} onChange={event => updateField('executionFrom', event.target.value)} /></PushField>
      <PushField label="До даты"><PushInput type="datetime-local" value={localDateInput(form.executionTo)} onChange={event => updateField('executionTo', event.target.value)} /></PushField>
        </div>
        <p className={styles.note}>Период относится к началу профильного запуска или созданию пробного; дата окончания не включается. ID профиля оставляет только профильные запуски.</p>
      </details>
      <div className={styles.actions}><PushButton type="submit">Применить фильтры</PushButton><PushButton appearance="subtle" onClick={clearFilters} disabled={!filtersActive && !FILTER_KEYS.some(key => Boolean(form[key]))}>Сбросить</PushButton></div>
    </form>
    {(formError || routeError) && <PushFeedbackBanner intent="error" title="Проверьте фильтры">{formError ?? routeError}</PushFeedbackBanner>}
    <div className={styles.workspace}>
      <div className={styles.list}>
        {!routeError && history.isPending && <PushPageState kind="loading" title="Загружаем историю вызовов" />}
        {history.isError && <PushPageState kind="error" title="История не загрузилась" description="Повторите запрос. Выбранные фильтры сохранятся." actionLabel="Повторить загрузку истории" onAction={() => { void history.refetch(); }} />}
        {!routeError && history.isSuccess && items.length === 0 && <PushPageState kind={filtersActive ? 'no-results' : 'empty'} title={filtersActive ? 'По этим фильтрам вызовов нет' : 'В этой проверке ещё нет запусков'} description={filtersActive ? 'Измените период или сбросьте фильтры.' : 'Здесь появятся запуски профилей и пробные запуски, включая ошибки подготовки.'} actionLabel={filtersActive ? 'Сбросить фильтры' : undefined} onAction={filtersActive ? clearFilters : undefined} />}
        {items.length > 0 && <ol className={styles.runs} aria-label="Запуски проверки">
          {items.map(item => <li key={`${item.runId}:${item.evaluatorVersionId}`}>
            <PushSemanticButton id={`history-run-${item.runId}`} className={styles.runButton} type="button" data-button-height="auto" aria-pressed={item.runId === selectedRunId} aria-label={`Открыть ${item.entryType === 'EVALUATOR_TEST' ? 'пробный запуск' : 'запуск'} ${item.runId}`} onClick={() => onParametersChange({
              runId: item.runId, attemptId: null, memberId: null, historyItemId: null,
              historyRunType: item.entryType === 'EVALUATOR_TEST' ? item.entryType : null,
              historyVersionId: item.entryType === 'EVALUATOR_TEST' ? item.evaluatorVersionId : null,
            })}>
              <span className={styles.runTitle}><time dateTime={item.occurredAt}>{item.entryType === 'EVALUATOR_TEST' ? 'Создан' : 'Начат'} {formatDate(item.occurredAt)}</time><span>v{item.evaluatorVersion}</span></span>
              {item.entryType === 'PROFILE' ? <>
                <strong>{OUTCOME_LABELS[item.profileExecution.outcomeState]}</strong>
                <span>{STATUS_LABELS[item.status]} · {item.profileExecution.profileName} v{item.profileExecution.profileVersion}</span>
                <span>{count(item.profileExecution.processedRows)} / {count(item.profileExecution.totalRows)} строк · {count(item.profileExecution.findingCount)} нарушений</span>
              </> : <>
                <strong>Пробный запуск · {STATUS_LABELS[item.status]}</strong>
                <span>{count(item.diagnosticRun.completedRows)} / {count(item.diagnosticRun.totalRows)} результатов · ошибок: {count(item.diagnosticRun.failedRows)}</span>
                {item.diagnosticRun.attempt > 1 && <span>Повторная попытка №{item.diagnosticRun.attempt}</span>}
              </>}
              <code>{item.runId}</code>
            </PushSemanticButton>
          </li>)}
        </ol>}
        {history.hasNextPage && <PushButton disabled={history.isFetchingNextPage} onClick={() => { void history.fetchNextPage(); }}>{history.isFetchingNextPage ? 'Загружаем…' : 'Показать ещё запуски'}</PushButton>}
      </div>
      <section className={styles.detail} aria-label="Выбранный запуск">
        {selectedRunId && <PushButton appearance="subtle" onClick={() => {
          onParametersChange({ runId: null, attemptId: null, memberId: null, historyRunType: null, historyVersionId: null, historyItemId: null });
          document.getElementById(`history-run-${selectedRunId}`)?.focus();
        }}>Закрыть выбранный запуск</PushButton>}
        {selectedRunId && diagnosticSelected && <PushEvaluatorHistoryDiagnostic key={`${projectId}:${evaluatorCode}:${selectedRunId}:${params.get('historyVersionId')}`}
          context={{ projectId, evaluatorCode, evaluatorVersionId: params.get('historyVersionId') ?? '' }} runId={selectedRunId}
          itemId={params.get('historyItemId') ?? ''} attemptId={selectedAttemptId} memberId={selectedMemberId}
          onItemChange={historyItemId => onParametersChange({ historyItemId, attemptId: null, memberId: null })}
          onAttemptChange={(attemptId, memberId, historyItemId) => onParametersChange({ attemptId, memberId,
            ...(historyItemId !== undefined ? { historyItemId } : {}) })} />}
        {selectedRunId && !profileSelected && !diagnosticSelected && <PushPageState kind="error" title="Неизвестный тип запуска в ссылке" description="Закройте выбранный запуск и выберите запись из списка." />}
        {profileSelected && <>
        {!selectedRunId && <PushPageState kind="empty" title="Выберите запуск" description="Здесь появятся его результат и доступные сведения о вызовах модели." />}
        {selectedRunId && !selected && (history.isFetching || results.isFetching || selectedSummary.isFetching) && <PushPageState kind="loading" title="Загружаем выбранный запуск" />}
        {selectedRunId && results.isError && <PushPageState kind="error" title="Результаты запуска не загрузились" description="Проверьте принадлежность запуска этой проверке и доступ к проекту." actionLabel="Повторить загрузку результатов" onAction={() => { void results.refetch(); }} />}
        {selected && <>
          <h3>Результат проверки</h3>
          <div className={styles.badges}><PushStatusBadge tone={selected.outcomeState === 'VIOLATIONS_FOUND' ? 'warning' : 'neutral'}>{OUTCOME_LABELS[selected.outcomeState]}</PushStatusBadge><PushStatusBadge tone={selected.runStatus === 'FAILED' ? 'danger' : 'neutral'}>{STATUS_LABELS[selected.runStatus]}</PushStatusBadge></div>
          <dl className={styles.facts}>
            <div><dt>Запуск</dt><dd><code>{selected.runId}</code></dd></div>
            <div><dt>Версия проверки</dt><dd>v{selected.evaluatorVersion} · <code>{selected.evaluatorVersionId}</code></dd></div>
            <div><dt>Профиль</dt><dd>{selected.profileName} v{selected.profileVersion}</dd></div>
            <div><dt>Вердикт запуска</dt><dd>{selected.runVerdict ? VERDICT_LABELS[selected.runVerdict] : 'Не определён'}</dd></div>
            <div><dt>Оценка проверки</dt><dd>{selected.averageScore == null ? 'Нет данных' : count(selected.averageScore)}</dd></div>
            <div><dt>Обработано строк</dt><dd>{count(selected.processedRows)} / {count(selected.totalRows)}</dd></div>
            <div><dt>Нарушения</dt><dd>{count(selected.findingCount)}</dd></div>
            <div><dt>Начало</dt><dd>{formatDate(selected.startedAt)}</dd></div>
            <div><dt>Завершение</dt><dd>{formatDate(selected.completedAt)}</dd></div>
            <div><dt>Вызовы модели</dt><dd>{count(usage?.semanticAttemptCount)}</dd></div>
            <div><dt>Токены: вход / выход</dt><dd>{count(usage?.inputTokens)} / {count(usage?.outputTokens)}</dd></div>
            <div><dt>Время модели</dt><dd>{usage ? `${count(usage.latencyMillis)} мс` : 'Нет данных'}</dd></div>
            <div><dt>Стоимость проверки</dt><dd>{formatPushEvaluatorAttributedCost(usage?.usageAttribution, true)} · {pushEvaluatorAttributionStatusLabel(usage?.usageAttribution?.status)}</dd></div>
          </dl>
          {selected.sourceState !== 'AVAILABLE' && <PushFeedbackBanner intent="warning" title={selected.sourceState === 'EXPIRED' ? 'Срок хранения источника истёк' : 'Источник удалён'}>Сохранённые сведения о запуске остаются доступными в пределах ваших прав.</PushFeedbackBanner>}
          {usage?.sharedSemanticTrace && <p className={styles.note}>Общий вызов модели участвовал в нескольких проверках. Стоимость проверки показана по серверной атрибуции; состав сохранённых попыток указан ниже.</p>}
          {safeEvaluatorRunHref(selected.runHref, projectId, selected.runId) && <PushButton as="a" href={safeEvaluatorRunHref(selected.runHref, projectId, selected.runId)}>Открыть аудит запуска</PushButton>}
          {!selected.mechanisms.includes('LLM') && usage?.semanticAttemptCount === 0 && <p className={styles.note}>Языковая модель не использовалась.</p>}
        </>}
        {results.data && <>
          <h3>Результаты по строкам</h3>
          {results.data.rows.length === 0 && <p className={styles.note}>Сохранённых результатов строк пока нет.</p>}
          <div className={styles.rowResults}>{results.data.rows.map(row => <details key={row.rowId} id={`history-result-row-${row.rowId}`}>
            <summary>Строка {row.rowNumber} · {pushMachineValueLabel(row.result.outcomeCode ?? row.result.status ?? row.result.executionStatus ?? 'UNKNOWN')}{row.result.score == null ? '' : ` · оценка ${count(row.result.score)}`}</summary>
            <dl className={styles.facts}>
              <div><dt>Строка</dt><dd><code>{row.rowId}</code></dd></div>
              <div><dt>Применимость</dt><dd>{row.result.applicability ? pushMachineValueLabel(row.result.applicability) : row.result.applicable === false ? 'Неприменимо' : row.result.applicable === true ? 'Применимо' : 'Не указана'}</dd></div>
              <div><dt>Состояние выполнения</dt><dd>{row.result.executionStatus ? pushMachineValueLabel(row.result.executionStatus) : 'Не указано'}</dd></div>
              <div><dt>Обоснование</dt><dd>{row.result.reason || 'Не сохранено'}</dd></div>
              <div><dt>Источник</dt><dd>{row.sourceState === 'AVAILABLE' ? 'Доступен' : row.sourceState === 'EXPIRED' ? 'Срок хранения истёк' : 'Удалён'}</dd></div>
            </dl>
            {Boolean(row.result.evidence?.length) && <ul className={styles.evidence} aria-label={`Доказательства строки ${row.rowNumber}`}>{row.result.evidence!.map((item, index) => <li key={`${item.field ?? ''}:${item.occurrence ?? index}`}><strong>{item.field || 'Поле не указано'}</strong>{item.quote && <blockquote>{item.quote}</blockquote>}</li>)}</ul>}
            {row.findings.length > 0 && <ul className={styles.evidence} aria-label={`Нарушения строки ${row.rowNumber}`}>{row.findings.map(finding => <li key={finding.findingId}><code>{finding.findingId}</code> · {pushMachineValueLabel(finding.severity)} · {pushMachineValueLabel(finding.verificationStatus)}</li>)}</ul>}
            {results.data.attemptLineage.some(item => item.subjects.some(subject => subject.rowId === row.rowId && subject.evaluatorVersionId === selected?.evaluatorVersionId)) && <div className={styles.rowAttempts}>
              <p className={styles.note}>Сохранённые попытки для этой строки и версии проверки:</p>
              {results.data.attemptLineage.flatMap((item, index) => item.subjects.filter(subject => subject.rowId === row.rowId && subject.evaluatorVersionId === selected?.evaluatorVersionId).map(subject =>
                <PushButton key={`${item.attemptId}:${subject.itemRef}`} appearance="subtle" data-button-height="auto" onClick={() => onParametersChange({ attemptId: item.attemptId, memberId: subject.itemRef })}>Открыть попытку {index + 1} для строки {row.rowNumber}</PushButton>))}
            </div>}
          </details>)}</div>
          {selectedAttemptId && !results.data.attemptLineage.some(attempt => attempt.attemptId === selectedAttemptId)
            && <PushFeedbackBanner intent="warning" title="Попытка не найдена">Выберите попытку из сохранённого списка. Другая попытка автоматически не открывается.</PushFeedbackBanner>}
          <PushEvaluatorAttemptMembers attempts={results.data.attemptLineage} attemptId={selectedAttemptId} memberId={selectedMemberId}
            evaluatorVersionId={results.data.execution.evaluatorVersionId} availableRowIds={results.data.rows.map(row => row.rowId)}
            renderResult={(selectedAttempt, subject) => <PushEvaluatorAttemptInspector
              taskType={selectedAttempt.taskType} subjectCount={selectedAttempt.subjects.length}
              key={`${selectedAttempt.attemptId}:${subject.itemRef}`} enabled={enabled && profileSelected} authScope={authScope}
              context={{ projectId, evaluatorCode, evaluatorVersionId: results.data!.execution.evaluatorVersionId,
                runId: selectedRunId, attemptId: selectedAttempt.attemptId, subject, stageResultId: selectedAttempt.stageResultId }} />}
            onSelect={(attemptId, memberId) => onParametersChange({ attemptId, memberId })}
            onOpenRow={rowId => {
              const row = document.getElementById(`history-result-row-${rowId}`) as HTMLDetailsElement | null;
              if (row) { row.open = true; row.querySelector('summary')?.focus(); }
            }} />
        </>}
        {selectedRunId && !selectedMemberId && !canTrace && <p className={styles.note}>Запросы и ответы модели доступны только с правом их просмотра. Сводный результат остаётся доступным.</p>}
        </>}
      </section>
    </div>
  </section>;
};

export default PushEvaluatorExecutionsPanel;
