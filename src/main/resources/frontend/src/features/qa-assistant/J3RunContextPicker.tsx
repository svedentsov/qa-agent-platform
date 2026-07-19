import React, { useEffect, useMemo, useRef, useState } from 'react';
import { ListChecks, RefreshCw } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  ContextClaim,
  CreateJ3RunContextCaptureRequest,
  J3OfficialRunOption,
  J3RunContextCaptureView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';
import styles from './QaAssistantPanel.module.css';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const pendingCapture = (capture: J3RunContextCaptureView | null) => Boolean(
  capture && (capture.status === 'QUEUED' || capture.status === 'RUNNING'),
);

const finiteDate = (value?: string | null) => Boolean(
  value && Number.isFinite(Date.parse(value)),
);

const validateRun = (run: J3OfficialRunOption) => {
  if (!run || !run.runRef?.trim() || !run.title?.trim() || !run.sourceLabel?.trim()
    || !finiteDate(run.startedAt)
    || (run.completedAt != null && !finiteDate(run.completedAt))
    || !Number.isInteger(run.totalTests) || run.totalTests < 0
    || !Number.isInteger(run.passedTests) || run.passedTests < 0
    || !Number.isInteger(run.failedTests) || run.failedTests < 0
    || run.passedTests + run.failedTests > run.totalTests
    || (run.canAnalyze && (run.status !== 'FAILED' || run.failedTests === 0 || !run.completedAt))) {
    throw new Error('Сервер вернул неполное или противоречивое описание прогона');
  }
  return run;
};

const validateRuns = (runs: J3OfficialRunOption[]) => {
  if (!Array.isArray(runs)) throw new Error('Сервер не вернул список прогонов');
  const exact = runs.map(validateRun);
  if (new Set(exact.map((run) => run.runRef)).size !== exact.length) {
    throw new Error('Сервер вернул повторяющиеся прогоны');
  }
  return exact;
};

const validateCapture = (
  capture: J3RunContextCaptureView,
  scope: QaAssistantScope,
  runRef: string,
  expectedCaptureId?: string,
) => {
  if (!capture || !UUID_PATTERN.test(capture.captureId)
    || (expectedCaptureId && capture.captureId !== expectedCaptureId)
    || capture.workspaceId !== scope.workspaceId
    || capture.run?.runRef !== runRef) {
    throw new Error('Сервер вернул подготовку другого прогона или рабочего окружения');
  }
  validateRun(capture.run);
  if (capture.status === 'SUCCEEDED') {
    const claim = capture.contextClaim;
    if (!claim || claim.kind !== 'TEST_RUN_RECEIPT' || claim.schemaVersion !== 1
      || !UUID_PATTERN.test(claim.artifactRef)
      || !UUID_PATTERN.test(claim.evidenceReceiptRef)
      || claim.artifactRef === claim.evidenceReceiptRef
      || !finiteDate(capture.completedAt)) {
      throw new Error('Сервер не подтвердил официальную квитанцию выбранного прогона');
    }
  } else if (capture.contextClaim) {
    throw new Error('Незавершённая подготовка не может содержать проверенную квитанцию');
  }
  return capture;
};

const failureMessage = (code?: string | null) => {
  switch (code) {
    case 'J3_RUN_CONTEXT_SOURCE_CHANGED': return 'Прогон изменился во время чтения; выберите его заново';
    case 'J3_RUN_CONTEXT_NOT_COMPLETE': return 'Прогон ещё не завершён';
    case 'J3_RUN_CONTEXT_HAS_NO_FAILURES': return 'В прогоне нет подтверждённых падений для разбора';
    case 'J3_RUN_CONTEXT_EVIDENCE_INCOMPLETE': return 'Для прогона не хватает проверяемых результатов или журналов';
    case 'J3_RUN_CONTEXT_SOURCE_UNAVAILABLE': return 'Источник прогонов временно недоступен';
    default: return code ? `Серверная причина: ${code}` : 'Сервер не предоставил безопасное объяснение';
  }
};

const runLabel = (run: J3OfficialRunOption) => {
  const completed = run.completedAt
    ? new Date(run.completedAt).toLocaleString('ru-RU')
    : 'ещё не завершён';
  return `${run.title} · ${run.sourceLabel} · ${completed}`;
};

export interface J3RunContextPickerProps {
  scope: QaAssistantScope;
  client: QaAssistantClient;
  disabled: boolean;
  onContextChange: (claim: ContextClaim | null) => void;
}

/** Выбор настоящего прогона без ручного ввода служебных UUID и сумм. */
export const J3RunContextPicker: React.FC<J3RunContextPickerProps> = ({
  scope,
  client,
  disabled,
  onContextChange,
}) => {
  const [runs, setRuns] = useState<J3OfficialRunOption[]>([]);
  const [selectedRunRef, setSelectedRunRef] = useState('');
  const [capture, setCapture] = useState<J3RunContextCaptureView | null>(null);
  const [loadingRuns, setLoadingRuns] = useState(false);
  const [loadingCapture, setLoadingCapture] = useState(false);
  const [error, setError] = useState('');
  const pendingRequest = useRef<{
    runRef: string;
    request: CreateJ3RunContextCaptureRequest;
  } | null>(null);

  const selectedRun = useMemo(
    () => runs.find((run) => run.runRef === selectedRunRef) || null,
    [runs, selectedRunRef],
  );

  const loadRuns = async () => {
    setLoadingRuns(true);
    setError('');
    try {
      const exact = validateRuns(await client.listJ3OfficialRuns(scope));
      setRuns(exact);
      if (selectedRunRef && !exact.some((run) => run.runRef === selectedRunRef)) {
        setCapture(null);
        pendingRequest.current = null;
        onContextChange(null);
      }
      setSelectedRunRef((current) => (
        exact.some((run) => run.runRef === current) ? current : ''
      ));
    } catch (failure) {
      setRuns([]);
      setSelectedRunRef('');
      setError(failure instanceof Error ? failure.message : 'Не удалось получить официальные прогоны');
    } finally {
      setLoadingRuns(false);
    }
  };

  useEffect(() => {
    void loadRuns();
    // Повторное чтение выполняется только при смене закреплённой области.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [scope.workspaceId, scope.sessionId]);

  useEffect(() => {
    if (!pendingCapture(capture)) return undefined;
    let active = true;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const captureId = capture!.captureId;
    const runRef = capture!.run.runRef;
    const load = () => {
      if (!active) return;
      setLoadingCapture(true);
      client.findJ3RunContextCapture(scope, captureId)
        .then((view) => {
          if (!active) return;
          const exact = validateCapture(view, scope, runRef, captureId);
          setCapture(exact);
          setError('');
          onContextChange(exact.status === 'SUCCEEDED' ? exact.contextClaim! : null);
          if (pendingCapture(exact)) timer = setTimeout(load, 1_000);
        })
        .catch((failure) => {
          if (!active) return;
          setError(failure instanceof Error ? failure.message : 'Не удалось проверить подготовку прогона');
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

  const selectRun = (runRef: string) => {
    setSelectedRunRef(runRef);
    setCapture(null);
    setError('');
    pendingRequest.current = null;
    onContextChange(null);
  };

  const prepare = async () => {
    if (!selectedRun || !selectedRun.canAnalyze) {
      setError(selectedRun?.unavailableReason || 'Выберите завершённый прогон с подтверждённым падением');
      return;
    }
    setLoadingCapture(true);
    setError('');
    try {
      if (capture && pendingCapture(capture) && capture.run.runRef === selectedRun.runRef) {
        const exact = validateCapture(
          await client.findJ3RunContextCapture(scope, capture.captureId),
          scope,
          selectedRun.runRef,
          capture.captureId,
        );
        setCapture(exact);
        onContextChange(exact.status === 'SUCCEEDED' ? exact.contextClaim! : null);
        return;
      }
      if (capture?.status === 'SUCCEEDED' && capture.run.runRef === selectedRun.runRef) return;
      if (!pendingRequest.current || pendingRequest.current.runRef !== selectedRun.runRef) {
        pendingRequest.current = {
          runRef: selectedRun.runRef,
          request: {
            runRef: selectedRun.runRef,
            idempotencyKey: `j3-run-context-${uuidv4()}`,
          },
        };
      }
      const exact = validateCapture(
        await client.createJ3RunContextCapture(scope, pendingRequest.current.request),
        scope,
        selectedRun.runRef,
      );
      setCapture(exact);
      onContextChange(exact.status === 'SUCCEEDED' ? exact.contextClaim! : null);
      pendingRequest.current = null;
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Не удалось подготовить выбранный прогон');
    } finally {
      setLoadingCapture(false);
    }
  };

  return (
    <section className={styles.card} aria-label="Выбор официального прогона J3">
      <div className={styles.cardTitle}>
        <ListChecks size={18} />
        <div>
          <h3>Какое падение разобрать?</h3>
          <span>Список приходит из официального источника. Служебные номера и контрольные суммы вводить не нужно.</span>
        </div>
      </div>
      <div className={styles.approvalActions}>
        <button type="button" className={styles.secondary} onClick={loadRuns} disabled={disabled || loadingRuns}>
          <RefreshCw size={15} /> {loadingRuns ? 'Получаем прогоны…' : 'Обновить список'}
        </button>
      </div>
      {!loadingRuns && runs.length === 0 && !error && (
        <p className={styles.note}>В этой рабочей области пока нет официальных завершённых прогонов.</p>
      )}
      {runs.length > 0 && (
        <label className={styles.field}>
          <span>Официальный прогон</span>
          <select
            aria-label="Официальный прогон для разбора"
            value={selectedRunRef}
            onChange={(event) => selectRun(event.target.value)}
            disabled={disabled || loadingRuns || loadingCapture}
          >
            <option value="">Выберите прогон</option>
            {runs.map((run) => (
              <option key={run.runRef} value={run.runRef} disabled={!run.canAnalyze}>
                {runLabel(run)}{run.canAnalyze ? '' : ` · ${run.unavailableReason || 'недоступен'}`}
              </option>
            ))}
          </select>
        </label>
      )}
      {selectedRun && (
        <div className={styles.approvalSummary} role="status">
          <strong>{selectedRun.title}</strong>
          <span>Источник: {selectedRun.sourceLabel}</span>
          <span>Результат: {selectedRun.status}</span>
          <span>Всего тестов: {selectedRun.totalTests}; успешно: {selectedRun.passedTests}; упало: {selectedRun.failedTests}</span>
          {selectedRun.environment && <span>Среда: {selectedRun.environment}</span>}
          {selectedRun.branch && <span>Ветка: {selectedRun.branch}</span>}
          {!selectedRun.canAnalyze && <em>{selectedRun.unavailableReason || 'Этот прогон нельзя разобрать'}</em>}
        </div>
      )}
      <button
        type="button"
        className={styles.secondary}
        onClick={prepare}
        disabled={disabled || loadingCapture || !selectedRun?.canAnalyze}
      >
        <RefreshCw size={15} />
        {loadingCapture
          ? 'Проверяем квитанцию…'
          : pendingCapture(capture)
            ? 'Проверить подготовку'
            : capture?.status === 'SUCCEEDED'
              ? 'Прогон готов к разбору'
              : 'Подготовить выбранный прогон'}
      </button>
      {capture && (
        <div className={styles.approvalSummary} role="status">
          <strong>Подготовка: {capture.status}</strong>
          {capture.status === 'SUCCEEDED'
            ? <span>Сервер повторно прочитал прогон и подготовил проверенную квитанцию для плана.</span>
            : !pendingCapture(capture) && <em>{failureMessage(capture.failureCode)}</em>}
        </div>
      )}
      {error && <div className={styles.error} role="alert">{error}</div>}
    </section>
  );
};

export default J3RunContextPicker;
