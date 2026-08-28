import React from 'react';
import type { ColumnDef } from '../../components/table';
import {
  PushButton,
  PushField,
  PushSelect,
  PushSpinner,
  PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushDataTable } from './PushDataTable';
import { PushPersonalizationWorkflowStep } from './PushPersonalizationWorkflowStep';
import { pushBooleanLabel, pushMachineValueLabel } from './pushQualityLabels';
import type {
  PushDecisionAction,
  PushPersonalizationDecision,
  PushPersonalizationExperimentSummary,
  PushUserContextSummary,
} from './types';
import styles from './PushPersonalizationLabWorkspace.module.css';

const shortHash = (value: string): string => `${value.slice(0, 12)}…`;

const formatPercent = (value: number): string => `${(
  value * 100
).toLocaleString('ru-RU', { maximumFractionDigits: 2 })}%`;

const DECISION_ACTION_COLUMNS: ColumnDef<PushDecisionAction>[] = [
  {
    key: 'armCode',
    label: 'Вариант',
    width: 'minmax(140px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 0,
  },
  {
    key: 'actionRef',
    label: 'Действие',
    width: 'minmax(240px, 1.3fr)',
    sortable: true,
    visible: true,
    order: 1,
    render: item => (
      <span className={styles.tableCellLine} title={item.actionRef}>
        {item.actionRef}
      </span>
    ),
  },
  {
    key: 'eligible',
    label: 'Допустимо',
    width: 'minmax(130px, 0.7fr)',
    sortable: true,
    visible: true,
    order: 2,
    render: item => pushBooleanLabel(item.eligible),
  },
  {
    key: 'relevanceStatus',
    label: 'Статус релевантности',
    width: '184px',
    sortable: false,
    visible: true,
    order: 3,
    render: item => pushMachineValueLabel(item.relevance.status),
  },
  {
    key: 'relevanceScore',
    label: 'Оценка релевантности',
    width: '176px',
    sortable: false,
    visible: true,
    order: 4,
    align: 'right',
    render: item => item.relevance.score.toLocaleString('ru-RU'),
  },
  {
    key: 'selectionPropensity',
    label: 'Вероятность выбора',
    width: 'minmax(180px, 0.9fr)',
    sortable: true,
    visible: true,
    order: 5,
    align: 'right',
    render: item => formatPercent(item.selectionPropensity),
  },
];

type Props = {
  contextId: string;
  contexts: PushUserContextSummary[];
  contextsHaveError: boolean;
  contextsAreLoading: boolean;
  decision: PushPersonalizationDecision | null;
  decideIsPending: boolean;
  experimentId: string;
  experiments: PushPersonalizationExperimentSummary[];
  experimentsHaveError: boolean;
  experimentsAreLoading: boolean;
  onContextChange: (contextId: string) => void;
  onDecide: () => void;
  onExperimentChange: (experimentId: string) => void;
  onOutcome: () => void;
  onSend: () => void;
  outcomeIsPending: boolean;
  outcomeRecorded: boolean;
  projectId: string;
  sendEventId: string | null;
  sendIsPending: boolean;
  status: string;
  statusTone: PushStatusTone;
};

export const PushPersonalizationDecisionStep: React.FC<Props> = ({
  contextId,
  contexts,
  contextsAreLoading,
  contextsHaveError,
  decision,
  decideIsPending,
  experimentId,
  experiments,
  experimentsAreLoading,
  experimentsHaveError,
  onContextChange,
  onDecide,
  onExperimentChange,
  onOutcome,
  onSend,
  outcomeIsPending,
  outcomeRecorded,
  projectId,
  sendEventId,
  sendIsPending,
  status,
  statusTone,
}) => {
  const contextCount = contexts.length;
  const experimentCount = experiments.length;

  return (
    <PushPersonalizationWorkflowStep
      id="personalization-step-decision"
      number={4}
      title="Решение, отправка и фактический результат"
      description={(
        <>
          Решение фиксирует допустимость, релевантность и вероятность
          каждого варианта. Семантический агент здесь ничего не выбирает.
        </>
      )}
      status={status}
      statusTone={statusTone}
    >
      <div className={styles.formGrid}>
        <PushField
          label="Снимок контекста"
          hint={contextCount > 0
            ? 'Будет использована выбранная неизменяемая версия.'
            : 'Сначала опубликуйте снимок на этапе 1.'}
        >
          <PushSelect
            value={contextId}
            disabled={
              !projectId
              || contextsAreLoading
              || contextsHaveError
              || contextCount === 0
            }
            onChange={(_, data) => onContextChange(data.value)}
          >
            <option value="">
              {contextsAreLoading
                ? 'Загрузка снимков…'
                : contextsHaveError
                  ? 'Снимки недоступны'
                  : contextCount === 0
                    ? 'Снимков пока нет'
                    : 'Выберите снимок'}
            </option>
            {contexts.map((item) => (
              <option key={item.id} value={item.id}>
                v{item.version} · {shortHash(item.subjectKeyHash)}
              </option>
            ))}
          </PushSelect>
        </PushField>
        <PushField
          label="Эксперимент"
          hint={experimentCount > 0
            ? 'Решение будет привязано к выбранной версии.'
            : 'Сначала опубликуйте эксперимент на этапе 3.'}
        >
          <PushSelect
            value={experimentId}
            disabled={
              !projectId
              || experimentsAreLoading
              || experimentsHaveError
              || experimentCount === 0
            }
            onChange={(_, data) => onExperimentChange(data.value)}
          >
            <option value="">
              {experimentsAreLoading
                ? 'Загрузка экспериментов…'
                : experimentsHaveError
                  ? 'Эксперименты недоступны'
                  : experimentCount === 0
                    ? 'Экспериментов пока нет'
                    : 'Выберите эксперимент'}
            </option>
            {experiments.map((item) => (
              <option key={item.id} value={item.id}>
                {item.experimentCode} · v{item.version}
              </option>
            ))}
          </PushSelect>
        </PushField>
      </div>

      {!decision && (!contextId || !experimentId) && (
        <div className={styles.emptyRequirement}>
          <strong>Для решения нужны два неизменяемых входа</strong>
          <span>
            Выберите снимок контекста и эксперимент. Кнопка запуска
            станет доступна автоматически.
          </span>
        </div>
      )}

      {decision && (
        <div className={styles.decisionSummary} aria-live="polite">
          <div className={styles.decisionSummaryHeader}>
            <div>
              <h3>Решение зарегистрировано</h3>
              <p>
                Выбрано: <strong>{decision.selectedActionRef}</strong>.
                Все варианты и их вероятности зафиксированы для
                последующего причинного анализа.
              </p>
            </div>
            <PushStatusBadge tone={decision.noSend ? 'warning' : 'success'}>
              {decision.noSend ? 'Без отправки' : 'Выбрано действие'}
            </PushStatusBadge>
          </div>
          <dl className={styles.decisionFacts}>
            <div>
              <dt>Код варианта</dt>
              <dd className={styles.codeValue}>
                {decision.selectedArmCode}
              </dd>
            </div>
            <div>
              <dt>Политика</dt>
              <dd>{pushMachineValueLabel(decision.policyKind)}</dd>
            </div>
            <div>
              <dt>Вероятность выбора</dt>
              <dd>{formatPercent(decision.selectionPropensity)}</dd>
            </div>
          </dl>
          <div className={styles.decisionTable}>
            <PushDataTable<PushDecisionAction>
              tableId="push-quality-personalization-decision-actions-v2"
              ariaLabel="Варианты решения персонализации"
              data={decision.actions}
              defaultColumns={DECISION_ACTION_COLUMNS}
              getItemId={item => item.armCode}
              pagination={false}
            />
          </div>
        </div>
      )}

      <footer className={styles.stepFooter}>
        <p className={styles.actionHint} id="decision-action-hint">
          {!contextId || !experimentId
            ? 'Выберите снимок контекста и эксперимент.'
            : !decision
              ? 'Сначала получите решение и зафиксируйте все вероятности.'
              : outcomeRecorded
                ? 'Основной результат уже записан.'
                : !decision.noSend && !sendEventId
                  ? 'Зафиксируйте передачу провайдеру, затем основной результат.'
                  : 'Теперь можно зафиксировать основной результат.'}
        </p>
        <div className={styles.actions}>
          <PushButton
            appearance="primary"
            aria-describedby="decision-action-hint"
            disabled={!contextId || !experimentId || decideIsPending}
            onClick={onDecide}
          >
            {decideIsPending && (
              <PushSpinner size="tiny" aria-label="Получение решения" />
            )}
            {decideIsPending ? 'Получаем решение…' : 'Получить решение'}
          </PushButton>
          {decision && !decision.noSend && (
            <PushButton
              appearance="secondary"
              disabled={sendIsPending || Boolean(sendEventId)}
              onClick={onSend}
            >
              {sendIsPending && (
                <PushSpinner size="tiny" aria-label="Запись отправки" />
              )}
              {sendIsPending
                ? 'Фиксируем передачу…'
                : 'Зафиксировать передачу провайдеру'}
            </PushButton>
          )}
          {decision && (
            <PushButton
              appearance="secondary"
              disabled={
                outcomeIsPending
                || outcomeRecorded
                || (!decision.noSend && !sendEventId)
              }
              onClick={onOutcome}
            >
              {outcomeIsPending && (
                <PushSpinner size="tiny" aria-label="Запись результата" />
              )}
              {outcomeIsPending
                ? 'Фиксируем результат…'
                : outcomeRecorded
                  ? 'Основной результат записан'
                  : 'Зафиксировать основной результат'}
            </PushButton>
          )}
        </div>
      </footer>
    </PushPersonalizationWorkflowStep>
  );
};
