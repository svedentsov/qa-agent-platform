/* Existing Operate history and the shared diagnostic-history surface.
 * Show the exact saved participant result before machine IDs; never borrow the final row verdict.
 */
import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { getPushEvaluatorAttemptResult } from './pushEvaluatorApi';
import { readDiagnosticAttemptResult } from './pushEvaluatorDiagnosticApi';
import type { AttemptResultContext } from './pushEvaluatorAttemptResult';
import { PushButton, PushPageState } from './PushQualityPlatformUi';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';
import { pushMachineValueLabel } from './pushQualityLabels';
import styles from './PushEvaluatorExecutionsPanel.module.css';

const outcomeLabels = { COMPLIANT: 'Соответствует', MINOR_DEVIATION: 'Незначительное отклонение',
  MAJOR_DEVIATION: 'Существенное отклонение', VIOLATION: 'Нарушение', REVIEW: 'Требуется проверка', ABSTAIN: 'Модель воздержалась от оценки' };
const fieldLabels = { title: 'Заголовок', description: 'Описание', insight_title: 'Заголовок инсайта', insight_description: 'Описание инсайта' };
const abstainLabels = { INSUFFICIENT_CONTEXT: 'Недостаточно контекста', AMBIGUOUS_INPUT: 'Неоднозначные исходные данные', OUT_OF_DOMAIN: 'Данные вне области проверки' };

export const PushEvaluatorAttemptResultInspector: React.FC<{ context: AttemptResultContext; authScope: string[]; enabled: boolean;
  source?: 'PROFILE' | 'EVALUATOR_TEST' }> = ({ context, authScope, enabled, source = 'PROFILE' }) => {
  const result = useQuery({
    queryKey: [...pushQualityKeys.evaluatorAttemptResult(context.projectId, context.evaluatorCode, context.evaluatorVersionId,
      context.runId, context.attemptId, context.subject.itemRef), source, context.stageResultId, authScope],
    queryFn: ({ signal }) => source === 'EVALUATOR_TEST' ? readDiagnosticAttemptResult(context, signal) : getPushEvaluatorAttemptResult(context),
    enabled, ...pushIdentityQuery, retry: false,
  });
  if (!enabled) return null;
  const data = result.data;
  return <section aria-label="Сохранённый результат участника" className={styles.attemptValue} aria-busy={result.isFetching}>
    <h4>Сохранённый результат попытки</h4>
    {result.isPending && <p role="status">Загружается результат выбранного участника…</p>}
    {result.isError ? <PushPageState kind="error" title="Не удалось прочитать результат попытки"
      description="Сервер не подтвердил результат или доступ к выбранному участнику. Повторное чтение не запускает модель."
      actionLabel="Повторить чтение результата" onAction={() => { void result.refetch(); }} /> : data && <>
      {data.values ? <>
        <dl className={styles.facts}>
          {data.values.outputSchemaVersion === 'configurable-evaluator-score-v2'
            ? <div><dt>Оценка модели (0–1)</dt><dd>{new Intl.NumberFormat('ru-RU', { maximumFractionDigits: 6 }).format(data.values.rawScore!)}</dd></div>
            : <div><dt>Ответ модели</dt><dd>{outcomeLabels[data.values.outcome!]}</dd></div>}
        </dl>
        {data.values.reason && <p className={styles.attemptReason}>{data.values.reason}</p>}
        {data.values.abstainReason && <p>{abstainLabels[data.values.abstainReason]}</p>}
        {data.values.evidence.length > 0 ? <details className={styles.memberIdentifiers}>
          <summary>Основания ответа · {data.values.evidence.length}</summary>
          <p className={styles.note}>Цитаты из сохранённого ответа модели.</p>
          <ul className={styles.evidence}>{data.values.evidence.map((evidence, index) => <li key={index}>
            <span>{fieldLabels[evidence.field]}{evidence.occurrence !== null ? ` · вхождение ${evidence.occurrence}`
              : ` · позиции ${evidence.startCodePoint}–${evidence.endCodePoint}`}</span>
            <blockquote className={styles.attemptReason}>{evidence.quote}</blockquote>
          </li>)}</ul>
        </details> : <p className={styles.note}>Цитаты в результате не сохранены.</p>}
        <details className={styles.memberIdentifiers}><summary>Схема и коды результата</summary>
          <p><code>{data.values.outputSchemaVersion}</code></p>
          {data.values.reasonCode && <p>{pushMachineValueLabel(data.values.reasonCode)}</p>}
          {data.values.rationaleCode && <p>{pushMachineValueLabel(data.values.rationaleCode)}</p>}
        </details>
        <p className={styles.note}>Ответ этой попытки не заменяет итог строки и не определяет применимость проверки.</p>
      </> : <p role="status">{data.resultStatus === 'PENDING' ? 'Попытка ещё не сохранила результат.'
        : data.resultStatus === 'NOT_PRODUCED' ? 'Попытка завершилась без результата участника.'
          : 'Для этой исторической попытки сохранена связь, но снимка значений нет. Текущий итог строки не подставляется.'}</p>}
      <PushButton appearance="subtle" disabled={result.isFetching} onClick={() => { void result.refetch(); }}>Обновить результат попытки</PushButton>
    </>}
  </section>;
};
