/* THESIS: a saved row outcome remains readable without its source or LLM payload.
 * OWN-WORLD: inherited paper/graphite Operate surface and native controls.
 * STORY: select a manifest row, read outcome and evidence, distinguish absent work from zero.
 * FIRST VIEWPORT: row selector and refresh, technical state, outcome/score, then reason and evidence.
 * FORM: inline diagnostic extension for saved results.
 * FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md.
 */
import React, { useEffect, useRef } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can } from '../iam/permissions/permissionSelectors';
import { diagnosticFailureText, readDiagnosticResults, type DiagnosticContext, type DiagnosticRun } from './pushEvaluatorDiagnosticApi';
import { pushMachineValueLabel } from './pushQualityLabels';
import { PushButton, PushFeedbackBanner, PushField, PushPageState, PushSelect, PushStatusBadge } from './PushQualityPlatformUi';
import styles from './PushEvaluatorDiagnosticResultsPanel.module.css';

const statuses = { QUEUED: 'В очереди', RUNNING: 'Выполняется', COMPLETED: 'Завершена', FAILED: 'Ошибка выполнения', CANCELLED: 'Отменена' };
const executionStatuses: Record<string, string> = { COMPLETED: 'Завершено', NOT_CALLED: 'Не вызывалась',
  TIMED_OUT: 'Истекло время ожидания', MODEL_ERROR: 'Ошибка модели', INVALID_RESPONSE: 'Некорректный ответ', CANCELLED: 'Отменено' };
const failureReasons: Record<string, string> = {
  TEST_SOURCE_RETENTION_EXPIRED: 'Срок хранения исходных данных истёк до выполнения проверки.',
  TEST_SOURCE_INPUT_UNAVAILABLE: 'Исходные данные недоступны для выполнения проверки.',
  TEST_SELECTED_INPUT_UNAVAILABLE: 'Выбранные исходные данные недоступны для выполнения проверки.',
  TEST_MODEL_UNAVAILABLE: 'Модель была недоступна при выполнении проверки.',
  TEST_EXACT_REFERENCE_UNAVAILABLE: 'Нужная версия справочника была недоступна.',
  TEST_EXECUTION_CANCELLED: 'Выполнение было отменено.',
};
const failureReason = (code: string | null) => code && failureReasons[code];

type Props = {
  context: DiagnosticContext; run: DiagnosticRun; itemId: string;
  onItemChange: (itemId: string | null) => void;
  focusRequest?: number;
};

export function PushEvaluatorDiagnosticResultsPanel({ context, run, itemId, onItemChange, focusRequest = 0 }: Props) {
  const user = useUserStore(state => state.user);
  const readable = can(user, 'PUSH_QUALITY_PROFILE_READ');
  const authority = JSON.stringify([user?.id, user?.authorizationStamp, [...user?.roles ?? []].sort(), [...user?.permissions ?? []].sort()]);
  const heading = useRef<HTMLHeadingElement>(null);
  const opened = readable && Boolean(itemId);
  const query = useQuery({
    queryKey: ['push-evaluator-diagnostic-results', context.projectId, context.evaluatorCode, context.evaluatorVersionId, run.id, run.revision, authority],
    queryFn: ({ signal }) => readDiagnosticResults(context, run.id, signal),
    enabled: opened, retry: false, staleTime: 0, gcTime: 0,
    placeholderData: undefined, refetchOnWindowFocus: false,
  });
  useEffect(() => { if (opened) heading.current?.focus(); }, [opened, focusRequest]);
  if (!readable) return <PushPageState kind="error" title="Нет доступа к сохранённым результатам" />;
  if (!itemId) return null;
  const data = query.data;
  const selected = data?.run.items.find(item => item.itemId === itemId);
  const saved = data?.items.find(item => item.itemId === itemId);
  const result = saved?.result;
  const numeric = result?.resultSchemaVersion === 'push-evaluator-result-envelope-v2';
  const notApplicable = result?.applicability === 'NOT_APPLICABLE' || result?.applicable === false;
  const stale = Boolean(data && data.run.revision < run.revision);
  return <section className={styles.panel} aria-label="Сохранённые результаты пробного запуска">
    <header className={styles.heading}><h3 ref={heading} tabIndex={-1}>Сохранённый результат</h3>
      <PushButton appearance="subtle" onClick={() => onItemChange(null)}>Свернуть результат</PushButton></header>
    <div className={styles.controls}>
      <PushField label="Строка результата"><PushSelect value={itemId} onChange={event => onItemChange(event.target.value)}>
        {!run.items.some(item => item.itemId === itemId) && <option value={itemId}>Строка вне этой выборки</option>}
        {run.items.map(item => <option key={item.itemId} value={item.itemId}>Строка {item.frozenOrdinal} · {statuses[item.status]}</option>)}
      </PushSelect></PushField>
      <PushButton disabled={query.isFetching} onClick={() => void query.refetch()}>Обновить результат</PushButton>
    </div>
    {query.isPending && <PushPageState kind="loading" title="Загружаем сохранённый результат" />}
    {(query.isError || stale) && <PushPageState kind="error" title="Сохранённый результат недоступен"
      description={stale ? 'Получен более ранний снимок запуска. Обновите результат.' : diagnosticFailureText(query.error)}
      actionLabel="Повторить загрузку результата" onAction={() => void query.refetch()} />}
    {data && !query.isError && !stale && (!selected || !saved) && <PushPageState kind="empty" title="Строка не найдена в этом запуске"
      description="Выберите строку из сохранённого списка. Результат другой строки автоматически не открывается." />}
    {selected && saved && !query.isError && !stale && <>
      <h4>Результат строки {selected.frozenOrdinal}</h4>
      <div className={styles.status}><span>Выполнение:</span><PushStatusBadge tone={selected.status === 'FAILED' ? 'danger' : 'neutral'}>{statuses[selected.status]}</PushStatusBadge></div>
      {saved.sourceState !== 'AVAILABLE' && <p className={styles.note}>{saved.sourceState === 'EXPIRED' ? 'Срок хранения источника истёк.'
        : saved.sourceState === 'DELETED' ? 'Источник удалён.' : 'Доступность исходных данных не подтверждена.'}
        {saved.availability === 'SAVED' ? ' Сохранённый результат доступен независимо от исходного текста.' : ' Исходные тексты здесь не загружаются.'}</p>}
      {saved.availability !== 'SAVED' && <PushFeedbackBanner intent={saved.availability === 'UNAVAILABLE' ? 'warning' : 'info'}
        title={saved.availability === 'UNAVAILABLE' ? 'Сохранённый результат отсутствует' : 'Результат не получен'}>
        {saved.availability === 'UNAVAILABLE' ? 'Строка отмечена завершённой, но её результат недоступен. Это не оценка 0 и не подтверждение отсутствия нарушений.'
          : selected.status === 'QUEUED' ? 'Строка ожидает выполнения.' : selected.status === 'RUNNING' ? 'Выполнение строки ещё не завершено.'
          : selected.status === 'CANCELLED' ? 'Для отменённой строки результат не был сохранён.' : 'Выполнение завершилось без сохранённого результата.'}
      </PushFeedbackBanner>}
      {selected.failureCode && <div className={styles.failure}><strong>Причина остановки</strong>
        <p>{failureReason(selected.failureCode) || 'Сервер сохранил диагностический код без подробного объяснения.'}</p><code>{selected.failureCode}</code></div>}
      {result && <>
        <dl className={styles.facts}>
          {!numeric && !notApplicable && <div><dt>Итог проверки</dt><dd>{result.outcomeCode ? pushMachineValueLabel(result.outcomeCode) : 'Не сохранён'}</dd></div>}
          <div><dt>Применимость</dt><dd>{notApplicable ? 'Неприменимо' : result.applicability === 'APPLICABLE' || result.applicable === true ? 'Применимо' : 'Не сохранена'}</dd></div>
          <div><dt>Оценка</dt><dd>{result.score == null ? notApplicable ? 'Не рассчитывается для неприменимой строки' : 'Не сохранена' : new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 6 }).format(result.score)}</dd></div>
          {result.executionStatus && <div><dt>Состояние результата</dt><dd>{executionStatuses[result.executionStatus] || pushMachineValueLabel(result.executionStatus)}</dd></div>}
        </dl>
        {!notApplicable && <>
        <h4>Обоснование</h4><p className={styles.reason}>{result.reason || 'Обоснование не сохранено.'}</p>
        <h4>Доказательства</h4>
        {result.evidence?.length ? <ul className={styles.evidence}>{result.evidence.map((entry, index) => <li key={index}>
          <strong>{entry.field || 'Поле не указано'}</strong>{entry.quote ? <blockquote>{entry.quote}</blockquote> : <p>Цитата не сохранена.</p>}
        </li>)}</ul> : <p className={styles.note}>Доказательства не сохранены.</p>}
        </>}
        {result.safeSummaryCode && <p className={styles.note}>Код результата: <code>{result.safeSummaryCode}</code></p>}
      </>}
      <details className={styles.identity}><summary>Идентификаторы результата</summary><dl className={styles.facts}>
        <div><dt>Строка исполнения</dt><dd><code>{selected.executionItemId}</code></dd></div>
        <div><dt>Оценка строки</dt><dd><code>{selected.rowEvaluationId}</code></dd></div>
        <div><dt>Версия проверки</dt><dd>v{data!.run.evaluatorVersion} · <code>{data!.run.evaluatorVersionId}</code></dd></div>
      </dl></details>
    </>}
  </section>;
}
