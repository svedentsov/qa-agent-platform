import React from 'react';
import {
  PushButton,
  PushField,
  PushInput,
  PushSpinner,
  PushTextarea,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import { PushPersonalizationWorkflowStep } from './PushPersonalizationWorkflowStep';
import styles from './PushPersonalizationLabWorkspace.module.css';

type StepStatus = {
  label: string;
  tone: PushStatusTone;
};

type ContextStepProps = {
  contextJson: string;
  contextJsonError: string | null;
  isPending: boolean;
  onContextJsonChange: (value: string) => void;
  onPublish: () => void;
  onSubjectHashChange: (value: string) => void;
  projectId: string;
  status: StepStatus;
  subjectHash: string;
  subjectHashError: string | null;
  subjectHashIsValid: boolean;
};

type ActionStepProps = {
  actionCount: number;
  actionJson: string;
  actionJsonError: string | null;
  actionRef: string;
  isPending: boolean;
  onActionJsonChange: (value: string) => void;
  onActionRefChange: (value: string) => void;
  onCreateExperimentTemplate: () => void;
  onRegister: () => void;
  onRowEvaluationIdChange: (value: string) => void;
  projectId: string;
  rowEvaluationId: string;
  rowEvaluationIdError: string | null;
  rowEvaluationIdIsValid: boolean;
  status: StepStatus;
};

type ExperimentStepProps = {
  experimentJson: string;
  experimentJsonError: string | null;
  experimentJsonWarning: string | null;
  isPending: boolean;
  onExperimentJsonChange: (value: string) => void;
  onPublish: () => void;
  projectId: string;
  status: StepStatus;
};

type Props = {
  action: ActionStepProps;
  context: ContextStepProps;
  experiment: ExperimentStepProps;
};

const PushPersonalizationContextStep: React.FC<ContextStepProps> = ({
  contextJson,
  contextJsonError,
  isPending,
  onContextJsonChange,
  onPublish,
  onSubjectHashChange,
  projectId,
  status,
  subjectHash,
  subjectHashError,
  subjectHashIsValid,
}) => (
  <PushPersonalizationWorkflowStep
    id="personalization-step-context"
    number={1}
    title="Защищённый контекст пользователя"
    description={(
      <>
        Передавайте только проектный SHA-256/HMAC и ограниченные
        признаки. Сырой идентификатор пользователя не принимается.
      </>
    )}
    status={status.label}
    statusTone={status.tone}
  >
    <div className={styles.formGrid}>
      <PushField
        className={styles.fullWidth}
        label="Хеш ключа получателя (64 шестнадцатеричных символа)"
        hint="Используйте проектный SHA-256 или HMAC; не вставляйте сырой ID пользователя."
        validationState={subjectHashError ? 'error' : 'none'}
        validationMessage={subjectHashError}
      >
        <PushInput
          value={subjectHash}
          maxLength={64}
          autoComplete="off"
          spellCheck={false}
          placeholder="64 символа: 0–9 и a–f"
          aria-invalid={Boolean(subjectHashError)}
          onChange={(_, data) => onSubjectHashChange(data.value)}
        />
      </PushField>
      <PushField
        className={styles.fullWidth}
        label="Контекст пользователя (JSON)"
        hint="Схема push-user-context-v1. Снимок хранится 30 дней."
        validationState={contextJsonError ? 'error' : 'none'}
        validationMessage={contextJsonError}
      >
        <PushTextarea
          className={styles.jsonEditor}
          rows={12}
          resize="vertical"
          spellCheck={false}
          value={contextJson}
          aria-invalid={Boolean(contextJsonError)}
          onChange={(_, data) => onContextJsonChange(data.value)}
        />
      </PushField>
    </div>
    <footer className={styles.stepFooter}>
      <p className={styles.actionHint} id="publish-context-hint">
        {!projectId
          ? 'Сначала выберите проект.'
          : !subjectHashIsValid
            ? 'Введите корректный 64-символьный хеш.'
            : contextJsonError
              ? 'Исправьте JSON перед публикацией.'
              : 'После публикации снимок появится в выборе на этапе 4.'}
      </p>
      <div className={styles.actions}>
        <PushButton
          appearance="primary"
          aria-describedby="publish-context-hint"
          disabled={
            !projectId
            || !subjectHashIsValid
            || Boolean(contextJsonError)
            || isPending
          }
          onClick={onPublish}
        >
          {isPending && (
            <PushSpinner size="tiny" aria-label="Публикация снимка" />
          )}
          {isPending
            ? 'Публикуем снимок…'
            : 'Опубликовать снимок контекста'}
        </PushButton>
      </div>
    </footer>
  </PushPersonalizationWorkflowStep>
);

const PushPersonalizationActionStep: React.FC<ActionStepProps> = ({
  actionCount,
  actionJson,
  actionJsonError,
  actionRef,
  isPending,
  onActionJsonChange,
  onActionRefChange,
  onCreateExperimentTemplate,
  onRegister,
  onRowEvaluationIdChange,
  projectId,
  rowEvaluationId,
  rowEvaluationIdError,
  rowEvaluationIdIsValid,
  status,
}) => (
  <PushPersonalizationWorkflowStep
    id="personalization-step-action"
    number={2}
    title="Действие из проверенной версии push"
    description={(
      <>
        Сервер принимает только доступную завершённую оценку строки с
        вердиктом «Пройдено» и фиксирует хеш содержимого.
      </>
    )}
    status={status.label}
    statusTone={status.tone}
  >
    <div className={styles.formGrid}>
      <PushField
        label="Идентификатор действия (actionRef)"
        hint="Стабильный машинный код действия, например grocery.weekly-offer."
      >
        <PushInput
          value={actionRef}
          autoComplete="off"
          spellCheck={false}
          placeholder="campaign.action"
          onChange={(_, data) => onActionRefChange(data.value)}
        />
      </PushField>
      <PushField
        label="UUID оценки строки"
        hint="ID завершённой проверки с вердиктом «Пройдено»."
        validationState={rowEvaluationIdError ? 'error' : 'none'}
        validationMessage={rowEvaluationIdError}
      >
        <PushInput
          value={rowEvaluationId}
          autoComplete="off"
          spellCheck={false}
          placeholder="00000000-0000-0000-0000-000000000000"
          aria-invalid={Boolean(rowEvaluationIdError)}
          onChange={(_, data) => onRowEvaluationIdChange(data.value)}
        />
      </PushField>
      <PushField
        className={styles.fullWidth}
        label="Метаданные действия (JSON)"
        hint="Схема push-personalization-action-v1."
        validationState={actionJsonError ? 'error' : 'none'}
        validationMessage={actionJsonError}
      >
        <PushTextarea
          className={styles.jsonEditor}
          rows={10}
          resize="vertical"
          spellCheck={false}
          value={actionJson}
          aria-invalid={Boolean(actionJsonError)}
          onChange={(_, data) => onActionJsonChange(data.value)}
        />
      </PushField>
    </div>
    <footer className={styles.stepFooter}>
      <p className={styles.actionHint} id="register-action-hint">
        {!projectId
          ? 'Сначала выберите проект.'
          : !actionRef.trim()
            ? 'Укажите стабильный идентификатор действия.'
            : !rowEvaluationIdIsValid
              ? 'Укажите корректный UUID оценки строки.'
              : actionJsonError
                ? 'Исправьте JSON перед регистрацией.'
                : 'После регистрации UUID действия будет подставлен в A/B-шаблон.'}
      </p>
      <div className={styles.actions}>
        <PushButton
          appearance="primary"
          aria-describedby="register-action-hint"
          disabled={
            !projectId
            || !actionRef.trim()
            || !rowEvaluationIdIsValid
            || Boolean(actionJsonError)
            || isPending
          }
          onClick={onRegister}
        >
          {isPending && (
            <PushSpinner size="tiny" aria-label="Регистрация действия" />
          )}
          {isPending
            ? 'Регистрируем действие…'
            : 'Зарегистрировать неизменяемое действие'}
        </PushButton>
        <PushButton
          appearance="secondary"
          disabled={!actionCount}
          title={!actionCount
            ? 'Сначала зарегистрируйте хотя бы одно действие'
            : undefined}
          onClick={onCreateExperimentTemplate}
        >
          Создать шаблон A/B-теста с контрольной группой
        </PushButton>
      </div>
    </footer>
  </PushPersonalizationWorkflowStep>
);

const PushPersonalizationExperimentStep: React.FC<ExperimentStepProps> = ({
  experimentJson,
  experimentJsonError,
  experimentJsonWarning,
  isPending,
  onExperimentJsonChange,
  onPublish,
  projectId,
  status,
}) => (
  <PushPersonalizationWorkflowStep
    id="personalization-step-experiment"
    number={3}
    title="Неизменяемый A/B-эксперимент"
    description={(
      <>
        Распределение должно составлять ровно 10 000 базисных пунктов
        и содержать один контрольный вариант <code>NO_SEND</code>.
      </>
    )}
    status={status.label}
    statusTone={status.tone}
  >
    <PushField
      label="Эксперимент (JSON)"
      hint="Для отправляемых вариантов используйте UUID зарегистрированных действий."
      validationState={experimentJsonError
        ? 'error'
        : experimentJsonWarning ? 'warning' : 'none'}
      validationMessage={experimentJsonError ?? experimentJsonWarning}
    >
      <PushTextarea
        className={`${styles.jsonEditor} ${styles.experimentEditor}`}
        rows={18}
        resize="vertical"
        spellCheck={false}
        value={experimentJson}
        aria-invalid={Boolean(experimentJsonError)}
        onChange={(_, data) => onExperimentJsonChange(data.value)}
      />
    </PushField>
    <footer className={styles.stepFooter}>
      <p className={styles.actionHint} id="publish-experiment-hint">
        {!projectId
          ? 'Сначала выберите проект.'
          : experimentJsonError
            ? 'Исправьте JSON перед публикацией.'
            : experimentJsonWarning
              ? 'Проверьте предупреждение: сервер выполнит окончательную валидацию.'
              : 'Публикация создаёт новую неизменяемую версию эксперимента.'}
      </p>
      <div className={styles.actions}>
        <PushButton
          appearance="primary"
          aria-describedby="publish-experiment-hint"
          disabled={
            !projectId
            || Boolean(experimentJsonError)
            || isPending
          }
          onClick={onPublish}
        >
          {isPending && (
            <PushSpinner size="tiny" aria-label="Публикация эксперимента" />
          )}
          {isPending
            ? 'Публикуем эксперимент…'
            : 'Опубликовать эксперимент'}
        </PushButton>
      </div>
    </footer>
  </PushPersonalizationWorkflowStep>
);

export const PushPersonalizationDraftSteps: React.FC<Props> = ({
  action,
  context,
  experiment,
}) => (
  <>
    <PushPersonalizationContextStep {...context} />
    <PushPersonalizationActionStep {...action} />
    <PushPersonalizationExperimentStep {...experiment} />
  </>
);
