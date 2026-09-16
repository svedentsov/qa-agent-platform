/* THESIS: a historical diagnostic opens in the history inspector without replacing an editor draft.
 * OWN-WORLD: inherited paper/graphite Operate surface, compact system type and native buttons.
 * STORY: read the exact manifest, select a frozen row and physical attempt, inspect their distinct saved results without replacing the editor draft.
 * FIRST VIEWPORT: run status and version, row counts and selectors, then the shared saved-result inspector.
 * FORM: local mixed-history extension.
 * FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md.
 */
import React, { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { diagnosticFailureText, readDiagnostic, type DiagnosticContext } from './pushEvaluatorDiagnosticApi';
import { mappingUuid } from './pushEvaluatorMappingApi';
import { PushEvaluatorDiagnosticResultsPanel } from './PushEvaluatorDiagnosticResultsPanel';
import { PushEvaluatorDiagnosticAttemptsPanel } from './PushEvaluatorDiagnosticAttemptsPanel';
import { PushButton, PushPageState, PushStatusBadge } from './PushQualityPlatformUi';
import styles from './PushEvaluatorExecutionsPanel.module.css';

const runStates = { PREPARING: 'Подготовка', RUNNING: 'Выполняется', CANCEL_REQUESTED: 'Отмена запрошена',
  COMPLETED: 'Завершён', PARTIAL: 'Завершён частично', FAILED: 'Ошибка выполнения', CANCELLED: 'Отменён' };
const itemStates = { QUEUED: 'В очереди', RUNNING: 'Выполняется', COMPLETED: 'Завершена', FAILED: 'Ошибка', CANCELLED: 'Отменена' };
export function PushEvaluatorHistoryDiagnostic({ context, runId, itemId, attemptId, memberId, onItemChange, onAttemptChange }: {
  context: DiagnosticContext; runId: string; itemId: string; onItemChange: (itemId: string | null) => void;
  attemptId: string; memberId: string; onAttemptChange: (attemptId: string | null, memberId: string | null, itemId?: string) => void;
}) {
  const user = useUserStore(state => state.user);
  const authority = [user?.id, user?.authorizationStamp, [...user?.permissions ?? []].sort()];
  const heading = useRef<HTMLHeadingElement>(null);
  const rowButtons = useRef(new Map<string, HTMLButtonElement>());
  const [resultFocusRequest, setResultFocusRequest] = useState(0);
  const valid = mappingUuid(context.projectId) && mappingUuid(context.evaluatorVersionId) && mappingUuid(runId);
  const query = useQuery({
    queryKey: ['push-evaluator-history-diagnostic', context.projectId, context.evaluatorCode, context.evaluatorVersionId, runId, authority],
    queryFn: async ({ signal }) => {
      const run = await readDiagnostic(context, runId, signal);
      if (run.projectId !== context.projectId || run.evaluatorCode !== context.evaluatorCode
        || run.evaluatorVersionId !== context.evaluatorVersionId || run.id !== runId) throw new Error('DIAGNOSTIC_IDENTITY_MISMATCH');
      return run;
    },
    enabled: valid, retry: false, gcTime: 0, staleTime: 0, placeholderData: undefined, refetchOnWindowFocus: false,
  });
  const run = query.data;
  useEffect(() => { if (run) heading.current?.focus(); }, [run?.id]);
  if (!valid) return <PushPageState kind="error" title="Неполная ссылка на пробный запуск" description="Откройте запуск из истории: для него нужна точная версия проверки." />;
  if (query.isPending) return <PushPageState kind="loading" title="Загружаем пробный запуск" />;
  if (query.isError) return <PushPageState kind="error" title="Пробный запуск недоступен" description={diagnosticFailureText(query.error)} actionLabel="Повторить загрузку пробного запуска" onAction={() => void query.refetch()} />;
  if (!run) return null;
  return <>
    <h3 ref={heading} tabIndex={-1}>Пробный запуск</h3>
    <div className={styles.badges}><PushStatusBadge tone={run.status === 'FAILED' ? 'danger' : run.status === 'PARTIAL' ? 'warning' : 'neutral'}>{runStates[run.status]}</PushStatusBadge>
      <PushStatusBadge>Диагностика</PushStatusBadge></div>
    <dl className={styles.facts}>
      <div><dt>Запуск</dt><dd><code>{run.id}</code></dd></div>
      <div><dt>Версия проверки</dt><dd>v{run.evaluatorVersion} · <code>{run.evaluatorVersionId}</code></dd></div>
      <div><dt>Создан</dt><dd>{new Date(run.createdAt).toLocaleString('ru-RU')}</dd></div>
      <div><dt>Результаты строк</dt><dd>{run.progress.completed} из {run.progress.total} · ошибок: {run.progress.failed}</dd></div>
      <div><dt>В очереди / выполняется</dt><dd>{run.progress.queued} / {run.progress.running}</dd></div>
      <div><dt>Отменено строк</dt><dd>{run.progress.cancelled}</dd></div>
      {run.parentRunId && <div><dt>Повторная попытка</dt><dd>№{run.attempt} · исходный запуск <code>{run.parentRunId}</code></dd></div>}
    </dl>
    <p className={styles.note}>Пробный запуск не подтверждает готовность к публикации. Просмотр сохранённых результатов не запускает модель и не меняет черновик.</p>
    <PushButton disabled={query.isFetching} onClick={() => void query.refetch()}>Обновить сведения о запуске</PushButton>
    <h3>Результаты по строкам</h3>
    <div className={styles.diagnosticRows} role="group" aria-label="Строки пробного запуска">
      {run.items.map(item => <PushButton key={item.itemId} appearance="subtle" aria-pressed={itemId === item.itemId}
        ref={button => { if (button) rowButtons.current.set(item.itemId, button); else rowButtons.current.delete(item.itemId); }}
        onClick={() => onItemChange(item.itemId)}>Строка {item.frozenOrdinal} · {itemStates[item.status]}</PushButton>)}
    </div>
    {!itemId && <p className={styles.note}>Выберите строку, чтобы увидеть результат или причину остановки.</p>}
    <PushEvaluatorDiagnosticResultsPanel context={context} run={run} itemId={itemId} focusRequest={resultFocusRequest} onItemChange={next => {
      onItemChange(next); if (!next) rowButtons.current.get(itemId)?.focus();
    }} />
    <PushEvaluatorDiagnosticAttemptsPanel context={context} run={run} itemId={itemId} attemptId={attemptId} memberId={memberId}
      onSelectionChange={onAttemptChange} onOpenRow={next => { onItemChange(next); setResultFocusRequest(value => value + 1); }} />
  </>;
}
