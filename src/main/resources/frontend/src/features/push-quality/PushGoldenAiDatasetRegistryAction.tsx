import { useMutation } from '@tanstack/react-query';
import { LockKeyhole } from 'lucide-react';
import React, { useState } from 'react';
import { configureAiOperatedPushGoldenDataset } from './pushGoldenProgramApi';
import type { PushQualityGoldenDatasetV1 } from './pushEvaluatorQualityApiContract.generated';
import {
  PushButton,
  PushField,
  PushInput,
  PushStatusBadge,
  PushTextarea,
} from './PushQualityPlatformUi';
import { useIdempotentOperation } from './useIdempotentOperation';
import styles from './PushGoldenWorkflowActions.module.css';

type AiWorkflowRole =
  | 'CURATOR'
  | 'REVIEWER_A'
  | 'REVIEWER_B'
  | 'ADJUDICATOR'
  | 'QA_LEAD';

const SHA256_PATTERN = /^[0-9a-f]{64}$/;
const AI_WORKFLOW_ROLES: readonly AiWorkflowRole[] = [
  'CURATOR',
  'REVIEWER_A',
  'REVIEWER_B',
  'ADJUDICATOR',
  'QA_LEAD',
];

const AI_WORKFLOW_ROLE_LABELS: Record<AiWorkflowRole, string> = {
  CURATOR: 'AI-куратор',
  REVIEWER_A: 'AI-разметчик A',
  REVIEWER_B: 'AI-разметчик B',
  ADJUDICATOR: 'AI-арбитр',
  QA_LEAD: 'AI QA-лид',
};

const commandErrorText = (error: unknown): string => error instanceof Error
  ? error.message
  : 'Команда не выполнена. Обновите состояние и повторите действие.';

type RoleConfiguration = Record<
  AiWorkflowRole,
  { agentProfileHash: string; instructionText: string }
>;

const emptyRoleConfiguration = (): RoleConfiguration => Object.fromEntries(
  AI_WORKFLOW_ROLES.map(role => [
    role,
    { agentProfileHash: '', instructionText: '' },
  ]),
) as RoleConfiguration;

export const PushGoldenAiDatasetRegistryAction = ({
  projectId,
  dataset,
  canCurate,
  onCommitted,
}: {
  projectId: string;
  dataset: PushQualityGoldenDatasetV1;
  canCurate: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [provider, setProvider] = useState('');
  const [model, setModel] = useState('');
  const [rationale, setRationale] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const [roles, setRoles] = useState<RoleConfiguration>(emptyRoleConfiguration);
  const operation = useIdempotentOperation(
    'golden-dataset-ai-authority-configure',
    [projectId, dataset.id],
  );
  const principals = AI_WORKFLOW_ROLES.map(role => ({
    role,
    provider: provider.trim(),
    model: model.trim(),
    agentProfileHash: roles[role].agentProfileHash.trim(),
    instructionText: roles[role].instructionText,
  }));
  const ready = dataset.status === 'DRAFT'
    && canCurate
    && provider.trim().length > 0
    && model.trim().length > 0
    && rationale.trim().length >= 10
    && principals.every(value => SHA256_PATTERN.test(value.agentProfileHash)
      && value.instructionText.trim().length > 0
      && value.instructionText.length <= 32768
      && !value.instructionText.includes('\0'))
    && new Set(principals.map(value => value.agentProfileHash)).size
      === AI_WORKFLOW_ROLES.length
    && confirmed;
  const configure = useMutation({
    mutationFn: async () => {
      const command = {
        machineReviewConfirmed: true,
        rationale: rationale.trim(),
        principals,
      };
      const attempt = await operation.prepare(command, {
        goldenDatasetId: dataset.id,
        aggregateRevision: dataset.aggregateRevision,
      });
      return configureAiOperatedPushGoldenDataset(
        projectId,
        dataset.id,
        dataset.aggregateRevision,
        command,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async () => {
      operation.complete();
      setConfirmed(false);
      await onCommitted();
    },
  });

  const updateRole = (
    role: AiWorkflowRole,
    key: 'agentProfileHash' | 'instructionText',
    value: string,
  ) => setRoles(current => ({
    ...current,
    [role]: { ...current[role], [key]: key === 'agentProfileHash' ? value.toLowerCase() : value },
  }));

  return (
    <div className={styles.action} aria-labelledby="golden-ai-roster-heading">
      <div className={styles.actionHeading}>
        <div>
          <h3 id="golden-ai-roster-heading">
            AI-роли для {dataset.evaluatorCode}
          </h3>
          <p>
            Укажите хэши профилей и полные инструкции пяти независимых ролей.
            Инструкции сохраняются в БД; их хэши вычисляет сервер. После
            фиксации датасет будет помечен как машинно размеченный и потребует
            отдельного независимого контрольного набора.
          </p>
        </div>
        <PushStatusBadge tone={canCurate ? 'warning' : 'neutral'}>
          {canCurate ? 'AI_OPERATED' : 'Нет права куратора'}
        </PushStatusBadge>
      </div>
      <div className={styles.roleGrid}>
        <PushField label="Провайдер AI runtime" required>
          <PushInput
            value={provider}
            maxLength={120}
            disabled={!canCurate || configure.isPending}
            onChange={(_, input) => setProvider(input.value)}
          />
        </PushField>
        <PushField label="Модель" required>
          <PushInput
            value={model}
            maxLength={160}
            disabled={!canCurate || configure.isPending}
            onChange={(_, input) => setModel(input.value)}
          />
        </PushField>
      </div>
      <div className={styles.roleGrid}>
        {AI_WORKFLOW_ROLES.map(role => (
          <div className={styles.roleCard} key={role}>
            <strong>{AI_WORKFLOW_ROLE_LABELS[role]}</strong>
            <PushField
              label="SHA-256 профиля агента"
              required
              validationState={roles[role].agentProfileHash.length > 0
                && !SHA256_PATTERN.test(roles[role].agentProfileHash)
                ? 'error' : 'none'}
            >
              <PushInput
                value={roles[role].agentProfileHash}
                maxLength={64}
                disabled={!canCurate || configure.isPending}
                onChange={(_, input) => updateRole(
                  role, 'agentProfileHash', input.value,
                )}
              />
            </PushField>
            <PushField
              label="Инструкция роли"
              required
              hint="Полный текст, до 32 768 символов. Регистр и пробелы сохраняются."
              validationState={roles[role].instructionText.length > 0
                && (roles[role].instructionText.trim().length === 0 || roles[role].instructionText.includes('\0'))
                ? 'error' : 'none'}
            >
              <PushTextarea
                value={roles[role].instructionText}
                rows={4}
                maxLength={32768}
                disabled={!canCurate || configure.isPending}
                onChange={(_, input) => updateRole(
                  role, 'instructionText', input.value,
                )}
              />
            </PushField>
          </div>
        ))}
      </div>
      <PushField
        label="Основание машинной разметки"
        required
        hint="Не менее 10 символов; сохраняется в immutable authority manifest."
      >
        <PushTextarea
          rows={3}
          maxLength={500}
          value={rationale}
          disabled={!canCurate || configure.isPending}
          onChange={(_, input) => setRationale(input.value)}
        />
      </PushField>
      <label className={styles.confirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canCurate || configure.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю машинную разметку без человеческого review и обязательный
          независимый AI-контроль перед публикацией.
        </span>
      </label>
      <PushButton
        appearance="primary"
        icon={<LockKeyhole />}
        disabled={!ready || configure.isPending}
        onClick={() => configure.mutate()}
      >
        {configure.isPending ? 'Фиксируем AI-роли…' : 'Зафиксировать AI-роли'}
      </PushButton>
      {configure.error && (
        <p className={styles.error} role="alert">
          {commandErrorText(configure.error)}
        </p>
      )}
    </div>
  );
};
