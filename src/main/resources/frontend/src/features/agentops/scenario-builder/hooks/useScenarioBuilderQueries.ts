import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { scenarioBuilderApi } from '../api/scenarioBuilderApi';
import { ScenarioBuilderDraftRequest, ScenarioBuilderPipelineStep } from '../types';

export const useScenarioBuilderWorkspace = () =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'workspace'],
    queryFn: () => scenarioBuilderApi.getWorkspace(),
  });

export const useScenarioBuilderDraft = (draftId?: string | null) =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'draft', draftId],
    queryFn: () => scenarioBuilderApi.getDraft(draftId as string),
    enabled: Boolean(draftId),
  });

export const useScenarioDraftOverview = (draftId?: string | null) =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'overview', 'draft', draftId],
    queryFn: () => scenarioBuilderApi.getDraftOverview(draftId as string),
    enabled: Boolean(draftId),
  });

export const useCreateScenarioDraft = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ScenarioBuilderDraftRequest) => scenarioBuilderApi.createDraft(payload),
    onSuccess: (draft) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'draft', draft.draftId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'overview', 'draft', draft.draftId] });
    },
  });
};

export const useUpdateScenarioDraft = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ draftId, payload }: { draftId: string; payload: ScenarioBuilderDraftRequest }) =>
      scenarioBuilderApi.updateDraft(draftId, payload),
    onSuccess: (draft) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'draft', draft.draftId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'overview', 'draft', draft.draftId] });
    },
  });
};

export const useScenarioPreview = () =>
  useMutation({
    mutationFn: (payload: ScenarioBuilderDraftRequest) => scenarioBuilderApi.preview(payload),
  });

export const useScenarioEstimate = () =>
  useMutation({
    mutationFn: (payload: ScenarioBuilderDraftRequest) => scenarioBuilderApi.estimate(payload),
  });

export const useScenarioSimulation = () =>
  useMutation({
    mutationFn: (payload: ScenarioBuilderDraftRequest) => scenarioBuilderApi.simulate(payload),
  });

export const useLaunchScenario = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: ScenarioBuilderDraftRequest) => scenarioBuilderApi.launch(payload),
    onSuccess: (response) => {
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'draft', response.draftId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'overview', 'draft', response.draftId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'overview', 'run', response.runId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'run-steps', response.runId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'run-diagnostics', response.runId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'governance', 'support-quality'] });
    },
  });
};

export const useScenarioRunSteps = (runId?: string | null, liveConnected = false) =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'run-steps', runId],
    queryFn: () => scenarioBuilderApi.getRunSteps(runId as string),
    enabled: Boolean(runId),
    refetchInterval: (query) => {
      if (liveConnected) {
        return false;
      }
      const steps = query.state.data;
      if (!steps || steps.length === 0) {
        return 3000;
      }
      return steps.some((step) => step.status === 'RUNNING' || step.status === 'PENDING') ? 3000 : false;
    },
  });

export const useScenarioRunOverview = (runId?: string | null) =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'overview', 'run', runId],
    queryFn: () => scenarioBuilderApi.getRunOverview(runId as string),
    enabled: Boolean(runId),
    refetchInterval: (query) => {
      const status = query.state.data?.scoreSummary?.status?.toUpperCase();
      if (!query.state.data || status === 'RUNNING' || status === 'PENDING') {
        return 3000;
      }
      return false;
    },
  });

export const useScenarioRunDiagnostics = (runId?: string | null) =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'run-diagnostics', runId],
    queryFn: () => scenarioBuilderApi.getRunDiagnostics(runId as string),
    enabled: Boolean(runId),
    refetchInterval: (query) => {
      const diagnostics = query.state.data;
      if (!diagnostics) {
        return 3000;
      }
      return diagnostics.qualityGate?.status === 'PASSED' || diagnostics.qualityGate?.status === 'FAILED' ? false : 5000;
    },
  });

export const useScenarioRuntimeAudit = (params?: { projectId?: string | null; limit?: number }, enabled = true) =>
  useQuery({
    queryKey: ['agentops', 'scenario-builder', 'runtime-integrity-audit', params?.projectId ?? null, params?.limit ?? 10],
    queryFn: () => scenarioBuilderApi.auditRuntimeIntegrity({ projectId: params?.projectId, limit: params?.limit ?? 10 }),
    enabled,
    refetchInterval: 15000,
  });

export const useRebuildScenarioRunSteps = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (runId: string) => scenarioBuilderApi.rebuildRunSteps(runId),
    onSuccess: (diagnostics) => {
      queryClient.setQueryData(['agentops', 'scenario-builder', 'run-diagnostics', diagnostics.runId], diagnostics);
      queryClient.setQueryData(['agentops', 'scenario-builder', 'run-steps', diagnostics.runId], diagnostics.actualSteps);
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'overview', 'run', diagnostics.runId] });
      void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'runtime-integrity-audit'] });
    },
  });
};

export const useScenarioRunStepStream = (runId?: string | null) => {
  const queryClient = useQueryClient();
  const [connected, setConnected] = useState(false);
  const [status, setStatus] = useState<'idle' | 'live' | 'reconnect' | 'fallback'>('idle');
  const [reconnectAttempt, setReconnectAttempt] = useState(0);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);

  useEffect(() => {
    if (!runId || typeof EventSource === 'undefined') {
      setConnected(false);
      setStatus(runId ? 'fallback' : 'idle');
      setReconnectAttempt(0);
      return undefined;
    }

    let source: EventSource | null = null;
    let retryTimer: number | null = null;
    let cancelled = false;
    let retryAttempt = 0;

    const applySteps = (event: MessageEvent) => {
      try {
        const steps = JSON.parse(String(event.data ?? '[]')) as ScenarioBuilderPipelineStep[];
        queryClient.setQueryData(['agentops', 'scenario-builder', 'run-steps', runId], steps);
        setLastUpdatedAt(new Date().toISOString());
        if (steps.length > 0 && steps.every((step) => step.status !== 'RUNNING' && step.status !== 'PENDING')) {
          source?.close();
          setConnected(false);
          setStatus('fallback');
          void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'overview', 'run', runId] });
          void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'run-diagnostics', runId] });
        }
      } catch {
        setConnected(false);
        setStatus('fallback');
      }
    };

    const connect = () => {
      if (cancelled) {
        return;
      }
      source = new EventSource(`/api/v1/agentops/scenario-builder/runs/${encodeURIComponent(runId)}/steps/stream`);
      setStatus(retryAttempt > 0 ? 'reconnect' : 'fallback');
      source.onopen = () => {
        retryAttempt = 0;
        setReconnectAttempt(0);
        setConnected(true);
        setStatus('live');
      };
      source.onerror = () => {
        source?.close();
        setConnected(false);
        retryAttempt += 1;
        setReconnectAttempt(retryAttempt);
        setStatus('reconnect');
        void queryClient.invalidateQueries({ queryKey: ['agentops', 'scenario-builder', 'run-steps', runId] });
        const delayMs = Math.min(30000, 1000 * 2 ** Math.max(0, retryAttempt - 1));
        retryTimer = window.setTimeout(connect, delayMs);
      };
      source.onmessage = applySteps;
      source.addEventListener('pipeline-steps', applySteps as EventListener);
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
  }, [queryClient, runId]);

  return { connected, status, reconnectAttempt, lastUpdatedAt };
};
