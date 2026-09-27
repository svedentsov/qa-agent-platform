import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Loader2, Play } from 'lucide-react';
import { useCallback, useEffect, useRef, useState } from 'react';
import toast from 'react-hot-toast';
import type { ContextMenuItem } from '../../components/menu/molecules';
import {
  createPushEvaluatorRerun,
  getPushEvaluatorRerun,
} from './api';
import type {
  PushEvaluatorRerunOperationV1,
  PushEvaluatorRerunStatusV1,
} from './pushQualityAuditApiContract.generated';
import { pushErrorText } from './pushQualityLabels';
import { pushIdentityQuery, pushQualityKeys } from './pushQualityQueryKeys';

type ActiveOperation = {
  operationId: string;
  actionKey: string;
};

const isInProgress = (status: PushEvaluatorRerunStatusV1): boolean => (
  status === 'QUEUED' || status === 'RUNNING'
);

export const pushEvaluatorRerunStatusLabel = (
  status: PushEvaluatorRerunStatusV1,
): string => ({
  QUEUED: 'В очереди',
  RUNNING: 'Выполняется',
  COMPLETED: 'Завершена',
  PARTIAL: 'Завершена частично',
  FAILED: 'Ошибка',
}[status]);

export const pushEvaluatorRerunProgressLabel = (
  rerun: Pick<
    PushEvaluatorRerunOperationV1,
    'status' | 'targetCount' | 'completedCount' | 'failedCount'
  >,
): string => {
  const counts = `${rerun.completedCount.toLocaleString('ru-RU')}`
    + `/${rerun.targetCount.toLocaleString('ru-RU')}`;
  const failures = rerun.failedCount > 0
    ? ` · ошибок: ${rerun.failedCount.toLocaleString('ru-RU')}`
    : '';
  return `${pushEvaluatorRerunStatusLabel(rerun.status)} · ${counts}${failures}`;
};

const actionKeyFor = (evaluatorCode: string): string => evaluatorCode;

const terminalToast = (operation: PushEvaluatorRerunOperationV1): void => {
  const progress = pushEvaluatorRerunProgressLabel(operation);
  if (operation.status === 'COMPLETED') {
    toast.success(`Повторная проверка завершена · ${progress}`);
  } else {
    toast.error(`Повторная проверка: ${progress}`);
  }
};

export const usePushEvaluatorRerunAction = (runId: string) => {
  const queryClient = useQueryClient();
  const busyRef = useRef(false);
  const [submittingKey, setSubmittingKey] = useState<string | null>(null);
  const [activeOperation, setActiveOperation] = useState<ActiveOperation | null>(
    null,
  );
  const operationQuery = useQuery({
    queryKey: pushQualityKeys.evaluatorRerun(
      runId,
      activeOperation?.operationId ?? 'idle',
    ),
    queryFn: () => getPushEvaluatorRerun(
      runId,
      activeOperation!.operationId,
    ),
    enabled: Boolean(activeOperation),
    retry: 2,
    refetchInterval: (query) => {
      const operation = query.state.data;
      if (operation && !isInProgress(operation.status)) return false;
      return query.state.error ? 5_000 : 1_500;
    },
    refetchIntervalInBackground: true,
    ...pushIdentityQuery,
  });

  const invalidateResults = useCallback(async () => {
    const invalidations = [
      queryClient.invalidateQueries({
        queryKey: pushQualityKeys.sourceRowsRoot(runId),
      }),
      queryClient.invalidateQueries({ queryKey: pushQualityKeys.rowsRoot(runId) }),
      queryClient.invalidateQueries({
        queryKey: pushQualityKeys.evaluatorResultsSummary(runId),
      }),
      queryClient.invalidateQueries({
        queryKey: pushQualityKeys.evaluatorRowsRoot(runId),
      }),
      queryClient.invalidateQueries({
        queryKey: ['push-quality-all-evaluator-rows', runId],
      }),
      queryClient.invalidateQueries({
        queryKey: pushQualityKeys.dashboardRoot(runId),
      }),
    ];
    await Promise.all(invalidations);
  }, [queryClient, runId]);

  useEffect(() => {
    const operation = operationQuery.data;
    if (!activeOperation || !operation || isInProgress(operation.status)) return;
    terminalToast(operation);
    void invalidateResults();
    busyRef.current = false;
    setActiveOperation(null);
    setSubmittingKey(null);
  }, [activeOperation, invalidateResults, operationQuery.data]);

  const run = useCallback(async (
    evaluatorCode: string,
  ) => {
    if (busyRef.current) return;
    const actionKey = actionKeyFor(evaluatorCode);
    const idempotencyKey = globalThis.crypto?.randomUUID?.();
    if (!idempotencyKey) {
      toast.error('Браузер не поддерживает безопасный ключ запуска проверки');
      return;
    }

    busyRef.current = true;
    setSubmittingKey(actionKey);
    try {
      const operation = await createPushEvaluatorRerun(
        runId,
        { evaluatorCode, target: { kind: 'AUDIT' } },
        idempotencyKey,
      );
      queryClient.setQueryData(
        pushQualityKeys.evaluatorRerun(runId, operation.operationId),
        operation,
      );
      setActiveOperation({ operationId: operation.operationId, actionKey });
      setSubmittingKey(null);
      toast.success('Запуск проверки принят');
      void invalidateResults();
    } catch (error) {
      busyRef.current = false;
      setSubmittingKey(null);
      toast.error(pushErrorText(error, 'Не удалось запустить проверку'));
    }
  }, [invalidateResults, queryClient, runId]);

  const getRerunActionItems = useCallback((
    rawEvaluatorCode: string | null | undefined,
    onSelectEvaluator?: () => void,
  ): ContextMenuItem[] => {
    const evaluatorCode = rawEvaluatorCode?.trim() ?? '';
    const actionKey = evaluatorCode ? actionKeyFor(evaluatorCode) : null;
    const active = Boolean(activeOperation || submittingKey);
    const isCurrentAction = actionKey != null && (
      actionKey === submittingKey
      || actionKey === activeOperation?.actionKey
    );
    return [{
      key: 'push-evaluator-rerun',
      label: 'Запуск проверки',
      icon: isCurrentAction && active
        ? <Loader2 size={16} className="animate-spin" aria-hidden="true" />
        : <Play size={16} aria-hidden="true" />,
      disabled: active || (!evaluatorCode && !onSelectEvaluator),
      onClick: () => {
        if (evaluatorCode) void run(evaluatorCode);
        else onSelectEvaluator?.();
      },
    }];
  }, [activeOperation, run, submittingKey]);

  const runAuditRerun = useCallback((rawEvaluatorCode: string) => {
    const evaluatorCode = rawEvaluatorCode.trim();
    if (evaluatorCode) void run(evaluatorCode);
  }, [run]);

  return { getRerunActionItems, runAuditRerun };
};
