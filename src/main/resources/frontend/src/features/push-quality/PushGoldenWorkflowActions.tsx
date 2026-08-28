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
  approvePushGoldenRiskDecisions,
  assessPushGoldenReadiness,
  assignPushGoldenParticipants,
  attestPushGoldenCorpus,
  expandPushGoldenLabeling,
  freezePushGoldenCorpus,
  freezePushGoldenRegistry,
  listPushGoldenEligibleParticipants,
  startPushGoldenLabeling,
} from './pushGoldenProgramApi';
import type {
  PushQualityGoldenEligibleParticipantV1,
  PushQualityGoldenPreflightV1,
  PushQualityGoldenReleaseStatusV1,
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

type WorkflowCapabilities = {
  commandsEnabled: boolean;
  canCurateGolden: boolean;
  canDecide: boolean;
};

type Props = {
  projectId: string;
  preflight: PushQualityGoldenPreflightV1;
  data: PushQualityGoldenReleaseStatusV1;
  capabilities?: WorkflowCapabilities;
  onCommitted: () => void | Promise<unknown>;
};

type ParticipantRole = 'REVIEWER_A' | 'REVIEWER_B' | 'ADJUDICATOR' | 'QA_LEAD';
type RiskMode = 'BALANCED' | 'FN_SENSITIVE' | 'FP_SENSITIVE';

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

const RISK_LABELS: Record<RiskMode, string> = {
  BALANCED: 'Сбалансированный',
  FN_SENSITIVE: 'Критичны пропуски',
  FP_SENSITIVE: 'Критичны ложные срабатывания',
};

const errorText = (error: unknown): string => error instanceof Error
  ? error.message
  : 'Команда не выполнена. Обновите состояние и повторите действие.';

const ParticipantAssignmentAction = ({
  projectId,
  data,
  canCurate,
  onCommitted,
}: {
  projectId: string;
  data: PushQualityGoldenReleaseStatusV1;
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
    'golden-participants-assign',
    [projectId, data.programId],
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
  const ready = assignments.every(Boolean)
    && distinctUsers.size === 4
    && ROLES.every(role => reasons[role.code].trim().length >= 10)
    && confirmed;
  const assign = useMutation({
    mutationFn: async () => {
      const participants = assignments.filter(
        (value): value is NonNullable<typeof value> => Boolean(value),
      );
      const command = { participants };
      const attempt = await operation.prepare(command, {
        aggregateRevision: data.aggregateRevision,
        participants,
      });
      return assignPushGoldenParticipants(
        projectId,
        data.programId,
        data.aggregateRevision,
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
    <div className={styles.action} aria-labelledby="golden-roster-heading">
      <div className={styles.actionHeading}>
        <div>
          <h3 id="golden-roster-heading">1. Назначить независимую команду</h3>
          <p>
            Куратор — текущий пользователь. Выберите ещё четырёх разных людей;
            один человек не может совмещать две роли.
          </p>
        </div>
        <PushStatusBadge tone={canCurate ? 'warning' : 'neutral'}>
          {canCurate ? 'Нужно назначить' : 'Только куратор'}
        </PushStatusBadge>
      </div>
      {candidates.isLoading && <p role="status">Получаем подходящих участников…</p>}
      {candidates.error && <p className={styles.error} role="alert">{errorText(candidates.error)}</p>}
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
                  disabled={!canCurate || assign.isPending}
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
                hint="Не менее 10 символов; основание сохранится в истории."
              >
                <PushInput
                  value={reasons[role.code]}
                  maxLength={500}
                  disabled={!canCurate || assign.isPending}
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
          disabled={!canCurate || assign.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>
          Подтверждаю независимость людей и отсутствие авторов активных версий
          среди разметчиков, арбитра и QA-лида.
        </span>
      </label>
      <PushButton
        appearance="primary"
        icon={<UserRoundCheck />}
        disabled={!ready || assign.isPending}
        onClick={() => assign.mutate()}
      >
        {assign.isPending ? 'Назначаем…' : 'Зафиксировать четыре роли'}
      </PushButton>
      {assign.error && <p className={styles.error} role="alert">{errorText(assign.error)}</p>}
    </div>
  );
};

const RiskDecisionAction = ({
  projectId,
  preflight,
  data,
  canDecide,
  onCommitted,
}: {
  projectId: string;
  preflight: PushQualityGoldenPreflightV1;
  data: PushQualityGoldenReleaseStatusV1;
  canDecide: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const initialModes = useMemo(() => Object.fromEntries(
    preflight.evaluators.map(value => [
      value.evaluatorCode,
      value.systemRiskRecommendation as RiskMode,
    ]),
  ) as Record<string, RiskMode>, [preflight.evaluators]);
  const [modes, setModes] = useState(initialModes);
  const [rationale, setRationale] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const operation = useIdempotentOperation(
    'golden-risk-decisions',
    [projectId, data.programId],
  );
  const normalizedRationale = rationale.trim();
  const decisions = preflight.evaluators.map(evaluator => {
    const qaRiskMode = modes[evaluator.evaluatorCode]
      ?? evaluator.systemRiskRecommendation;
    return {
      evaluatorCode: evaluator.evaluatorCode,
      qaRiskMode,
      rationale: `${normalizedRationale} Система: ${evaluator.systemRiskRecommendation}; QA: ${qaRiskMode}.`,
    };
  });
  const approve = useMutation({
    mutationFn: async () => {
      const command = { decisions };
      const attempt = await operation.prepare(command, {
        aggregateRevision: data.aggregateRevision,
        decisions,
      });
      return approvePushGoldenRiskDecisions(
        projectId,
        data.programId,
        data.aggregateRevision,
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
  const modeCounts = decisions.reduce<Record<RiskMode, number>>((result, value) => {
    result[value.qaRiskMode] += 1;
    return result;
  }, { BALANCED: 0, FN_SENSITIVE: 0, FP_SENSITIVE: 0 });

  return (
    <div className={styles.action} aria-labelledby="golden-risk-heading">
      <div className={styles.actionHeading}>
        <div>
          <h3 id="golden-risk-heading">2. QA-лид утверждает риск каждой проверки</h3>
          <p>
            Система уже предложила режимы. Назначенный QA-лид может изменить
            любой из них и фиксирует окончательное человеческое решение.
          </p>
        </div>
        <PushStatusBadge tone={canDecide ? 'warning' : 'neutral'}>
          {canDecide ? '56 решений' : 'Только назначенный QA-лид'}
        </PushStatusBadge>
      </div>
      <div className={styles.riskSummary}>
        {(Object.keys(RISK_LABELS) as RiskMode[]).map(mode => (
          <div key={mode}>
            <strong>{modeCounts[mode]}</strong>
            <span>{RISK_LABELS[mode]}</span>
          </div>
        ))}
      </div>
      <details className={styles.riskDetails}>
        <summary>Проверить и при необходимости изменить все 56 решений</summary>
        <div className={styles.riskRows}>
          {preflight.evaluators.map(evaluator => (
            <div className={styles.riskRow} key={evaluator.evaluatorCode}>
              <div>
                <strong>{evaluator.label}</strong>
                <code>{evaluator.evaluatorCode}</code>
              </div>
              <span>Система: {RISK_LABELS[evaluator.systemRiskRecommendation as RiskMode]}</span>
              <PushSelect
                aria-label={`Решение по риску ${evaluator.evaluatorCode}`}
                value={modes[evaluator.evaluatorCode]}
                disabled={!canDecide || approve.isPending}
                onChange={(_, option) => setModes(value => ({
                  ...value,
                  [evaluator.evaluatorCode]: option.value as RiskMode,
                }))}
              >
                {(Object.keys(RISK_LABELS) as RiskMode[]).map(mode => (
                  <option key={mode} value={mode}>{RISK_LABELS[mode]}</option>
                ))}
              </PushSelect>
            </div>
          ))}
        </div>
      </details>
      <PushField
        label="Общее основание решения"
        required
        hint="Не менее 10 символов; для каждой проверки сохраняются рекомендация системы и решение QA-лида."
      >
        <PushTextarea
          rows={3}
          maxLength={1500}
          value={rationale}
          disabled={!canDecide || approve.isPending}
          onChange={(_, input) => setRationale(input.value)}
        />
      </PushField>
      <label className={styles.confirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canDecide || approve.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>Подтверждаю, что проверил решения по всем 56 LLM-проверкам.</span>
      </label>
      <PushButton
        appearance="primary"
        icon={<Scale />}
        disabled={!canDecide || normalizedRationale.length < 10
          || !confirmed || approve.isPending}
        onClick={() => approve.mutate()}
      >
        {approve.isPending ? 'Сохраняем решения…' : 'Утвердить 56 решений'}
      </PushButton>
      {approve.error && <p className={styles.error} role="alert">{errorText(approve.error)}</p>}
    </div>
  );
};

const SimpleCommandAction = ({
  projectId,
  data,
  kind,
  title,
  description,
  confirmation,
  buttonLabel,
  pendingLabel,
  allowed,
  icon,
  execute,
  onCommitted,
}: {
  projectId: string;
  data: PushQualityGoldenReleaseStatusV1;
  kind: PushOperationKind;
  title: string;
  description: string;
  confirmation: string;
  buttonLabel: string;
  pendingLabel: string;
  allowed: boolean;
  icon: React.ReactNode;
  execute: (idempotencyKey: string) => Promise<unknown>;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [confirmed, setConfirmed] = useState(false);
  const operation = useIdempotentOperation(kind, [projectId, data.programId]);
  const command = useMutation({
    mutationFn: async () => {
      const attempt = await operation.prepare({
        projectId,
        programId: data.programId,
        aggregateRevision: data.aggregateRevision,
      }, {
        status: data.status,
        aggregateRevision: data.aggregateRevision,
      });
      return execute(attempt.idempotencyKey);
    },
    onSuccess: async () => {
      operation.complete();
      setConfirmed(false);
      await onCommitted();
    },
  });
  return (
    <div className={styles.action}>
      <div className={styles.actionHeading}>
        <div><h3>{title}</h3><p>{description}</p></div>
        <PushStatusBadge tone={allowed ? 'warning' : 'neutral'}>
          {allowed ? 'Нужно подтверждение' : 'Нет нужного права'}
        </PushStatusBadge>
      </div>
      <label className={styles.confirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!allowed || command.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>{confirmation}</span>
      </label>
      <PushButton
        appearance="primary"
        icon={icon}
        disabled={!allowed || !confirmed || command.isPending}
        onClick={() => command.mutate()}
      >
        {command.isPending ? pendingLabel : buttonLabel}
      </PushButton>
      {command.error && <p className={styles.error} role="alert">{errorText(command.error)}</p>}
    </div>
  );
};

const CorpusAttestationAction = ({
  projectId,
  data,
  canCurate,
  onCommitted,
}: {
  projectId: string;
  data: PushQualityGoldenReleaseStatusV1;
  canCurate: boolean;
  onCommitted: () => void | Promise<unknown>;
}) => {
  const [targetStatus, setTargetStatus] = useState<'CLEAN' | 'CONTAMINATED'>('CLEAN');
  const [reasonCode, setReasonCode] = useState('');
  const [rationale, setRationale] = useState('');
  const [evidenceReference, setEvidenceReference] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const operation = useIdempotentOperation(
    'golden-corpus-attest',
    [projectId, data.programId],
  );
  const reasonValid = targetStatus === 'CLEAN'
    || /^[A-Z][A-Z0-9_]{2,159}$/.test(reasonCode.trim().toUpperCase());
  const ready = canCurate && rationale.trim().length >= 10
    && evidenceReference.trim().length >= 3 && reasonValid && confirmed;
  const attest = useMutation({
    mutationFn: async () => {
      const command = {
        targetStatus,
        reasonCode: targetStatus === 'CLEAN'
          ? null : reasonCode.trim().toUpperCase(),
        rationale: rationale.trim(),
        evidence: { reference: evidenceReference.trim() },
      } as const;
      const attempt = await operation.prepare(command, {
        aggregateRevision: data.aggregateRevision,
        sourceItemCount: data.sourceItemCount,
        pendingNearDuplicateCount: data.pendingNearDuplicateCount,
      });
      return attestPushGoldenCorpus(
        projectId,
        data.programId,
        data.aggregateRevision,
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
    <div className={styles.action} aria-labelledby="golden-attestation-heading">
      <div className={styles.actionHeading}>
        <div>
          <h3 id="golden-attestation-heading">5. Зафиксировать проверку независимости корпуса</h3>
          <p>
            Куратор отдельно подтверждает отсутствие утечки oracle и
            пересечений либо честно отмечает загрязнение корпуса.
          </p>
        </div>
        <PushStatusBadge tone="warning">Неизменяемая запись</PushStatusBadge>
      </div>
      <div className={styles.attestationGrid}>
        <PushField label="Результат" required>
          <PushSelect
            value={targetStatus}
            disabled={!canCurate || attest.isPending}
            onChange={(_, option) => setTargetStatus(
              option.value as 'CLEAN' | 'CONTAMINATED',
            )}
          >
            <option value="CLEAN">Чистый корпус</option>
            <option value="CONTAMINATED">Обнаружено загрязнение</option>
          </PushSelect>
        </PushField>
        <PushField
          label="Код причины"
          required={targetStatus === 'CONTAMINATED'}
          hint="Нужен только для загрязнённого корпуса, например ORACLE_LEAKAGE."
        >
          <PushInput
            value={reasonCode}
            disabled={targetStatus === 'CLEAN' || !canCurate || attest.isPending}
            onChange={(_, input) => setReasonCode(input.value.toUpperCase())}
          />
        </PushField>
        <PushField label="Ссылка на доказательство" required>
          <PushInput
            value={evidenceReference}
            placeholder="Документ, тикет или контрольная сумма"
            disabled={!canCurate || attest.isPending}
            onChange={(_, input) => setEvidenceReference(input.value)}
          />
        </PushField>
      </div>
      <PushField label="Обоснование" required>
        <PushTextarea
          rows={3}
          maxLength={2000}
          value={rationale}
          disabled={!canCurate || attest.isPending}
          onChange={(_, input) => setRationale(input.value)}
        />
      </PushField>
      <label className={styles.confirmation}>
        <input
          type="checkbox"
          checked={confirmed}
          disabled={!canCurate || attest.isPending}
          onChange={event => setConfirmed(event.currentTarget.checked)}
        />
        <span>Подтверждаю фактическую проверку указанного доказательства.</span>
      </label>
      <PushButton
        appearance={targetStatus === 'CLEAN' ? 'primary' : 'secondary'}
        icon={<ShieldCheck />}
        disabled={!ready || attest.isPending}
        onClick={() => attest.mutate()}
      >
        {attest.isPending ? 'Сохраняем…' : 'Записать результат проверки'}
      </PushButton>
      {attest.error && <p className={styles.error} role="alert">{errorText(attest.error)}</p>}
    </div>
  );
};

export const PushGoldenWorkflowActions: React.FC<Props> = ({
  projectId,
  preflight,
  data,
  capabilities,
  onCommitted,
}) => {
  if (!capabilities?.commandsEnabled) {
    return (
      <div className={styles.disabled} role="status">
        <strong>Операционные команды Golden выключены</strong>
        <span>
          Этапы и блокирующие условия видны, но назначение людей, фиксация
          корпуса и запуск разметки станут доступны только после отдельного
          контролируемого включения серверных команд.
        </span>
      </div>
    );
  }

  const canCurate = capabilities.canCurateGolden;
  const totalImported = data.sourceItemCount + data.pendingNearDuplicateCount;
  const enoughSources = data.sourceItemCount
    >= preflight.samplePolicy.initialTargetPerEvaluator;

  if (data.status === 'DRAFT' && data.participantCount === 0) {
    return <ParticipantAssignmentAction
      projectId={projectId}
      data={data}
      canCurate={canCurate}
      onCommitted={onCommitted}
    />;
  }
  if (data.status === 'DRAFT'
    && data.participantCount === 4
    && data.riskDecisionCount < data.evaluatorCount) {
    return <RiskDecisionAction
      projectId={projectId}
      preflight={preflight}
      data={data}
      canDecide={capabilities.canDecide}
      onCommitted={onCommitted}
    />;
  }
  if (data.status === 'DRAFT'
    && data.participantCount === 4
    && data.riskDecisionCount === data.evaluatorCount) {
    return <SimpleCommandAction
      projectId={projectId}
      data={data}
      kind="golden-registry-freeze"
      title="3. Зафиксировать реестр и точку независимости"
      description="После этого роли, версии проверок и решения по риску неизменяемы. Сервер сохранит точное время: корпус должен быть создан позже него."
      confirmation="Подтверждаю состав, версии, роли и 56 решений QA-лида."
      buttonLabel="Зафиксировать реестр"
      pendingLabel="Фиксируем…"
      allowed={canCurate}
      icon={<LockKeyhole />}
      execute={key => freezePushGoldenRegistry(
        projectId, data.programId, data.aggregateRevision, key,
      )}
      onCommitted={onCommitted}
    />;
  }
  if (data.status === 'REGISTRY_FROZEN' && totalImported > 0
    && data.contaminationAttestationStatus !== 'CLEAN') {
    return <CorpusAttestationAction
      projectId={projectId}
      data={data}
      canCurate={canCurate}
      onCommitted={onCommitted}
    />;
  }
  if (data.status === 'REGISTRY_FROZEN'
    && data.contaminationAttestationStatus === 'CLEAN') {
    if (!enoughSources || data.pendingNearDuplicateCount > 0
      || data.overlapStatus !== 'PASS') {
      return (
        <div className={styles.disabled} role="status">
          <strong>Корпус пока нельзя фиксировать</strong>
          <span>
            Нужно не менее {preflight.samplePolicy.initialTargetPerEvaluator}
            {' '}допущенных примеров и ноль нерешённых совпадений. Сейчас:
            {' '}{data.sourceItemCount} допущено,
            {' '}{data.pendingNearDuplicateCount} ожидают решения.
          </span>
        </div>
      );
    }
    return <SimpleCommandAction
      projectId={projectId}
      data={data}
      kind="golden-corpus-freeze"
      title="6. Зафиксировать чистый корпус"
      description="Сервер создаст неизменяемый хеш только из допущенных примеров и свяжет его с CLEAN-подтверждением куратора."
      confirmation="Подтверждаю точный состав допущенных примеров и отсутствие нерешённых совпадений."
      buttonLabel="Зафиксировать корпус"
      pendingLabel="Фиксируем корпус…"
      allowed={canCurate}
      icon={<LockKeyhole />}
      execute={key => freezePushGoldenCorpus(
        projectId, data.programId, data.aggregateRevision, key,
      )}
      onCommitted={onCommitted}
    />;
  }
  if (data.status === 'CORPUS_FROZEN') {
    return <SimpleCommandAction
      projectId={projectId}
      data={data}
      kind="golden-labeling-start"
      title="7. Создать слепые очереди разметки"
      description={`Будут созданы ${data.evaluatorCount} закрытых очередей по ${data.selectedItemCount || preflight.samplePolicy.initialTargetPerEvaluator} примеров. Ответы проверок и чужие голоса скрыты.`}
      confirmation="Подтверждаю запуск первой закрытой волны двойной разметки."
      buttonLabel="Запустить разметку"
      pendingLabel="Создаём очереди…"
      allowed={canCurate}
      icon={<Play />}
      execute={key => startPushGoldenLabeling(
        projectId, data.programId, data.aggregateRevision, key,
      )}
      onCommitted={onCommitted}
    />;
  }
  if (data.status === 'LABELING'
    && data.systemRecommendation === 'EXPAND_BY_60') {
    return <SimpleCommandAction
      projectId={projectId}
      data={data}
      kind="golden-labeling-expand"
      title="9. Добавить следующую закрытую волну"
      description={`Система доказала недостаточность текущей выборки и рекомендует ещё ${preflight.samplePolicy.targetIncrement} новых примеров для каждой проверки.`}
      confirmation="Подтверждаю расширение всех 56 очередей на одинаковый объём."
      buttonLabel={`Добавить +${preflight.samplePolicy.targetIncrement}`}
      pendingLabel="Расширяем очереди…"
      allowed={canCurate}
      icon={<BarChart3 />}
      execute={key => expandPushGoldenLabeling(
        projectId, data.programId, data.aggregateRevision, key,
      )}
      onCommitted={onCommitted}
    />;
  }
  if (data.status === 'LABELING'
    && ['NEW_CORPUS_REQUIRED', 'MAXIMUM_REACHED'].includes(
      data.systemRecommendation ?? '',
    )) {
    return (
      <div className={styles.disabled} role="status">
        <strong>Доказательств недостаточно</strong>
        <span>
          {data.systemRecommendation === 'NEW_CORPUS_REQUIRED'
            ? 'Нужен новый независимый источник и новая закрытая волна.'
            : 'Достигнут максимальный объём; автоматический PASS запрещён.'}
        </span>
      </div>
    );
  }
  if (data.status === 'LABELING'
    && data.systemRecommendation === 'READY_TO_PUBLISH') {
    return null;
  }
  if (data.status === 'LABELING') {
    return <SimpleCommandAction
      projectId={projectId}
      data={data}
      kind="golden-readiness-assess"
      title="8. Рассчитать готовность закрытой волны"
      description="После завершения первичных голосов и арбитража сервер заново проверит классы, срезы, доверительные интервалы и согласие экспертов."
      confirmation="Подтверждаю, что закрытая волна завершена и готова к серверной оценке."
      buttonLabel="Рассчитать готовность"
      pendingLabel="Считаем…"
      allowed={canCurate}
      icon={<BarChart3 />}
      execute={key => assessPushGoldenReadiness(
        projectId, data.programId, data.aggregateRevision, key,
      )}
      onCommitted={onCommitted}
    />;
  }
  return null;
};
