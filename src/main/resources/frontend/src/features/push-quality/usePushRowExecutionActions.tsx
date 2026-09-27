import { useQueryClient } from '@tanstack/react-query';
import { Play, RefreshCw, Square } from 'lucide-react';
import { useCallback, useMemo, useState } from 'react';
import toast from 'react-hot-toast';
import type { ContextMenuItem } from '../../components/menu/molecules';
import {
  cancelPushRowEvaluation,
  createPushRowEvaluation,
  getPushRowDetail,
  retryPushRowEvaluation,
} from './api';
import {
  clearPendingPushRowCommand,
  clearPendingPushRowRetryKey,
  ensurePendingPushRowCommand,
  ensurePendingPushRowRetryKey,
  fingerprintPushRowEvaluationRequest,
  markPendingPushRowCommandCreated,
} from './pushQualityPendingCommandStore';
import {
  acknowledgePushOperation,
  completePushOperation,
  fingerprintPushOperationPayload,
  preparePushOperation,
} from './pushOperationJournal';
import { pushQualityKeys } from './pushQualityQueryKeys';
import type {
  PushRowDetail,
  PushRowEvaluationRequest,
} from './types';

export type PushRowExecutionTarget = {
  rowId: string;
  rowNumber?: number | string;
  rowEvaluationId?: string | null;
  evaluationStatus?: string | null;
  latestIsBatch?: boolean;
};

type PushRowExecutionCommand = 'START' | 'RESTART' | 'RUN' | 'STOP';

type CommandOutcome = {
  status: 'SUCCEEDED' | 'SKIPPED' | 'FAILED';
  target: PushRowExecutionTarget;
  error?: unknown;
};

class IneligibleRowCommandError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'IneligibleRowCommandError';
  }
}

const activeStatus = (status: string | null | undefined): boolean => (
  status === 'QUEUED'
  || status === 'VALIDATING'
  || status === 'EVALUATING'
  || status === 'AGGREGATING'
);

const allowed = (detail: PushRowDetail, code: string): boolean => (
  detail.allowedActions.some(action => action.code === code && action.enabled)
);

const disabledActionReason = (
  detail: PushRowDetail,
  code: string,
  fallback: string,
): string => {
  const reason = detail.allowedActions.find(
    action => action.code === code,
  )?.disabledReason;
  return ({
    SOURCE_EXPIRED: 'Срок хранения исходных данных истёк',
    HISTORICAL_REVISION_IMMUTABLE:
      'Действие недоступно для исторической ревизии',
    TECHNICAL_RETRY_REQUIRED:
      'Для строки доступен только повтор технической ошибки',
    ROW_EVALUATION_ACTIVE: 'Проверки строки уже выполняются',
    INDIVIDUAL_REVISION_REQUIRED:
      'Действие доступно только для индивидуального запуска',
    FAILED_REVISION_REQUIRED:
      'Технический повтор доступен только после ошибки',
    ACTIVE_REVISION_REQUIRED: 'У строки нет активных проверок',
  } as Record<string, string>)[reason ?? ''] ?? fallback;
};

const secureOperationId = (): string => {
  const value = globalThis.crypto?.randomUUID?.();
  if (!value) throw new Error('Безопасный идентификатор операции недоступен');
  return value;
};

const uniqueTargets = (
  targets: PushRowExecutionTarget[],
): PushRowExecutionTarget[] => {
  const unique = new Map<string, PushRowExecutionTarget>();
  targets.forEach(target => {
    if (!unique.has(target.rowId)) unique.set(target.rowId, target);
  });
  return [...unique.values()];
};

const mapWithConcurrency = async <T, R>(
  values: T[],
  concurrency: number,
  mapper: (value: T) => Promise<R>,
): Promise<R[]> => {
  const results = new Array<R>(values.length);
  let nextIndex = 0;
  const worker = async () => {
    while (nextIndex < values.length) {
      const index = nextIndex;
      nextIndex += 1;
      results[index] = await mapper(values[index]);
    }
  };
  await Promise.all(
    Array.from({ length: Math.min(concurrency, values.length) }, worker),
  );
  return results;
};

const commandLabel = (
  command: PushRowExecutionCommand,
  count: number,
): string => {
  const suffix = count > 1 ? ` (${count})` : '';
  if (command === 'START') return `Запустить проверки${suffix}`;
  if (command === 'RESTART') return `Перезапустить проверки${suffix}`;
  if (command === 'RUN') return 'Запуск проверки';
  return `Остановить проверки${suffix}`;
};

const commandSuccessText = (
  command: PushRowExecutionCommand,
  succeeded: number,
): string => {
  if (command === 'START') return `Запущено строк: ${succeeded}`;
  if (command === 'RESTART') return `Перезапущено строк: ${succeeded}`;
  if (command === 'RUN') return `Запущено или перезапущено строк: ${succeeded}`;
  return `Остановлено строк: ${succeeded}`;
};

const runCreate = async (
  detail: PushRowDetail,
  semanticCachePolicy: 'ALLOW_REUSE' | 'BYPASS',
  reason: string,
): Promise<void> => {
  const request: PushRowEvaluationRequest = {
    mode: 'SAME_CONTENT',
    semanticCachePolicy,
    reason,
  };
  const requestFingerprint = await fingerprintPushRowEvaluationRequest(request);
  const pending = ensurePendingPushRowCommand({
    runId: detail.runId,
    rowId: detail.rowId,
    sourceRowEvaluationId: detail.rowEvaluationId,
    sourceEtag: detail.etag,
    mode: request.mode,
    semanticCachePolicy: request.semanticCachePolicy,
    requestFingerprint,
  }, secureOperationId);
  const created = await createPushRowEvaluation(
    detail,
    request,
    pending.idempotencyKey,
  );
  markPendingPushRowCommandCreated(detail.runId, detail.rowId, created);
  clearPendingPushRowCommand(detail.runId, detail.rowId);
};

const runRetry = async (detail: PushRowDetail): Promise<void> => {
  const idempotencyKey = ensurePendingPushRowRetryKey(
    detail.runId,
    detail.rowId,
    detail.rowEvaluationId,
    secureOperationId,
  );
  await retryPushRowEvaluation(detail, idempotencyKey);
  clearPendingPushRowRetryKey(
    detail.runId,
    detail.rowId,
    detail.rowEvaluationId,
  );
};

const runCancel = async (detail: PushRowDetail): Promise<void> => {
  const scope = [detail.runId, detail.rowId, detail.rowEvaluationId] as const;
  const requestFingerprint = await fingerprintPushOperationPayload({
    command: 'CANCEL',
    rowEvaluationId: detail.rowEvaluationId,
  });
  const operation = preparePushOperation({
    kind: 'row-cancel',
    scope,
    requestFingerprint,
    lifecycleToken: `${detail.rowEvaluationId}|cancel`,
  });
  await cancelPushRowEvaluation(detail, operation.idempotencyKey);
  acknowledgePushOperation('row-cancel', scope);
  completePushOperation('row-cancel', scope);
};

const executeOne = async (
  runId: string,
  command: PushRowExecutionCommand,
  target: PushRowExecutionTarget,
): Promise<void> => {
  const detail = await getPushRowDetail(runId, target.rowId);
  if (command === 'RUN') {
    if (detail.evaluationStatus === 'FAILED'
      && allowed(detail, 'RETRY_TECHNICAL_FAILURE')) {
      await runRetry(detail);
      return;
    }
    if (activeStatus(detail.evaluationStatus)) {
      throw new IneligibleRowCommandError(
        disabledActionReason(
          detail,
          'REEVALUATE_SAME_CONTENT',
          'Проверки строки уже выполняются',
        ),
      );
    }
    if (!allowed(detail, 'REEVALUATE_SAME_CONTENT')) {
      throw new IneligibleRowCommandError(
        disabledActionReason(
          detail,
          detail.evaluationStatus === 'FAILED'
            ? 'RETRY_TECHNICAL_FAILURE'
            : 'REEVALUATE_SAME_CONTENT',
          'Строку нельзя запустить в текущем состоянии',
        ),
      );
    }
    const isFirstIndividualRun = detail.contributesToBatchVerdict
      && detail.evaluationStatus !== 'FAILED';
    await runCreate(
      detail,
      isFirstIndividualRun ? 'ALLOW_REUSE' : 'BYPASS',
      isFirstIndividualRun
        ? 'Запуск выбранной строки из таблицы аудита'
        : 'Перезапуск выбранной строки из таблицы аудита',
    );
    return;
  }
  if (command === 'START') {
    if (!detail.contributesToBatchVerdict
      || !allowed(detail, 'REEVALUATE_SAME_CONTENT')) {
      throw new IneligibleRowCommandError(
        disabledActionReason(
          detail,
          'REEVALUATE_SAME_CONTENT',
          'Для строки уже создано индивидуальное вычисление',
        ),
      );
    }
    await runCreate(
      detail,
      'ALLOW_REUSE',
      'Запуск выбранной строки из таблицы аудита',
    );
    return;
  }
  if (command === 'RESTART') {
    if (detail.evaluationStatus === 'FAILED'
      && allowed(detail, 'RETRY_TECHNICAL_FAILURE')) {
      await runRetry(detail);
      return;
    }
    if (!activeStatus(detail.evaluationStatus)
      && allowed(detail, 'REEVALUATE_SAME_CONTENT')) {
      await runCreate(
        detail,
        'BYPASS',
        'Перезапуск выбранной строки из таблицы аудита',
      );
      return;
    }
    throw new IneligibleRowCommandError(
      disabledActionReason(
        detail,
        detail.evaluationStatus === 'FAILED'
          ? 'RETRY_TECHNICAL_FAILURE'
          : 'REEVALUATE_SAME_CONTENT',
        'Строку нельзя перезапустить в текущем состоянии',
      ),
    );
  }
  if (!allowed(detail, 'CANCEL_ROW_EVALUATION')) {
    throw new IneligibleRowCommandError(
      disabledActionReason(
        detail,
        'CANCEL_ROW_EVALUATION',
        'У строки нет активного индивидуального вычисления',
      ),
    );
  }
  await runCancel(detail);
};

export const usePushRowExecutionActions = (runId: string) => {
  const queryClient = useQueryClient();
  const [pendingCommand, setPendingCommand] =
    useState<PushRowExecutionCommand | null>(null);

  const refresh = useCallback(async (targets: PushRowExecutionTarget[]) => {
    await Promise.all([
      queryClient.invalidateQueries({
        queryKey: pushQualityKeys.sourceRowsRoot(runId),
      }),
      queryClient.invalidateQueries({
        queryKey: pushQualityKeys.rowsRoot(runId),
      }),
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
      ...targets.map(target => queryClient.invalidateQueries({
        queryKey: pushQualityKeys.rowRoot(runId, target.rowId),
      })),
    ]);
  }, [queryClient, runId]);

  const execute = useCallback(async (
    command: PushRowExecutionCommand,
    rawTargets: PushRowExecutionTarget[],
  ) => {
    if (pendingCommand) return;
    const targets = uniqueTargets(rawTargets);
    if (targets.length === 0) return;

    setPendingCommand(command);
    try {
      const outcomes = await mapWithConcurrency(
        targets,
        4,
        async (target): Promise<CommandOutcome> => {
          try {
            await executeOne(runId, command, target);
            return { status: 'SUCCEEDED', target };
          } catch (error) {
            return {
              status: error instanceof IneligibleRowCommandError
                ? 'SKIPPED'
                : 'FAILED',
              target,
              error,
            };
          }
        },
      );
      const succeeded = outcomes.filter(
        outcome => outcome.status === 'SUCCEEDED',
      ).length;
      const skipped = outcomes.filter(
        outcome => outcome.status === 'SKIPPED',
      ).length;
      const failed = outcomes.length - succeeded - skipped;
      if (succeeded === outcomes.length) {
        toast.success(commandSuccessText(command, succeeded));
      } else if (succeeded > 0) {
        toast.error(
          `${commandSuccessText(command, succeeded)} · `
          + `пропущено: ${skipped} · ошибок: ${failed}`,
        );
      } else {
        const firstError = outcomes.find(outcome => outcome.error)?.error;
        const detail = firstError instanceof Error
          ? firstError.message
          : 'Команда недоступна для выбранных строк';
        toast.error(`${detail} · пропущено: ${skipped} · ошибок: ${failed}`);
      }
      await refresh(targets);
    } finally {
      setPendingCommand(null);
    }
  }, [pendingCommand, refresh, runId]);

  const getExecutionActionItems = useCallback((
    rawTargets: PushRowExecutionTarget[],
  ): ContextMenuItem[] => {
    const targets = uniqueTargets(rawTargets);
    const count = targets.length;
    const statusKnown = targets.every(target => target.evaluationStatus);
    const canStart = !statusKnown || targets.some(target => (
      target.latestIsBatch !== false
      && target.evaluationStatus === 'COMPLETED'
    ));
    const canRestart = !statusKnown || targets.some(target => (
      !activeStatus(target.evaluationStatus)
    ));
    // Completed-report tables intentionally render an immutable batch
    // snapshot. A newer individual revision can therefore be active while
    // the visible row still says "COMPLETED". Keep Stop discoverable and let
    // the authoritative row-detail resource validate it at click time.
    const canStop = count > 0;

    return [
      {
        key: 'push-row-start-checks',
        label: pendingCommand === 'START'
          ? 'Запускаем проверки…'
          : commandLabel('START', count),
        icon: <Play size={16} aria-hidden="true" />,
        disabled: Boolean(pendingCommand) || !canStart,
        onClick: () => { void execute('START', targets); },
      },
      {
        key: 'push-row-restart-checks',
        label: pendingCommand === 'RESTART'
          ? 'Перезапускаем проверки…'
          : commandLabel('RESTART', count),
        icon: <RefreshCw size={16} aria-hidden="true" />,
        disabled: Boolean(pendingCommand) || !canRestart,
        onClick: () => { void execute('RESTART', targets); },
      },
      {
        key: 'push-row-stop-checks',
        label: pendingCommand === 'STOP'
          ? 'Останавливаем проверки…'
          : commandLabel('STOP', count),
        icon: <Square size={16} aria-hidden="true" />,
        variant: 'danger',
        disabled: Boolean(pendingCommand) || !canStop,
        onClick: () => { void execute('STOP', targets); },
      },
    ];
  }, [execute, pendingCommand]);

  const getSourceRowActionItems = useCallback((
    rawTargets: PushRowExecutionTarget[],
  ): ContextMenuItem[] => {
    const targets = uniqueTargets(rawTargets);
    const canRun = targets.length > 0 && (!targets.every(
      target => target.evaluationStatus,
    ) || targets.some(target => !activeStatus(target.evaluationStatus)));

    return [
      {
        key: 'push-row-run-check',
        label: pendingCommand === 'RUN'
          ? 'Запускаем проверку…'
          : 'Запуск проверки',
        icon: <Play size={16} aria-hidden="true" />,
        disabled: Boolean(pendingCommand) || !canRun,
        onClick: () => { void execute('RUN', targets); },
      },
      {
        key: 'push-row-stop-checks',
        label: pendingCommand === 'STOP'
          ? 'Останавливаем проверки…'
          : commandLabel('STOP', targets.length),
        icon: <Square size={16} aria-hidden="true" />,
        variant: 'danger',
        disabled: Boolean(pendingCommand) || targets.length === 0,
        onClick: () => { void execute('STOP', targets); },
      },
    ];
  }, [execute, pendingCommand]);

  return useMemo(() => ({
    getExecutionActionItems,
    getSourceRowActionItems,
    pendingCommand,
  }), [getExecutionActionItems, getSourceRowActionItems, pendingCommand]);
};
