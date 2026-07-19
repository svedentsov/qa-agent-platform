import React, { useEffect, useRef, useState } from 'react';
import { AlertTriangle, CheckCircle2, RefreshCw, ShieldCheck, XCircle } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  J5DangerousApprovalDecisionRequest,
  J5DangerousApprovalState,
  J5DangerousApprovalView,
  J5SecurityScope,
  J5SecurityUiClient,
} from './types';
import styles from './QaAssistantPanel.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const ZERO_UUID = '00000000-0000-0000-0000-000000000000';
const HASH_PATTERN = /^[0-9a-f]{64}$/;
const STATES = new Set<J5DangerousApprovalState>(['PENDING', 'APPROVED', 'REJECTED', 'EXPIRED']);
const TERMINAL = new Set<J5DangerousApprovalState>(['APPROVED', 'REJECTED', 'EXPIRED']);
const exactUuid = (value?: string | null) => Boolean(
  value && value !== ZERO_UUID && UUID_PATTERN.test(value),
);

const scopeKey = (scope: J5SecurityScope) => [
  scope.tenantId, scope.projectId, scope.sessionId, scope.workspaceId,
].join('|');

const bindingKey = (view: J5DangerousApprovalView) => [
  view.pauseId,
  view.approvalId,
  view.workspaceId,
  view.workspaceRunId,
  view.assistantRunId,
  view.stepId,
  view.taskId,
  view.journeyId,
  view.snapshotHash,
  view.scopeHash,
  view.planHash,
  view.environmentHash,
  view.dangerousScenarioSetHash,
  view.targetHash,
  view.requestedBy,
  view.requestedAt,
  view.expiresAt,
].join('|');

const optionalText = (value?: string | null) => value?.trim() || '';

const validatePause = (
  value: J5DangerousApprovalView,
  scope: J5SecurityScope,
  assistantRunId: string,
) => {
  const identifiers = [
    value?.pauseId, value?.approvalId, value?.workspaceId, value?.workspaceRunId,
    value?.assistantRunId, value?.stepId, value?.taskId, value?.journeyId,
  ];
  const hashes = [
    value?.snapshotHash, value?.scopeHash, value?.planHash, value?.environmentHash,
    value?.dangerousScenarioSetHash, value?.targetHash,
  ];
  if (!value || identifiers.some((id) => !exactUuid(id))
    || new Set(identifiers).size !== identifiers.length
    || hashes.some((hash) => !HASH_PATTERN.test(hash || ''))
    || value.workspaceId !== scope.workspaceId || value.assistantRunId !== assistantRunId
    || !STATES.has(value.approvalState) || !value.requestedBy?.trim()
    || !value.taskStatus?.trim() || !Number.isFinite(Date.parse(value.requestedAt))
    || !Number.isFinite(Date.parse(value.expiresAt))
    || Date.parse(value.expiresAt) <= Date.parse(value.requestedAt)) {
    throw new Error('Сервер вернул подтверждение для другой области, запуска или цели');
  }
  const decision = optionalText(value.decision);
  const decidedBy = optionalText(value.decidedBy);
  const decidedAt = optionalText(value.decidedAt);
  const decisionHash = optionalText(value.decisionHash);
  const requestedAt = Date.parse(value.requestedAt);
  const expiresAt = Date.parse(value.expiresAt);
  if (value.approvalState === 'PENDING'
    && (decision || decidedBy || decidedAt || decisionHash)) {
    throw new Error('Ожидающее подтверждение уже содержит неподтверждённое решение');
  }
  if ((value.approvalState === 'APPROVED' || value.approvalState === 'REJECTED')
    && (decision !== value.approvalState || !decidedBy
      || decidedBy === value.requestedBy
      || !Number.isFinite(Date.parse(decidedAt))
      || Date.parse(decidedAt) < requestedAt
      || Date.parse(decidedAt) >= expiresAt
      || !HASH_PATTERN.test(decisionHash))) {
    throw new Error('Сервер не подтвердил итоговое решение независимого пользователя');
  }
  if (value.approvalState === 'EXPIRED') {
    const hasDecision = Boolean(decision || decidedBy || decidedAt || decisionHash);
    if (hasDecision && (decision !== 'APPROVED' || !decidedBy
      || decidedBy === value.requestedBy
      || !Number.isFinite(Date.parse(decidedAt))
      || Date.parse(decidedAt) < requestedAt
      || Date.parse(decidedAt) >= expiresAt
      || !HASH_PATTERN.test(decisionHash))) {
      throw new Error('Истёкшее подтверждение содержит противоречивое решение');
    }
  }
  return value;
};

const stateLabel: Record<J5DangerousApprovalState, string> = {
  PENDING: 'Ожидается решение другого пользователя',
  APPROVED: 'Опасная проверка одобрена',
  REJECTED: 'Опасная проверка отклонена',
  EXPIRED: 'Срок подтверждения истёк',
};

export interface J5DangerousApprovalPanelProps {
  scope: J5SecurityScope;
  assistantRunId: string;
  client: J5SecurityUiClient;
  disabled?: boolean;
  onResolved?: (view: J5DangerousApprovalView) => void;
}

export const J5DangerousApprovalPanel: React.FC<J5DangerousApprovalPanelProps> = ({
  scope,
  assistantRunId,
  client,
  disabled = false,
  onResolved,
}) => {
  const exactScopeKey = scopeKey(scope);
  const identityKey = `${exactScopeKey}|${assistantRunId}`;
  const [view, setView] = useState<J5DangerousApprovalView | null>(null);
  const [reason, setReason] = useState('');
  const [loading, setLoading] = useState(false);
  const [pendingDecision, setPendingDecision] = useState<'approve' | 'reject' | ''>('');
  const [error, setError] = useState('');
  const [reloadSequence, setReloadSequence] = useState(0);
  const requestSequence = useRef(0);
  const currentIdentity = useRef(identityKey);
  const currentView = useRef<J5DangerousApprovalView | null>(null);
  const currentViewIdentity = useRef('');
  const callback = useRef(onResolved);
  const retry = useRef<{ fingerprint: string; key: string } | null>(null);

  callback.current = onResolved;
  currentIdentity.current = identityKey;

  const commit = (
    candidate: J5DangerousApprovalView,
    expectedBinding?: string,
  ) => {
    const exact = validatePause(candidate, scope, assistantRunId);
    const incomingBinding = bindingKey(exact);
    if (expectedBinding && incomingBinding !== expectedBinding) {
      throw new Error('Сервер заменил остановку, подтверждение или целевые хеши во время решения');
    }
    const previous = currentView.current;
    if (previous && bindingKey(previous) !== incomingBinding) {
      throw new Error('Сервер вернул другую остановку или другой набор целевых хешей');
    }
    if (previous && TERMINAL.has(previous.approvalState)) {
      if (!TERMINAL.has(exact.approvalState)) {
        throw new Error('Сервер вернул более старое ожидающее состояние; итоговое решение сохранено');
      }
      if (previous.approvalState !== exact.approvalState
        || optionalText(previous.decisionHash) !== optionalText(exact.decisionHash)) {
        throw new Error('Сервер попытался изменить уже сохранённое итоговое решение');
      }
    }
    currentView.current = exact;
    currentViewIdentity.current = identityKey;
    setView(exact);
    return exact;
  };

  useEffect(() => {
    const operation = ++requestSequence.current;
    const requestedIdentity = identityKey;
    if (currentView.current && currentViewIdentity.current !== requestedIdentity) {
      currentView.current = null;
      currentViewIdentity.current = '';
      setView(null);
      setReason('');
      retry.current = null;
    }
    setLoading(true);
    setError('');
    client.findJ5DangerousApprovalByAssistantRun(scope, assistantRunId)
      .then((response) => {
        if (operation !== requestSequence.current || requestedIdentity !== currentIdentity.current) return;
        const exact = commit(response);
        if (TERMINAL.has(exact.approvalState)) callback.current?.(exact);
      })
      .catch((failure) => {
        if (operation !== requestSequence.current || requestedIdentity !== currentIdentity.current) return;
        setError(failure instanceof Error ? failure.message : 'Не удалось получить подтверждение опасной проверки');
      })
      .finally(() => {
        if (operation === requestSequence.current && requestedIdentity === currentIdentity.current) {
          setLoading(false);
        }
      });
    return () => { requestSequence.current += 1; };
    // Повтор нужен только при изменении точной области, запуска, клиента или явном обновлении.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [client, identityKey, reloadSequence]);

  const decide = async (decision: 'approve' | 'reject') => {
    const current = currentView.current;
    const exactReason = reason.trim();
    if (!current || current.approvalState !== 'PENDING'
      || current.taskStatus !== 'WAITING_APPROVAL') {
      setError('Эта остановка сейчас не принимает решение');
      return;
    }
    if (!exactReason || exactReason.length > 4_000) {
      setError('Укажите причину решения длиной до 4000 символов');
      return;
    }
    const expectedBinding = bindingKey(current);
    const fingerprint = JSON.stringify([expectedBinding, decision, exactReason]);
    if (!retry.current || retry.current.fingerprint !== fingerprint) {
      retry.current = {
        fingerprint,
        key: `j5-dangerous-${decision}-${uuidv4()}`,
      };
    }
    const request: J5DangerousApprovalDecisionRequest = {
      workspaceId: scope.workspaceId,
      tenantId: scope.tenantId,
      projectId: scope.projectId,
      sessionId: scope.sessionId,
      reason: exactReason,
      idempotencyKey: retry.current.key,
    };
    const operation = ++requestSequence.current;
    const requestedIdentity = identityKey;
    setPendingDecision(decision);
    setError('');
    try {
      const response = decision === 'approve'
        ? await client.approveJ5DangerousApproval(current.pauseId, current.approvalId, request)
        : await client.rejectJ5DangerousApproval(current.pauseId, current.approvalId, request);
      if (operation !== requestSequence.current || requestedIdentity !== currentIdentity.current) return;
      const exact = commit(response, expectedBinding);
      if (!TERMINAL.has(exact.approvalState)) {
        throw new Error('Сервер не сохранил итоговое решение');
      }
      retry.current = null;
      callback.current?.(exact);
    } catch (failure) {
      if (operation !== requestSequence.current || requestedIdentity !== currentIdentity.current) return;
      setError(failure instanceof Error ? failure.message : 'Не удалось сохранить решение');
    } finally {
      if (operation === requestSequence.current && requestedIdentity === currentIdentity.current) {
        setPendingDecision('');
      }
    }
  };

  const canDecide = view?.approvalState === 'PENDING' && view.taskStatus === 'WAITING_APPROVAL';

  return (
    <section className={styles.card} aria-label="Независимое подтверждение опасной проверки J5">
      <div className={styles.cardTitle}>
        <ShieldCheck size={18} />
        <div>
          <h3>Подтверждение опасной проверки API и доступа</h3>
          <span>Решение должен принять другой авторизованный пользователь. Автор запуска не может подтвердить собственную проверку.</span>
        </div>
      </div>
      <div className={styles.approvalActions}>
        <button
          type="button"
          className={styles.secondary}
          onClick={() => setReloadSequence((value) => value + 1)}
          disabled={disabled || loading || Boolean(pendingDecision)}
        >
          <RefreshCw size={15} /> {loading ? 'Обновляем подтверждение…' : 'Обновить подтверждение J5'}
        </button>
      </div>
      {view && (
        <div className={styles.approvalSummary} role="status">
          <strong>{stateLabel[view.approvalState]}</strong>
          <span>Запуск помощника: <code>{view.assistantRunId}</code></span>
          <span>Остановка: <code>{view.pauseId}</code></span>
          <span>Подтверждение: <code>{view.approvalId}</code></span>
          <span>Целевая контрольная сумма: <code>{view.targetHash}</code></span>
          <span>Область: <code>{view.scopeHash}</code></span>
          <span>План: <code>{view.planHash}</code></span>
          <span>Среда: <code>{view.environmentHash}</code></span>
          <span>Опасные сценарии: <code>{view.dangerousScenarioSetHash}</code></span>
          <span>Запрос создал: {view.requestedBy}</span>
          <span>Решение требуется до: {new Date(view.expiresAt).toLocaleString('ru-RU')}</span>
          {view.decidedBy && <span>Решение принял: {view.decidedBy}</span>}
        </div>
      )}
      {canDecide && (
        <>
          <div className={styles.warning} role="status">
            <AlertTriangle size={16} /> Войдите другим пользователем, сверьте область, план, среду и целевую контрольную сумму.
          </div>
          <label className={styles.field}>
            <span>Причина решения независимого пользователя</span>
            <textarea
              aria-label="Причина решения независимого пользователя J5"
              value={reason}
              onChange={(event) => {
                setReason(event.target.value);
                setError('');
                retry.current = null;
              }}
              disabled={disabled || Boolean(pendingDecision)}
            />
          </label>
          <div className={styles.approvalActions}>
            <button
              type="button"
              className={styles.primary}
              onClick={() => { void decide('approve'); }}
              disabled={disabled || Boolean(pendingDecision)}
            >
              <CheckCircle2 size={15} /> {pendingDecision === 'approve' ? 'Сохраняем одобрение…' : 'Одобрить опасную проверку'}
            </button>
            <button
              type="button"
              className={styles.danger}
              onClick={() => { void decide('reject'); }}
              disabled={disabled || Boolean(pendingDecision)}
            >
              <XCircle size={15} /> {pendingDecision === 'reject' ? 'Сохраняем отказ…' : 'Отклонить опасную проверку'}
            </button>
          </div>
        </>
      )}
      {view?.approvalState === 'PENDING' && view.taskStatus !== 'WAITING_APPROVAL' && (
        <div className={styles.warning} role="status">
          Сервер ещё переводит проверку в состояние ожидания. Обновите подтверждение через несколько секунд.
        </div>
      )}
      {view?.approvalState === 'EXPIRED' && (
        <div className={styles.warning} role="status">
          Срок решения истёк. Для проверки нужен новый запуск и новое подтверждение.
        </div>
      )}
      {(view?.approvalState === 'APPROVED' || view?.approvalState === 'REJECTED') && (
        <p className={styles.note}>Итоговое решение сохранено сервером и больше не может вернуться в состояние ожидания.</p>
      )}
      {error && <div className={styles.error} role="alert">{error}</div>}
    </section>
  );
};

export default J5DangerousApprovalPanel;
