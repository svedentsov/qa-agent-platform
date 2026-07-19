import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { AlertTriangle, CheckCircle2, ListChecks, Play, RefreshCw } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  AnswerClarificationsRequest,
  AssistantPlan,
  ApprovalDecisionRequest,
  ApprovalRequestRequest,
  ApprovalView,
  AssistantSessionSnapshot,
  ChangeSetCaptureView,
  ClarificationQuestion,
  ContextClaim,
  CreateChangeSetCaptureRequest,
  CreateSessionRequest,
  IntentOption,
  J1PublishPauseView,
  J2CiPauseView,
  J4FindingReviewPauseView,
  ProgressEvent,
  QaAssistantClient,
  QaAssistantScope,
  QaIntent,
  ShowPlanRequest,
  StartRunRequest,
  SynchronizeRunRequest,
} from './types';
import { J3RunContextPicker } from './J3RunContextPicker';
import { J3JourneyPausePanel } from './J3JourneyPausePanel';
import { J1RequirementContextForm } from './J1RequirementContextForm';
import { J4ExplorationContextForm } from './J4ExplorationContextForm';
import { J4FindingReviewPanel } from './J4FindingReviewPanel';
import { J5SecurityContextForm } from './J5SecurityContextForm';
import { J5DangerousApprovalPanel } from './J5DangerousApprovalPanel';
import { J6TestDataContextForm } from './J6TestDataContextForm';
import { J7ReleaseContextForm } from './J7ReleaseContextForm';
import { J7ReleaseReviewPanel } from './J7ReleaseReviewPanel';
import {
  clearPendingStartCommand,
  loadPendingStartCommand,
  peekPendingStartCommand,
  savePendingStartCommand,
} from './qaAssistantPendingCommandStore';
import styles from './QaAssistantPanel.module.css';

export const QA_INTENT_OPTIONS: IntentOption[] = [
  { intent: 'J1_REQUIREMENTS_TO_TESTS', journeyCode: 'J1', title: 'Спроектировать тестирование', description: 'Проверить требования и подготовить тестовый набор.', risk: 'CONTROLLED_CHANGE', requiredContext: ['REQUIREMENT_SNAPSHOT'] },
  { intent: 'J2_CHANGE_TO_REGRESSION', journeyCode: 'J2', title: 'Проверить изменение', description: 'Оценить влияние и выбрать регрессионные проверки.', risk: 'CONTROLLED_CHANGE', requiredContext: ['CHANGE_SET'] },
  { intent: 'J3_FAILURE_TO_DEFECT', journeyCode: 'J3', title: 'Разобрать падение', description: 'Отделить нестабильность, оформить дефект и ретест.', risk: 'CONTROLLED_CHANGE', requiredContext: ['TEST_RUN_RECEIPT'] },
  { intent: 'J4_EXPLORATORY_UI', journeyCode: 'J4', title: 'Исследовать интерфейс', description: 'Провести ограниченную UI-проверку с доказательствами.', risk: 'DANGEROUS', requiredContext: ['EXPLORATION_CHARTER', 'ALLOWED_ENVIRONMENT'] },
  { intent: 'J5_API_ACCESS_SECURITY', journeyCode: 'J5', title: 'Проверить API и доступ', description: 'Проверить контракт, роли, границы и IDOR в песочнице.', risk: 'DANGEROUS', requiredContext: ['OPENAPI_SNAPSHOT', 'CODE_SNAPSHOT', 'ACCESS_POLICY', 'ALLOWED_ENVIRONMENT'] },
  { intent: 'J6_SAFE_TEST_DATA', journeyCode: 'J6', title: 'Подготовить тестовые данные', description: 'Создать воспроизводимые данные с проверкой приватности.', risk: 'DANGEROUS', requiredContext: ['DATA_SCHEMA', 'PRIVACY_POLICY', 'ALLOWED_ENVIRONMENT'] },
  { intent: 'J7_RELEASE_READINESS', journeyCode: 'J7', title: 'Оценить готовность релиза', description: 'Проверить полноту доказательств и подготовить решение.', risk: 'CONTROLLED_CHANGE', requiredContext: ['RELEASE_CANDIDATE', 'QUALITY_EVIDENCE'] },
];

type ClarificationInput = { answer: string; artifactRef: string; receiptRef: string };

export interface QaAssistantPanelProps {
  scope: QaAssistantScope;
  client: QaAssistantClient;
  initialSnapshot?: AssistantSessionSnapshot | null;
  restoreOnMount?: boolean;
}

const newId = () => uuidv4();

const now = () => new Date().toISOString();

const reconnectMeansSessionDoesNotExist = (failure: unknown) => {
  const message = failure instanceof Error ? failure.message : String(failure || '');
  return message.includes('QA_ASSISTANT_SESSION_NOT_FOUND')
    || /(?:session|сеанс).*(?:not found|не найден|ещ[её] не создан)/i.test(message)
    || /^(?:not found|no session yet)$/i.test(message.trim());
};

const sameScope = (left: QaAssistantScope, right: QaAssistantScope) => (
  left.tenantId === right.tenantId
  && left.projectId === right.projectId
  && left.sessionId === right.sessionId
  && left.workspaceId === right.workspaceId
);

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const HASH_PATTERN = /^[0-9a-f]{64}$/;
const COMMIT_PATTERN = /^([0-9a-f]{40}|[0-9a-f]{64})$/;
const J5_CONTEXT_KINDS = [
  'OPENAPI_SNAPSHOT', 'CODE_SNAPSHOT', 'ACCESS_POLICY', 'ALLOWED_ENVIRONMENT',
] as const;

class CaptureValidationError extends Error {}

const captureIsPending = (capture: ChangeSetCaptureView | null) => Boolean(
  capture && (capture.status === 'QUEUED' || capture.status === 'RUNNING'),
);

const captureStatusLabel: Record<ChangeSetCaptureView['status'], string> = {
  QUEUED: 'захват поставлен в надёжную очередь',
  RUNNING: 'сервер читает точные версии Git',
  SUCCEEDED: 'набор изменений проверен и готов',
  FAILED: 'захват завершился ошибкой',
  CANCELLED: 'захват отменён',
  TIMED_OUT: 'время захвата истекло',
  SKIPPED: 'захват не был оценён',
};

const captureFailureMessage = (code?: string | null) => {
  switch (code) {
    case 'CONTEXT_CAPTURE_WORKSPACE_NOT_FOUND': return 'Рабочее окружение больше не найдено';
    case 'CONTEXT_CAPTURE_BASE_REF_UNRESOLVED': return 'Исходная версия Git не найдена';
    case 'CONTEXT_CAPTURE_HEAD_REF_UNRESOLVED': return 'Целевая версия Git не найдена';
    case 'CONTEXT_CAPTURE_REF_MOVED_DURING_CAPTURE': return 'Одна из версий изменилась во время чтения; повторите захват';
    case 'CONTEXT_CAPTURE_COMMITS_IDENTICAL': return 'Обе версии указывают на один и тот же коммит';
    case 'CONTEXT_CAPTURE_REPOSITORY_BINDING_MISMATCH': return 'Рабочее окружение связано с другим репозиторием';
    case 'CONTEXT_CAPTURE_SCM_UNAVAILABLE': return 'Git временно недоступен';
    default: return code ? `Серверная причина: ${code}` : 'Сервер не предоставил безопасное объяснение';
  }
};

const requireExactCapture = (
  capture: ChangeSetCaptureView,
  scope: QaAssistantScope,
  baseRef: string,
  headRef: string,
  expectedCaptureId?: string,
) => {
  if (!UUID_PATTERN.test(capture.captureId)
    || (expectedCaptureId && capture.captureId !== expectedCaptureId)
    || capture.workspaceId !== scope.workspaceId
    || capture.baseRef !== baseRef
    || capture.headRef !== headRef
    || !/^local:[0-9a-f]{64}$/.test(capture.repositoryId)) {
    throw new CaptureValidationError(
      'Сервер вернул захват изменений для другой рабочей области или другой пары версий',
    );
  }
  if (capture.status === 'SUCCEEDED') {
    const claim = capture.contextClaim;
    if (!claim
      || claim.kind !== 'CHANGE_SET'
      || claim.schemaVersion !== 1
      || !UUID_PATTERN.test(claim.artifactRef)
      || !UUID_PATTERN.test(claim.evidenceReceiptRef)
      || claim.artifactRef === claim.evidenceReceiptRef
      || !capture.baseCommit || !COMMIT_PATTERN.test(capture.baseCommit)
      || !capture.headCommit || !COMMIT_PATTERN.test(capture.headCommit)
      || capture.baseCommit === capture.headCommit
      || !capture.evidenceHash || !HASH_PATTERN.test(capture.evidenceHash)
      || !capture.observedAt || !Number.isFinite(Date.parse(capture.observedAt))
      || !capture.completedAt || !Number.isFinite(Date.parse(capture.completedAt))) {
      throw new CaptureValidationError(
        'Сервер не подтвердил полную цепочку доказательств для набора изменений',
      );
    }
  } else if (capture.contextClaim) {
    throw new CaptureValidationError(
      'Незавершённый захват изменений не может содержать проверенную ссылку',
    );
  }
  return capture;
};

const sameJ1PauseScope = (pause: J1PublishPauseView, scope: QaAssistantScope) => (
  pause.workspaceId === scope.workspaceId
  && pause.scope.tenantId === scope.tenantId
  && pause.scope.projectId === scope.projectId
  && pause.scope.sessionId === scope.sessionId
);

const sameJ2PauseRunAndWorkspace = (
  pause: J2CiPauseView,
  scope: QaAssistantScope,
  assistantRunId: string,
) => pause.workspaceId === scope.workspaceId && pause.runId === assistantRunId;

const isExpiredByDatabaseClock = (approval: ApprovalView) => {
  const databaseNow = Date.parse(approval.databaseNow);
  const expiresAt = Date.parse(approval.expiresAt);
  return !Number.isFinite(databaseNow)
    || !Number.isFinite(expiresAt)
    || databaseNow >= expiresAt;
};

const isJ1PauseExpiredByDatabaseClock = (pause: J1PublishPauseView) => {
  const databaseNow = Date.parse(pause.databaseNow);
  const expiresAt = Date.parse(pause.expiresAt);
  return !Number.isFinite(databaseNow)
    || !Number.isFinite(expiresAt)
    || databaseNow >= expiresAt;
};

const isJ2PauseExpiredByDatabaseClock = (pause: J2CiPauseView) => {
  const databaseNow = Date.parse(pause.databaseNow);
  const expiresAt = Date.parse(pause.expiresAt);
  return !Number.isFinite(databaseNow)
    || !Number.isFinite(expiresAt)
    || databaseNow >= expiresAt;
};

const j1ApprovalStateLabel: Record<J1PublishPauseView['approvalState'], string> = {
  MISSING: 'запрос отсутствует',
  PENDING: 'ожидается независимое подтверждение',
  APPROVED: 'подтверждено, публикация может продолжиться',
  REJECTED: 'отклонено',
  EXPIRED: 'срок запроса истёк',
};

const j2ApprovalStateLabel: Record<J2CiPauseView['approvalState'], string> = {
  PENDING: 'ожидается независимое подтверждение',
  APPROVED: 'подтверждено, сервер возобновил запуск проверок',
  REJECTED: 'запуск проверок отклонён',
  EXPIRED: 'срок запроса истёк',
};

export const QaIntentPicker = ({
  value,
  disabled,
  onChange,
}: {
  value: QaIntent;
  disabled: boolean;
  onChange: (intent: QaIntent) => void;
}) => (
  <fieldset className={styles.intentPicker} disabled={disabled}>
    <legend>Что нужно сделать?</legend>
    {QA_INTENT_OPTIONS.map((option) => (
      <label key={option.intent} className={value === option.intent ? styles.intentActive : styles.intent}>
        <input
          type="radio"
          name="qa-intent"
          value={option.intent}
          checked={value === option.intent}
          onChange={() => onChange(option.intent)}
        />
        <span className={styles.intentCode}>{option.journeyCode}</span>
        <span><strong>{option.title}</strong><small>{option.description}</small></span>
      </label>
    ))}
  </fieldset>
);

export const QaPlanPreview = ({ plan }: { plan: AssistantPlan }) => (
  <section className={styles.card} aria-label="План помощника">
    <div className={styles.cardTitle}>
      <ListChecks size={18} />
      <div><h3>{plan.intentTitle}</h3><span>{plan.status === 'READY' ? 'Готов к отдельному запуску' : 'Нужны уточнения'}</span></div>
    </div>
    <ol className={styles.steps}>
      {plan.steps.map((step) => (
        <li key={step.stepCode}>
          <span>{step.stepCode}</span>
          <div><strong>{step.title}</strong><small>{step.description}</small></div>
          {step.requiresApproval && <em>Нужно подтверждение</em>}
        </li>
      ))}
    </ol>
  </section>
);

export const QaRunProgress = ({ snapshot }: { snapshot: AssistantSessionSnapshot }) => {
  const run = snapshot.activeRun;
  if (!run) return null;
  return (
    <section className={styles.card} aria-label="Ход настоящего запуска">
      <div className={styles.cardTitle}>
        {run.status === 'FINISHED' ? <CheckCircle2 size={18} /> : <RefreshCw size={18} />}
        <div>
          <h3>Ход настоящего запуска</h3>
          <span>{run.status === 'FINISHED' ? `Итог: ${run.outcome}` : 'Выполнение продолжается'}</span>
        </div>
      </div>
      <ol className={styles.timeline}>
        {run.events.length === 0 && <li>Исполнитель принял запуск. События ещё не поступили.</li>}
        {run.events.map((event) => {
          const presentation = progressPresentation(snapshot.intent, event);
          return (
            <li key={event.eventHash}>
              <span>{event.sequence}</span>
              <div><strong>{presentation.title} · {progressStatusLabel[event.status]}</strong><small>{presentation.message}</small></div>
            </li>
          );
        })}
      </ol>
    </section>
  );
};

const progressPresentation = (intent: QaIntent, event: ProgressEvent) => {
  const code = event.stepCode.toLowerCase();
  if (intent === 'J7_RELEASE_READINESS') {
    if (code === 'j7-1') {
      return { title: 'Проверка точного кандидата на выпуск', message: event.message };
    }
    if (code === 'j7-2') {
      return { title: 'Проверка полноты и свежести доказательств', message: event.message };
    }
    if (code === 'j7-3') {
      return { title: 'Подготовка решения и независимая проверка', message: event.message };
    }
    return { title: 'Оценка готовности выпуска', message: event.message };
  }
  if (intent !== 'J6_SAFE_TEST_DATA') {
    return { title: event.stepCode, message: event.message };
  }
  if (code.includes('plan') || code === 'j6-1') {
    return { title: 'Проверка схемы и правил', message: event.message };
  }
  if (code.includes('provision') || code === 'j6-2') {
    return { title: 'Создание, проверка и шифрование данных', message: event.message };
  }
  if (code.includes('issue') || code === 'j6-3') {
    return { title: 'Привязка и ограниченная выдача тесту', message: event.message };
  }
  if (code.includes('cleanup')) {
    return { title: 'Удаление данных и проверка остатков', message: event.message };
  }
  if (code.includes('assess') || code === 'j6-3') {
    return { title: 'Проверка полного жизненного цикла', message: event.message };
  }
  return { title: 'Подготовка тестовых данных', message: event.message };
};

const progressStatusLabel: Record<ProgressEvent['status'], string> = {
  STARTED: 'начато',
  COMPLETED: 'завершено',
  FAILED: 'ошибка',
  NOT_EVALUATED: 'не проверено',
};

export const QaAssistantPanel: React.FC<QaAssistantPanelProps> = ({
  scope,
  client,
  initialSnapshot = null,
  restoreOnMount = true,
}) => {
  const [intent, setIntent] = useState<QaIntent>(initialSnapshot?.intent || 'J1_REQUIREMENTS_TO_TESTS');
  const [objective, setObjective] = useState(initialSnapshot?.latestPlan?.objective || '');
  const [changeSetBaseRef, setChangeSetBaseRef] = useState('main');
  const [changeSetHeadRef, setChangeSetHeadRef] = useState('HEAD');
  const [changeSetCapture, setChangeSetCapture] = useState<ChangeSetCaptureView | null>(null);
  const [changeSetCaptureLoading, setChangeSetCaptureLoading] = useState(false);
  const [j1RequirementClaim, setJ1RequirementClaim] = useState<ContextClaim | null>(null);
  const [j3RunContextClaim, setJ3RunContextClaim] = useState<ContextClaim | null>(null);
  const [j4ContextClaims, setJ4ContextClaims] = useState<ContextClaim[]>([]);
  const [j5ContextClaims, setJ5ContextClaims] = useState<ContextClaim[]>([]);
  const [j6ContextClaims, setJ6ContextClaims] = useState<ContextClaim[]>([]);
  const [j7ContextClaims, setJ7ContextClaims] = useState<ContextClaim[]>([]);
  const [shownPlanContextFingerprint, setShownPlanContextFingerprint] = useState('');
  const [snapshot, setSnapshot] = useState<AssistantSessionSnapshot | null>(initialSnapshot);
  const [clarifications, setClarifications] = useState<Record<string, ClarificationInput>>({});
  const [approvalId, setApprovalId] = useState('');
  const [approvalReceipt, setApprovalReceipt] = useState('');
  const [approvalReason, setApprovalReason] = useState('');
  const [approval, setApproval] = useState<ApprovalView | null>(null);
  const [j1PublishPause, setJ1PublishPause] = useState<J1PublishPauseView | null>(null);
  const [j1ApprovalReason, setJ1ApprovalReason] = useState('');
  const [j1PauseLoading, setJ1PauseLoading] = useState(false);
  const [j2CiPause, setJ2CiPause] = useState<J2CiPauseView | null>(null);
  const [j2ApprovalReason, setJ2ApprovalReason] = useState('');
  const [j2PauseLoading, setJ2PauseLoading] = useState(false);
  const [j4FindingReview, setJ4FindingReview] = useState<J4FindingReviewPauseView | null>(null);
  const [j4FindingReviewLoading, setJ4FindingReviewLoading] = useState(false);
  const [pending, setPending] = useState('');
  const [error, setError] = useState('');
  const pendingStart = useRef<{ fingerprint: string; request: StartRunRequest } | null>(null);
  const restoredDangerousStart = useRef('');
  const pendingPlan = useRef<{
    fingerprint: string;
    createRequest: CreateSessionRequest;
    showRequest: ShowPlanRequest;
  } | null>(null);
  const pendingChangeSetCapture = useRef<{
    fingerprint: string;
    request: CreateChangeSetCaptureRequest;
  } | null>(null);
  const pendingClarification = useRef<{
    fingerprint: string;
    request: AnswerClarificationsRequest;
  } | null>(null);
  const pendingSynchronization = useRef<{
    runId: string;
    request: SynchronizeRunRequest;
  } | null>(null);
  const pendingApproval = useRef<{ planHash: string; request: ApprovalRequestRequest } | null>(null);
  const pendingDecision = useRef<{
    fingerprint: string;
    request: ApprovalDecisionRequest;
  } | null>(null);
  const pendingJ1Renewal = useRef<{ pauseId: string; idempotencyKey: string } | null>(null);
  const pendingJ1Decision = useRef<{ fingerprint: string; idempotencyKey: string } | null>(null);
  const terminalJ1Pause = useRef<{
    pauseId: string;
    state: J1PublishPauseView['approvalState'];
  } | null>(null);
  const pendingJ2Renewal = useRef<{ pauseId: string; idempotencyKey: string } | null>(null);
  const pendingJ2Decision = useRef<{ fingerprint: string; idempotencyKey: string } | null>(null);
  const previousPlanIdentity = useRef(initialSnapshot?.latestPlan
    ? [
      initialSnapshot.latestPlan.planId,
      initialSnapshot.latestPlan.planHash,
      initialSnapshot.latestPlan.objectiveHash,
    ].join('|')
    : '');

  const activeJ1RunId = snapshot?.intent === 'J1_REQUIREMENTS_TO_TESTS'
    ? snapshot.activeRun?.runId || null
    : null;

  const activeJ2RunId = snapshot?.intent === 'J2_CHANGE_TO_REGRESSION'
    ? snapshot.activeRun?.runId || null
    : null;

  const activeJ3RunId = snapshot?.intent === 'J3_FAILURE_TO_DEFECT'
    ? snapshot.activeRun?.runId || null
    : null;

  const activeJ4RunId = snapshot?.intent === 'J4_EXPLORATORY_UI'
    ? snapshot.activeRun?.runId || null
    : null;

  const activeJ5RunId = snapshot?.intent === 'J5_API_ACCESS_SECURITY'
    ? snapshot.activeRun?.runId || null
    : null;

  const activeJ7RunId = snapshot?.intent === 'J7_RELEASE_READINESS'
    ? snapshot.activeRun?.runId || null
    : null;

  const acceptJ1PublishPause = useCallback((view: J1PublishPauseView, expectedPauseId: string) => {
    if (view.pauseId !== expectedPauseId || !sameJ1PauseScope(view, scope)) {
      throw new Error('Сервер вернул подтверждение публикации для другой рабочей области');
    }
    if (view.approvalState === 'PENDING'
      && terminalJ1Pause.current?.pauseId === view.pauseId) {
      return false;
    }
    if (view.approvalState !== 'PENDING' && view.approvalState !== 'MISSING') {
      terminalJ1Pause.current = { pauseId: view.pauseId, state: view.approvalState };
    }
    setJ1PublishPause(view);
    return true;
  }, [scope]);

  const discardPendingStart = useCallback(() => {
    pendingStart.current = null;
    clearPendingStartCommand(scope);
  }, [scope]);

  const acceptJ2CiPause = useCallback((
    view: J2CiPauseView,
    expectedRunId: string,
    expectedPauseId: string,
  ) => {
    if (view.pauseId !== expectedPauseId
      || !sameJ2PauseRunAndWorkspace(view, scope, expectedRunId)) {
      throw new Error('Сервер вернул подтверждение запуска проверок для другой рабочей области или запуска');
    }
    setJ2CiPause(view);
  }, [scope]);

  const acceptJ4FindingReview = useCallback((
    view: J4FindingReviewPauseView,
    expectedRunId: string,
  ) => {
    if (view.workspaceId !== scope.workspaceId
      || view.assistantRunId !== expectedRunId
      || !HASH_PATTERN.test(view.packageHash)
      || !HASH_PATTERN.test(view.runHash)
      || !HASH_PATTERN.test(view.pauseHash)
      || view.findings.length === 0
      || new Set(view.findings.map((finding) => finding.findingId)).size !== view.findings.length) {
      throw new Error('Сервер вернул ручную проверку для другого исследования или повреждённый набор находок');
    }
    setJ4FindingReview(view);
  }, [scope.workspaceId]);

  const resetApprovalCoordinates = useCallback(() => {
    setApprovalId('');
    setApprovalReceipt('');
    setApprovalReason('');
    setApproval(null);
    pendingStart.current = null;
    pendingApproval.current = null;
    pendingDecision.current = null;
  }, []);

  useEffect(() => {
    if (!restoreOnMount || initialSnapshot) return;
    let active = true;
    client.reconnect(scope)
      .then((restored) => {
        if (!active) return;
        setSnapshot(restored);
        setIntent(restored.intent);
        setObjective(restored.latestPlan?.objective || '');
      })
      .catch((failure) => {
        if (active && !reconnectMeansSessionDoesNotExist(failure)) {
          setError(failure instanceof Error
            ? failure.message
            : 'Не удалось восстановить предыдущую работу помощника');
        }
      });
    return () => { active = false; };
  }, [client, initialSnapshot, restoreOnMount, scope]);

  useEffect(() => {
    if (snapshot?.state === 'RUNNING' || snapshot?.state === 'FINISHED') {
      discardPendingStart();
    }
  }, [discardPendingStart, snapshot?.state]);

  useEffect(() => {
    if (!captureIsPending(changeSetCapture)) return undefined;
    let active = true;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const captureId = changeSetCapture!.captureId;
    const baseRef = changeSetCapture!.baseRef;
    const headRef = changeSetCapture!.headRef;
    const load = () => {
      if (!active) return;
      setChangeSetCaptureLoading(true);
      client.findChangeSetCapture(scope, captureId)
        .then((view) => {
          if (!active) return;
          const exact = requireExactCapture(view, scope, baseRef, headRef, captureId);
          setError('');
          setChangeSetCapture(exact);
          if (captureIsPending(exact)) timer = setTimeout(load, 1_000);
        })
        .catch((failure) => {
          if (!active) return;
          setError(failure instanceof Error
            ? failure.message
            : 'Не удалось проверить состояние захвата изменений');
          if (!(failure instanceof CaptureValidationError)) {
            timer = setTimeout(load, 2_000);
          }
        })
        .finally(() => {
          if (active) setChangeSetCaptureLoading(false);
        });
    };
    timer = setTimeout(load, 500);
    return () => {
      active = false;
      if (timer) clearTimeout(timer);
    };
  }, [
    changeSetCapture?.baseRef,
    changeSetCapture?.captureId,
    changeSetCapture?.headRef,
    changeSetCapture?.status,
    client,
    scope,
  ]);

  useEffect(() => {
    if (!activeJ1RunId) {
      setJ1PublishPause(null);
      setJ1ApprovalReason('');
      terminalJ1Pause.current = null;
      pendingJ1Renewal.current = null;
      pendingJ1Decision.current = null;
      setJ1PauseLoading(false);
      return undefined;
    }
    let active = true;
    let retryTimer: ReturnType<typeof setTimeout> | undefined;
    terminalJ1Pause.current = null;
    setJ1PublishPause(null);
    setJ1PauseLoading(true);
    const loadPause = () => client.findJ1PublishPause(scope, activeJ1RunId)
      .then((view) => {
        if (!active) return;
        const accepted = acceptJ1PublishPause(view, view.pauseId);
        if (accepted && view.approvalState === 'PENDING') {
          retryTimer = setTimeout(loadPause, 2_000);
        }
      })
      .catch((failure) => {
        // До завершения review сервер закономерно не находит pause. Это не успех и не
        // повод показывать пользователю кнопку публикации.
        if (!active) return;
        setJ1PublishPause(null);
        const message = failure instanceof Error
          ? failure.message
          : 'J1_PUBLISH_PAUSE_LOOKUP_FAILED';
        if (message.includes('J1_PUBLISH_PAUSE_NOT_READY_FOR_ASSISTANT_RUN')) {
          retryTimer = setTimeout(loadPause, 1_000);
        } else {
          setError(message);
        }
      })
      .finally(() => {
        if (active) setJ1PauseLoading(false);
      });
    loadPause();
    return () => {
      active = false;
      if (retryTimer) clearTimeout(retryTimer);
    };
  }, [activeJ1RunId, acceptJ1PublishPause, client, scope]);

  useEffect(() => {
    if (!activeJ2RunId) {
      setJ2CiPause(null);
      setJ2ApprovalReason('');
      pendingJ2Renewal.current = null;
      pendingJ2Decision.current = null;
      setJ2PauseLoading(false);
      return undefined;
    }
    let active = true;
    let retryTimer: ReturnType<typeof setTimeout> | undefined;
    setJ2CiPause(null);
    setJ2PauseLoading(true);
    const loadPause = () => client.findJ2CiPause(scope, activeJ2RunId)
      .then((view) => {
        if (!active) return;
        acceptJ2CiPause(view, activeJ2RunId, view.pauseId);
        if (view.approvalState === 'PENDING') {
          retryTimer = setTimeout(loadPause, 2_000);
        }
      })
      .catch((failure) => {
        if (!active) return;
        setJ2CiPause(null);
        const message = failure instanceof Error ? failure.message : 'Подтверждение запуска проверок недоступно';
        if (message.includes('J2_CI_APPROVAL_PAUSE_NOT_READY')) {
          retryTimer = setTimeout(loadPause, 1_000);
        } else {
          setError(message);
        }
      })
      .finally(() => {
        if (active) setJ2PauseLoading(false);
      });
    loadPause();
    return () => {
      active = false;
      if (retryTimer) clearTimeout(retryTimer);
    };
  }, [activeJ2RunId, acceptJ2CiPause, client, scope]);

  useEffect(() => {
    if (!activeJ4RunId) {
      setJ4FindingReview(null);
      setJ4FindingReviewLoading(false);
      return undefined;
    }
    let active = true;
    let retryTimer: ReturnType<typeof setTimeout> | undefined;
    setJ4FindingReview(null);
    setJ4FindingReviewLoading(true);
    const loadReview = () => client.findJ4FindingReview(scope, activeJ4RunId)
      .then((view) => {
        if (!active) return;
        acceptJ4FindingReview(view, activeJ4RunId);
        if (view.reviewState === 'PENDING') retryTimer = setTimeout(loadReview, 2_000);
      })
      .catch((failure) => {
        if (!active) return;
        const message = failure instanceof Error ? failure.message : 'Ручная проверка находок недоступна';
        if (message.includes('J4_FINDING_REVIEW_NOT_READY')) {
          retryTimer = setTimeout(loadReview, 1_000);
        } else {
          setError(message);
        }
      })
      .finally(() => {
        if (active) setJ4FindingReviewLoading(false);
      });
    loadReview();
    return () => {
      active = false;
      if (retryTimer) clearTimeout(retryTimer);
    };
  }, [activeJ4RunId, acceptJ4FindingReview, client, scope]);

  const selectedOption = useMemo(
    () => QA_INTENT_OPTIONS.find((option) => option.intent === intent) || QA_INTENT_OPTIONS[0],
    [intent],
  );
  const plan = snapshot?.latestPlan || null;
  const questions = plan?.questions || [];
  const requirementQuestionPresent = questions.some(
    (question) => question.contextKind === 'REQUIREMENT_SNAPSHOT',
  );
  const changeSetQuestionPresent = questions.some(
    (question) => question.contextKind === 'CHANGE_SET',
  );
  const verifiedChangeSetClaim = changeSetCapture?.status === 'SUCCEEDED'
    ? changeSetCapture.contextClaim || null
    : null;
  const changeSetReady = Boolean(verifiedChangeSetClaim);
  const j1ContextReady = j1RequirementClaim?.kind === 'REQUIREMENT_SNAPSHOT';
  const j4ContextReady = j4ContextClaims.length === 2
    && j4ContextClaims.some((claim) => claim.kind === 'EXPLORATION_CHARTER')
    && j4ContextClaims.some((claim) => claim.kind === 'ALLOWED_ENVIRONMENT');
  const j5ContextReady = j5ContextClaims.length === J5_CONTEXT_KINDS.length
    && J5_CONTEXT_KINDS.every((kind) => (
      j5ContextClaims.filter((claim) => claim.kind === kind).length === 1
    ));
  const j6ContextReady = j6ContextClaims.length === 3
    && j6ContextClaims.some((claim) => claim.kind === 'DATA_SCHEMA')
    && j6ContextClaims.some((claim) => claim.kind === 'PRIVACY_POLICY')
    && j6ContextClaims.some((claim) => claim.kind === 'ALLOWED_ENVIRONMENT');
  const j7ContextReady = j7ContextClaims.length === 2
    && j7ContextClaims.some((claim) => claim.kind === 'RELEASE_CANDIDATE')
    && j7ContextClaims.some((claim) => claim.kind === 'QUALITY_EVIDENCE');
  const journeyContextClaims = useMemo(() => {
    if (intent === 'J1_REQUIREMENTS_TO_TESTS') {
      return j1ContextReady && j1RequirementClaim ? [j1RequirementClaim] : [];
    }
    if (intent === 'J2_CHANGE_TO_REGRESSION') {
      return verifiedChangeSetClaim ? [verifiedChangeSetClaim] : [];
    }
    if (intent === 'J3_FAILURE_TO_DEFECT') {
      return j3RunContextClaim ? [j3RunContextClaim] : [];
    }
    if (intent === 'J4_EXPLORATORY_UI' && j4ContextReady) {
      return ['EXPLORATION_CHARTER', 'ALLOWED_ENVIRONMENT']
        .map((kind) => j4ContextClaims.find((claim) => claim.kind === kind)!)
        .filter(Boolean);
    }
    if (intent === 'J5_API_ACCESS_SECURITY' && j5ContextReady) {
      return J5_CONTEXT_KINDS
        .map((kind) => j5ContextClaims.find((claim) => claim.kind === kind)!)
        .filter(Boolean);
    }
    if (intent === 'J6_SAFE_TEST_DATA' && j6ContextReady) {
      return ['DATA_SCHEMA', 'PRIVACY_POLICY', 'ALLOWED_ENVIRONMENT']
        .map((kind) => j6ContextClaims.find((claim) => claim.kind === kind)!)
        .filter(Boolean);
    }
    if (intent === 'J7_RELEASE_READINESS' && j7ContextReady) {
      return ['RELEASE_CANDIDATE', 'QUALITY_EVIDENCE']
        .map((kind) => j7ContextClaims.find((claim) => claim.kind === kind)!)
        .filter(Boolean);
    }
    return [];
  }, [
    intent,
    j1ContextReady,
    j1RequirementClaim,
    j3RunContextClaim,
    j4ContextClaims,
    j4ContextReady,
    j5ContextClaims,
    j5ContextReady,
    j6ContextClaims,
    j6ContextReady,
    j7ContextClaims,
    j7ContextReady,
    verifiedChangeSetClaim,
  ]);
  const journeyContextFingerprint = JSON.stringify(journeyContextClaims);
  const planMatchesDraft = Boolean(
    plan
    && plan.intent === intent
    && plan.objective === objective.trim()
    && (intent !== 'J1_REQUIREMENTS_TO_TESTS'
      && intent !== 'J3_FAILURE_TO_DEFECT'
      && intent !== 'J4_EXPLORATORY_UI'
      && intent !== 'J5_API_ACCESS_SECURITY'
      && intent !== 'J6_SAFE_TEST_DATA'
      && intent !== 'J7_RELEASE_READINESS'
      || shownPlanContextFingerprint === journeyContextFingerprint),
  );
  const approvalMatchesPlan = Boolean(
    plan
    && approval
    && approval.approvalId === approvalId.trim()
    && approval.planHash === plan.planHash
    && sameScope(approval.scope, scope),
  );
  const approvalExpired = approval ? isExpiredByDatabaseClock(approval) : true;
  const approvalReadyForRun = Boolean(
    approvalMatchesPlan
    && approval?.status === 'APPROVED'
    && approval.serverReceiptRef
    && approval.serverReceiptRef === approvalReceipt
    && approval.decidedBy
    && approval.decidedBy !== approval.requestedBy
    && !approvalExpired,
  );
  const approvalCanBeDecided = Boolean(
    approvalMatchesPlan && approval?.status === 'PENDING' && !approvalExpired,
  );
  const approvalRequestIsActive = Boolean(
    approvalMatchesPlan
    && !approvalExpired
    && (approval?.status === 'PENDING' || approval?.status === 'APPROVED'),
  );
  const j1PauseExpired = j1PublishPause
    ? isJ1PauseExpiredByDatabaseClock(j1PublishPause)
    : true;
  const j1PauseCanBeDecided = Boolean(
    j1PublishPause
    && j1PublishPause.approvalState === 'PENDING'
    && !j1PauseExpired,
  );
  const j2PauseExpired = j2CiPause
    ? isJ2PauseExpiredByDatabaseClock(j2CiPause)
    : true;
  const j2PauseCanBeDecided = Boolean(
    j2CiPause
    && j2CiPause.approvalState === 'PENDING'
    && j2CiPause.taskStatus === 'WAITING_APPROVAL'
    && !j2PauseExpired
    && j2CiPause.selectedTestIds.length > 0,
  );

  useEffect(() => {
    const currentPlanIdentity = plan
      ? [plan.planId, plan.planHash, plan.objectiveHash].join('|')
      : '';
    if (previousPlanIdentity.current === currentPlanIdentity) return;
    previousPlanIdentity.current = currentPlanIdentity;
    resetApprovalCoordinates();
    setClarifications({});
    pendingClarification.current = null;
  }, [plan?.planId, plan?.planHash, plan?.objectiveHash, resetApprovalCoordinates]);

  const runAction = async (name: string, action: () => Promise<AssistantSessionSnapshot>) => {
    setPending(name);
    setError('');
    try {
      setSnapshot(await action());
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Операция не выполнена');
    } finally {
      setPending('');
    }
  };

  const runApprovalAction = async (
    name: string,
    expectedApprovalId: string,
    action: () => Promise<ApprovalView>,
  ) => {
    setPending(name);
    setError('');
    try {
      const view = await action();
      acceptApproval(view, expectedApprovalId);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Операция подтверждения не выполнена');
    } finally {
      setPending('');
    }
  };

  const runJ1PauseAction = async (
    name: string,
    expectedPauseId: string,
    action: () => Promise<J1PublishPauseView>,
  ) => {
    setPending(name);
    setError('');
    try {
      acceptJ1PublishPause(await action(), expectedPauseId);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Подтверждение публикации не выполнено');
    } finally {
      setPending('');
    }
  };

  const runJ2PauseAction = async (
    name: string,
    expectedRunId: string,
    expectedPauseId: string,
    action: () => Promise<J2CiPauseView>,
  ) => {
    setPending(name);
    setError('');
    try {
      acceptJ2CiPause(await action(), expectedRunId, expectedPauseId);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Подтверждение запуска проверок не выполнено');
    } finally {
      setPending('');
    }
  };

  const captureChangeSet = async () => {
    const baseRef = changeSetBaseRef.trim();
    const headRef = changeSetHeadRef.trim();
    if (!baseRef || !headRef || baseRef === headRef) {
      setError('Укажите две разные версии Git: исходную и целевую');
      return;
    }
    setError('');
    setChangeSetCaptureLoading(true);
    try {
      if (changeSetCapture
        && changeSetCapture.baseRef === baseRef
        && changeSetCapture.headRef === headRef
        && captureIsPending(changeSetCapture)) {
        setChangeSetCapture(requireExactCapture(
          await client.findChangeSetCapture(scope, changeSetCapture.captureId),
          scope,
          baseRef,
          headRef,
          changeSetCapture.captureId,
        ));
        return;
      }
      if (changeSetCapture?.status === 'SUCCEEDED'
        && changeSetCapture.baseRef === baseRef
        && changeSetCapture.headRef === headRef) {
        return;
      }
      const fingerprint = `${baseRef}|${headRef}`;
      if (!pendingChangeSetCapture.current
        || pendingChangeSetCapture.current.fingerprint !== fingerprint) {
        pendingChangeSetCapture.current = {
          fingerprint,
          request: {
            baseRef,
            headRef,
            idempotencyKey: `j2-context-${newId()}`,
          },
        };
      }
      const exact = requireExactCapture(
        await client.createChangeSetCapture(scope, pendingChangeSetCapture.current.request),
        scope,
        baseRef,
        headRef,
      );
      setChangeSetCapture(exact);
      pendingChangeSetCapture.current = null;
    } catch (failure) {
      setError(failure instanceof Error
        ? failure.message
        : 'Не удалось зафиксировать набор изменений');
    } finally {
      setChangeSetCaptureLoading(false);
    }
  };

  const showPlan = () => {
    const exactObjective = objective.trim();
    if (!exactObjective) {
      setError('Опишите цель проверки');
      return;
    }
    const contextClaims: ContextClaim[] = [];
    if (intent === 'J1_REQUIREMENTS_TO_TESTS') {
      if (!j1ContextReady) {
        setError('Сначала выберите или введите требование и сохраните его проверенный снимок');
        return;
      }
      contextClaims.push(...journeyContextClaims);
    }
    if (intent === 'J2_CHANGE_TO_REGRESSION') {
      if (!verifiedChangeSetClaim) {
        setError('Сначала дождитесь проверенного захвата набора изменений');
        return;
      }
      contextClaims.push(verifiedChangeSetClaim);
    }
    if (intent === 'J3_FAILURE_TO_DEFECT') {
      if (!j3RunContextClaim) {
        setError('Сначала выберите и подготовьте официальный прогон с падением');
        return;
      }
      contextClaims.push(j3RunContextClaim);
    }
    if (intent === 'J4_EXPLORATORY_UI') {
      if (!j4ContextReady) {
        setError('Сначала проверьте границы и сохраните хартию исследования');
        return;
      }
      contextClaims.push(...journeyContextClaims);
    }
    if (intent === 'J5_API_ACCESS_SECURITY') {
      if (!j5ContextReady) {
        setError('Сначала выберите серверный профиль и подготовьте четыре исходных материала проверки безопасности');
        return;
      }
      contextClaims.push(...journeyContextClaims);
    }
    if (intent === 'J6_SAFE_TEST_DATA') {
      if (!j6ContextReady) {
        setError('Сначала проверьте и сохраните схему, политику и разрешённую среду данных');
        return;
      }
      contextClaims.push(...journeyContextClaims);
    }
    if (intent === 'J7_RELEASE_READINESS') {
      if (!j7ContextReady) {
        setError('Сначала выберите по одному завершённому запуску J1–J6 и сохраните снимок выпуска');
        return;
      }
      contextClaims.push(...journeyContextClaims);
    }
    const fingerprint = [intent, exactObjective, JSON.stringify(contextClaims)].join('|');
    if (!pendingPlan.current || pendingPlan.current.fingerprint !== fingerprint) {
      pendingPlan.current = {
        fingerprint,
        createRequest: {
          scope, intent, idempotencyKey: `j8-create-${newId()}`, requestedAt: now(),
        },
        showRequest: {
          scope,
          planId: newId(),
          intent,
          objective: exactObjective,
          contextClaims,
          idempotencyKey: `j8-plan-${newId()}`,
          requestedAt: now(),
        },
      };
    }
    const exact = pendingPlan.current;
    runAction('plan', async () => {
      if (!snapshot) {
        const created = await client.createSession(exact.createRequest);
        setSnapshot(created);
      }
      return client.showPlan(scope.sessionId, exact.showRequest).then((result) => {
        setShownPlanContextFingerprint(JSON.stringify(exact.showRequest.contextClaims));
        pendingPlan.current = null;
        return result;
      });
    });
  };

  const answerQuestions = () => {
    if (!plan) return;
    if (requirementQuestionPresent && !j1ContextReady) {
      setError('Сначала сохраните проверенный снимок требования');
      return;
    }
    if (changeSetQuestionPresent && !verifiedChangeSetClaim) {
      setError('Сначала автоматически зафиксируйте набор изменений Git');
      return;
    }
    const answers = questions
      .filter((question) => clarifications[question.questionId]?.answer.trim())
      .map((question) => ({
        questionId: question.questionId,
        answer: clarifications[question.questionId].answer.trim(),
      }));
    const additionalContextClaims: ContextClaim[] = questions
      .filter((question) => {
        if (question.contextKind === 'REQUIREMENT_SNAPSHOT'
          || question.contextKind === 'CHANGE_SET'
          || question.contextKind === 'TEST_RUN_RECEIPT'
          || question.contextKind === 'EXPLORATION_CHARTER'
          || question.contextKind === 'OPENAPI_SNAPSHOT'
          || question.contextKind === 'CODE_SNAPSHOT'
          || question.contextKind === 'ACCESS_POLICY'
          || question.contextKind === 'ALLOWED_ENVIRONMENT'
          || question.contextKind === 'RELEASE_CANDIDATE'
          || question.contextKind === 'QUALITY_EVIDENCE') return false;
        const value = clarifications[question.questionId];
        return value?.artifactRef.trim() && value?.receiptRef.trim();
      })
      .map((question) => ({
        kind: question.contextKind,
        artifactRef: clarifications[question.questionId].artifactRef.trim(),
        evidenceReceiptRef: clarifications[question.questionId].receiptRef.trim(),
        schemaVersion: 1,
      }));
    if (requirementQuestionPresent && j1ContextReady && j1RequirementClaim) {
      additionalContextClaims.push(j1RequirementClaim);
    }
    if (changeSetQuestionPresent && verifiedChangeSetClaim) {
      additionalContextClaims.push(verifiedChangeSetClaim);
    }
    if (questions.some((question) => question.contextKind === 'TEST_RUN_RECEIPT')
      && j3RunContextClaim) {
      additionalContextClaims.push(j3RunContextClaim);
    }
    if (intent === 'J4_EXPLORATORY_UI'
      && questions.some((question) => question.contextKind === 'EXPLORATION_CHARTER'
        || question.contextKind === 'ALLOWED_ENVIRONMENT') && j4ContextReady) {
      additionalContextClaims.push(...journeyContextClaims);
    }
    if (intent === 'J5_API_ACCESS_SECURITY'
      && questions.some((question) => J5_CONTEXT_KINDS.includes(
        question.contextKind as typeof J5_CONTEXT_KINDS[number],
      )) && j5ContextReady) {
      additionalContextClaims.push(...journeyContextClaims);
    }
    if (intent === 'J7_RELEASE_READINESS'
      && questions.some((question) => question.contextKind === 'RELEASE_CANDIDATE'
        || question.contextKind === 'QUALITY_EVIDENCE') && j7ContextReady) {
      additionalContextClaims.push(...journeyContextClaims);
    }
    if (answers.length === 0 && additionalContextClaims.length === 0) {
      setError('Ответьте хотя бы на один вопрос');
      return;
    }
    const fingerprint = JSON.stringify([plan.planHash, answers, additionalContextClaims]);
    if (!pendingClarification.current
      || pendingClarification.current.fingerprint !== fingerprint) {
      pendingClarification.current = {
        fingerprint,
        request: {
          scope,
          planId: newId(),
          currentPlanHash: plan.planHash,
          answers,
          additionalContextClaims,
          idempotencyKey: `j8-answer-${newId()}`,
          requestedAt: now(),
        },
      };
    }
    const exact = pendingClarification.current.request;
    runAction('clarification', () => client.answerClarifications(scope.sessionId, exact)
      .then((result) => {
        if (intent === 'J1_REQUIREMENTS_TO_TESTS'
          || intent === 'J3_FAILURE_TO_DEFECT'
          || intent === 'J4_EXPLORATORY_UI'
          || intent === 'J5_API_ACCESS_SECURITY'
          || intent === 'J7_RELEASE_READINESS') {
          setShownPlanContextFingerprint(journeyContextFingerprint);
        }
        pendingClarification.current = null;
        return result;
      }));
  };

  const startRun = () => {
    if (!plan || plan.status !== 'READY' || !planMatchesDraft) return;
    if (plan.risk === 'DANGEROUS' && !approvalReadyForRun) {
      setError('Для опасного запуска нужно действующее решение другого проверяющего, заново полученное с сервера');
      return;
    }
    const fingerprint = [plan.planHash, approvalId.trim(), approvalReceipt.trim()].join('|');
    if (!pendingStart.current || pendingStart.current.fingerprint !== fingerprint) {
      const restored = loadPendingStartCommand(scope, fingerprint);
      const expectedApproval = plan.risk === 'DANGEROUS'
        ? { approvalId: approvalId.trim(), serverReceiptRef: approvalReceipt.trim() }
        : null;
      const restoredIsExact = Boolean(
        restored
        && restored.request.planHash === plan.planHash
        && JSON.stringify(restored.request.dangerousApproval || null)
          === JSON.stringify(expectedApproval),
      );
      const exact = restoredIsExact && restored ? restored : {
        fingerprint,
        request: {
          scope,
          runId: newId(),
          planHash: plan.planHash,
          executionConfirmed: true,
          dangerousApproval: plan.risk === 'DANGEROUS'
            ? { approvalId: approvalId.trim(), serverReceiptRef: approvalReceipt.trim() }
            : null,
          idempotencyKey: `j8-run-${newId()}`,
          requestedAt: now(),
        },
      };
      pendingStart.current = exact;
      savePendingStartCommand(scope, exact);
    }
    const exactRequest = pendingStart.current.request;
    runAction('run', () => client.startRun(scope.sessionId, exactRequest)
      .then((result) => {
        if (!sameScope(result.scope, scope)
          || (result.state !== 'RUNNING' && result.state !== 'FINISHED')) {
          throw new Error('QA_ASSISTANT_START_RESPONSE_MISMATCH');
        }
        discardPendingStart();
        return result;
      }));
  };

  const acceptApproval = (view: ApprovalView, expectedApprovalId: string) => {
    if (view.approvalId !== expectedApprovalId) {
      discardPendingStart();
      throw new Error('Сервер вернул другой запрос подтверждения');
    }
    if (!plan || view.planHash !== plan.planHash || !sameScope(view.scope, scope)) {
      discardPendingStart();
      throw new Error('Сервер вернул подтверждение для другого плана или рабочего окружения');
    }
    if (view.status === 'APPROVED' && (
      !view.serverReceiptRef
      || !view.decidedBy
      || view.decidedBy === view.requestedBy
      || isExpiredByDatabaseClock(view)
    )) {
      discardPendingStart();
      throw new Error('Серверное подтверждение неполно, просрочено или не является независимым');
    }
    const nextReceipt = view.status === 'APPROVED' ? view.serverReceiptRef : '';
    const storedApproval = pendingStart.current?.request.dangerousApproval;
    const storedStartStillMatches = Boolean(
      view.status === 'APPROVED'
      && storedApproval
      && pendingStart.current?.request.planHash === view.planHash
      && storedApproval.approvalId === view.approvalId
      && storedApproval.serverReceiptRef === nextReceipt
      && pendingStart.current?.fingerprint
        === [view.planHash, view.approvalId, nextReceipt].join('|'),
    );
    if ((approvalId.trim() !== view.approvalId || approvalReceipt !== nextReceipt)
      && !storedStartStillMatches) {
      discardPendingStart();
    }
    setApproval(view);
    setApprovalId(view.approvalId);
    setApprovalReceipt(nextReceipt);
  };

  useEffect(() => {
    if (!plan || plan.status !== 'READY' || plan.risk !== 'DANGEROUS' || !planMatchesDraft) {
      restoredDangerousStart.current = '';
      return undefined;
    }
    const restoreKey = [
      scope.tenantId,
      scope.projectId,
      scope.sessionId,
      scope.workspaceId,
      plan.planHash,
    ].join('|');
    if (restoredDangerousStart.current === restoreKey) return undefined;
    restoredDangerousStart.current = restoreKey;

    const restored = peekPendingStartCommand(scope);
    if (!restored) return undefined;
    const expectedApproval = restored.request.dangerousApproval;
    const expectedFingerprint = expectedApproval
      ? [plan.planHash, expectedApproval.approvalId, expectedApproval.serverReceiptRef].join('|')
      : '';
    if (!expectedApproval
      || restored.request.planHash !== plan.planHash
      || restored.fingerprint !== expectedFingerprint) {
      discardPendingStart();
      return undefined;
    }

    pendingStart.current = restored;
    setApprovalId(expectedApproval.approvalId);
    setApprovalReceipt('');
    setApproval(null);
    let active = true;
    client.findApproval(scope, expectedApproval.approvalId)
      .then((view) => {
        if (!active) return;
        const exactAndUsable = view.approvalId === expectedApproval.approvalId
          && view.planHash === plan.planHash
          && sameScope(view.scope, scope)
          && view.status === 'APPROVED'
          && view.serverReceiptRef === expectedApproval.serverReceiptRef
          && Boolean(view.decidedBy)
          && view.decidedBy !== view.requestedBy
          && !isExpiredByDatabaseClock(view);
        if (!exactAndUsable) {
          discardPendingStart();
          setApprovalId('');
          setApprovalReceipt('');
          setApproval(null);
          setError('Сохранённое подтверждение больше не подходит для этого плана. Получите новое решение проверяющего.');
          return;
        }
        setApproval(view);
        setApprovalId(view.approvalId);
        setApprovalReceipt(view.serverReceiptRef);
        setError('');
      })
      .catch((failure) => {
        if (!active) return;
        setError(failure instanceof Error
          ? failure.message
          : 'Не удалось заново проверить решение проверяющего');
      });
    return () => { active = false; };
  }, [
    client,
    discardPendingStart,
    plan?.planHash,
    plan?.risk,
    plan?.status,
    planMatchesDraft,
    scope.projectId,
    scope.sessionId,
    scope.tenantId,
    scope.workspaceId,
  ]);

  const requestApproval = () => {
    if (!plan || plan.status !== 'READY' || plan.risk !== 'DANGEROUS') return;
    if (!pendingApproval.current || pendingApproval.current.planHash !== plan.planHash) {
      pendingApproval.current = {
        planHash: plan.planHash,
        request: {
          scope,
          approvalId: newId(),
          planHash: plan.planHash,
          idempotencyKey: `j8-approval-request-${newId()}`,
        },
      };
    }
    const exact = pendingApproval.current.request;
    runApprovalAction('approval-request', exact.approvalId, () => client.requestApproval(scope.sessionId, exact)
      .then((view) => {
        pendingApproval.current = null;
        return view;
      }));
  };

  const refreshApproval = () => {
    if (!approvalId.trim()) {
      setError('Укажите номер запроса подтверждения');
      return;
    }
    const exactApprovalId = approvalId.trim();
    runApprovalAction(
      'approval-refresh', exactApprovalId,
      () => client.findApproval(scope, exactApprovalId),
    );
  };

  const decideApproval = (decision: 'approve' | 'reject') => {
    if (!plan || !approvalId.trim() || !approvalReason.trim()) {
      setError('Для решения нужны номер запроса и причина');
      return;
    }
    if (!approvalCanBeDecided) {
      setError('Сначала получите с сервера действующий запрос для текущего плана');
      return;
    }
    const fingerprint = [
      approvalId.trim(), decision, plan.planHash, approvalReason.trim(),
    ].join('|');
    if (!pendingDecision.current || pendingDecision.current.fingerprint !== fingerprint) {
      pendingDecision.current = {
        fingerprint,
        request: {
          scope,
          decisionId: newId(),
          planHash: plan.planHash,
          reason: approvalReason.trim(),
          idempotencyKey: `j8-approval-${decision}-${newId()}`,
        },
      };
    }
    const exact = pendingDecision.current.request;
    const exactApprovalId = approvalId.trim();
    runApprovalAction(`approval-${decision}`, exactApprovalId, () => (
      decision === 'approve'
        ? client.approveApproval(scope.sessionId, exactApprovalId, exact)
        : client.rejectApproval(scope.sessionId, exactApprovalId, exact)
    ).then((view) => {
      pendingDecision.current = null;
      return view;
    }));
  };

  const renewJ1PublishApproval = () => {
    if (!j1PublishPause) return;
    if (j1PublishPause.approvalState !== 'EXPIRED' && j1PublishPause.approvalState !== 'MISSING') {
      setError('Новый запрос можно создавать только после истечения или отсутствия текущего запроса');
      return;
    }
    if (!pendingJ1Renewal.current || pendingJ1Renewal.current.pauseId !== j1PublishPause.pauseId) {
      pendingJ1Renewal.current = {
        pauseId: j1PublishPause.pauseId,
        idempotencyKey: `j1-publish-renew-${newId()}`,
      };
    }
    const exact = pendingJ1Renewal.current;
    runJ1PauseAction('j1-renew', j1PublishPause.pauseId, () => (
      client.renewJ1PublishApproval(scope, exact.pauseId, exact.idempotencyKey)
        .then((view) => {
          pendingJ1Renewal.current = null;
          return view;
        })
    ));
  };

  const decideJ1PublishApproval = (decision: 'approve' | 'reject') => {
    if (!j1PublishPause || !j1ApprovalReason.trim()) {
      setError('Для решения по публикации нужна причина');
      return;
    }
    if (!j1PauseCanBeDecided) {
      setError('Сначала получите действующее ожидающее решение с сервера');
      return;
    }
    const fingerprint = [
      j1PublishPause.pauseId,
      j1PublishPause.approvalId,
      decision,
      j1ApprovalReason.trim(),
    ].join('|');
    if (!pendingJ1Decision.current || pendingJ1Decision.current.fingerprint !== fingerprint) {
      pendingJ1Decision.current = {
        fingerprint,
        idempotencyKey: `j1-publish-${decision}-${newId()}`,
      };
    }
    const exact = pendingJ1Decision.current;
    const pause = j1PublishPause;
    runJ1PauseAction(`j1-${decision}`, pause.pauseId, () => (
      decision === 'approve'
        ? client.approveJ1PublishApproval(
          scope, pause.pauseId, pause.approvalId, j1ApprovalReason.trim(), exact.idempotencyKey,
        )
        : client.rejectJ1PublishApproval(
          scope, pause.pauseId, pause.approvalId, j1ApprovalReason.trim(), exact.idempotencyKey,
        )
    ).then((view) => {
      pendingJ1Decision.current = null;
      return view;
    }));
  };

  const renewJ2CiApproval = () => {
    if (!j2CiPause || !activeJ2RunId) return;
    if (j2CiPause.approvalState !== 'EXPIRED') {
      setError('Новый запрос можно создавать только после истечения текущего запроса');
      return;
    }
    if (!pendingJ2Renewal.current || pendingJ2Renewal.current.pauseId !== j2CiPause.pauseId) {
      pendingJ2Renewal.current = {
        pauseId: j2CiPause.pauseId,
        idempotencyKey: `j2-ci-renew-${newId()}`,
      };
    }
    const exact = pendingJ2Renewal.current;
    runJ2PauseAction('j2-renew', activeJ2RunId, exact.pauseId, () => (
      client.renewJ2CiApproval(scope, exact.pauseId, exact.idempotencyKey)
        .then((view) => {
          pendingJ2Renewal.current = null;
          return view;
        })
    ));
  };

  const decideJ2CiApproval = (decision: 'approve' | 'reject') => {
    if (!j2CiPause || !activeJ2RunId || !j2ApprovalReason.trim()) {
      setError('Для решения по запуску проверок нужна причина');
      return;
    }
    if (!j2PauseCanBeDecided) {
      setError('Сначала получите действующий ожидающий запрос с сервера');
      return;
    }
    const fingerprint = [
      j2CiPause.pauseId,
      j2CiPause.approvalId,
      decision,
      j2ApprovalReason.trim(),
    ].join('|');
    if (!pendingJ2Decision.current || pendingJ2Decision.current.fingerprint !== fingerprint) {
      pendingJ2Decision.current = {
        fingerprint,
        idempotencyKey: `j2-ci-${decision}-${newId()}`,
      };
    }
    const exact = pendingJ2Decision.current;
    const pause = j2CiPause;
    runJ2PauseAction(`j2-${decision}`, activeJ2RunId, pause.pauseId, () => (
      decision === 'approve'
        ? client.approveJ2CiApproval(
          scope, pause.pauseId, pause.approvalId, j2ApprovalReason.trim(), exact.idempotencyKey,
        )
        : client.rejectJ2CiApproval(
          scope, pause.pauseId, pause.approvalId, j2ApprovalReason.trim(), exact.idempotencyKey,
        )
    ).then((view) => {
      pendingJ2Decision.current = null;
      return view;
    }));
  };

  const synchronize = () => {
    if (!snapshot?.activeRun) return;
    const runId = snapshot.activeRun.runId;
    if (!pendingSynchronization.current
      || pendingSynchronization.current.runId !== runId) {
      pendingSynchronization.current = {
        runId,
        request: {
          scope,
          runId,
          idempotencyKey: `j8-sync-${newId()}`,
          requestedAt: now(),
        },
      };
    }
    const exact = pendingSynchronization.current.request;
    runAction('sync', () => client.synchronizeRun(scope.sessionId, exact)
      .then((result) => {
        pendingSynchronization.current = null;
        return result;
      }));
  };

  const reconnect = () => runAction('reconnect', () => client.reconnect(scope)
    .then((restored) => {
      setIntent(restored.intent);
      setObjective(restored.latestPlan?.objective || '');
      return restored;
    }));

  const changeObjective = (value: string) => {
    setError('');
    setObjective(value);
    if (plan && value.trim() !== plan.objective) {
      discardPendingStart();
      resetApprovalCoordinates();
    }
  };

  const keepPendingStartUntilPlanIsRechecked = useCallback(() => {
    const stored = pendingStart.current || peekPendingStartCommand(scope);
    if (!plan || stored?.request.planHash !== plan.planHash) return false;
    pendingStart.current = stored;
    return true;
  }, [plan?.planHash, scope]);

  const changeJ1RequirementContext = useCallback((claim: ContextClaim | null) => {
    setJ1RequirementClaim(claim);
    setShownPlanContextFingerprint('');
    pendingPlan.current = null;
    pendingClarification.current = null;
    if (!keepPendingStartUntilPlanIsRechecked()) discardPendingStart();
  }, [discardPendingStart, keepPendingStartUntilPlanIsRechecked]);

  const changeJ3RunContext = useCallback((claim: ContextClaim | null) => {
    setJ3RunContextClaim(claim);
    setShownPlanContextFingerprint('');
    pendingPlan.current = null;
    pendingClarification.current = null;
    if (!keepPendingStartUntilPlanIsRechecked()) discardPendingStart();
  }, [discardPendingStart, keepPendingStartUntilPlanIsRechecked]);

  const changeJ4Context = useCallback((claims: ContextClaim[]) => {
    setJ4ContextClaims(claims);
    setShownPlanContextFingerprint('');
    pendingPlan.current = null;
    pendingClarification.current = null;
    if (!keepPendingStartUntilPlanIsRechecked()) discardPendingStart();
  }, [discardPendingStart, keepPendingStartUntilPlanIsRechecked]);

  const changeJ5Context = useCallback((claims: ContextClaim[]) => {
    setJ5ContextClaims(claims);
    setShownPlanContextFingerprint('');
    pendingPlan.current = null;
    pendingClarification.current = null;
    if (!keepPendingStartUntilPlanIsRechecked()) discardPendingStart();
  }, [discardPendingStart, keepPendingStartUntilPlanIsRechecked]);

  const changeJ6Context = useCallback((claims: ContextClaim[]) => {
    setJ6ContextClaims(claims);
    setShownPlanContextFingerprint('');
    pendingPlan.current = null;
    pendingClarification.current = null;
    if (!keepPendingStartUntilPlanIsRechecked()) discardPendingStart();
  }, [discardPendingStart, keepPendingStartUntilPlanIsRechecked]);

  const changeJ7Context = useCallback((claims: ContextClaim[]) => {
    setJ7ContextClaims(claims);
    setShownPlanContextFingerprint('');
    pendingPlan.current = null;
    pendingClarification.current = null;
    if (!keepPendingStartUntilPlanIsRechecked()) discardPendingStart();
  }, [discardPendingStart, keepPendingStartUntilPlanIsRechecked]);

  const changeGitReference = (
    value: string,
    current: string,
    update: (next: string) => void,
  ) => {
    setError('');
    update(value);
    if (value !== current) {
      setChangeSetCapture(null);
      pendingChangeSetCapture.current = null;
      pendingPlan.current = null;
      pendingClarification.current = null;
      discardPendingStart();
    }
  };

  const changeApprovalId = (value: string) => {
    setError('');
    if (value !== approvalId) {
      setApproval(null);
      setApprovalReceipt('');
      setApprovalReason('');
      discardPendingStart();
      pendingDecision.current = null;
    }
    setApprovalId(value);
  };

  const changeClarification = (
    question: ClarificationQuestion,
    field: keyof ClarificationInput,
    value: string,
  ) => setClarifications((current) => ({
    ...current,
    [question.questionId]: {
      answer: '', artifactRef: '', receiptRef: '',
      ...current[question.questionId],
      [field]: value,
    },
  }));

  return (
    <section className={styles.assistant} aria-label="Надёжный помощник тестировщика">
      <header className={styles.header}>
        <div><h2>Помощник тестировщика</h2><p>Выберите задачу, сначала изучите план и только затем отдельно запустите выполнение.</p></div>
        <button type="button" className={styles.secondary} onClick={reconnect} disabled={Boolean(pending)}>
          <RefreshCw size={15} /> Восстановить после переподключения
        </button>
      </header>

      <QaIntentPicker value={intent} disabled={Boolean(snapshot)} onChange={setIntent} />

      {intent === 'J2_CHANGE_TO_REGRESSION'
        && !snapshot?.activeRun
        && (!plan || changeSetQuestionPresent) && (
        <section className={styles.card} aria-label="Точный набор изменений J2">
          <div className={styles.cardTitle}>
            <ListChecks size={18} />
            <div>
              <h3>Какие версии кода сравнить?</h3>
              <span>Укажите только две ссылки Git. Сервер сам получит коммиты, сохранит доказательство и подставит его в план.</span>
            </div>
          </div>
          <div className={styles.question}>
            <label>
              <span>Исходная версия</span>
              <input
                aria-label="Исходная версия Git"
                value={changeSetBaseRef}
                onChange={(event) => changeGitReference(
                  event.target.value,
                  changeSetBaseRef,
                  setChangeSetBaseRef,
                )}
                placeholder="main"
                disabled={changeSetCaptureLoading || Boolean(pending)}
              />
            </label>
            <label>
              <span>Целевая версия</span>
              <input
                aria-label="Целевая версия Git"
                value={changeSetHeadRef}
                onChange={(event) => changeGitReference(
                  event.target.value,
                  changeSetHeadRef,
                  setChangeSetHeadRef,
                )}
                placeholder="HEAD"
                disabled={changeSetCaptureLoading || Boolean(pending)}
              />
            </label>
          </div>
          <button
            type="button"
            className={styles.secondary}
            onClick={captureChangeSet}
            disabled={changeSetCaptureLoading || Boolean(pending)}
          >
            <RefreshCw size={15} />
            {changeSetCaptureLoading
              ? 'Проверяем версии…'
              : captureIsPending(changeSetCapture)
                ? 'Проверить состояние захвата'
                : changeSetCapture?.status === 'SUCCEEDED'
                  ? 'Набор изменений готов'
                  : changeSetCapture
                    ? 'Повторить захват'
                    : 'Зафиксировать набор изменений'}
          </button>
          {changeSetCapture && (
            <div className={styles.approvalSummary} role="status">
              <strong>Состояние: {captureStatusLabel[changeSetCapture.status]}</strong>
              {changeSetCapture.baseCommit && (
                <span>Исходный коммит: <code>{changeSetCapture.baseCommit}</code></span>
              )}
              {changeSetCapture.headCommit && (
                <span>Целевой коммит: <code>{changeSetCapture.headCommit}</code></span>
              )}
              {changeSetCapture.status === 'SUCCEEDED' && (
                <span>Проверенная ссылка будет добавлена в план автоматически.</span>
              )}
              {changeSetCapture.status !== 'SUCCEEDED'
                && !captureIsPending(changeSetCapture) && (
                <em>{captureFailureMessage(changeSetCapture.failureCode)}</em>
              )}
            </div>
          )}
        </section>
      )}

      <label className={styles.objective}>
        <span>Цель</span>
        <textarea value={objective} onChange={(event) => changeObjective(event.target.value)} placeholder="Что именно нужно проверить?" disabled={Boolean(pending)} />
      </label>
      {intent === 'J1_REQUIREMENTS_TO_TESTS' && !snapshot?.activeRun && (
        <J1RequirementContextForm
          key={`${scope.workspaceId}:${scope.sessionId}`}
          scope={scope}
          client={client}
          disabled={Boolean(pending)}
          onContextChange={changeJ1RequirementContext}
        />
      )}
      {intent === 'J3_FAILURE_TO_DEFECT' && !snapshot?.activeRun && (
        <J3RunContextPicker
          scope={scope}
          client={client}
          disabled={Boolean(pending)}
          onContextChange={changeJ3RunContext}
        />
      )}
      {intent === 'J4_EXPLORATORY_UI' && !snapshot?.activeRun && (
        <J4ExplorationContextForm
          scope={scope}
          client={client}
          objective={objective}
          disabled={Boolean(pending)}
          onContextChange={changeJ4Context}
        />
      )}
      {intent === 'J5_API_ACCESS_SECURITY' && !snapshot?.activeRun && (
        <J5SecurityContextForm
          key={`${scope.workspaceId}:${scope.sessionId}`}
          scope={scope}
          client={client}
          disabled={Boolean(pending)}
          onContextChange={changeJ5Context}
        />
      )}
      {intent === 'J6_SAFE_TEST_DATA' && !snapshot?.activeRun && (
        <J6TestDataContextForm
          scope={scope}
          client={client}
          disabled={Boolean(pending)}
          onContextChange={changeJ6Context}
        />
      )}
      {intent === 'J7_RELEASE_READINESS' && !snapshot?.activeRun && (
        <J7ReleaseContextForm
          key={`${scope.workspaceId}:${scope.sessionId}`}
          scope={scope}
          client={client}
          disabled={Boolean(pending)}
          onContextChange={changeJ7Context}
        />
      )}
      {!snapshot?.activeRun && (
        <button
          type="button"
          className={styles.primary}
          onClick={showPlan}
          disabled={Boolean(pending)
            || (intent === 'J1_REQUIREMENTS_TO_TESTS' && !j1ContextReady)
            || (intent === 'J2_CHANGE_TO_REGRESSION' && !changeSetReady)
            || (intent === 'J3_FAILURE_TO_DEFECT' && !j3RunContextClaim)
            || (intent === 'J4_EXPLORATORY_UI' && !j4ContextReady)
            || (intent === 'J5_API_ACCESS_SECURITY' && !j5ContextReady)
            || (intent === 'J6_SAFE_TEST_DATA' && !j6ContextReady)
            || (intent === 'J7_RELEASE_READINESS' && !j7ContextReady)}
        >
          <ListChecks size={16} /> {pending === 'plan' ? 'Готовим план…' : 'Показать план'}
        </button>
      )}

      {plan && <QaPlanPreview plan={plan} />}
      {plan && !planMatchesDraft && (
        <div className={styles.warning} role="status">
          <AlertTriangle size={16} /> Цель изменена. Получите новый план перед запросом подтверждения или запуском.
        </div>
      )}

      {questions.length > 0 && (
        <section className={styles.card} aria-label="Уточняющие вопросы">
          <h3>Что нужно уточнить</h3>
          <p className={styles.note}>Ответы только обновляют план. Они никогда не запускают выполнение.</p>
          {questions.map((question) => (
            <div key={question.questionId} className={styles.question}>
              <strong>{question.prompt}</strong>
              <label><span>Ответ</span><input aria-label={`Ответ: ${question.prompt}`} value={clarifications[question.questionId]?.answer || ''} onChange={(event) => changeClarification(question, 'answer', event.target.value)} disabled={Boolean(pending)} /></label>
              {question.contextKind === 'REQUIREMENT_SNAPSHOT' ? (
                <p className={styles.note}>
                  Проверенный снимок выбранного требования подставится автоматически; служебные UUID вводить не нужно.
                </p>
              ) : question.contextKind === 'CHANGE_SET' ? (
                <p className={styles.note}>
                  Источник и серверная квитанция подставятся автоматически после фиксации набора изменений Git.
                </p>
              ) : question.contextKind === 'TEST_RUN_RECEIPT' ? (
                <p className={styles.note}>
                  Официальный прогон выбирается выше; проверенная квитанция подставится автоматически.
                </p>
              ) : question.contextKind === 'OPENAPI_SNAPSHOT'
                || question.contextKind === 'CODE_SNAPSHOT'
                || question.contextKind === 'ACCESS_POLICY'
                || (question.contextKind === 'ALLOWED_ENVIRONMENT'
                  && intent === 'J5_API_ACCESS_SECURITY') ? (
                <p className={styles.note}>
                  API, код, правила доступа и разрешённая среда подставятся только из проверенного серверного снимка J5.
                </p>
              ) : question.contextKind === 'EXPLORATION_CHARTER'
                || question.contextKind === 'ALLOWED_ENVIRONMENT' ? (
                <p className={styles.note}>
                  Хартия и разрешённая среда подставятся автоматически после серверной проверки границ.
                </p>
              ) : question.contextKind === 'RELEASE_CANDIDATE'
                || question.contextKind === 'QUALITY_EVIDENCE' ? (
                <p className={styles.note}>
                  Кандидат и доказательства качества подставятся из сохранённого серверного снимка выпуска.
                </p>
              ) : (
                <>
                  <label><span>Проверенный источник</span><input aria-label={`Источник: ${question.prompt}`} value={clarifications[question.questionId]?.artifactRef || ''} onChange={(event) => changeClarification(question, 'artifactRef', event.target.value)} disabled={Boolean(pending)} /></label>
                  <label><span>Серверная квитанция</span><input aria-label={`Квитанция: ${question.prompt}`} value={clarifications[question.questionId]?.receiptRef || ''} onChange={(event) => changeClarification(question, 'receiptRef', event.target.value)} disabled={Boolean(pending)} /></label>
                </>
              )}
            </div>
          ))}
          <button type="button" className={styles.secondary} onClick={answerQuestions} disabled={Boolean(pending)}>Отправить уточнения</button>
        </section>
      )}

      {plan?.status === 'READY' && planMatchesDraft && !snapshot?.activeRun && (
        <section className={styles.runBox} aria-label="Отдельный запуск">
          <div><Play size={18} /><div><strong>План ещё не запущен</strong><span>Нажатие ниже создаст настоящий долговечный запуск.</span></div></div>
          {plan.risk === 'DANGEROUS' && (
            <>
              <div className={styles.warning}><AlertTriangle size={16} /> Опасные действия разрешены только по проверенной серверной квитанции.</div>
              <div className={styles.approvalActions}>
                <button type="button" className={styles.secondary} onClick={requestApproval} disabled={Boolean(pending) || approvalRequestIsActive}>
                  {pending === 'approval-request' ? 'Создаём запрос…' : 'Запросить независимое подтверждение'}
                </button>
                <button type="button" className={styles.secondary} onClick={refreshApproval} disabled={Boolean(pending) || !approvalId.trim()}>
                  Проверить решение
                </button>
              </div>
              <label><span>Номер запроса подтверждения</span><input aria-label="Номер запроса подтверждения" value={approvalId} onChange={(event) => changeApprovalId(event.target.value)} disabled={Boolean(pending)} /></label>
              <label><span>Подтверждение решения</span><input aria-label="Подтверждение решения" value={approvalReceipt} readOnly placeholder="Появится только после решения другого проверяющего" /></label>
              {approval && (
                <div className={styles.approvalSummary} role="status">
                  <strong>Состояние: {approval.status}</strong>
                  <span>Запросил: {approval.requestedBy}</span>
                  {approval.decidedBy && <span>Решил: {approval.decidedBy}</span>}
                  <span>Действует до: {new Date(approval.expiresAt).toLocaleString('ru-RU')}</span>
                  {approvalExpired && <em>Срок действия истёк</em>}
                </div>
              )}
              <p className={styles.note}>Решение должен принять другой пользователь. После решения автор запроса нажимает «Проверить решение».</p>
              <label><span>Причина решения независимого проверяющего</span><input aria-label="Причина решения" value={approvalReason} onChange={(event) => setApprovalReason(event.target.value)} disabled={Boolean(pending)} /></label>
              <div className={styles.approvalActions}>
                <button type="button" className={styles.secondary} onClick={() => decideApproval('approve')} disabled={Boolean(pending) || !approvalCanBeDecided}>
                  Подтвердить как независимый проверяющий
                </button>
                <button type="button" className={styles.secondary} onClick={() => decideApproval('reject')} disabled={Boolean(pending) || !approvalCanBeDecided}>
                  Отклонить
                </button>
              </div>
            </>
          )}
          <button type="button" className={styles.danger} onClick={startRun} disabled={Boolean(pending)}>
            <Play size={16} /> {pending === 'run' ? 'Запускаем…' : 'Запустить настоящий процесс'}
          </button>
        </section>
      )}

      {snapshot?.activeRun && (
        <>
          <QaRunProgress snapshot={snapshot} />
          {activeJ3RunId && (
            <J3JourneyPausePanel
              scope={scope}
              assistantRunId={activeJ3RunId}
              client={client}
              disabled={Boolean(pending)}
              onError={setError}
            />
          )}
          {activeJ1RunId && j1PauseLoading && (
            <div className={styles.warning} role="status">
              <RefreshCw size={16} /> Проверяем, появилось ли подтверждение публикации тест-кейсов.
            </div>
          )}
          {j1PublishPause && (
            <section className={styles.card} aria-label="Подтверждение публикации тестов J1">
              <div className={styles.cardTitle}>
                <ListChecks size={18} />
                <div>
                  <h3>Подтверждение публикации тест-кейсов</h3>
                  <span>{j1ApprovalStateLabel[j1PublishPause.approvalState]}</span>
                </div>
              </div>
              <div className={styles.approvalSummary} role="status">
                <strong>Состояние: {j1PublishPause.approvalState}</strong>
                <span>Запросил: {j1PublishPause.requestedBy}</span>
                {j1PublishPause.decidedBy && <span>Решил: {j1PublishPause.decidedBy}</span>}
                <span>Действует до: {new Date(j1PublishPause.expiresAt).toLocaleString('ru-RU')}</span>
                {j1PauseExpired && <em>Срок действия истёк по времени базы данных</em>}
              </div>
              {j1PauseCanBeDecided && (
                <>
                  <p className={styles.note}>
                    Решение должен принять другой доверенный пользователь. Сервер проверяет это правило,
                    точную область и текущую версию набора тестов повторно.
                  </p>
                  <label>
                    <span>Причина решения по публикации</span>
                    <input
                      aria-label="Причина решения по публикации"
                      value={j1ApprovalReason}
                      onChange={(event) => setJ1ApprovalReason(event.target.value)}
                      disabled={Boolean(pending)}
                    />
                  </label>
                  <div className={styles.approvalActions}>
                    <button
                      type="button"
                      className={styles.secondary}
                      onClick={() => decideJ1PublishApproval('approve')}
                      disabled={Boolean(pending)}
                    >
                      Подтвердить публикацию тестов
                    </button>
                    <button
                      type="button"
                      className={styles.secondary}
                      onClick={() => decideJ1PublishApproval('reject')}
                      disabled={Boolean(pending)}
                    >
                      Отклонить публикацию тестов
                    </button>
                  </div>
                </>
              )}
              {(j1PublishPause.approvalState === 'EXPIRED' || j1PublishPause.approvalState === 'MISSING') && (
                <div className={styles.approvalActions}>
                  <button
                    type="button"
                    className={styles.secondary}
                    onClick={renewJ1PublishApproval}
                    disabled={Boolean(pending)}
                  >
                    Создать новый запрос подтверждения
                  </button>
                </div>
              )}
              {j1PublishPause.approvalState === 'REJECTED' && (
                <div className={styles.warning} role="status">
                  <AlertTriangle size={16} /> Публикация отклонена. Для изменения набора тестов нужен новый запуск J1.
                </div>
              )}
              {j1PublishPause.approvalState === 'APPROVED' && (
                <p className={styles.note}>
                  Сервер возобновил точную задачу публикации. Обновите настоящий ход, чтобы увидеть квитанцию TMS.
                </p>
              )}
            </section>
          )}
          {activeJ2RunId && j2PauseLoading && (
            <div className={styles.warning} role="status">
              <RefreshCw size={16} /> Проверяем запрос подтверждения запуска регрессионных тестов.
            </div>
          )}
          {j2CiPause && (
            <section className={styles.card} aria-label="Подтверждение запуска проверок J2">
              <div className={styles.cardTitle}>
                <ListChecks size={18} />
                <div>
                  <h3>Подтверждение запуска регрессионных тестов</h3>
                  <span>{j2ApprovalStateLabel[j2CiPause.approvalState]}</span>
                </div>
              </div>
              <div className={styles.approvalSummary} role="status">
                <strong>Состояние: {j2CiPause.approvalState}</strong>
                <span>Запросил: {j2CiPause.requestedBy}</span>
                {j2CiPause.decidedBy && <span>Решил: {j2CiPause.decidedBy}</span>}
                <span>Действует до: {new Date(j2CiPause.expiresAt).toLocaleString('ru-RU')}</span>
                {j2PauseExpired && <em>Срок действия истёк по времени базы данных</em>}
              </div>
              <div>
                <strong>Выбранные регрессионные тесты</strong>
                {j2CiPause.selectedTestIds.length === 0 ? (
                  <p className={styles.note}>Сервер не передал ни одного выбранного теста. Запуск не разрешён.</p>
                ) : (
                  <ol className={styles.timeline} aria-label="Выбранные регрессионные тесты">
                    {j2CiPause.selectedTestIds.map((testId, index) => (
                      <li key={testId}>
                        <span>{index + 1}</span>
                        <div><strong>{testId}</strong></div>
                      </li>
                    ))}
                  </ol>
                )}
              </div>
              {j2PauseCanBeDecided && (
                <>
                  <p className={styles.note}>
                    Решение должен принять другой доверенный пользователь. Сервер повторно проверит
                    точную рабочую область, оценку изменения, набор тестов и настройки запуска.
                  </p>
                  <label>
                    <span>Причина решения по запуску проверок</span>
                    <input
                      aria-label="Причина решения по запуску проверок"
                      value={j2ApprovalReason}
                      onChange={(event) => setJ2ApprovalReason(event.target.value)}
                      disabled={Boolean(pending)}
                    />
                  </label>
                  <div className={styles.approvalActions}>
                    <button
                      type="button"
                      className={styles.secondary}
                      onClick={() => decideJ2CiApproval('approve')}
                      disabled={Boolean(pending)}
                    >
                      Подтвердить запуск выбранных тестов
                    </button>
                    <button
                      type="button"
                      className={styles.secondary}
                      onClick={() => decideJ2CiApproval('reject')}
                      disabled={Boolean(pending)}
                    >
                      Отклонить запуск выбранных тестов
                    </button>
                  </div>
                  <div className={styles.warning} role="status">
                    <AlertTriangle size={16} /> Автоматический запуск проверок ещё не разрешён.
                  </div>
                </>
              )}
              {j2CiPause.approvalState === 'EXPIRED' && (
                <div className={styles.approvalActions}>
                  <button
                    type="button"
                    className={styles.secondary}
                    onClick={renewJ2CiApproval}
                    disabled={Boolean(pending)}
                  >
                    Создать новый запрос подтверждения запуска
                  </button>
                </div>
              )}
              {j2CiPause.approvalState === 'REJECTED' && (
                <div className={styles.warning} role="status">
                  <AlertTriangle size={16} /> Запуск выбранных тестов отклонён. Решение сохранено и не скрыто.
                </div>
              )}
              {j2CiPause.approvalState === 'APPROVED' && (
                <p className={styles.note}>
                  Сервер разрешил и возобновил точный запуск проверок. Обновите настоящий ход,
                  чтобы увидеть проверенную квитанцию выполнения.
                </p>
              )}
            </section>
          )}
          {activeJ4RunId && j4FindingReviewLoading && !j4FindingReview && (
            <div className={styles.warning} role="status">
              <RefreshCw size={16} /> Проверяем, сформирован ли точный набор находок для ручного решения.
            </div>
          )}
          {activeJ4RunId && j4FindingReview && (
            <J4FindingReviewPanel
              scope={scope}
              assistantRunId={activeJ4RunId}
              pause={j4FindingReview}
              client={client}
              disabled={Boolean(pending)}
              onPauseChange={(view) => acceptJ4FindingReview(view, activeJ4RunId)}
              onError={setError}
            />
          )}
          {activeJ5RunId && snapshot.state === 'RUNNING' && (
            <J5DangerousApprovalPanel
              key={`${scope.workspaceId}:${scope.sessionId}:${activeJ5RunId}`}
              scope={scope}
              assistantRunId={activeJ5RunId}
              client={client}
              disabled={Boolean(pending)}
              onResolved={() => synchronize()}
            />
          )}
          {activeJ7RunId && (
            <J7ReleaseReviewPanel
              key={`${scope.workspaceId}:${scope.sessionId}:${activeJ7RunId}`}
              scope={scope}
              assistantRunId={activeJ7RunId}
              client={client}
              disabled={Boolean(pending)}
              onReviewResolved={() => synchronize()}
              onError={setError}
            />
          )}
          {snapshot.state === 'RUNNING' && (
            <button type="button" className={styles.primary} onClick={synchronize} disabled={Boolean(pending)}>
              <RefreshCw size={16} /> {pending === 'sync' ? 'Получаем события…' : 'Обновить настоящий ход'}
            </button>
          )}
        </>
      )}

      {error && <div className={styles.error} role="alert">{error}</div>}
      <footer>{selectedOption.journeyCode} · область закреплена за текущими проектом, сессией и рабочим окружением</footer>
    </section>
  );
};

export default QaAssistantPanel;
