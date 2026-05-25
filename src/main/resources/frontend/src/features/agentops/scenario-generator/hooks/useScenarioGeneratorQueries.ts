import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { scenarioGeneratorApi } from '../api/scenarioGeneratorApi';
import {
  GeneratedScenarioCard,
  GeneratedScenarioDetails,
  ScenarioBulkStatusUpdateRequest,
  ScenarioCatalogParams,
  ScenarioGenerationProgress,
  ScenarioGenerationRequest,
  ScenarioSelectionRunRequest,
} from '../types';

export const scenarioGeneratorKeys = {
  root: ['agentops', 'scenario-generator'] as const,
  workspace: (projectId?: string | null) => [...scenarioGeneratorKeys.root, 'workspace', projectId ?? null] as const,
  context: (
    projectId?: string | null,
    agentId?: string | null,
    domainCode?: string | null,
    goal?: string | null,
    knowledgeSourceIds?: string[]
  ) =>
    [...scenarioGeneratorKeys.root, 'context', projectId ?? null, agentId ?? null, domainCode ?? null, goal ?? null, knowledgeSourceIds ?? []] as const,
  catalog: (params: ScenarioCatalogParams) => [...scenarioGeneratorKeys.root, 'catalog', params] as const,
  progress: (generationRunId?: string | null) => [...scenarioGeneratorKeys.root, 'progress', generationRunId ?? null] as const,
  details: (scenarioId?: string | null) => [...scenarioGeneratorKeys.root, 'details', scenarioId ?? null] as const,
  estimate: (payload?: ScenarioGenerationRequest | null) => [...scenarioGeneratorKeys.root, 'estimate', payload ?? null] as const,
};

export const useScenarioGeneratorWorkspace = (projectId?: string | null) =>
  useQuery({
    queryKey: scenarioGeneratorKeys.workspace(projectId),
    queryFn: () => scenarioGeneratorApi.getWorkspace(projectId),
  });

export const useScenarioGeneratorContext = (params: {
  projectId?: string | null;
  agentId?: string | null;
  domainCode?: string | null;
  goal?: string | null;
  knowledgeSourceIds?: string[];
  periodDays?: number;
  enabled?: boolean;
}) =>
  useQuery({
    queryKey: scenarioGeneratorKeys.context(params.projectId, params.agentId, params.domainCode, params.goal, params.knowledgeSourceIds),
    queryFn: () => scenarioGeneratorApi.getContext(params),
    enabled: params.enabled ?? true,
  });

export const useScenarioCatalog = (params: ScenarioCatalogParams) =>
  useQuery({
    queryKey: scenarioGeneratorKeys.catalog(params),
    queryFn: () => scenarioGeneratorApi.getCatalog(params),
    refetchInterval: (query) => {
      const hasItems = (query.state.data?.items?.length ?? 0) > 0;
      return hasItems ? false : 8000;
    },
  });

export const useScenarioGenerationProgress = (generationRunId?: string | null) =>
  useQuery({
    queryKey: scenarioGeneratorKeys.progress(generationRunId),
    queryFn: () => scenarioGeneratorApi.getProgress(generationRunId as string),
    enabled: Boolean(generationRunId),
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return status === 'completed' || status === 'failed' ? false : 3000;
    },
  });

export const useScenarioDetails = (scenarioId?: string | null) =>
  useQuery({
    queryKey: scenarioGeneratorKeys.details(scenarioId),
    queryFn: () => scenarioGeneratorApi.getDetails(scenarioId as string),
    enabled: Boolean(scenarioId),
  });

export const useScenarioGenerationEstimate = (
  payload?: ScenarioGenerationRequest | null,
  enabled = true
) =>
  useQuery({
    queryKey: scenarioGeneratorKeys.estimate(payload),
    queryFn: () => scenarioGeneratorApi.estimate(payload as ScenarioGenerationRequest),
    enabled: Boolean(enabled && payload?.agentId && payload?.goal && payload?.checkTypes?.length),
    staleTime: 30_000,
    retry: false,
  });

export const useGenerateScenarios = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ScenarioGenerationRequest) => scenarioGeneratorApi.generate(payload),
    onSuccess: (run) => {
      queryClient.setQueryData(scenarioGeneratorKeys.progress(run.generationRunId), {
        generationRunId: run.generationRunId,
        status: run.status,
        progressPercent: run.progressPercent,
        createdScenarioCount: run.scenarioCountGenerated,
        estimatedTotalScenarioCount: run.scenarioCountGenerated,
        estimatedCostUsd: run.estimatedCostUsd,
        promptTemplateVersion: run.promptTemplateVersion,
        generationConfigVersion: run.generationConfigVersion,
        currentStep: run.status === 'completed' ? 'Сценарии готовы' : 'Генерация сценариев',
        message: run.message,
        updatedAt: run.completedAt ?? run.startedAt,
      } satisfies ScenarioGenerationProgress);
      void queryClient.invalidateQueries({ queryKey: scenarioGeneratorKeys.root });
    },
  });
};

export const usePreviewScenarioGeneration = () =>
  useMutation({
    mutationFn: (payload: ScenarioGenerationRequest) => scenarioGeneratorApi.preview(payload),
  });

export const useCancelScenarioGeneration = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (generationRunId: string) => scenarioGeneratorApi.cancel(generationRunId),
    onSuccess: (progress) => {
      queryClient.setQueryData(scenarioGeneratorKeys.progress(progress.generationRunId), progress);
      void queryClient.invalidateQueries({ queryKey: scenarioGeneratorKeys.root });
    },
  });
};

export const useRetryScenarioGeneration = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (generationRunId: string) => scenarioGeneratorApi.retry(generationRunId),
    onSuccess: (run) => {
      queryClient.setQueryData(scenarioGeneratorKeys.progress(run.generationRunId), {
        generationRunId: run.generationRunId,
        status: run.status,
        progressPercent: run.progressPercent,
        createdScenarioCount: run.scenarioCountGenerated,
        estimatedTotalScenarioCount: run.scenarioCountGenerated,
        estimatedCostUsd: run.estimatedCostUsd,
        promptTemplateVersion: run.promptTemplateVersion,
        generationConfigVersion: run.generationConfigVersion,
        currentStep: run.status === 'completed' ? 'Сценарии готовы' : 'Генерация сценариев',
        message: run.message,
        updatedAt: run.completedAt ?? run.startedAt,
      } satisfies ScenarioGenerationProgress);
      void queryClient.invalidateQueries({ queryKey: scenarioGeneratorKeys.root });
    },
  });
};

export const useUpdateGeneratedScenarioStatus = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({
      scenarioId,
      lifecycleStatus,
      manualApprovalStatus,
      comment,
    }: {
      scenarioId: string;
      lifecycleStatus: string;
      manualApprovalStatus?: string;
      comment?: string;
    }) => scenarioGeneratorApi.updateStatus(scenarioId, lifecycleStatus, manualApprovalStatus, comment),
    onSuccess: (scenario) => {
      updateScenarioInCatalogs(queryClient, scenario);
      void queryClient.invalidateQueries({ queryKey: scenarioGeneratorKeys.root });
    },
  });
};

export const useBulkUpdateGeneratedScenarioStatus = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ScenarioBulkStatusUpdateRequest) => scenarioGeneratorApi.bulkUpdateStatus(payload),
    onSuccess: (response) => {
      response.items.forEach((scenario) => updateScenarioInCatalogs(queryClient, scenario));
      void queryClient.invalidateQueries({ queryKey: scenarioGeneratorKeys.root });
    },
  });
};

export const usePublishGeneratedScenario = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (scenarioId: string) => scenarioGeneratorApi.publish(scenarioId),
    onSuccess: (scenario) => {
      updateScenarioInCatalogs(queryClient, scenario);
      void queryClient.invalidateQueries({ queryKey: scenarioGeneratorKeys.root });
    },
  });
};

export const useRunSelectedGeneratedScenarios = () =>
  useMutation({
    mutationFn: (payload: ScenarioSelectionRunRequest) => scenarioGeneratorApi.runSelected(payload),
  });

export const useSaveScenarioGenerationPreset = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: {
      projectId?: string | null;
      name: string;
      description?: string | null;
      settings: Record<string, unknown>;
      defaultPreset?: boolean;
      createdBy?: string | null;
    }) => scenarioGeneratorApi.savePreset(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: scenarioGeneratorKeys.root });
    },
  });
};

export const useDismissScenarioDuplicate = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ scenarioId, duplicateId }: { scenarioId: string; duplicateId: string }) =>
      scenarioGeneratorApi.dismissDuplicate(scenarioId, duplicateId),
    onSuccess: (details) => updateAfterDetailsMutation(queryClient, details),
  });
};

export const useArchiveCurrentScenarioDuplicate = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ scenarioId, duplicateId }: { scenarioId: string; duplicateId: string }) =>
      scenarioGeneratorApi.archiveCurrentDuplicate(scenarioId, duplicateId),
    onSuccess: (details) => updateAfterDetailsMutation(queryClient, details),
  });
};

export const useArchiveScenarioDuplicate = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ scenarioId, duplicateId }: { scenarioId: string; duplicateId: string }) =>
      scenarioGeneratorApi.archiveDuplicate(scenarioId, duplicateId),
    onSuccess: (details) => updateAfterDetailsMutation(queryClient, details),
  });
};

export const useScenarioGenerationProgressStream = (generationRunId?: string | null) => {
  const queryClient = useQueryClient();
  const [connected, setConnected] = useState(false);
  const [status, setStatus] = useState<'idle' | 'live' | 'fallback' | 'reconnect'>('idle');

  useEffect(() => {
    if (!generationRunId || typeof EventSource === 'undefined') {
      setConnected(false);
      setStatus(generationRunId ? 'fallback' : 'idle');
      return undefined;
    }

    let cancelled = false;
    let retryTimer: number | null = null;
    let source: EventSource | null = null;
    let retryAttempt = 0;

    const applyProgress = (event: MessageEvent) => {
      try {
        const progress = JSON.parse(String(event.data ?? '{}')) as ScenarioGenerationProgress;
        queryClient.setQueryData(scenarioGeneratorKeys.progress(generationRunId), progress);
        if (progress.status === 'completed' || progress.status === 'failed') {
          source?.close();
          setConnected(false);
          setStatus('fallback');
          void queryClient.invalidateQueries({ queryKey: scenarioGeneratorKeys.root });
        }
      } catch {
        setStatus('fallback');
      }
    };

    const connect = () => {
      if (cancelled) {
        return;
      }
      source = new EventSource(scenarioGeneratorApi.progressStreamUrl(generationRunId));
      setStatus(retryAttempt > 0 ? 'reconnect' : 'fallback');
      source.onopen = () => {
        retryAttempt = 0;
        setConnected(true);
        setStatus('live');
      };
      source.onerror = () => {
        source?.close();
        setConnected(false);
        retryAttempt += 1;
        setStatus('reconnect');
        retryTimer = window.setTimeout(connect, Math.min(30000, 1000 * 2 ** Math.max(0, retryAttempt - 1)));
      };
      source.onmessage = applyProgress;
      source.addEventListener('generation-progress', applyProgress as EventListener);
    };

    connect();

    return () => {
      cancelled = true;
      if (retryTimer) {
        window.clearTimeout(retryTimer);
      }
      source?.close();
      setConnected(false);
      setStatus('idle');
    };
  }, [generationRunId, queryClient]);

  return { connected, status };
};

function updateScenarioInCatalogs(queryClient: ReturnType<typeof useQueryClient>, scenario: GeneratedScenarioCard) {
  queryClient.setQueriesData({ queryKey: scenarioGeneratorKeys.root }, (oldData: unknown) => {
    if (!oldData || typeof oldData !== 'object' || !('items' in oldData)) {
      return oldData;
    }
    const catalog = oldData as { items: GeneratedScenarioCard[] };
    return {
      ...catalog,
      items: catalog.items.map((item) => (item.id === scenario.id ? scenario : item)),
    };
  });
}

function updateAfterDetailsMutation(
  queryClient: ReturnType<typeof useQueryClient>,
  details: GeneratedScenarioDetails
) {
  queryClient.setQueryData(scenarioGeneratorKeys.details(details.scenario.id), details);
  updateScenarioInCatalogs(queryClient, details.scenario);
  void queryClient.invalidateQueries({ queryKey: scenarioGeneratorKeys.root });
}
