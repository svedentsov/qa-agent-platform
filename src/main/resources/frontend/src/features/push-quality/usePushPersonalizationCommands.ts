import { useMutation, useQueryClient } from '@tanstack/react-query';
import type {
  Dispatch,
  MutableRefObject,
  SetStateAction,
} from 'react';
import {
  createPushPersonalizationDecision,
  evaluatePushOfflinePolicy,
  getPushPersonalizationAction,
  publishPushPersonalizationExperiment,
  publishPushUserContext,
  recordPushPersonalizationOutcome,
  recordPushPersonalizationSendEvent,
  registerPushPersonalizationAction,
} from './api';
import {
  acknowledgePushOperation,
  completePushOperation,
} from './pushOperationJournal';
import type {
  PushPersonalizationBindingAction,
  PushPersonalizationBindingState,
} from './pushPersonalizationBinding';
import {
  createPushExperimentDraft,
  parsePushPersonalizationDraft,
  PUSH_PERSONALIZATION_DAY_MS,
} from './pushPersonalizationDrafts';
import { pushErrorText } from './pushQualityLabels';
import { invalidatePushQualityMutation } from './pushQualityQueryKeys';
import type {
  PushOfflinePolicyEvaluationRequest,
  PushPersonalizationActionMetadata,
  PushPersonalizationExperiment,
  PushPersonalizationExperimentPayload,
  PushPersonalizationExperimentSummary,
  PushUserContextPayload,
} from './types';
import { useIdempotentOperation } from './useIdempotentOperation';

const EMPTY_SCOPE_ID = '00000000-0000-0000-0000-000000000000';

export type PushPersonalizationDraftValues = {
  actionJson: string;
  actionRef: string;
  contextJson: string;
  experimentJson: string;
  rowEvaluationId: string;
  subjectHash: string;
};

type Args = {
  activeProjectId: MutableRefObject<string>;
  binding: PushPersonalizationBindingState;
  dispatchBinding: Dispatch<PushPersonalizationBindingAction>;
  drafts: PushPersonalizationDraftValues;
  selectedExperiment: PushPersonalizationExperimentSummary | undefined;
  selectedExperimentDetails: PushPersonalizationExperiment | undefined;
  setExperimentJson: Dispatch<SetStateAction<string>>;
  setLocalError: Dispatch<SetStateAction<string | null>>;
};

const commandErrorText = (error: unknown): string => pushErrorText(
  error,
  'Операция завершилась ошибкой',
);

export const usePushPersonalizationCommands = ({
  activeProjectId,
  binding,
  dispatchBinding,
  drafts,
  selectedExperiment,
  selectedExperimentDetails,
  setExperimentJson,
  setLocalError,
}: Args) => {
  const queryClient = useQueryClient();
  const {
    contextId,
    decision,
    experimentId,
    projectId,
    sendEventId,
  } = binding;
  const {
    actionJson,
    actionRef,
    contextJson,
    experimentJson,
    rowEvaluationId,
    subjectHash,
  } = drafts;
  const decisionOperation = useIdempotentOperation(
    'personalization-decision',
    [
      projectId || EMPTY_SCOPE_ID,
      contextId || EMPTY_SCOPE_ID,
      experimentId || EMPTY_SCOPE_ID,
    ],
  );
  const sendOperation = useIdempotentOperation(
    'personalization-send',
    [projectId || EMPTY_SCOPE_ID, decision?.id ?? EMPTY_SCOPE_ID],
  );
  const outcomeOperation = useIdempotentOperation(
    'personalization-outcome',
    [projectId || EMPTY_SCOPE_ID, decision?.id ?? EMPTY_SCOPE_ID],
  );

  const publishContext = useMutation({
    mutationFn: () => publishPushUserContext(projectId, {
      subjectKeyHash: subjectHash.trim(),
      payload: parsePushPersonalizationDraft<PushUserContextPayload>(
        contextJson,
        'push-user-context-v1',
      ),
      expiresAt: new Date(
        Date.now() + 30 * PUSH_PERSONALIZATION_DAY_MS,
      ).toISOString(),
    }),
    onSuccess: (value) => {
      dispatchBinding({
        type: 'CONTEXT_PUBLISHED',
        projectId: value.projectId,
        contextId: value.id,
      });
      void invalidatePushQualityMutation(queryClient, {
        type: 'PERSONALIZATION_CONTEXT_PUBLISHED',
        projectId: value.projectId,
      });
    },
    onError: (error) => setLocalError(commandErrorText(error)),
  });
  const registerAction = useMutation({
    mutationFn: () => registerPushPersonalizationAction(projectId, {
      actionRef: actionRef.trim(),
      rowEvaluationId: rowEvaluationId.trim(),
      metadata: parsePushPersonalizationDraft<
        PushPersonalizationActionMetadata
      >(actionJson, 'push-personalization-action-v1'),
    }),
    onSuccess: (value) => {
      if (value.projectId === activeProjectId.current) {
        setExperimentJson(
          JSON.stringify(createPushExperimentDraft(value.id), null, 2),
        );
      }
      void invalidatePushQualityMutation(queryClient, {
        type: 'PERSONALIZATION_ACTION_REGISTERED',
        projectId: value.projectId,
      });
    },
    onError: (error) => setLocalError(commandErrorText(error)),
  });
  const publishExperiment = useMutation({
    mutationFn: () => publishPushPersonalizationExperiment(
      projectId,
      parsePushPersonalizationDraft<PushPersonalizationExperimentPayload>(
        experimentJson,
        'push-personalization-experiment-v1',
      ),
    ),
    onSuccess: (value) => {
      dispatchBinding({
        type: 'EXPERIMENT_PUBLISHED',
        projectId: value.projectId,
        experimentId: value.id,
      });
      void invalidatePushQualityMutation(queryClient, {
        type: 'PERSONALIZATION_EXPERIMENT_PUBLISHED',
        projectId: value.projectId,
        experimentId: value.id,
      });
    },
    onError: (error) => setLocalError(commandErrorText(error)),
  });
  const decide = useMutation({
    mutationFn: async () => {
      const operation = await decisionOperation.prepare({
        contextSnapshotId: contextId,
        experimentId,
      }, {
        projectId,
        contextSnapshotId: contextId,
        experimentId,
      });
      const value = await createPushPersonalizationDecision(
        projectId,
        contextId,
        experimentId,
        operation.idempotencyKey,
      );
      return { value, operation };
    },
    onSuccess: ({ value, operation }) => {
      acknowledgePushOperation(operation.kind, operation.scope);
      dispatchBinding({
        type: 'DECISION_RECEIVED',
        projectId: value.projectId,
        contextId: value.contextSnapshotId,
        experimentId: value.experimentId,
        decision: value,
      });
    },
    onError: (error) => setLocalError(commandErrorText(error)),
  });
  const send = useMutation({
    mutationFn: async () => {
      if (!decision) throw new Error('Personalization decision is required');
      const request = {
        eventType: 'DISPATCHED',
        providerReferenceHash: null,
      } as const;
      const operation = await sendOperation.prepareTimestamped(request, {
        decisionId: decision.id,
        selectedActionRef: decision.selectedActionRef,
      });
      const value = await recordPushPersonalizationSendEvent(
        projectId,
        decision.id,
        { ...request, occurredAt: operation.occurredAt! },
        operation.idempotencyKey,
      );
      return { value, operation };
    },
    onSuccess: ({ value, operation }) => {
      completePushOperation(operation.kind, operation.scope);
      dispatchBinding({
        type: 'SEND_RECORDED',
        projectId: value.projectId,
        decisionId: value.decisionId,
        sendEventId: value.id,
      });
    },
    onError: (error) => setLocalError(commandErrorText(error)),
  });
  const outcome = useMutation({
    mutationFn: async () => {
      if (!decision) throw new Error('Personalization decision is required');
      const request = {
        sendEventId: decision.noSend ? null : sendEventId,
        outcomeType: selectedExperiment?.primaryOutcome ?? 'CONVERSION',
        value: 1,
      } as const;
      const operation = await outcomeOperation.prepareTimestamped(request, {
        decisionId: decision.id,
        sendEventId: request.sendEventId,
        outcomeType: request.outcomeType,
      });
      const value = await recordPushPersonalizationOutcome(
        projectId,
        decision.id,
        { ...request, occurredAt: operation.occurredAt! },
        operation.idempotencyKey,
      );
      return {
        value,
        experimentId: decision.experimentId,
        operation,
      };
    },
    onSuccess: ({
      value,
      experimentId: recordedExperimentId,
      operation,
    }) => {
      completePushOperation(operation.kind, operation.scope);
      dispatchBinding({
        type: 'OUTCOME_RECORDED',
        projectId: value.projectId,
        decisionId: value.decisionId,
      });
      void invalidatePushQualityMutation(queryClient, {
        type: 'PERSONALIZATION_OUTCOME_RECORDED',
        projectId: value.projectId,
        experimentId: recordedExperimentId,
      });
    },
    onError: (error) => setLocalError(commandErrorText(error)),
  });
  const offline = useMutation({
    mutationFn: async () => {
      if (!selectedExperimentDetails) {
        throw new Error('Выберите загруженный эксперимент');
      }
      const sendArms = selectedExperimentDetails.payload.arms.filter(
        (arm) => !arm.noSend && arm.actionId,
      );
      const persistedActions = await Promise.all(
        sendArms.map((arm) => getPushPersonalizationAction(
          projectId,
          arm.actionId ?? '',
        )),
      );
      const actionById = new Map(
        persistedActions.map((item) => [item.id, item.actionRef]),
      );
      const targetPolicy = selectedExperimentDetails.payload.arms.map(
        (arm) => {
          if (arm.noSend) {
            return {
              actionRef: 'NO_SEND',
              probability: arm.allocationBasisPoints / 10_000,
            };
          }
          const persistedActionRef = actionById.get(arm.actionId ?? '');
          if (!persistedActionRef) {
            throw new Error(
              `Для варианта ${arm.armCode} не найдено сохранённое действие`,
            );
          }
          return {
            actionRef: persistedActionRef,
            probability: arm.allocationBasisPoints / 10_000,
          };
        },
      );
      const request: PushOfflinePolicyEvaluationRequest = {
        experimentId,
        outcomeType: selectedExperimentDetails.payload.primaryOutcome,
        targetPolicyVersion: 'ui-baseline-v1',
        targetPolicy,
        maximumImportanceWeight: 20,
      };
      const report = await evaluatePushOfflinePolicy(projectId, request);
      return { report, projectId, experimentId };
    },
    onSuccess: ({
      report,
      projectId: evaluatedProjectId,
      experimentId: evaluatedExperimentId,
    }) => {
      dispatchBinding({
        type: 'OFFLINE_RECORDED',
        projectId: evaluatedProjectId,
        experimentId: evaluatedExperimentId,
        report,
      });
    },
    onError: (error) => setLocalError(commandErrorText(error)),
  });

  return {
    decide,
    offline,
    outcome,
    publishContext,
    publishExperiment,
    registerAction,
    send,
  };
};
