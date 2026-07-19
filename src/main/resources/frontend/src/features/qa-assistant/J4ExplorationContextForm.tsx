import React, { useEffect, useRef, useState } from 'react';
import { ListChecks, RefreshCw, ShieldCheck } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  ContextClaim,
  CreateJ4ExplorationContextRequest,
  J4ExplorationContextCaptureView,
  J4ExplorationPolicyView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';
import styles from './QaAssistantPanel.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const pendingCapture = (capture: J4ExplorationContextCaptureView | null) => Boolean(
  capture && (capture.status === 'QUEUED' || capture.status === 'RUNNING'),
);

const finiteDate = (value?: string | null) => Boolean(
  value && Number.isFinite(Date.parse(value)),
);

const lines = (value: string) => value.split(/\r?\n/)
  .map((item) => item.trim())
  .filter(Boolean);

const canonicalUrl = (value: string) => {
  try {
    const parsed = new URL(value.trim());
    if ((parsed.protocol !== 'http:' && parsed.protocol !== 'https:')
      || parsed.username || parsed.password || parsed.hash) return '';
    return parsed.toString();
  } catch {
    return '';
  }
};

const validatePolicy = (policy: J4ExplorationPolicyView, scope: QaAssistantScope) => {
  if (!policy || policy.workspaceId !== scope.workspaceId
    || !policy.environmentLabel?.trim()
    || !Number.isInteger(policy.minimumTimeboxMinutes)
    || !Number.isInteger(policy.maximumTimeboxMinutes)
    || policy.minimumTimeboxMinutes < 1
    || policy.maximumTimeboxMinutes < policy.minimumTimeboxMinutes
    || !Array.isArray(policy.readOnlyActions)
    || policy.readOnlyActions.some((action) => !action?.trim())
    || (policy.available && !canonicalUrl(policy.defaultStartUrl))) {
    throw new Error('Сервер вернул неполные ограничения исследовательской среды');
  }
  return policy;
};

const validateCapture = (
  capture: J4ExplorationContextCaptureView,
  scope: QaAssistantScope,
  startUrl: string,
  expectedCaptureId?: string,
) => {
  if (!capture || !UUID_PATTERN.test(capture.captureId)
    || (expectedCaptureId && capture.captureId !== expectedCaptureId)
    || capture.workspaceId !== scope.workspaceId
    || canonicalUrl(capture.startUrl) !== canonicalUrl(startUrl)
    || !capture.environmentLabel?.trim()
    || !capture.allowedOrigin?.trim()
    || !Number.isInteger(capture.timeboxMinutes)
    || capture.timeboxMinutes < 1) {
    throw new Error('Сервер вернул хартию для другого адреса или рабочего окружения');
  }
  if (capture.status === 'SUCCEEDED') {
    const claims = capture.contextClaims;
    if (!Array.isArray(claims)) {
      throw new Error('Сервер не подтвердил полную хартию и разрешённую среду');
    }
    const kinds = claims.map((claim) => claim.kind).sort();
    if (claims.length !== 2
      || kinds.join('|') !== 'ALLOWED_ENVIRONMENT|EXPLORATION_CHARTER'
      || claims.some((claim) => claim.schemaVersion !== 1
        || !UUID_PATTERN.test(claim.artifactRef)
        || !UUID_PATTERN.test(claim.evidenceReceiptRef)
        || claim.artifactRef === claim.evidenceReceiptRef)
      || new Set(claims.flatMap((claim) => [claim.artifactRef, claim.evidenceReceiptRef])).size !== 4
      || !finiteDate(capture.completedAt)) {
      throw new Error('Сервер не подтвердил полную хартию и разрешённую среду');
    }
  } else if (!Array.isArray(capture.contextClaims) || capture.contextClaims.length > 0) {
    throw new Error('Незавершённая подготовка не может содержать проверенный контекст');
  }
  return capture;
};

const failureMessage = (code?: string | null) => {
  switch (code) {
    case 'J4_CONTEXT_TARGET_NOT_ALLOWED': return 'Этот адрес не входит в разрешённую локальную или тестовую среду';
    case 'J4_CONTEXT_TARGET_UNAVAILABLE': return 'Разрешённая страница сейчас недоступна';
    case 'J4_CONTEXT_POLICY_UNAVAILABLE': return 'Изолированная среда не включена или не прошла самопроверку';
    case 'J4_CONTEXT_MUTATING_ACTION_REJECTED': return 'Хартия содержит действие, изменяющее данные';
    case 'J4_CONTEXT_SOURCE_CHANGED': return 'Настройки среды изменились во время проверки; подготовьте хартию заново';
    default: return code ? `Серверная причина: ${code}` : 'Сервер не предоставил безопасное объяснение';
  }
};

export interface J4ExplorationContextFormProps {
  scope: QaAssistantScope;
  client: QaAssistantClient;
  objective: string;
  disabled: boolean;
  onContextChange: (claims: ContextClaim[]) => void;
}

/** Безопасная хартия J4: пользователь задаёт цель и адрес, сервер определяет границы. */
export const J4ExplorationContextForm: React.FC<J4ExplorationContextFormProps> = ({
  scope,
  client,
  objective,
  disabled,
  onContextChange,
}) => {
  const [policy, setPolicy] = useState<J4ExplorationPolicyView | null>(null);
  const [startUrl, setStartUrl] = useState('');
  const [expectedChecks, setExpectedChecks] = useState(
    'Страница открывается без внутренней ошибки\nОсновные элементы доступны с клавиатуры',
  );
  const [stopConditions, setStopConditions] = useState(
    'Остановиться при переходе на другой адрес\nОстановиться при попытке изменить данные или скачать файл',
  );
  const [timeboxMinutes, setTimeboxMinutes] = useState(15);
  const [capture, setCapture] = useState<J4ExplorationContextCaptureView | null>(null);
  const [loadingPolicy, setLoadingPolicy] = useState(false);
  const [loadingCapture, setLoadingCapture] = useState(false);
  const [error, setError] = useState('');
  const pendingRequest = useRef<{
    fingerprint: string;
    request: CreateJ4ExplorationContextRequest;
  } | null>(null);

  const loadPolicy = async () => {
    setCapture(null);
    pendingRequest.current = null;
    onContextChange([]);
    setLoadingPolicy(true);
    setError('');
    try {
      const exact = validatePolicy(await client.findJ4ExplorationPolicy(scope), scope);
      setPolicy(exact);
      setStartUrl((current) => current || exact.defaultStartUrl);
      setTimeboxMinutes((current) => Math.min(
        exact.maximumTimeboxMinutes,
        Math.max(exact.minimumTimeboxMinutes, current),
      ));
    } catch (failure) {
      setPolicy(null);
      setError(failure instanceof Error ? failure.message : 'Не удалось получить ограничения среды');
    } finally {
      setLoadingPolicy(false);
    }
  };

  useEffect(() => {
    void loadPolicy();
    // Политика перечитывается только при смене закреплённой области.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [scope.workspaceId, scope.sessionId]);

  useEffect(() => {
    setCapture(null);
    pendingRequest.current = null;
    onContextChange([]);
  }, [objective, onContextChange]);

  useEffect(() => {
    if (!pendingCapture(capture)) return undefined;
    let active = true;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const captureId = capture!.captureId;
    const exactStartUrl = capture!.startUrl;
    const load = () => {
      if (!active) return;
      setLoadingCapture(true);
      client.findJ4ExplorationContextCapture(scope, captureId)
        .then((view) => {
          if (!active) return;
          const exact = validateCapture(view, scope, exactStartUrl, captureId);
          setCapture(exact);
          setError('');
          onContextChange(exact.status === 'SUCCEEDED' ? exact.contextClaims : []);
          if (pendingCapture(exact)) timer = setTimeout(load, 1_000);
        })
        .catch((failure) => {
          if (!active) return;
          setError(failure instanceof Error ? failure.message : 'Не удалось проверить подготовку хартии');
          timer = setTimeout(load, 2_000);
        })
        .finally(() => { if (active) setLoadingCapture(false); });
    };
    timer = setTimeout(load, 500);
    return () => {
      active = false;
      if (timer) clearTimeout(timer);
    };
  }, [capture?.captureId, capture?.status, client, onContextChange, scope]);

  const invalidate = () => {
    setCapture(null);
    setError('');
    pendingRequest.current = null;
    onContextChange([]);
  };

  const prepare = async () => {
    const exactObjective = objective.trim();
    const exactUrl = canonicalUrl(startUrl);
    const checks = lines(expectedChecks);
    const stops = lines(stopConditions);
    if (!policy?.available) {
      setError(policy?.unavailableReason || 'Изолированная среда сейчас недоступна');
      return;
    }
    if (!exactObjective) {
      setError('Сначала опишите цель исследования');
      return;
    }
    if (!exactUrl) {
      setError('Укажите полный адрес HTTP или HTTPS без логина, пароля и фрагмента');
      return;
    }
    if (checks.length === 0 || stops.length === 0 || checks.length > 20 || stops.length > 20) {
      setError('Укажите от 1 до 20 проверок и от 1 до 20 условий остановки');
      return;
    }
    if (!Number.isInteger(timeboxMinutes)
      || timeboxMinutes < policy.minimumTimeboxMinutes
      || timeboxMinutes > policy.maximumTimeboxMinutes) {
      setError(`Продолжительность должна быть от ${policy.minimumTimeboxMinutes} до ${policy.maximumTimeboxMinutes} минут`);
      return;
    }
    const fingerprint = JSON.stringify([
      exactObjective, exactUrl, checks, stops, timeboxMinutes,
    ]);
    if (!pendingRequest.current || pendingRequest.current.fingerprint !== fingerprint) {
      pendingRequest.current = {
        fingerprint,
        request: {
          objective: exactObjective,
          startUrl: exactUrl,
          expectedChecks: checks,
          stopConditions: stops,
          timeboxMinutes,
          idempotencyKey: `j4-exploration-context-${uuidv4()}`,
        },
      };
    }
    setLoadingCapture(true);
    setError('');
    try {
      if (capture && pendingCapture(capture) && canonicalUrl(capture.startUrl) === exactUrl) {
        const exact = validateCapture(
          await client.findJ4ExplorationContextCapture(scope, capture.captureId),
          scope,
          exactUrl,
          capture.captureId,
        );
        setCapture(exact);
        onContextChange(exact.status === 'SUCCEEDED' ? exact.contextClaims : []);
        return;
      }
      if (capture?.status === 'SUCCEEDED' && canonicalUrl(capture.startUrl) === exactUrl) return;
      const exact = validateCapture(
        await client.createJ4ExplorationContextCapture(scope, pendingRequest.current.request),
        scope,
        exactUrl,
      );
      setCapture(exact);
      onContextChange(exact.status === 'SUCCEEDED' ? exact.contextClaims : []);
      pendingRequest.current = null;
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Не удалось подготовить исследование');
    } finally {
      setLoadingCapture(false);
    }
  };

  return (
    <section className={styles.card} aria-label="Настройка исследования J4">
      <div className={styles.cardTitle}>
        <ShieldCheck size={18} />
        <div>
          <h3>Где и что исследовать?</h3>
          <span>Сервер проверит адрес, зафиксирует границы и разрешит только чтение до открытия браузера.</span>
        </div>
      </div>
      <div className={styles.approvalActions}>
        <button type="button" className={styles.secondary} onClick={loadPolicy} disabled={disabled || loadingPolicy}>
          <RefreshCw size={15} /> {loadingPolicy ? 'Проверяем среду…' : 'Обновить состояние среды'}
        </button>
      </div>
      {policy && (
        <div className={styles.approvalSummary} role="status">
          <strong>{policy.environmentLabel}</strong>
          <span>{policy.available ? 'Изолированная среда доступна' : 'Изолированная среда недоступна'}</span>
          {policy.readOnlyActions.length > 0 && (
            <span>Разрешено только: {policy.readOnlyActions.join(', ')}</span>
          )}
          {!policy.available && <em>{policy.unavailableReason || 'Сервер не подтвердил готовность среды'}</em>}
        </div>
      )}
      <label className={styles.field}>
        <span>Начальная страница</span>
        <input
          aria-label="Начальная страница исследования"
          value={startUrl}
          onChange={(event) => { setStartUrl(event.target.value); invalidate(); }}
          placeholder="http://localhost:8080/"
          disabled={disabled || loadingCapture}
        />
      </label>
      <label className={styles.field}>
        <span>Что проверить — по одному пункту в строке</span>
        <textarea
          aria-label="Проверки исследования"
          value={expectedChecks}
          onChange={(event) => { setExpectedChecks(event.target.value); invalidate(); }}
          disabled={disabled || loadingCapture}
        />
      </label>
      <label className={styles.field}>
        <span>Когда немедленно остановиться — по одному условию в строке</span>
        <textarea
          aria-label="Условия остановки исследования"
          value={stopConditions}
          onChange={(event) => { setStopConditions(event.target.value); invalidate(); }}
          disabled={disabled || loadingCapture}
        />
      </label>
      <label className={styles.field}>
        <span>Ограничение времени, минут</span>
        <input
          aria-label="Ограничение времени исследования"
          type="number"
          min={policy?.minimumTimeboxMinutes || 1}
          max={policy?.maximumTimeboxMinutes || 60}
          value={timeboxMinutes}
          onChange={(event) => { setTimeboxMinutes(Number(event.target.value)); invalidate(); }}
          disabled={disabled || loadingCapture}
        />
      </label>
      <button
        type="button"
        className={styles.secondary}
        onClick={prepare}
        disabled={disabled || loadingCapture || loadingPolicy || !policy?.available}
      >
        <ListChecks size={15} />
        {loadingCapture
          ? 'Проверяем границы…'
          : pendingCapture(capture)
            ? 'Проверить подготовку'
            : capture?.status === 'SUCCEEDED'
              ? 'Хартия и среда готовы'
              : 'Проверить границы и сохранить хартию'}
      </button>
      {capture && (
        <div className={styles.approvalSummary} role="status">
          <strong>Подготовка: {capture.status}</strong>
          {capture.status === 'SUCCEEDED' ? (
            <>
              <span>Разрешённый адрес: {capture.allowedOrigin}</span>
              <span>Ограничение времени: {capture.timeboxMinutes} минут</span>
              <span>Проверенная хартия и разрешённая среда будут добавлены в план автоматически.</span>
            </>
          ) : !pendingCapture(capture) && <em>{failureMessage(capture.failureCode)}</em>}
        </div>
      )}
      {error && <div className={styles.error} role="alert">{error}</div>}
    </section>
  );
};

export default J4ExplorationContextForm;
