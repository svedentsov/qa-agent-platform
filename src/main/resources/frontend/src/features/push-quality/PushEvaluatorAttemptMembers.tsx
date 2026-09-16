/* Existing history extension and shared diagnostic-history surface.
 * Exact pre-call subjects and stage-result identities, not inferred sources of the current row verdict.
 * Inherit the Operate world, disclosures and shared controls; explicit member selection is the signature interaction.
 */
import React, { useEffect, useRef } from 'react';
import type { PushEvaluatorExecutionAttemptLineageV1 as Attempt } from './pushQualityAuditApiContract.generated';
import { selectEvaluatorAttemptMember } from './pushEvaluatorAttemptLineage';
import { PushButton, PushFeedbackBanner } from './PushQualityPlatformUi';
import { pushMachineValueLabel } from './pushQualityLabels';
import styles from './PushEvaluatorExecutionsPanel.module.css';

export const attemptResultMessage = (attempt: Attempt): string => attempt.rowResultLineageStatus === 'RESULTS_RECORDED'
  ? 'Результат попытки сохранён.' : attempt.unavailableReason === 'RESULT_PENDING'
    ? 'Результат ещё ожидается.' : attempt.unavailableReason === 'RESULT_NOT_PRODUCED'
      ? 'Попытка завершена без сохранённого результата.' : 'Связь с отдельными строками не сохранена.';

export const PushEvaluatorAttemptMembers: React.FC<{
  attempts: Attempt[]; attemptId: string; memberId: string; evaluatorVersionId: string;
  availableRowIds: string[]; onSelect: (attemptId: string, memberId: string) => void;
  onOpenRow: (rowId: string) => void;
  rowNumberForSubject?: (subject: Attempt['subjects'][number]) => number;
  renderResult?: (attempt: Attempt, subject: Attempt['subjects'][number]) => React.ReactNode;
}> = ({ attempts, attemptId, memberId, evaluatorVersionId, availableRowIds, onSelect, onOpenRow, renderResult,
  rowNumberForSubject = subject => subject.rowNumber }) => {
  const heading = useRef<HTMLHeadingElement>(null);
  const selection = selectEvaluatorAttemptMember(attempts, attemptId, memberId);
  useEffect(() => { if (attemptId && memberId) heading.current?.focus(); }, [attemptId, memberId]);
  if (!attempts.length && !memberId) return null;
  return <section aria-label="Связи строк и попыток" className={styles.lineage}>
    <h3 ref={heading} tabIndex={-1}>Строки и результаты попыток</h3>
    <p className={styles.note}>Состав фиксируется до вызова модели. Результат попытки и итоговая оценка строки — разные записи: после повторов итог может измениться.</p>
    {selection.invalid && <PushFeedbackBanner intent="warning" title="Участник вызова не найден">Ссылка не соответствует сохранённому составу этой попытки. Выберите строку ниже.</PushFeedbackBanner>}
    {selection.subject && selection.attempt && <div className={styles.selectedMember}>
      <h4>Выбрана строка {rowNumberForSubject(selection.subject)} · {selection.subject.evaluatorCode}</h4>
      {!renderResult && <p>{attemptResultMessage(selection.attempt)}</p>}
      <p>Источник: {selection.subject.sourceState === 'AVAILABLE' ? 'доступен' : selection.subject.sourceState === 'EXPIRED' ? 'срок хранения истёк' : 'удалён'}.</p>
      {selection.subject.evaluatorVersionId === evaluatorVersionId && availableRowIds.includes(selection.subject.rowId)
        && <PushButton appearance="subtle" onClick={() => onOpenRow(selection.subject!.rowId)}>К итогу строки {rowNumberForSubject(selection.subject)}</PushButton>}
      {renderResult?.(selection.attempt, selection.subject)}
      <details className={styles.memberIdentifiers}>
        <summary>Идентификаторы связи</summary>
      <dl className={styles.facts}>
        <div><dt>Попытка</dt><dd><code>{selection.attempt.attemptId}</code></dd></div>
        <div><dt>Участник вызова</dt><dd><code>{selection.subject.itemRef}</code></dd></div>
        <div><dt>Версия проверки</dt><dd><code>{selection.subject.evaluatorVersionId}</code></dd></div>
        <div><dt>Ревизия оценки строки</dt><dd><code>{selection.subject.rowEvaluationId}</code></dd></div>
        {selection.attempt.stageResultId && <div><dt>Запись результата попытки</dt><dd><code>{selection.attempt.stageResultId}</code></dd></div>}
      </dl>
      </details>
      {(selection.subject.evaluatorVersionId !== evaluatorVersionId || !availableRowIds.includes(selection.subject.rowId))
        && <p className={styles.note}>Итог этой версии и строки не входит в открытый срез. Сохранённая связь показана выше.</p>}
    </div>}
    {attempts.map((attempt, index) => <details key={attempt.attemptId} className={styles.members} open={attempt.attemptId === attemptId}>
      <summary>Попытка {index + 1} · {pushMachineValueLabel(attempt.status)} · {attempt.members.length > 1 ? 'общий вызов' : 'одна проверка'}</summary>
      <p className={styles.note}>{attemptResultMessage(attempt)}</p>
      <code>{attempt.attemptId}</code>
      {attempt.subjects.length > 0 ? <ul className={styles.lineageSubjects}>{attempt.subjects.map(subject => <li key={subject.itemRef}>
        <PushButton appearance="subtle" data-button-height="auto" aria-pressed={attempt.attemptId === attemptId && subject.itemRef === memberId}
          onClick={() => onSelect(attempt.attemptId, subject.itemRef)}>Строка {rowNumberForSubject(subject)} · {subject.evaluatorCode}</PushButton>
      </li>)}</ul> : <ul className={styles.evidence}>{attempt.members.map(member => <li key={member.evaluatorVersionId}>Версия <code>{member.evaluatorVersionId}</code></li>)}</ul>}
    </details>)}
  </section>;
};
