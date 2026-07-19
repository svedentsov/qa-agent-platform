import React, { useCallback, useEffect, useRef, useState } from 'react';
import { AlertTriangle, CheckCircle2, RefreshCw, ShieldCheck, XCircle } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import { J7_JOURNEY_SOURCES } from './J7ReleaseContextForm';
import type {
  J7ReleaseContextCaptureView,
  J7ReleaseOutcome,
  J7ReviewState,
  J7ReviewView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';
import styles from './QaAssistantPanel.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ZERO_UUID = '00000000-0000-0000-0000-000000000000';
const HASH_PATTERN = /^[0-9a-f]{64}$/;
const REVISION_PATTERN = /^(?:[0-9a-f]{40}|[0-9a-f]{64})$/;
const OUTCOMES: J7ReleaseOutcome[] = ['GO', 'NO_GO', 'CONDITIONAL', 'NOT_EVALUATED'];
const STATES: J7ReviewState[] = ['PENDING', 'ACKNOWLEDGED', 'REJECTED', 'EXPIRED'];

const exactUuid = (value?: string | null) => Boolean(
  value && value !== ZERO_UUID && UUID_PATTERN.test(value),
);
const dateValue = (value?: string | null) => (value ? Date.parse(value) : Number.NaN);

const outcomeLabel: Record<J7ReleaseOutcome, string> = {
  GO: 'Можно выпускать',
  NO_GO: 'Выпуск заблокирован',
  CONDITIONAL: 'Условно готов: есть известные неблокирующие замечания',
  NOT_EVALUATED: 'Решение не получено',
};

const stateLabel: Record<J7ReviewState, string> = {
  PENDING: 'Ожидается решение независимого QA-лида',
  ACKNOWLEDGED: 'QA-лид подтвердил ознакомление с точным решением',
  REJECTED: 'QA-лид отклонил решение',
  EXPIRED: 'Срок независимой проверки истёк',
};

const reviewFailureMessage = (failure: unknown, fallback: string) => {
  const raw = failure instanceof Error ? failure.message : fallback;
  if (raw.includes('J7_REVIEW_SCOPE_MISMATCH')) {
    return 'Сервер вернул проверку решения для другой рабочей области.';
  }
  if (raw.includes('J7_TRUSTED_REVIEWER_IDENTITY_REQUIRED')) {
    return 'Сервер не подтвердил учётную запись независимого QA-лида.';
  }
  if (raw.includes('requires another unexpired QA lead')
    || raw.includes('Access Denied')
    || raw.includes('AccessDenied')) {
    return 'Нужен другой пользователь с ролью QA-лида, а срок проверки не должен быть истёкшим.';
  }
  if (raw.includes('J7_REVIEW_REQUEST_NOT_FOUND')) {
    return 'Запрос независимой проверки больше не найден.';
  }
  return raw;
};

const validateReleaseContext = (
  value: J7ReleaseContextCaptureView,
  scope: QaAssistantScope,
) => {
  const sources = Array.isArray(value?.sourceRuns) ? value.sourceRuns : [];
  const claims = Array.isArray(value?.contextClaims) ? value.contextClaims : [];
  const createdAt = dateValue(value?.createdAt);
  const completedAt = dateValue(value?.completedAt);
  if (!value
    || !exactUuid(value.captureId)
    || value.workspaceId !== scope.workspaceId
    || !value.releaseId?.trim()
    || !value.releaseVersion?.trim()
    || !value.candidateId?.trim()
    || !value.environment?.trim()
    || !REVISION_PATTERN.test(value.sourceRevision)
    || !HASH_PATTERN.test(value.sourceReceiptSetHash)
    || value.asOf !== value.createdAt
    || dateValue(value.asOf) !== createdAt
    || !Number.isFinite(createdAt)
    || !Number.isFinite(completedAt)
    || completedAt < createdAt
    || sources.length !== J7_JOURNEY_SOURCES.length
    || sources.some((item) => !J7_JOURNEY_SOURCES.includes(item.source)
      || !exactUuid(item.runId)
      || !Number.isFinite(dateValue(item.completedAt))
      || dateValue(item.completedAt) > dateValue(value.asOf))
    || new Set(sources.map((item) => item.source)).size !== J7_JOURNEY_SOURCES.length
    || new Set(sources.map((item) => item.runId)).size !== J7_JOURNEY_SOURCES.length
    || claims.length !== 2
    || claims.map((claim) => claim.kind).sort().join('|')
      !== 'QUALITY_EVIDENCE|RELEASE_CANDIDATE'
    || claims.some((claim) => claim.schemaVersion !== 1
      || !exactUuid(claim.artifactRef)
      || !exactUuid(claim.evidenceReceiptRef)
      || claim.artifactRef === claim.evidenceReceiptRef)
    || new Set(claims.flatMap((claim) => [
      claim.artifactRef, claim.evidenceReceiptRef,
    ])).size !== 4) {
    throw new Error('Сервер вернул повреждённый снимок выпуска J7');
  }
  return value;
};

const validateReview = (
  value: J7ReviewView,
  scope: QaAssistantScope,
  expectedRequestId?: string,
) => {
  const request = value?.request;
  const requestedAt = dateValue(request?.requestedAt);
  const expiresAt = dateValue(request?.expiresAt);
  const databaseNow = dateValue(value?.databaseNow);
  const identifiers = request ? [
    request.requestId, request.reviewId, request.decisionId, request.snapshotId,
    request.workspaceId, request.releaseRunId, request.decisionStepId,
    request.publicationStepId, request.publicationTaskId,
  ] : [];
  const hashes = request ? [
    request.decisionHash, request.snapshotHash, request.requestHash,
  ] : [];
  const terminal = value?.state === 'ACKNOWLEDGED' || value?.state === 'REJECTED';
  const terminalReceiptMatches = terminal
    && exactUuid(value.authorityDecisionId)
    && value.reviewerSubject?.trim()
    && Number.isFinite(dateValue(value.reviewedAt))
    && typeof value.serverReceiptId === 'string'
    && value.serverReceiptId === `j7-review-authority:${value.authorityDecisionId}`
    && HASH_PATTERN.test(value.serverReceiptHash || '');

  if (!value || !request
    || !identifiers.every(exactUuid)
    || (expectedRequestId && request.requestId !== expectedRequestId)
    || request.workspaceId !== scope.workspaceId
    || value.tenantId !== scope.tenantId
    || value.projectId !== scope.projectId
    || value.sessionId !== scope.sessionId
    || !OUTCOMES.includes(request.reviewedOutcome)
    || !STATES.includes(value.state)
    || !hashes.every((hash) => HASH_PATTERN.test(hash))
    || !request.requestedBy?.trim()
    || !Number.isFinite(requestedAt)
    || !Number.isFinite(expiresAt)
    || !Number.isFinite(databaseNow)
    || expiresAt <= requestedAt
    || (value.state === 'PENDING' && databaseNow >= expiresAt)
    || (value.state === 'EXPIRED' && databaseNow < expiresAt)
    || (terminal && !terminalReceiptMatches)
    || (!terminal && (value.authorityDecisionId || value.reviewerSubject
      || value.reviewedAt || value.serverReceiptId || value.serverReceiptHash))) {
    throw new Error('Сервер вернул повреждённую или чужую остановку проверки J7');
  }
  return value;
};

const reviewFingerprint = (view: J7ReviewView) => {
  const request = view.request;
  return [
    request.requestId, request.reviewId, request.decisionId, request.snapshotId,
    request.workspaceId, request.releaseRunId, request.decisionStepId,
    request.publicationStepId, request.publicationTaskId, request.decisionHash,
    request.snapshotHash, request.reviewedOutcome, request.requestedBy,
    request.requestedAt, request.expiresAt, request.requestHash,
  ].join('|');
};

const authorityFingerprint = (view: J7ReviewView) => [
  view.state, view.authorityDecisionId || '', view.reviewerSubject || '',
  view.reviewedAt || '', view.serverReceiptId || '', view.serverReceiptHash || '',
].join('|');

const validateTransition = (
  next: J7ReviewView,
  previous: J7ReviewView,
  scope: QaAssistantScope,
  expectedState: 'ACKNOWLEDGED' | 'REJECTED',
) => {
  const exact = validateReview(next, scope, previous.request.requestId);
  if (exact.state !== expectedState
    || reviewFingerprint(exact) !== reviewFingerprint(previous)) {
    throw new Error('Сервер применил решение к другому снимку выпуска');
  }
  return exact;
};

type LoadResult = J7ReviewView | 'NOT_READY' | null;

export interface J7ReleaseReviewPanelProps {
  scope: QaAssistantScope;
  assistantRunId: string;
  client: QaAssistantClient;
  disabled?: boolean;
  onReviewResolved?: (view: J7ReviewView) => void;
  onError?: (message: string) => void;
}

/** Показывает неизменяемый снимок решения и принимает решение другого QA-лида. */
export const J7ReleaseReviewPanel: React.FC<J7ReleaseReviewPanelProps> = ({
  scope,
  assistantRunId,
  client,
  disabled = false,
  onReviewResolved,
  onError,
}) => {
  const [releaseContext, setReleaseContext] = useState<J7ReleaseContextCaptureView | null>(null);
  const [review, setReview] = useState<J7ReviewView | null>(null);
  const [reason, setReason] = useState('');
  const [loading, setLoading] = useState(false);
  const [pending, setPending] = useState('');
  const [contextError, setContextError] = useState('');
  const [reviewError, setReviewError] = useState('');
  const [refreshSequence, setRefreshSequence] = useState(0);
  const mounted = useRef(true);
  const loadGeneration = useRef(0);
  const reviewRef = useRef<J7ReviewView | null>(null);
  const pendingDecision = useRef<{
    fingerprint: string;
    idempotencyKey: string;
  } | null>(null);

  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      loadGeneration.current += 1;
    };
  }, []);

  const bindingKey = [
    assistantRunId, scope.workspaceId, scope.tenantId, scope.projectId, scope.sessionId,
  ].join('|');

  useEffect(() => {
    loadGeneration.current += 1;
    reviewRef.current = null;
    pendingDecision.current = null;
    setReleaseContext(null);
    setReview(null);
    setReason('');
    setContextError('');
    setReviewError('');
  }, [bindingKey]);

  const load = useCallback(async (): Promise<LoadResult> => {
    const generation = ++loadGeneration.current;
    setLoading(true);
    const [contextResult, reviewResult] = await Promise.allSettled([
      client.findJ7ReleaseContextByAssistantRun(scope, assistantRunId),
      client.findJ7ReviewByAssistantRun(scope, assistantRunId),
    ]);
    if (!mounted.current || generation !== loadGeneration.current) return null;

    if (contextResult.status === 'fulfilled') {
      try {
        setReleaseContext(validateReleaseContext(contextResult.value, scope));
        setContextError('');
      } catch (failure) {
        const message = failure instanceof Error ? failure.message : 'Снимок выпуска J7 повреждён';
        setContextError(message);
        onError?.(message);
      }
    } else {
      const message = reviewFailureMessage(contextResult.reason, 'Снимок выпуска J7 недоступен');
      setContextError(message);
      onError?.(message);
    }

    let result: LoadResult = null;
    if (reviewResult.status === 'fulfilled') {
      try {
        const exact = validateReview(reviewResult.value, scope);
        const current = reviewRef.current;
        if (current && reviewFingerprint(current) !== reviewFingerprint(exact)) {
          throw new Error('Сервер попытался заменить неизменяемый снимок решения J7');
        }
        if (current && current.state !== 'PENDING' && exact.state === 'PENDING') {
          setReviewError('Получен более старый ответ сервера; сохранённое решение не заменено.');
          result = current;
        } else if (current
          && (current.state === 'ACKNOWLEDGED' || current.state === 'REJECTED')
          && exact.state !== current.state) {
          setReviewError('Сервер вернул противоречивое состояние уже принятого решения.');
          result = current;
        } else if (current
          && (current.state === 'ACKNOWLEDGED' || current.state === 'REJECTED')
          && authorityFingerprint(current) !== authorityFingerprint(exact)) {
          throw new Error('Сервер изменил уже сохранённое решение независимого QA-лида');
        } else {
          reviewRef.current = exact;
          setReview(exact);
          setReviewError('');
          result = exact;
        }
      } catch (failure) {
        const message = failure instanceof Error ? failure.message : 'Остановка проверки J7 повреждена';
        if (!reviewRef.current) setReview(null);
        setReviewError(message);
        onError?.(message);
      }
    } else {
      const message = reviewFailureMessage(reviewResult.reason, 'Решение о выпуске сейчас недоступно');
      if (!reviewRef.current) setReview(null);
      if (message.includes('J7_REVIEW_FOR_ASSISTANT_RUN_NOT_FOUND')) {
        setReviewError('Сервер ещё не сформировал снимок решения. Проверка будет повторена автоматически.');
        result = 'NOT_READY';
      } else {
        setReviewError(message);
        onError?.(message);
      }
    }
    if (generation === loadGeneration.current) setLoading(false);
    return result;
  }, [assistantRunId, client, onError, scope]);

  useEffect(() => {
    let active = true;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const poll = async () => {
      const result = await load();
      if (!active) return;
      const current = reviewRef.current;
      if (result === 'NOT_READY' || current?.state === 'PENDING') {
        timer = setTimeout(poll, result === 'NOT_READY' ? 1_000 : 2_000);
      }
    };
    void poll();
    return () => {
      active = false;
      if (timer) clearTimeout(timer);
    };
  }, [load, refreshSequence]);

  const decide = async (action: 'acknowledge' | 'reject') => {
    if (!review || review.state !== 'PENDING') return;
    const exactReason = reason.trim();
    if (exactReason.length < 4 || exactReason.length > 4_000) {
      setReviewError('Добавьте понятную причину решения длиной от 4 до 4000 знаков');
      return;
    }
    const fingerprint = [review.request.requestId, action, exactReason].join('|');
    if (!pendingDecision.current || pendingDecision.current.fingerprint !== fingerprint) {
      pendingDecision.current = {
        fingerprint,
        idempotencyKey: `j7-review-${action}-${uuidv4()}`,
      };
    }
    const exactPending = pendingDecision.current;
    setPending(action);
    setReviewError('');
    try {
      const response = action === 'acknowledge'
        ? await client.acknowledgeJ7Review(
          scope, review.request.requestId, exactReason, exactPending.idempotencyKey,
        )
        : await client.rejectJ7Review(
          scope, review.request.requestId, exactReason, exactPending.idempotencyKey,
        );
      const exact = validateTransition(
        response, review, scope, action === 'acknowledge' ? 'ACKNOWLEDGED' : 'REJECTED',
      );
      loadGeneration.current += 1;
      setLoading(false);
      reviewRef.current = exact;
      setReview(exact);
      setReason('');
      pendingDecision.current = null;
      onReviewResolved?.(exact);
    } catch (failure) {
      const message = reviewFailureMessage(failure, 'Решение QA-лида не сохранено');
      setReviewError(message);
      onError?.(message);
    } finally {
      setPending('');
    }
  };

  const canDecide = review?.state === 'PENDING';

  return (
    <section className={styles.card} aria-label="Независимая проверка решения J7">
      <div className={styles.cardTitle}>
        <ShieldCheck size={18} />
        <div>
          <h3>Решение о готовности выпуска</h3>
          <span>
            Итог относится только к показанным ниже снимку, кандидату и шести завершённым запускам.
          </span>
        </div>
      </div>
      <div className={styles.approvalActions}>
        <button
          type="button"
          className={styles.secondary}
          onClick={() => setRefreshSequence((current) => current + 1)}
          disabled={disabled || loading || Boolean(pending)}
        >
          <RefreshCw size={15} /> {loading ? 'Обновляем решение…' : 'Обновить решение J7'}
        </button>
      </div>
      {releaseContext && (
        <div className={styles.approvalSummary} role="status">
          <strong>Выпуск {releaseContext.releaseId} · версия {releaseContext.releaseVersion}</strong>
          <span>Кандидат: {releaseContext.candidateId}</span>
          <span>Среда: {releaseContext.environment}</span>
          <span>Состояние доказательств на: {new Date(releaseContext.asOf).toLocaleString('ru-RU')}</span>
          <span>Использовано шесть серверно допущенных завершённых запусков J1–J6.</span>
        </div>
      )}
      {contextError && <div className={styles.error} role="alert">{contextError}</div>}
      {review && (
        <>
          <div className={styles.approvalSummary} role="status">
            <strong>{outcomeLabel[review.request.reviewedOutcome]}</strong>
            <span>Состояние независимой проверки: {stateLabel[review.state]}</span>
            <span>Снимок решения: <code>{review.request.snapshotId}</code></span>
            <span>Хеш снимка: <code>{review.request.snapshotHash}</code></span>
            <span>Решение: <code>{review.request.decisionId}</code></span>
            <span>Хеш решения: <code>{review.request.decisionHash}</code></span>
            <span>Запрос создал: {review.request.requestedBy}</span>
            <span>Решение требуется до: {new Date(review.request.expiresAt).toLocaleString('ru-RU')}</span>
            {review.reviewerSubject && <span>Проверил QA-лид: {review.reviewerSubject}</span>}
            {review.reviewedAt && (
              <span>Время решения: {new Date(review.reviewedAt).toLocaleString('ru-RU')}</span>
            )}
            {review.serverReceiptId && (
              <span>Серверная квитанция: <code>{review.serverReceiptId}</code></span>
            )}
          </div>
          {canDecide && (
            <>
              <div className={styles.warning} role="status">
                <AlertTriangle size={16} /> Решение должен принять другой пользователь с ролью QA-лида.
                Сервер повторно проверит роль, автора, срок и точный снимок.
              </div>
              <label className={styles.field}>
                <span>Причина решения независимого QA-лида</span>
                <textarea
                  aria-label="Причина решения независимого QA-лида"
                  value={reason}
                  onChange={(event) => { setReason(event.target.value); setReviewError(''); }}
                  disabled={disabled || Boolean(pending)}
                />
              </label>
              <div className={styles.approvalActions}>
                <button
                  type="button"
                  className={styles.secondary}
                  onClick={() => { void decide('acknowledge'); }}
                  disabled={disabled || Boolean(pending)}
                >
                  <CheckCircle2 size={15} /> {pending === 'acknowledge'
                    ? 'Сохраняем решение…'
                    : 'Подтвердить ознакомление с решением'}
                </button>
                <button
                  type="button"
                  className={styles.secondary}
                  onClick={() => { void decide('reject'); }}
                  disabled={disabled || Boolean(pending)}
                >
                  <XCircle size={15} /> {pending === 'reject' ? 'Сохраняем отказ…' : 'Отклонить решение'}
                </button>
              </div>
            </>
          )}
          {review.state === 'EXPIRED' && (
            <div className={styles.warning} role="status">
              <AlertTriangle size={16} /> Срок проверки истёк. Сервер не принимает решение по этой остановке;
              нужен новый запуск J7 с актуальными доказательствами.
            </div>
          )}
          {(review.state === 'ACKNOWLEDGED' || review.state === 'REJECTED') && (
            <p className={styles.note}>
              Сервер сохранил независимое решение и возобновил точную задачу J7. Ход запуска обновляется отдельно;
              подтверждение не изменяет исходную оценку {review.request.reviewedOutcome}.
            </p>
          )}
        </>
      )}
      {reviewError && <div className={styles.error} role="alert">{reviewError}</div>}
    </section>
  );
};

export default J7ReleaseReviewPanel;
