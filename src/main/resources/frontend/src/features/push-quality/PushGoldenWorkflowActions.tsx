import { useMutation, useQuery } from '@tanstack/react-query';
import {
  BarChart3,
  LockKeyhole,
  Play,
  Scale,
  ShieldCheck,
  UserRoundCheck,
} from 'lucide-react';
import React, { useMemo, useState } from 'react';
import {
  freezePushGoldenDatasetRegistry,
  listPushGoldenEligibleParticipants,
} from './pushGoldenProgramApi';
import type {
  PushQualityGoldenEligibleParticipantV1,
  PushQualityGoldenDatasetV1,
  PushQualityGoldenPreflightV1,
} from './pushEvaluatorQualityApiContract.generated';
import type { PushOperationKind } from './pushOperationJournal';
import {
  PushButton,
  PushField,
  PushInput,
  PushSelect,
  PushStatusBadge,
  PushTextarea,
} from './PushQualityPlatformUi';
import { useIdempotentOperation } from './useIdempotentOperation';
import styles from './PushGoldenWorkflowActions.module.css';



type ParticipantRole = 'REVIEWER_A' | 'REVIEWER_B' | 'ADJUDICATOR' | 'QA_LEAD';

const ROLES: Array<{
  code: ParticipantRole;
  label: string;
  permission: keyof Pick<
    PushQualityGoldenEligibleParticipantV1,
    'canAnnotate' | 'canAdjudicate' | 'canApprove'
  >;
}> = [
  { code: 'REVIEWER_A', label: 'Разметчик A', permission: 'canAnnotate' },
  { code: 'REVIEWER_B', label: 'Разметчик B', permission: 'canAnnotate' },
  { code: 'ADJUDICATOR', label: 'Арбитр', permission: 'canAdjudicate' },
  { code: 'QA_LEAD', label: 'QA-лид', permission: 'canApprove' },
];


const errorText = (error: unknown): string => error instanceof Error
  ? error.message
  : 'Команда не выполнена. Обновите состояние и повторите действие.';


export const PushGoldenDatasetRegistryAction = ({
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
  const [selected, setSelected] = useState<Record<ParticipantRole, string>>({
    REVIEWER_A: '',
    REVIEWER_B: '',
    ADJUDICATOR: '',
    QA_LEAD: '',
  });
  const [reasons, setReasons] = useState<Record<ParticipantRole, string>>({
    REVIEWER_A: '',
    REVIEWER_B: '',
    ADJUDICATOR: '',
    QA_LEAD: '',
  });
  const [confirmed, setConfirmed] = useState(false);
  const candidates = useQuery({
    queryKey: ['push-quality', 'golden-eligible-participants', projectId],
    queryFn: () => listPushGoldenEligibleParticipants(projectId),
    enabled: canCurate,
    staleTime: 15_000,
  });
  const operation = useIdempotentOperation(
    'golden-dataset-registry-freeze',
    [projectId, dataset.id],
  );
  const assignments = ROLES.map((role) => {
    const candidate = candidates.data?.find(
      value => value.membershipId === selected[role.code],
    );
    return candidate ? {
      membershipId: candidate.membershipId,
      userId: candidate.userId,
      role: role.code,
      assignmentReason: reasons[role.code].trim(),
    } : null;
  });
  const distinctUsers = new Set(
    assignments.flatMap(value => value ? [value.userId] : []),
  );
  const ready = dataset.status === 'DRAFT'
    && assignments.every(Boolean)
    && distinctUsers.size === 4
    && ROLES.every(role => reasons[role.code].trim().length >= 10)
    && confirmed;
  const freeze = useMutation({
    mutationFn: async () => {
      const participants = assignments.filter(
        (value): value is NonNullable<typeof value> => Boolean(value),
      );
      const command = { participants };
      const attempt = await operation.prepare(command, {
        aggregateRevision: dataset.aggregateRevision,
        goldenDatasetId: dataset.id,
        participants,
      });
      return freezePushGoldenDatasetRegistry(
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

  return (
    <div className={styles.action} aria-labelledby="golden-dataset-roster-heading">
      <div className={styles.actionHeading}>
        <div>
          <h3 id="golden-dataset-roster-heading">
            Роли для {dataset.evaluatorCode}
          </h3>
          <p>
            Эта команда и точка заморозки относятся только к dataset{' '}
            <code>{dataset.id}</code>. Куратором станет текущий пользователь.
          </p>
        </div>
        <PushStatusBadge tone={canCurate ? 'warning' : 'neutral'}>
          {canCurate ? 'Черновик' : 'Нет права куратора'}
        </PushStatusBadge>
      </div>
      {candidates.isLoading && <p role="status">Получаем подходящих участников…</p>}
      {candidates.error && (
        <p className={styles.error} role="alert">{errorText(candidates.error)}</p>
      )}
      <div className={styles.roleGrid}>
        {ROLES.map((role) => {
          const selectedElsewhere = new Set(
            ROLES.filter(value => value.code !== role.code)
              .map(value => selected[value.code])
              .filter(Boolean),
          );
          return (
            <div className={styles.roleCard} key={role.code}>
              <PushField label={role.label} required>
                <PushSelect
                  value={selected[role.code]}
                  disabled={!canCurate || freeze.isPending}
                  onChange={(_, option) => setSelected(value => ({
                    ...value,
                    [role.code]: option.value,
                  }))}
                >
                  <option value="">Выберите участника</option>
                  {(candidates.data ?? [])
                    .filter(candidate => candidate[role.permission])
                    .map(candidate => (
                      <option
                        key={candidate.membershipId}
                        value={candidate.membershipId}
                        disabled={selectedElsewhere.has(candidate.membershipId)}
                      >
                        {candidate.displayName} · @{candidate.username}
                      </option>
                    ))}
                </PushSelect>
              </PushField>
              <PushField
                label="Почему подходит"
                required
                hint="Не менее 10 символов; основание войдёт в immutable roster."
              >
                <PushInput
                  value={reasons[role.code]}
                  maxLength={500}
                  disabled={!canCurate || freeze.isPending}
                  onChange={(_, input) => setReasons(value => ({
                    ...value,
                    [role.code]: input.value,
                  }))}
                />
              </PushField>
            </div>
          );
        })}
      </div>
      <label className={styles.confirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canCurate || freeze.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю пять разных людей и отсутствие авторов anchor-версии среди
          куратора, разметчиков, арбитра и QA-лида.
        </span>
      </label>
      <PushButton
        appearance="primary"
        icon={<LockKeyhole />}
        disabled={!ready || freeze.isPending}
        onClick={() => freeze.mutate()}
      >
        {freeze.isPending ? 'Фиксируем…' : 'Зафиксировать роли этого dataset'}
      </PushButton>
      {freeze.error && (
        <p className={styles.error} role="alert">{errorText(freeze.error)}</p>
      )}
    </div>
  );
};
