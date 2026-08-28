import { type PushStatusTone } from './PushQualityPlatformUi';
import React, {
  useEffect,
  useMemo,
  useReducer,
  useRef,
  useState,
} from 'react';
import { useRouter } from '../../hooks/useRouter';
import { useTestCasesStore } from '../tms/useTestCasesStore';
import type { PushPersonalizationExperimentPayload } from './types';
import {
  emptyPushPersonalizationBinding,
  pushPersonalizationBindingReducer,
} from './pushPersonalizationBinding';
import { pushErrorText } from './pushQualityLabels';
import { resolvePushQualityProjectId } from './pushQualityQueryKeys';
import { PushQualitySectionShell } from './PushQualitySectionShell';
import { PushPersonalizationDiagnosticsPanel } from './PushPersonalizationDiagnosticsPanel';
import { PushPersonalizationLabHeader } from './PushPersonalizationLabHeader';
import { PushPersonalizationDraftSteps } from './PushPersonalizationDraftSteps';
import { PushPersonalizationDecisionStep } from './PushPersonalizationDecisionStep';
import styles from './PushPersonalizationLabWorkspace.module.css';
import {
  createPushActionDraft,
  createPushExperimentDraft,
  createPushUserContextDraft,
  parsePushPersonalizationDraft,
} from './pushPersonalizationDrafts';
import { usePushPersonalizationCommands } from './usePushPersonalizationCommands';
import { usePushPersonalizationResources } from './usePushPersonalizationResources';

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const SUBJECT_HASH_PATTERN = /^[0-9a-f]{64}$/i;
const ZERO_UUID = '00000000-0000-0000-0000-000000000000';

type WorkflowStatus = {
  label: string;
  tone: PushStatusTone;
};

const validateDraft = (value: string, schemaVersion: string): string | null => {
  try {
    parsePushPersonalizationDraft<unknown>(value, schemaVersion);
    return null;
  } catch (error) {
    return error instanceof Error
      ? error.message
      : 'Проверьте синтаксис и версию схемы JSON';
  }
};

const validateExperimentDraft = (value: string): string | null => {
  const schemaError = validateDraft(
    value,
    'push-personalization-experiment-v1',
  );
  if (schemaError) return schemaError;

  const payload = JSON.parse(value) as PushPersonalizationExperimentPayload;
  if (!Array.isArray(payload.arms) || payload.arms.length < 2) {
    return 'Добавьте не менее двух вариантов эксперимента';
  }
  const allocationTotal = payload.arms.reduce(
    (total, arm) => total + arm.allocationBasisPoints,
    0,
  );
  if (allocationTotal !== 10_000) {
    return `Распределение должно составлять 10 000, сейчас ${allocationTotal}`;
  }
  if (payload.arms.filter(arm => arm.noSend).length !== 1) {
    return 'Добавьте ровно один контрольный вариант без отправки';
  }
  if (payload.arms.some(arm => (
    !arm.noSend
    && (!arm.actionId
      || arm.actionId === ZERO_UUID
      || !UUID_PATTERN.test(arm.actionId))
  ))) {
    return 'Для каждого отправляемого варианта укажите UUID сохранённого действия';
  }
  return null;
};

const listStatus = ({
  count,
  isError,
  isLoading,
  label,
}: {
  count: number;
  isError: boolean;
  isLoading: boolean;
  label: string;
}): WorkflowStatus => {
  if (isError && count > 0) {
    return { label: `${label}: ${count} · данные устарели`, tone: 'warning' };
  }
  if (isError) return { label: 'Данные недоступны', tone: 'danger' };
  if (isLoading) return { label: 'Загрузка…', tone: 'neutral' };
  if (count > 0) return { label: `${label}: ${count}`, tone: 'success' };
  return { label: `${label}: 0`, tone: 'neutral' };
};

export const PushPersonalizationLabWorkspace: React.FC = () => {
  const { navigate, replace, search } = useRouter();
  const storedProjectId = useTestCasesStore(
    (state) => state.selectedProjectId,
  );
  const setStoredProjectId = useTestCasesStore(
    (state) => state.setSelectedProjectId,
  );
  const requestedProjectId = useMemo(
    () => new URLSearchParams(search).get('projectId') ?? '',
    [search],
  );
  const [binding, dispatchBinding] = useReducer(
    pushPersonalizationBindingReducer,
    requestedProjectId || storedProjectId || '',
    emptyPushPersonalizationBinding,
  );
  const {
    projectId,
    contextId,
    experimentId,
    decision,
    sendEventId,
    outcomeRecorded,
    offlineReport,
  } = binding;
  const [subjectHash, setSubjectHash] = useState('');
  const [contextJson, setContextJson] = useState(
    JSON.stringify(createPushUserContextDraft(), null, 2),
  );
  const [actionRef, setActionRef] = useState('');
  const [rowEvaluationId, setRowEvaluationId] = useState('');
  const [actionJson, setActionJson] = useState(
    JSON.stringify(createPushActionDraft(), null, 2),
  );
  const [experimentJson, setExperimentJson] = useState(
    JSON.stringify(createPushExperimentDraft(), null, 2),
  );
  const [localError, setLocalError] = useState<string | null>(null);
  const activeProjectId = useRef(projectId);
  const draftProjectId = useRef(projectId);
  activeProjectId.current = projectId;
  useEffect(() => {
    if (draftProjectId.current === projectId) return;
    draftProjectId.current = projectId;
    setSubjectHash('');
    setContextJson(JSON.stringify(createPushUserContextDraft(), null, 2));
    setActionRef('');
    setRowEvaluationId('');
    setActionJson(JSON.stringify(createPushActionDraft(), null, 2));
    setExperimentJson(JSON.stringify(createPushExperimentDraft(), null, 2));
    setLocalError(null);
  }, [projectId]);

  const {
    actions,
    contexts,
    experiments,
    lift,
    projects,
    readiness,
    selectedExperiment,
    selectedExperimentDetails,
    shuffle,
  } = usePushPersonalizationResources(projectId, experimentId);

  const normalizedSubjectHash = subjectHash.trim();
  const subjectHashIsValid = SUBJECT_HASH_PATTERN.test(normalizedSubjectHash);
  const subjectHashError = normalizedSubjectHash.length === 0
    ? null
    : normalizedSubjectHash.length !== 64
      ? `Сейчас ${normalizedSubjectHash.length} из 64 символов`
      : subjectHashIsValid
        ? null
        : 'Разрешены только шестнадцатеричные символы 0–9 и a–f';
  const normalizedRowEvaluationId = rowEvaluationId.trim();
  const rowEvaluationIdIsValid = UUID_PATTERN.test(normalizedRowEvaluationId);
  const rowEvaluationIdError = normalizedRowEvaluationId.length > 0
    && !rowEvaluationIdIsValid
    ? 'Введите UUID в формате 00000000-0000-0000-0000-000000000000'
    : null;
  const contextJsonError = useMemo(
    () => validateDraft(contextJson, 'push-user-context-v1'),
    [contextJson],
  );
  const actionJsonError = useMemo(
    () => validateDraft(actionJson, 'push-personalization-action-v1'),
    [actionJson],
  );
  const experimentJsonError = useMemo(
    () => validateDraft(experimentJson, 'push-personalization-experiment-v1'),
    [experimentJson],
  );
  const experimentJsonWarning = useMemo(
    () => experimentJsonError ? null : validateExperimentDraft(experimentJson),
    [experimentJson, experimentJsonError],
  );

  const contextCount = contexts.data?.length ?? 0;
  const actionCount = actions.data?.length ?? 0;
  const experimentCount = experiments.data?.length ?? 0;
  const contextStatus = listStatus({
    count: contextCount,
    isError: contexts.isError,
    isLoading: contexts.isLoading,
    label: 'Снимков',
  });
  const actionStatus = listStatus({
    count: actionCount,
    isError: actions.isError,
    isLoading: actions.isLoading,
    label: 'Действий',
  });
  const experimentStatus = listStatus({
    count: experimentCount,
    isError: experiments.isError,
    isLoading: experiments.isLoading,
    label: 'Экспериментов',
  });
  const decisionStatus: WorkflowStatus = decision
    ? {
      label: outcomeRecorded
        ? 'Результат записан'
        : sendEventId
          ? 'Отправка записана'
          : 'Решение получено',
      tone: 'success',
    }
    : {
      label: contextId && experimentId ? 'Готово к запуску' : 'Ожидает входные данные',
      tone: contextId && experimentId ? 'informative' : 'neutral',
    };
  const diagnosticsHaveError = readiness.isError
    || shuffle.isError
    || lift.isError;
  const diagnosticsAreLoading = Boolean(experimentId) && (
    readiness.isLoading || shuffle.isLoading || lift.isLoading
  );
  const diagnosticsStatus: WorkflowStatus = offlineReport
    ? { label: 'Офлайн-отчёт рассчитан', tone: 'success' }
    : diagnosticsHaveError
      ? { label: 'Есть ошибки загрузки', tone: 'danger' }
      : diagnosticsAreLoading
        ? { label: 'Загрузка метрик…', tone: 'neutral' }
        : experimentId
          ? { label: 'Метрики доступны', tone: 'informative' }
          : { label: 'Ожидает эксперимент', tone: 'neutral' };

  const workflowProgress = [
    {
      id: 'personalization-step-context',
      label: 'Контекст',
      detail: contextStatus.label,
      done: contextCount > 0,
    },
    {
      id: 'personalization-step-action',
      label: 'Действие',
      detail: actionStatus.label,
      done: actionCount > 0,
    },
    {
      id: 'personalization-step-experiment',
      label: 'Эксперимент',
      detail: experimentStatus.label,
      done: experimentCount > 0,
    },
    {
      id: 'personalization-step-decision',
      label: 'Решение',
      detail: decisionStatus.label,
      done: Boolean(decision),
    },
    {
      id: 'personalization-step-diagnostics',
      label: 'Диагностика',
      detail: diagnosticsStatus.label,
      done: Boolean(offlineReport),
    },
  ] as const;
  const currentStageIndex = workflowProgress.findIndex(stage => !stage.done);
  const completedStageCount = workflowProgress.filter(stage => stage.done).length;
  const catalogErrorMessages = [
    contexts.isError
      ? pushErrorText(contexts.error, 'Не удалось загрузить снимки контекста')
      : null,
    actions.isError
      ? pushErrorText(actions.error, 'Не удалось загрузить действия')
      : null,
    experiments.isError
      ? pushErrorText(experiments.error, 'Не удалось загрузить эксперименты')
      : null,
  ].filter((message): message is string => Boolean(message));

  const retryFailedCatalogs = () => {
    if (contexts.isError) void contexts.refetch();
    if (actions.isError) void actions.refetch();
    if (experiments.isError) void experiments.refetch();
  };

  useEffect(() => {
    if (!projects.data?.length) return;
    const next = resolvePushQualityProjectId(
      requestedProjectId,
      projectId,
      storedProjectId,
      projects.data,
    );
    if (next !== projectId) {
      activeProjectId.current = next;
      dispatchBinding({ type: 'PROJECT_CHANGED', projectId: next });
    }
    if (next !== storedProjectId) setStoredProjectId(next);
    if (next !== requestedProjectId) {
      replace(
        `/ai-agent-testing/push-quality/personalization?projectId=${
          encodeURIComponent(next)
        }`,
      );
    }
  }, [
    projectId,
    projects.data,
    replace,
    requestedProjectId,
    setStoredProjectId,
    storedProjectId,
  ]);

  useEffect(() => {
    if (!contexts.isSuccess) return;
    dispatchBinding({
      type: 'CONTEXTS_RECONCILED',
      projectId,
      contextIds: (contexts.data ?? []).map((context) => context.id),
    });
  }, [contexts.data, contexts.isSuccess, projectId]);

  useEffect(() => {
    if (!experiments.isSuccess) return;
    dispatchBinding({
      type: 'EXPERIMENTS_RECONCILED',
      projectId,
      experimentIds: (experiments.data ?? []).map(
        (experiment) => experiment.id,
      ),
    });
  }, [experiments.data, experiments.isSuccess, projectId]);

  const {
    decide,
    offline,
    outcome,
    publishContext,
    publishExperiment,
    registerAction,
    send,
  } = usePushPersonalizationCommands({
    activeProjectId,
    binding,
    dispatchBinding,
    drafts: {
      actionJson,
      actionRef,
      contextJson,
      experimentJson,
      rowEvaluationId,
      subjectHash,
    },
    selectedExperiment,
    selectedExperimentDetails: selectedExperimentDetails.data,
    setExperimentJson,
    setLocalError,
  });
  const switchProject = (value: string) => {
    activeProjectId.current = value;
    dispatchBinding({ type: 'PROJECT_CHANGED', projectId: value });
    setStoredProjectId(value || null);
    navigate(`/ai-agent-testing/push-quality/personalization${
      value ? `?projectId=${encodeURIComponent(value)}` : ''
    }`);
  };

  return (
    <PushQualitySectionShell
      activeSection="personalization"
      title="Персонализация"
      projectId={projectId}
      onProjectChange={switchProject}
    >
      <div className={styles.workspace} data-push-personalization-lab>
        <PushPersonalizationLabHeader
          catalogErrorMessages={catalogErrorMessages}
          completedStageCount={completedStageCount}
          currentStageIndex={currentStageIndex}
          localError={localError}
          onDismissError={() => setLocalError(null)}
          onRetryFailedCatalogs={retryFailedCatalogs}
          projectId={projectId}
          workflowProgress={workflowProgress}
        />

        <div className={styles.workflowGrid}>
          <PushPersonalizationDraftSteps
            context={{
              contextJson,
              contextJsonError,
              isPending: publishContext.isPending,
              onContextJsonChange: setContextJson,
              onPublish: () => {
                setLocalError(null);
                publishContext.mutate();
              },
              onSubjectHashChange: setSubjectHash,
              projectId,
              status: contextStatus,
              subjectHash,
              subjectHashError,
              subjectHashIsValid,
            }}
            action={{
              actionCount,
              actionJson,
              actionJsonError,
              actionRef,
              isPending: registerAction.isPending,
              onActionJsonChange: setActionJson,
              onActionRefChange: setActionRef,
              onCreateExperimentTemplate: () => setExperimentJson(
                JSON.stringify(
                  createPushExperimentDraft(actions.data?.[0]?.id),
                  null,
                  2,
                ),
              ),
              onRegister: () => {
                setLocalError(null);
                registerAction.mutate();
              },
              onRowEvaluationIdChange: setRowEvaluationId,
              projectId,
              rowEvaluationId,
              rowEvaluationIdError,
              rowEvaluationIdIsValid,
              status: actionStatus,
            }}
            experiment={{
              experimentJson,
              experimentJsonError,
              experimentJsonWarning,
              isPending: publishExperiment.isPending,
              onExperimentJsonChange: setExperimentJson,
              onPublish: () => {
                setLocalError(null);
                publishExperiment.mutate();
              },
              projectId,
              status: experimentStatus,
            }}
          />

          <PushPersonalizationDecisionStep
            contextId={contextId}
            contexts={contexts.data ?? []}
            contextsAreLoading={contexts.isLoading}
            contextsHaveError={contexts.isError}
            decision={decision}
            decideIsPending={decide.isPending}
            experimentId={experimentId}
            experiments={experiments.data ?? []}
            experimentsAreLoading={experiments.isLoading}
            experimentsHaveError={experiments.isError}
            onContextChange={(value) => {
              dispatchBinding({
                type: 'CONTEXT_SELECTED',
                contextId: value,
              });
            }}
            onDecide={() => {
              setLocalError(null);
              decide.mutate();
            }}
            onExperimentChange={(value) => {
              dispatchBinding({
                type: 'EXPERIMENT_SELECTED',
                experimentId: value,
              });
            }}
            onOutcome={() => {
              setLocalError(null);
              outcome.mutate();
            }}
            onSend={() => {
              setLocalError(null);
              send.mutate();
            }}
            outcomeIsPending={outcome.isPending}
            outcomeRecorded={outcomeRecorded}
            projectId={projectId}
            sendEventId={sendEventId}
            sendIsPending={send.isPending}
            status={decisionStatus.label}
            statusTone={decisionStatus.tone}
          />

          <PushPersonalizationDiagnosticsPanel
            experimentId={experimentId}
            incrementalLift={lift}
            offlineEnabled={Boolean(selectedExperimentDetails.data)}
            offlinePending={offline.isPending}
            offlineReport={offlineReport}
            onEvaluateOffline={() => {
              setLocalError(null);
              offline.mutate();
            }}
            readiness={readiness}
            shuffleTest={shuffle}
            status={diagnosticsStatus.label}
            statusTone={diagnosticsStatus.tone}
          />
        </div>
      </div>
    </PushQualitySectionShell>
  );
};
