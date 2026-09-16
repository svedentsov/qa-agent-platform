/* THESIS: diagnostic row outcomes and physical attempt answers have distinct identities.
 * OWN-WORLD: inherited paper/graphite Operate history and shared native disclosures.
 * STORY: open persisted attempts, select an exact participant, return to its frozen row without replacing the editor draft.
 * FIRST VIEWPORT: explicit read action, row-related attempts, shared exact member inspector; technical IDs remain disclosed.
 * FORM: local diagnostic history extension.
 * FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, and DESIGN.md.
 */
import React, { useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { useUserStore } from '../../state/useUserStore';
import { can } from '../iam/permissions/permissionSelectors';
import { readDiagnosticAttempts, diagnosticFailureText, type DiagnosticContext, type DiagnosticRun } from './pushEvaluatorDiagnosticApi';
import { selectEvaluatorAttemptMember } from './pushEvaluatorAttemptLineage';
import { PushEvaluatorAttemptMembers } from './PushEvaluatorAttemptMembers';
import { PushEvaluatorAttemptInspector } from './PushEvaluatorAttemptInspector';
import { PushButton, PushPageState } from './PushQualityPlatformUi';
import { pushIdentityQuery } from './pushQualityQueryKeys';
import styles from './PushEvaluatorExecutionsPanel.module.css';

type Props = {
  context: DiagnosticContext; run: DiagnosticRun; itemId: string; attemptId: string; memberId: string;
  onSelectionChange: (attemptId: string | null, memberId: string | null, itemId?: string) => void;
  onOpenRow: (itemId: string) => void;
};

export function PushEvaluatorDiagnosticAttemptsPanel({ context, run, itemId, attemptId, memberId, onSelectionChange, onOpenRow }: Props) {
  const user = useUserStore(state => state.user);
  const readable = can(user, 'PUSH_QUALITY_PROFILE_READ');
  const authScope = [user?.id ?? '', user?.authorizationStamp ?? '', [...user?.permissions ?? []].sort().join(',')];
  const [opened, setOpened] = useState(false);
  const trigger = useRef<HTMLButtonElement>(null);
  const visible = opened || Boolean(attemptId || memberId);
  const query = useQuery({
    queryKey: ['push-evaluator-diagnostic-attempts', context.projectId, context.evaluatorCode, context.evaluatorVersionId,
      run.id, run.revision, authScope],
    queryFn: ({ signal }) => readDiagnosticAttempts(context, run.id, signal),
    enabled: readable && visible, ...pushIdentityQuery, retry: false,
  });
  if (!readable) return null;
  const data = query.data;
  const stale = data && (data.run.id !== run.id || data.run.projectId !== context.projectId
    || data.run.evaluatorCode !== context.evaluatorCode || data.run.evaluatorVersionId !== context.evaluatorVersionId || data.run.revision < run.revision);
  const row = data?.run.items.find(item => item.itemId === itemId);
  const selection = selectEvaluatorAttemptMember(data?.attempts ?? [], attemptId, memberId);
  const wrongRow = Boolean(itemId && data && (!row || selection.subject && selection.subject.rowId !== row.executionItemId));
  const select = (nextAttempt: string, nextMember: string) => {
    const selected = selectEvaluatorAttemptMember(data?.attempts ?? [], nextAttempt, nextMember);
    const item = data?.run.items.find(value => value.executionItemId === selected.subject?.rowId);
    if (item) onSelectionChange(nextAttempt, nextMember, item.itemId);
  };
  return <section className={styles.diagnosticAttempts} aria-label="Попытки пробного запуска">
    <div className={styles.actions}>
      <PushButton ref={trigger} appearance="subtle" aria-expanded={visible} onClick={() => {
        if (visible) { setOpened(false); onSelectionChange(null, null); trigger.current?.focus(); }
        else setOpened(true);
      }}>{visible ? 'Свернуть попытки модели' : 'Показать попытки модели'}</PushButton>
      {visible && <PushButton appearance="subtle" disabled={query.isFetching} onClick={() => void query.refetch()}>Обновить список попыток</PushButton>}
    </div>
    {visible && <>
      {query.isPending && <PushPageState kind="loading" title="Загружаем сохранённые попытки" />}
      {(query.isError || stale) && <PushPageState kind="error" title="Попытки пробного запуска недоступны"
        description={stale ? 'Получен более ранний или несовместимый снимок запуска. Обновите список попыток.' : diagnosticFailureText(query.error)}
        actionLabel="Повторить чтение попыток" onAction={() => void query.refetch()} />}
      {data && !query.isError && !stale && <>
        {attemptId && !memberId && <PushPageState kind="empty" title="Участник попытки не выбран"
          description="Для точного результата нужны попытка и её участник. Выберите строку в сохранённом списке ниже; итог строки автоматически не подставляется." />}
        {wrongRow && <PushPageState kind="error" title="Попытка не соответствует выбранной строке"
          description="Выберите участника из сохранённого списка. Результат другой строки автоматически не открывается." />}
        {row && <div className={styles.rowAttempts}>
          <p className={styles.note}>Попытки для строки {row.frozenOrdinal} исходного набора:</p>
          {data.attempts.flatMap((attempt, index) => attempt.subjects.filter(subject => subject.rowId === row.executionItemId).map(subject =>
            <PushButton key={`${attempt.attemptId}:${subject.itemRef}`} appearance="subtle" data-button-height="auto"
              onClick={() => select(attempt.attemptId, subject.itemRef)}>Открыть попытку {index + 1} для строки {row.frozenOrdinal}</PushButton>))}
          {!data.attempts.some(attempt => attempt.subjects.some(subject => subject.rowId === row.executionItemId))
            && <p className={styles.note}>Точная связь этой строки с попытками не сохранена. Итог строки не подставляется вместо неё.</p>}
        </div>}
        {!data.attempts.length && !attemptId && !memberId && <p className={styles.note}>Сохранённых попыток пока нет. Модель могла не потребоваться или вызов ещё не зарегистрирован. Это не оценка качества строки.</p>}
        <PushEvaluatorAttemptMembers attempts={data.attempts} attemptId={attemptId} memberId={wrongRow ? '' : memberId}
          evaluatorVersionId={context.evaluatorVersionId} availableRowIds={data.run.items.map(item => item.executionItemId)}
          rowNumberForSubject={subject => data.run.items.find(item => item.executionItemId === subject.rowId)!.frozenOrdinal}
          onSelect={select} onOpenRow={rowId => {
            const item = data.run.items.find(value => value.executionItemId === rowId);
            if (item) onOpenRow(item.itemId);
          }} renderResult={(attempt, subject) => <PushEvaluatorAttemptInspector source="EVALUATOR_TEST" enabled={readable}
            taskType={attempt.taskType} subjectCount={attempt.subjects.length}
            key={`${attempt.attemptId}:${subject.itemRef}`} authScope={authScope}
            context={{ ...context, runId: run.id, attemptId: attempt.attemptId, stageResultId: attempt.stageResultId, subject }} />} />
      </>}
    </>}
  </section>;
}
