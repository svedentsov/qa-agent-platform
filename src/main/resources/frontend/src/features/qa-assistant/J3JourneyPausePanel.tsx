import React, { useCallback, useEffect, useRef, useState } from 'react';
import { AlertTriangle, CheckCircle2, RefreshCw, TestTube2, XCircle } from 'lucide-react';
import { v4 as uuidv4 } from 'uuid';
import type {
  J3CandidateRun,
  J3JourneyPauseView,
  QaAssistantClient,
  QaAssistantScope,
} from './types';
import styles from './QaAssistantPanel.module.css';

interface Props {
  scope: QaAssistantScope;
  assistantRunId: string;
  client: QaAssistantClient;
  disabled?: boolean;
  onError?(message: string): void;
}

const phaseText = {
  REPRODUCTION: {
    title: 'Подтверждение воспроизведения',
    help: 'Выберите отдельный завершённый прогон, в котором повторилось то же падение.',
    approve: 'Использовать как воспроизведение',
  },
  DEFECT_DRAFT: {
    title: 'Проверка черновика дефекта',
    help: 'Другой пользователь должен проверить точный текст и принять решение.',
    approve: 'Утвердить черновик',
  },
  RETEST: {
    title: 'Подтверждение исправления',
    help: 'Выберите отдельный успешный прогон после изменения кода.',
    approve: 'Использовать как повторную проверку',
  },
} as const;

const exactDecision = (
  result: J3JourneyPauseView,
  expected: J3JourneyPauseView,
  scope: QaAssistantScope,
) => {
  if (result.pauseId !== expected.pauseId
    || result.approvalId !== expected.approvalId
    || result.targetHash !== expected.targetHash
    || result.snapshotHash !== expected.snapshotHash
    || result.phase !== expected.phase
    || result.workspaceId !== scope.workspaceId) {
    throw new Error('Сервер вернул решение для другого шага разбора падения');
  }
  return result;
};

const runSummary = (run: J3CandidateRun) => (
  `${run.status === 'PASSED' ? 'успешно' : 'есть падение'} · `
  + `${run.passedTests}/${run.totalTests} пройдено · код ${run.commitHash.slice(0, 10)}`
);

export const J3JourneyPausePanel: React.FC<Props> = ({
  scope,
  assistantRunId,
  client,
  disabled = false,
  onError = () => undefined,
}) => {
  const [pause, setPause] = useState<J3JourneyPauseView | null>(null);
  const [candidates, setCandidates] = useState<J3CandidateRun[]>([]);
  const [selectedRunRef, setSelectedRunRef] = useState('');
  const [reason, setReason] = useState('');
  const [loading, setLoading] = useState(true);
  const [pending, setPending] = useState(false);
  const [candidateLoading, setCandidateLoading] = useState(false);
  const decisionKeys = useRef<Record<string, string>>({});
  const pauseSeen = useRef(false);

  useEffect(() => {
    let active = true;
    const refresh = async () => {
      try {
        const current = await client.findJ3JourneyPause(scope, assistantRunId);
        if (!active) return;
        if (current.workspaceId !== scope.workspaceId) {
          throw new Error('Сервер вернул шаг из другой рабочей области');
        }
        pauseSeen.current = true;
        setPause(current);
        setLoading(false);
      } catch (failure) {
        if (!active) return;
        // До первой серверной остановки ответ «ещё не готово» является нормальным.
        if (pauseSeen.current) {
          onError(failure instanceof Error ? failure.message : 'Не удалось обновить шаг J3');
        }
      }
    };
    void refresh();
    const timer = window.setInterval(() => void refresh(), 1_500);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, [assistantRunId, client, onError, scope]);

  const loadCandidates = useCallback(async () => {
    if (!pause || pause.decisionState !== 'PENDING' || pause.phase === 'DEFECT_DRAFT') return;
    setCandidateLoading(true);
    try {
      const available = await client.listJ3CandidateRuns(scope, pause.pauseId);
      setCandidates(available);
      if (selectedRunRef && !available.some((run) => run.runRef === selectedRunRef)) {
        setSelectedRunRef('');
      }
    } catch (failure) {
      onError(failure instanceof Error ? failure.message : 'Не удалось получить подходящие прогоны');
    } finally {
      setCandidateLoading(false);
    }
  }, [client, onError, pause, scope, selectedRunRef]);

  useEffect(() => {
    setSelectedRunRef('');
    setReason('');
    setCandidates([]);
    if (pause?.decisionState === 'PENDING' && pause.phase !== 'DEFECT_DRAFT') {
      void loadCandidates();
    }
    // Выбор должен сбрасываться только при переходе к другой серверной остановке.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pause?.pauseId]);

  const decide = async (decision: 'APPROVED' | 'REJECTED') => {
    if (!pause) return;
    const exactReason = reason.trim();
    if (!exactReason) {
      onError('Добавьте краткое пояснение к решению');
      return;
    }
    if (decision === 'APPROVED' && pause.phase !== 'DEFECT_DRAFT' && !selectedRunRef) {
      onError('Сначала выберите подходящий завершённый прогон');
      return;
    }
    const runRef = decision === 'APPROVED' ? selectedRunRef : '';
    const fingerprint = [pause.pauseId, decision, runRef, exactReason].join('|');
    const idempotencyKey = decisionKeys.current[fingerprint]
      || `j3-human-decision-${uuidv4()}`;
    decisionKeys.current[fingerprint] = idempotencyKey;
    setPending(true);
    onError('');
    try {
      const result = decision === 'APPROVED'
        ? await client.approveJ3JourneyPause(
          scope, pause.pauseId, pause.approvalId, runRef, exactReason, idempotencyKey,
        )
        : await client.rejectJ3JourneyPause(
          scope, pause.pauseId, pause.approvalId, exactReason, idempotencyKey,
        );
      setPause(exactDecision(result, pause, scope));
      delete decisionKeys.current[fingerprint];
    } catch (failure) {
      onError(failure instanceof Error ? failure.message : 'Решение не сохранено');
    } finally {
      setPending(false);
    }
  };

  if (loading && !pause) {
    return (
      <div className={styles.warning} role="status">
        <RefreshCw size={16} /> Ждём этап, на котором требуется решение пользователя.
      </div>
    );
  }
  if (!pause) return null;
  const copy = phaseText[pause.phase];
  const runSelection = pause.phase !== 'DEFECT_DRAFT';

  return (
    <section className={styles.card} aria-label="Решение пользователя по разбору падения J3">
      <div className={styles.cardTitle}>
        <TestTube2 size={18} />
        <div><h3>{copy.title}</h3><span>{copy.help}</span></div>
      </div>
      <div className={styles.approvalSummary} role="status">
        <strong>
          {pause.decisionState === 'PENDING' ? 'Ожидается решение' : `Решение: ${pause.decisionState}`}
        </strong>
        <span>Автор запуска: {pause.requestedBy}</span>
        <span>Состояние задачи: {pause.taskStatus}</span>
        {pause.decidedBy && <span>Решение принял: {pause.decidedBy}</span>}
      </div>

      {pause.phase === 'DEFECT_DRAFT' && pause.draft && (
        <article className={styles.findingReview}>
          <header><strong>{pause.draft.title}</strong><span>{pause.draft.severity}</span></header>
          <div><strong>Описание</strong><pre className={styles.reviewMaterialText}>{pause.draft.description}</pre></div>
          <small>Тип: {pause.draft.issueType}. Проект: {pause.draft.trackerProject}.</small>
          <div className={styles.warning}>
            <AlertTriangle size={16} /> Черновик должен проверить пользователь, который не запускал этот процесс.
          </div>
        </article>
      )}

      {runSelection && pause.decisionState === 'PENDING' && (
        <div className={styles.field}>
          <div className={styles.approvalActions}>
            <strong>Подходящие завершённые прогоны</strong>
            <button type="button" className={styles.secondary} onClick={() => void loadCandidates()}
              disabled={disabled || pending || candidateLoading}>
              <RefreshCw size={14} /> {candidateLoading ? 'Проверяем…' : 'Обновить список'}
            </button>
          </div>
          {candidates.length === 0 && !candidateLoading && (
            <div className={styles.warning} role="status">
              <AlertTriangle size={16} /> Пока нет прогона, который соответствует этому шагу.
            </div>
          )}
          {candidates.map((run) => (
            <label className={styles.findingReview} key={run.runRef}>
              <span>
                <input type="radio" name={`j3-run-${pause.pauseId}`} value={run.runRef}
                  checked={selectedRunRef === run.runRef}
                  onChange={() => setSelectedRunRef(run.runRef)}
                  disabled={disabled || pending} />{' '}
                <strong>{run.title}</strong>
              </span>
              <small>{run.sourceLabel} · {runSummary(run)} · {new Date(run.completedAt).toLocaleString('ru-RU')}</small>
            </label>
          ))}
        </div>
      )}

      {pause.decisionState === 'PENDING' ? (
        <>
          <label className={styles.field}>
            <span>Пояснение к решению</span>
            <textarea value={reason} onChange={(event) => setReason(event.target.value)}
              disabled={disabled || pending} placeholder="Что проверено и почему принято это решение?" />
          </label>
          <div className={styles.approvalActions}>
            <button type="button" className={styles.primary} onClick={() => void decide('APPROVED')}
              disabled={disabled || pending}>
              <CheckCircle2 size={15} /> {pending ? 'Сохраняем…' : copy.approve}
            </button>
            <button type="button" className={styles.danger} onClick={() => void decide('REJECTED')}
              disabled={disabled || pending}>
              <XCircle size={15} /> Отклонить этот шаг
            </button>
          </div>
        </>
      ) : (
        <div className={styles.warning} role="status">
          <RefreshCw size={16} /> Решение сохранено. Помощник продолжит процесс с этого места.
        </div>
      )}
    </section>
  );
};

export default J3JourneyPausePanel;
