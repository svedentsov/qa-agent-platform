import { useMutation, useQueryClient } from '@tanstack/react-query';
import React, { useState } from 'react';
import { ApiError } from '../../api';
import {
  PushButton,
  PushStatusBadge,
  type PushStatusTone,
} from './PushQualityPlatformUi';
import type { PushQualityGoldenPipelineRunV1 } from './pushEvaluatorQualityApiContract.generated';
import { startPushGoldenPipelineRun } from './pushGoldenProgramApi';
import { pushQualityKeys } from './pushQualityQueryKeys';
import { useIdempotentOperation } from './useIdempotentOperation';
import styles from './PushDatasetsPage.module.css';

const RUN_STATUS_LABELS: Record<PushQualityGoldenPipelineRunV1['status'], string> = {
  RUNNING: 'Выполняется',
  COMPLETED: 'Завершено',
  COMPLETED_WITH_REJECTIONS: 'Завершено с отклонениями',
  FAILED: 'Завершено с ошибкой',
  CANCELLED: 'Остановлено',
};

const runStatusTone = (
  status: PushQualityGoldenPipelineRunV1['status'],
): PushStatusTone => {
  if (status === 'COMPLETED') return 'success';
  if (status === 'COMPLETED_WITH_REJECTIONS') return 'warning';
  if (status === 'FAILED') return 'danger';
  if (status === 'CANCELLED') return 'neutral';
  return 'informative';
};

const SAFE_FAILURE_CODE = /^[A-Z][A-Z0-9_]{2,120}$/;

const safeFailureCode = (value: unknown): string | null => {
  if (typeof value !== 'string') return null;
  const code = value.trim();
  return SAFE_FAILURE_CODE.test(code) ? code : null;
};

const errorCode = (error: unknown): string => {
  if (error instanceof ApiError) {
    const body = typeof error.responseBody === 'object'
      && error.responseBody !== null
      ? error.responseBody as Record<string, unknown>
      : null;
    return safeFailureCode(body?.code)
      ?? safeFailureCode(body?.errorCode)
      // Spring's RFC 9457 representation carries a typed ResponseStatusException reason in detail.
      ?? safeFailureCode(body?.detail)
      ?? `HTTP_${error.status}`;
  }
  return 'CLIENT_ERROR';
};

const invalidatePipelineQueries = async (
  queryClient: ReturnType<typeof useQueryClient>,
  projectId: string,
  programId: string,
): Promise<void> => {
  await Promise.all([
    queryClient.invalidateQueries({
      queryKey: pushQualityKeys.datasets(projectId),
    }),
    queryClient.invalidateQueries({
      queryKey: ['push-quality-golden-datasets-current', projectId],
    }),
    queryClient.invalidateQueries({
      queryKey: ['push-quality-golden-pipeline-run-current', projectId, programId],
    }),
    queryClient.invalidateQueries({
      queryKey: ['push-quality-golden-pipeline-run-history', projectId, programId],
    }),
  ]);
};

export const PushGoldenPipelineRunControl = ({
  projectId,
  programId,
  canCurateGolden,
  currentRun,
}: {
  projectId: string;
  programId: string;
  canCurateGolden: boolean;
  currentRun?: PushQualityGoldenPipelineRunV1 | null;
}) => {
  const queryClient = useQueryClient();
  const operation = useIdempotentOperation(
    'golden-pipeline-run-start',
    [projectId, programId],
  );
  const [startedRun, setStartedRun] = useState<PushQualityGoldenPipelineRunV1 | null>(null);
  const start = useMutation({
    mutationFn: async () => {
      const request = { programId };
      const attempt = await operation.prepare(request, { programId });
      return startPushGoldenPipelineRun(
        projectId,
        request,
        attempt.idempotencyKey,
      );
    },
    onSuccess: async (run) => {
      operation.complete();
      setStartedRun(run);
      await invalidatePipelineQueries(queryClient, projectId, programId);
    },
  });

  if (!programId) return null;

  const run = startedRun ?? currentRun ?? null;
  const runIsActive = start.isPending || run?.status === 'RUNNING';

  return (
    <section
      className={`${styles.goldenPipelineProgress} ${styles.goldenPipelineProgressCompact}`}
      aria-label="Управление запуском Golden pipeline"
      data-golden-pipeline-run-control="true"
      data-golden-pipeline-run-status={run?.status}
    >
      <div className={styles.goldenPipelineHeading}>
        <div>
          <strong>Запуск Golden pipeline</strong>
        </div>
        {run && (
          <PushStatusBadge tone={runStatusTone(run.status)}>
            {RUN_STATUS_LABELS[run.status]}
          </PushStatusBadge>
        )}
      </div>
      <PushButton
        type="button"
        appearance="primary"
        disabled={!canCurateGolden || runIsActive}
        aria-busy={start.isPending}
        onClick={() => start.mutate()}
      >
        {start.isPending
          ? 'Запускаем…'
          : run?.status === 'RUNNING'
            ? 'Запуск уже выполняется'
            : 'Запустить Golden pipeline'}
      </PushButton>
      {!canCurateGolden && (
        <p className={styles.goldenPipelineWarning}>
          Для запуска требуется право управления Golden-наборами.
        </p>
      )}
      {start.isError && (
        <p className={styles.goldenPipelineWarning} role="alert">
          Запуск не принят сервером. Код: <code>{errorCode(start.error)}</code>
        </p>
      )}
      {start.isSuccess && (
        <p className={styles.goldenPipelineMeta} role="status">
          Запуск принят сервером; состояние обновляется из БД.
        </p>
      )}
      {run && (
        <div className={styles.goldenPipelineMeta}>
          <span>Программа: <code>{run.programId}</code></span>
          <span>Этап: <code>{run.stage}</code></span>
          <span>Run: <code>{run.id}</code></span>
          {run.failureCode && <span>Код причины: <code>{run.failureCode}</code></span>}
        </div>
      )}
    </section>
  );
};
