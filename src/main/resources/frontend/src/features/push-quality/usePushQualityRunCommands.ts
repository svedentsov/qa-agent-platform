import {
  useMutation,
  useQueryClient,
} from '@tanstack/react-query';
import type { Dispatch, MutableRefObject, SetStateAction } from 'react';
import { useEffect, useRef } from 'react';
import { confirmAction } from '@/components/confirmation/confirmAction';
import {
  cancelPushEvaluation,
  getPushEvaluationStatus,
  pausePushEvaluation,
  rescorePushEvaluation,
  resumePushEvaluation,
  retryPushEvaluation,
  startPushEvaluation,
  replacePushEvaluationSource,
  updatePushEvaluationMetadata,
  uploadPushEvaluationCsv,
} from './api';
import type { PushAuditProfileOption } from './api';
import {
  invalidatePushQualityMutation,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import type {
  PushColumnMapping,
  PushColumnMappingProposal,
  PushEvaluationResponse,
} from './types';
import type { UpdatePushEvaluationMetadataRequestV1 } from './pushQualityAuditApiContract.generated';
import { useIdempotentOperation } from './useIdempotentOperation';
import {
  buildPushQualityRunUrl,
  clearProvisionalPushQualityAuditRoute,
} from './pushQualityNewAuditRoute';

type UploadRequest = {
  file: File;
  projectId: string;
  sequence: number;
  apiVersion: 'v1';
  auditName: string;
  auditDescription: string;
  auditMetadataRevision: number;
  replacementDraft: PushEvaluationResponse | null;
};

type MetadataSaveRequest = UpdatePushEvaluationMetadataRequestV1 & {
  draft: PushEvaluationResponse;
  auditMetadataRevision: number;
};

type RescoreRequest = {
  runId: string;
  idempotencyKey: string;
  targetProfileId: string;
  targetProfileVersion: number;
};

type ProfileIdentity = {
  id: string;
  version: number;
  name: string;
};

type UsePushQualityRunCommandsOptions = {
  draft: PushEvaluationResponse | null;
  run: PushEvaluationResponse | null;
  projectId: string;
  auditName: string;
  auditDescription: string;
  auditMetadataRevision: number;
  auditMetadataDirty: boolean;
  auditMetadataBaselineReady: boolean;
  onNewDraftCreated?: (
    response: PushEvaluationResponse,
    metadata: {
      auditName: string;
      auditDescription: string;
      auditMetadataRevision: number;
    },
  ) => void;
  onAuditMetadataSaved?: (
    response: PushEvaluationResponse,
    auditMetadataRevision: number,
  ) => void;
  activeProjectId: MutableRefObject<string>;
  file: File | null;
  setFile: Dispatch<SetStateAction<File | null>>;
  setDraft: Dispatch<SetStateAction<PushEvaluationResponse | null>>;
  setMapping: Dispatch<SetStateAction<PushColumnMappingProposal>>;
  mappedDraftRunId: MutableRefObject<string | null>;
  mapping: PushColumnMappingProposal;
  profileId: string;
  setProfileId: Dispatch<SetStateAction<string>>;
  campaignContext: string;
  referenceSnapshotId: string;
  profiles: PushAuditProfileOption[];
  initialRunId?: string;
  fileInput: MutableRefObject<HTMLInputElement | null>;
  setProjectId: Dispatch<SetStateAction<string>>;
  setStoredProjectId: (projectId: string) => void;
  navigate: (path: string) => void;
  replace: (path: string) => void;
  rescoreAvailable: boolean;
  effectiveRescoreProfile: ProfileIdentity | null;
  rescoreProfileIsReplacement: boolean;
};

export const emptyPushColumnMapping: PushColumnMappingProposal = {
  id: null,
  insightTitle: null,
  insightDescription: null,
  pushTitle: null,
  pushText: null,
};

export const isSupportedUploadFile = (file: File): boolean => (
  /\.(csv|xlsx)$/i.test(file.name)
);

const createIdempotencyKey = (): string => (
  globalThis.crypto?.randomUUID?.()
  ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`
);

const completeColumnMapping = (
  mapping: PushColumnMappingProposal,
): PushColumnMapping => {
  if (!mapping.pushTitle || !mapping.pushText) {
    throw new Error('Сопоставьте заголовок и текст push');
  }
  const insightPairComplete = Boolean(mapping.insightTitle)
    === Boolean(mapping.insightDescription);
  const values = Object.values(mapping).filter(
    (value): value is string => Boolean(value),
  );
  if (!insightPairComplete || new Set(values).size !== values.length) {
    throw new Error(
      'Выберите разные колонки; для инсайта укажите оба поля или ни одного',
    );
  }
  return {
    pushTitle: mapping.pushTitle,
    pushText: mapping.pushText,
    id: mapping.id,
    insightTitle: mapping.insightTitle,
    insightDescription: mapping.insightDescription,
  };
};

export const usePushQualityRunCommands = ({
  draft,
  run,
  projectId,
  auditName,
  auditDescription,
  auditMetadataRevision,
  auditMetadataDirty,
  auditMetadataBaselineReady,
  onNewDraftCreated,
  onAuditMetadataSaved,
  activeProjectId,
  file,
  setFile,
  setDraft,
  setMapping,
  mappedDraftRunId,
  mapping,
  profileId,
  setProfileId,
  campaignContext,
  referenceSnapshotId,
  profiles,
  initialRunId,
  fileInput,
  setProjectId,
  setStoredProjectId,
  navigate,
  replace,
  rescoreAvailable,
  effectiveRescoreProfile,
  rescoreProfileIsReplacement,
}: UsePushQualityRunCommandsOptions) => {
  const queryClient = useQueryClient();
  const idempotencyKey = useRef(createIdempotencyKey());
  const rescoreIdempotencyKey = useRef(createIdempotencyKey());
  const uploadSequence = useRef(0);
  const retryOperation = useIdempotentOperation('run-retry', [
    run?.projectId ?? projectId,
    run?.runId ?? initialRunId ?? draft?.runId
      ?? '00000000-0000-0000-0000-000000000000',
  ]);

  const syncRun = (response: PushEvaluationResponse) => {
    queryClient.setQueryData(
      pushQualityKeys.run(response.runId),
      response,
    );
    void invalidatePushQualityMutation(queryClient, {
      type: 'RUN_SNAPSHOT_APPLIED',
      projectId: response.projectId,
      runId: response.runId,
    });
    if (response.projectId === activeProjectId.current) {
      setDraft(response);
    }
  };

  const metadataMutation = useMutation({
    mutationFn: (request: MetadataSaveRequest) => {
      const { draft: sourceDraft, auditMetadataRevision: _revision, ...metadata } = request;
      return updatePushEvaluationMetadata(
        sourceDraft.runId,
        metadata,
        sourceDraft.etag,
      );
    },
    onSuccess: (response, request) => {
      syncRun(response);
      onAuditMetadataSaved?.(response, request.auditMetadataRevision);
    },
  });

  const uploadMutation = useMutation({
    mutationFn: async (request: UploadRequest) => {
      if (!request.replacementDraft) {
        return uploadPushEvaluationCsv(request.projectId, request.file);
      }
      const response = await replacePushEvaluationSource(
        request.replacementDraft.runId,
        request.file,
        request.replacementDraft.etag,
      );
      if (response.runId !== request.replacementDraft.runId) {
        throw new Error('Сервер вернул другой ID аудита при замене файла.');
      }
      return response;
    },
    onSuccess: async (response, request) => {
      void invalidatePushQualityMutation(queryClient, {
        type: 'HISTORY_CHANGED',
        projectId: response.projectId,
      });
      if (
        request.sequence !== uploadSequence.current
        || response.projectId !== request.projectId
      ) {
        return;
      }
      const uploadedDraft: PushEvaluationResponse = {
        ...response,
        apiVersion: 'v1',
      };
      queryClient.setQueryData(
        pushQualityKeys.run(response.runId),
        uploadedDraft,
      );
      const isReplacement = Boolean(request.replacementDraft);
      if (!isReplacement) onNewDraftCreated?.(uploadedDraft, request);
      setDraft(uploadedDraft);
      setFile(null);
      if (isReplacement) {
        setMapping(
          uploadedDraft.preflight.proposedColumnMapping ?? emptyPushColumnMapping,
        );
        mappedDraftRunId.current = uploadedDraft.runId;
      } else if (initialRunId) {
        clearProvisionalPushQualityAuditRoute(initialRunId);
        replace(buildPushQualityRunUrl(response.runId, response.projectId));
      }
      if (!isReplacement) {
        const requestedName = request.auditName.trim();
        const requestedDescription = request.auditDescription.trim();
        const nextMetadata = {
          auditName: requestedName || uploadedDraft.auditName,
          auditDescription: requestedDescription || null,
        };
        if (
          nextMetadata.auditName !== uploadedDraft.auditName
          || nextMetadata.auditDescription !== uploadedDraft.auditDescription
        ) {
          try {
            await metadataMutation.mutateAsync({
              draft: uploadedDraft,
              ...nextMetadata,
              auditMetadataRevision: request.auditMetadataRevision,
            });
          } catch {
            // The uploaded draft stays addressable. The metadata error and retry
            // action are surfaced by metadataMutation in the setup form.
          }
        }
      }
      idempotencyKey.current = createIdempotencyKey();
    },
    onError: (_error, request) => {
      if (
        request.replacementDraft
        && request.sequence === uploadSequence.current
      ) {
        setFile(null);
        setDraft(request.replacementDraft);
      }
    },
  });

  const startMutation = useMutation({
    mutationFn: () => startPushEvaluation(
      {
        ...draft!,
        apiVersion: 'v1',
      },
      {
        columnMapping: completeColumnMapping(mapping),
        evaluationProfileId: profileId,
        campaignContext: campaignContext.trim() || null,
        referenceSnapshotId: referenceSnapshotId || null,
      },
      idempotencyKey.current,
    ),
    onSuccess: syncRun,
  });

  const cancelMutation = useMutation({
    mutationFn: (runId: string) => cancelPushEvaluation(runId),
    onSuccess: syncRun,
  });

  const pauseMutation = useMutation({
    mutationFn: (runId: string) => pausePushEvaluation(runId),
    onSuccess: syncRun,
  });

  const resumeMutation = useMutation({
    mutationFn: (runId: string) => resumePushEvaluation(runId),
    onSuccess: syncRun,
  });

  const retryMutation = useMutation({
    mutationFn: async (source: PushEvaluationResponse) => {
      const operation = await retryOperation.prepare(
        { reasonCode: 'USER_TECHNICAL_RETRY' },
        {
          runStatus: source.status,
          jobStatus: source.job?.status ?? null,
          checkpointRowNumber: source.job?.checkpointRowNumber ?? null,
          attemptCount: source.job?.attemptCount ?? null,
          nextAttemptAt: source.job?.nextAttemptAt ?? null,
          failureCode: source.job?.failureCode ?? source.failureCode,
        },
      );
      return retryPushEvaluation(source.runId, operation.idempotencyKey);
    },
    onSuccess: async (_, source) => {
      retryOperation.acknowledge();
      syncRun(await getPushEvaluationStatus(source.runId));
    },
  });

  const rescoreMutation = useMutation({
    mutationFn: ({
      runId,
      idempotencyKey: commandKey,
      targetProfileId,
      targetProfileVersion,
    }: RescoreRequest) => rescorePushEvaluation(
      runId,
      {
        evaluationProfileId: targetProfileId,
        evaluationProfileVersion: targetProfileVersion,
      },
      commandKey,
    ),
    onSuccess: (response) => {
      syncRun(response);
      navigate(`/ai-agent-testing/push-quality/${response.runId}`);
    },
  });

  useEffect(() => {
    rescoreIdempotencyKey.current = createIdempotencyKey();
  }, [draft?.runId]);

  const chooseFile = (
    next: File | null,
    preserveConfiguredDraft = false,
  ): number => {
    const nextSequence = uploadSequence.current + 1;
    uploadSequence.current = nextSequence;
    setFile(next);
    setDraft(null);
    if (!preserveConfiguredDraft) {
      setMapping(emptyPushColumnMapping);
      mappedDraftRunId.current = null;
    }
    uploadMutation.reset();
    startMutation.reset();
    cancelMutation.reset();
    pauseMutation.reset();
    resumeMutation.reset();
    retryMutation.reset();
    rescoreMutation.reset();
    return nextSequence;
  };

  const chooseAndUploadFile = (next: File | null) => {
    if (!next) {
      uploadSequence.current += 1;
      setFile(null);
      if (initialRunId && run && !run.evaluationStarted) setDraft(run);
      uploadMutation.reset();
      return;
    }
    const existingEditableRun = initialRunId
      && run
      && !run.evaluationStarted
      && run.status === 'UPLOADED'
      ? run
      : null;
    if (existingEditableRun && (
      auditMetadataDirty
      || !auditMetadataBaselineReady
      || metadataMutation.isPending
      || metadataMutation.isError
      || runCommandPendingLabel
    )) return;
    const replacementDraft = existingEditableRun;
    const sequence = chooseFile(
      next,
      Boolean(replacementDraft),
    );
    if (
      projectId
      && isSupportedUploadFile(next)
      && next.size <= 10 * 1024 * 1024
    ) {
      uploadMutation.mutate({
        file: next,
        projectId,
        sequence,
        apiVersion: 'v1',
        auditName,
        auditDescription,
        auditMetadataRevision,
        replacementDraft,
      });
    }
  };

  const changeProfile = (nextProfileId: string) => {
    if (
      uploadMutation.isPending
      || metadataMutation.isPending
      || auditMetadataDirty
      || !auditMetadataBaselineReady
      || metadataMutation.isError
    ) return;
    const nextProfile = profiles.find(
      profile => profile.id === nextProfileId,
    );
    setProfileId(nextProfileId);
    if (file && projectId && nextProfile) {
      const sequence = chooseFile(
        file,
        Boolean(initialRunId && run && !run.evaluationStarted),
      );
      uploadMutation.mutate({
        file,
        projectId,
        sequence,
        apiVersion: 'v1',
        auditName,
        auditDescription,
        auditMetadataRevision,
        replacementDraft: initialRunId && run && !run.evaluationStarted
          ? run
          : null,
      });
    }
  };

  const changeProject = (nextProjectId: string) => {
    activeProjectId.current = nextProjectId;
    setProjectId(nextProjectId);
    if (nextProjectId) setStoredProjectId(nextProjectId);
    setProfileId('');
    chooseFile(null);
  };

  const reset = () => {
    chooseFile(null);
    idempotencyKey.current = createIdempotencyKey();
    if (fileInput.current) fileInput.current.value = '';
    if (initialRunId) navigate('/ai-agent-testing/push-quality/audits');
  };

  const startFullAuditAgain = async () => {
    if (!run || !rescoreAvailable || !effectiveRescoreProfile) return;
    if (await confirmAction({
      title: rescoreProfileIsReplacement
        ? 'Пересчитать аудит с новым профилем?'
        : 'Повторить весь аудит?',
      message: rescoreProfileIsReplacement
        ? `Будет создан новый неизменяемый запуск с профилем «${effectiveRescoreProfile.name}», `
          + `версия ${effectiveRescoreProfile.version}, для повторной проверки всего файла. `
          + 'Сохранённые результаты LLM будут переиспользованы без новых обращений к модели. '
          + 'Исходный запуск и его диагностика не изменятся.'
        : 'Будет создан новый неизменяемый запуск для повторной проверки всего файла '
          + 'со снимком конфигурации исходного аудита. Исходный запуск и его диагностика '
          + 'не изменятся. Сохранённые результаты LLM будут переиспользованы без новых '
          + 'обращений к модели. Чтобы применить текущий конфигурируемый план, загрузите '
          + 'файл как новый аудит.',
      confirmLabel: rescoreProfileIsReplacement
        ? 'Пересчитать аудит'
        : 'Повторить аудит',
      tone: 'warning',
    })) {
      rescoreMutation.mutate({
        runId: run.runId,
        idempotencyKey: rescoreIdempotencyKey.current,
        targetProfileId: effectiveRescoreProfile.id,
        targetProfileVersion: effectiveRescoreProfile.version,
      });
    }
  };

  const cancelCurrentRun = async () => {
    if (!run) return;
    if (await confirmAction({
      title: 'Отменить аудит?',
      message: 'Уже сохранённые диагностические данные останутся доступны.',
      confirmLabel: 'Отменить аудит',
      tone: 'warning',
    })) {
      cancelMutation.mutate(run.runId);
    }
  };

  const runCommandPendingLabel = startMutation.isPending
    || resumeMutation.isPending
    ? 'Запускаем проверки аудита…'
    : retryMutation.isPending || rescoreMutation.isPending
      ? 'Перезапускаем проверки аудита…'
      : cancelMutation.isPending
        ? 'Останавливаем проверки аудита…'
        : '';
  const runCommandError = cancelMutation.isError
    ? {
        error: cancelMutation.error,
        fallback: 'Не удалось остановить проверки аудита.',
      }
    : resumeMutation.isError
      ? {
          error: resumeMutation.error,
          fallback: 'Не удалось запустить проверки аудита.',
        }
      : retryMutation.isError
        ? {
            error: retryMutation.error,
            fallback: 'Не удалось перезапустить этап проверок.',
          }
        : rescoreMutation.isError
          ? {
              error: rescoreMutation.error,
              fallback: 'Не удалось запустить повторный аудит.',
            }
          : null;

  return {
    uploadMutation,
    metadataMutation,
    startMutation,
    cancelMutation,
    pauseMutation,
    resumeMutation,
    retryMutation,
    rescoreMutation,
    rescoreIdempotencyKey,
    runCommandPendingLabel,
    runCommandError,
    syncRun,
    chooseFile,
    chooseAndUploadFile,
    changeProfile,
    changeProject,
    reset,
    startFullAuditAgain,
    cancelCurrentRun,
  };
};
