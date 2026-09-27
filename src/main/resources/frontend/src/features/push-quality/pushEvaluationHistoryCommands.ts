import { useQueryClient } from '@tanstack/react-query';
import React, {
  useCallback,
  useEffect,
  useRef,
  useState,
  type Dispatch,
  type SetStateAction,
} from 'react';
import {
  Download,
  ExternalLink,
  RefreshCw,
  Trash2,
} from 'lucide-react';
import type { ContextMenuItem } from '../../components/menu';
import { confirmAction } from '@/components/confirmation/confirmAction';
import {
  deletePushEvaluation,
  downloadPushSourceCsv,
  getPushEvaluationStatus,
  rescorePushEvaluation,
} from './api';
import type {
  PushEvaluationHistoryItem,
  PushEvaluationHistoryResponse,
} from './types';
import { pushErrorText } from './pushQualityLabels';
import { savePushDownload } from './pushQualityDownloads';
import {
  invalidatePushQualityMutation,
  pushQualityKeys,
} from './pushQualityQueryKeys';
import { PushSpinner } from './PushQualityPlatformUi';

const RESCORE_ELIGIBLE_STATUSES = new Set([
  'FAILED',
  'COMPLETED',
  'CANCELLED',
]);

const createIdempotencyKey = (): string => (
  typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
    ? crypto.randomUUID()
    : `push-rescore-${Date.now()}-${Math.random().toString(16).slice(2)}`
);

const canRescore = (item: PushEvaluationHistoryItem): boolean => (
  item.sourceState === 'AVAILABLE'
  && RESCORE_ELIGIBLE_STATUSES.has(item.status)
);

type Options = {
  projectId: string;
  allProjects: boolean;
  onOpen: (runId: string, projectId?: string) => void;
  history: PushEvaluationHistoryResponse | undefined;
  page: number;
  pageSize: number;
  setPage: Dispatch<SetStateAction<number>>;
  selectedHistoryItems: PushEvaluationHistoryItem[];
  setSelectedIds: Dispatch<SetStateAction<Set<string>>>;
};

export const usePushEvaluationHistoryCommands = ({
  projectId,
  allProjects,
  onOpen,
  history,
  page,
  pageSize,
  setPage,
  selectedHistoryItems,
  setSelectedIds,
}: Options) => {
  const [downloadRunId, setDownloadRunId] = useState<string | null>(null);
  const [downloadError, setDownloadError] = useState<string | null>(null);
  const [deleteRunId, setDeleteRunId] = useState<string | null>(null);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [bulkDeletePending, setBulkDeletePending] = useState(false);
  const [bulkDeleteError, setBulkDeleteError] = useState<string | null>(null);
  const [rescoreRunId, setRescoreRunId] = useState<string | null>(null);
  const [rescoreError, setRescoreError] = useState<string | null>(null);
  const rescoreIdempotencyKeys = useRef(new Map<string, string>());
  const queryClient = useQueryClient();

  useEffect(() => {
    setDeleteError(null);
    setBulkDeleteError(null);
    setRescoreError(null);
  }, [allProjects, projectId]);

  const handleDownload = useCallback(async (
    item: PushEvaluationHistoryItem,
  ) => {
    if (
      item.sourceState !== 'AVAILABLE'
      || downloadRunId
      || bulkDeletePending
    ) return;
    setDownloadRunId(item.runId);
    setDownloadError(null);
    try {
      const download = await downloadPushSourceCsv(item.runId);
      savePushDownload(download.blob, download.filename);
    } catch (error) {
      setDownloadError(pushErrorText(
        error,
        'Не удалось скачать исходный CSV.',
      ));
    } finally {
      setDownloadRunId(null);
    }
  }, [bulkDeletePending, downloadRunId]);

  const handleDelete = useCallback(async (
    item: PushEvaluationHistoryItem,
  ) => {
    if (deleteRunId || bulkDeletePending) return;
    const confirmed = await confirmAction({
      title: 'Удалить загруженный файл?',
      message: 'Запись аудита, исходный CSV и результаты обработки '
        + 'станут недоступны. Это действие нельзя отменить.',
      confirmLabel: 'Удалить',
      tone: 'danger',
    });
    if (!confirmed) return;

    setDeleteRunId(item.runId);
    setDeleteError(null);
    try {
      await deletePushEvaluation(item.runId);
      if ((history?.items.length ?? 0) === 1 && page > 0) {
        setPage(current => Math.max(0, current - 1));
      }
      await invalidatePushQualityMutation(queryClient, {
        type: 'HISTORY_CHANGED',
        projectId: item.projectId ?? projectId,
      });
    } catch (error) {
      setDeleteError(pushErrorText(
        error,
        'Не удалось удалить запись аудита.',
      ));
    } finally {
      setDeleteRunId(null);
    }
  }, [
    bulkDeletePending,
    deleteRunId,
    history?.items.length,
    page,
    projectId,
    queryClient,
    setPage,
  ]);

  const handleBulkDelete = useCallback(async (
    requestedItems: PushEvaluationHistoryItem[] = selectedHistoryItems,
  ) => {
    const items = [...requestedItems];
    if (
      items.length === 0
      || deleteRunId
      || rescoreRunId
      || bulkDeletePending
    ) return;

    const confirmed = await confirmAction({
      title: `Удалить ${items.length} ${items.length === 1 ? 'запись' : 'записи'}?`,
      message: 'Записи аудитов, исходные файлы и результаты обработки '
        + 'станут недоступны. Это действие нельзя отменить.',
      confirmLabel: `Удалить ${items.length}`,
      tone: 'danger',
    });
    if (!confirmed) return;

    setBulkDeletePending(true);
    setBulkDeleteError(null);
    setDeleteError(null);

    const outcomes = await Promise.allSettled(
      items.map(item => deletePushEvaluation(item.runId)),
    );
    const deletedItems = items.filter((_, index) => (
      outcomes[index]?.status === 'fulfilled'
    ));
    const failedItems = items.filter((_, index) => (
      outcomes[index]?.status === 'rejected'
    ));

    setSelectedIds(current => {
      const next = new Set(current);
      deletedItems.forEach(item => next.delete(item.runId));
      return next;
    });

    if (deletedItems.length > 0) {
      const remainingItems = Math.max(
        0,
        (history?.totalItems ?? items.length) - deletedItems.length,
      );
      const lastAvailablePage = Math.max(
        0,
        Math.ceil(remainingItems / pageSize) - 1,
      );
      setPage(current => Math.min(current, lastAvailablePage));

      const projectIds = new Set(
        deletedItems
          .map(item => item.projectId ?? projectId)
          .filter(Boolean),
      );
      await Promise.all([...projectIds].map(changedProjectId => (
        invalidatePushQualityMutation(queryClient, {
          type: 'HISTORY_CHANGED',
          projectId: changedProjectId,
        })
      )));
    }

    if (failedItems.length > 0) {
      const deletedCount = deletedItems.length;
      setBulkDeleteError(
        deletedCount > 0
          ? `Удалено ${deletedCount} из ${items.length}. `
            + 'Часть записей удалить не удалось.'
          : 'Не удалось удалить выбранные записи.',
      );
    }

    setBulkDeletePending(false);
  }, [
    bulkDeletePending,
    deleteRunId,
    history?.totalItems,
    pageSize,
    projectId,
    queryClient,
    rescoreRunId,
    selectedHistoryItems,
    setPage,
    setSelectedIds,
  ]);

  const handleRescore = useCallback(async (
    item: PushEvaluationHistoryItem,
  ) => {
    if (
      rescoreRunId
      || deleteRunId
      || bulkDeletePending
      || !canRescore(item)
    ) return;
    const confirmed = await confirmAction({
      title: 'Пересчитать аудит без повторного обращения к LLM?',
      message: 'Будет создан новый запуск аудита со снимком конфигурации исходного запуска. '
        + 'Сохранённые результаты LLM будут переиспользованы без новых обращений к модели. '
        + 'Исходный запуск и его результаты останутся без изменений.',
      confirmLabel: 'Пересчитать аудит',
      tone: 'warning',
    });
    if (!confirmed) return;

    let idempotencyKey = rescoreIdempotencyKeys.current.get(item.runId);
    if (!idempotencyKey) {
      idempotencyKey = createIdempotencyKey();
      rescoreIdempotencyKeys.current.set(item.runId, idempotencyKey);
    }
    setRescoreRunId(item.runId);
    setRescoreError(null);
    try {
      const sourceRun = await getPushEvaluationStatus(item.runId);
      if (!sourceRun.evaluatorPlan) {
        throw new Error('В запуске отсутствует зафиксированный профиль оценки');
      }
      const response = await rescorePushEvaluation(
        item.runId,
        {
          evaluationProfileId: sourceRun.evaluatorPlan.profileId,
          evaluationProfileVersion: sourceRun.evaluatorPlan.profileVersion,
        },
        idempotencyKey,
      );
      rescoreIdempotencyKeys.current.delete(item.runId);
      queryClient.setQueryData(
        pushQualityKeys.run(response.runId),
        response,
      );
      await invalidatePushQualityMutation(queryClient, {
        type: 'RUN_SNAPSHOT_APPLIED',
        projectId: response.projectId,
        runId: response.runId,
      });
      onOpen(response.runId, response.projectId);
    } catch (error) {
      setRescoreError(pushErrorText(
        error,
        'Не удалось запустить повторный аудит.',
      ));
    } finally {
      setRescoreRunId(null);
    }
  }, [
    bulkDeletePending,
    deleteRunId,
    onOpen,
    queryClient,
    rescoreRunId,
  ]);

  const getHistoryActionItems = useCallback((
    item: PushEvaluationHistoryItem,
    actionItems: PushEvaluationHistoryItem[],
  ): ContextMenuItem[] => [
    {
      key: 'download',
      label: 'Скачать исходный CSV',
      icon: downloadRunId === item.runId
        ? React.createElement(PushSpinner, { size: 'tiny' })
        : React.createElement(Download),
      onClick: () => void handleDownload(item),
      disabled: item.sourceState !== 'AVAILABLE'
        || downloadRunId !== null
        || deleteRunId !== null
        || bulkDeletePending,
    },
    {
      key: 'audit',
      label: 'Аудит',
      icon: React.createElement(ExternalLink),
      onClick: () => onOpen(item.runId, item.projectId ?? projectId),
      disabled: deleteRunId !== null
        || rescoreRunId !== null
        || bulkDeletePending,
    },
    ...(item.startedAt != null ? [{
      key: 'rescore',
      label: 'Повторный аудит',
      icon: rescoreRunId === item.runId
        ? React.createElement(PushSpinner, { size: 'tiny' })
        : React.createElement(RefreshCw),
      onClick: () => void handleRescore(item),
      disabled: !canRescore(item)
        || deleteRunId !== null
        || rescoreRunId !== null
        || bulkDeletePending,
    }] : []),
    {
      key: 'divider',
      label: '-',
      type: 'divider',
    },
    {
      key: 'delete',
      label: actionItems.length > 1
        ? `Удалить (${actionItems.length})`
        : 'Удалить',
      icon: React.createElement(Trash2),
      onClick: () => {
        if (actionItems.length > 1) {
          void handleBulkDelete(actionItems);
          return;
        }
        void handleDelete(item);
      },
      variant: 'danger',
      disabled: deleteRunId !== null
        || rescoreRunId !== null
        || bulkDeletePending,
    },
  ], [
    bulkDeletePending,
    deleteRunId,
    downloadRunId,
    handleBulkDelete,
    handleDelete,
    handleDownload,
    handleRescore,
    onOpen,
    projectId,
    rescoreRunId,
  ]);

  return {
    downloadRunId,
    downloadError,
    deleteRunId,
    deleteError,
    bulkDeletePending,
    bulkDeleteError,
    rescoreRunId,
    rescoreError,
    handleBulkDelete,
    getHistoryActionItems,
  };
};
