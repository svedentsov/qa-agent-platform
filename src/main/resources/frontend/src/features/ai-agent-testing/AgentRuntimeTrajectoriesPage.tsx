import React, { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { platformToast as toast } from '../../components/toast';
import { api } from '../../api';
import { useRouter } from '../../hooks/useRouter';
import type { AgentRuntimeReplayEvaluation } from '../../types';
import { TrajectoryWorkspace } from './components/TrajectoryWorkspace';
import {
  TRAJECTORIES_QUERY_KEY,
  buildTrajectoryRelations,
  mergeTrajectories,
  trajectoryEvidence,
  trajectoryDirectlyMatchesExecutionId,
  trajectoryMatchesExecutionId,
  type ArtifactTab,
} from './components/trajectoryPageState';

export const AgentRuntimeTrajectoriesPage: React.FC = () => {
  const { navigate, search } = useRouter();
  const queryClient = useQueryClient();
  const searchParams = useMemo(() => new URLSearchParams(search), [search]);
  const runtimeSessionId = searchParams.get('sessionId') || '';
  const assistantMessageId = searchParams.get('assistantMessageId') || '';
  const executionId = searchParams.get('executionId') || '';
  const requestedLimit = Number(searchParams.get('limit') || 50);
  const initialLimit = Number.isFinite(requestedLimit)
    ? Math.min(200, Math.max(50, requestedLimit))
    : 50;
  const [sessionIdInput, setSessionIdInput] = useState(runtimeSessionId);
  const [assistantMessageIdInput, setAssistantMessageIdInput] = useState(assistantMessageId);
  const [limit, setLimit] = useState(initialLimit);
  const [selectedTrajectoryId, setSelectedTrajectoryId] = useState('');
  const [detailsOpen, setDetailsOpen] = useState(Boolean(assistantMessageId || executionId));
  const [artifactTab, setArtifactTab] = useState<ArtifactTab>('trace');
  const [lastReplayResult, setLastReplayResult] = useState<AgentRuntimeReplayEvaluation | null>(null);

  const listQuery = useQuery({
    queryKey: [...TRAJECTORIES_QUERY_KEY, runtimeSessionId, limit],
    queryFn: () => api.listAgentRuntimeTrajectories({ sessionId: runtimeSessionId, limit }),
    enabled: Boolean(runtimeSessionId),
    placeholderData: (previousData) => previousData,
  });

  const byMessageQuery = useQuery({
    queryKey: [...TRAJECTORIES_QUERY_KEY, 'by-message', assistantMessageId],
    queryFn: () => api.getAgentRuntimeTrajectoryByMessage(assistantMessageId),
    enabled: Boolean(assistantMessageId),
    placeholderData: (previousData) => previousData,
  });

  const trajectories = useMemo(
    () => mergeTrajectories(listQuery.data, byMessageQuery.data),
    [listQuery.data, byMessageQuery.data]
  );

  const selectedTrajectory = useMemo(
    () => {
      const selectedById = trajectories.find((trajectory) => trajectory.id === selectedTrajectoryId);
      if (selectedById) {
        return selectedById;
      }
      if (executionId) {
        const selectedByExecution = trajectories.find((trajectory) => trajectoryDirectlyMatchesExecutionId(trajectory, executionId))
          || trajectories.find((trajectory) => trajectoryMatchesExecutionId(trajectory, executionId));
        if (selectedByExecution) {
          return selectedByExecution;
        }
      }
      return trajectories[0] || null;
    },
    [executionId, selectedTrajectoryId, trajectories]
  );

  useEffect(() => {
    if (selectedTrajectory && selectedTrajectory.id !== selectedTrajectoryId) {
      setSelectedTrajectoryId(selectedTrajectory.id);
    }
  }, [selectedTrajectory, selectedTrajectoryId]);

  useEffect(() => {
    setSessionIdInput(runtimeSessionId);
    setAssistantMessageIdInput(assistantMessageId);
    setSelectedTrajectoryId('');
    setDetailsOpen(Boolean(assistantMessageId || executionId));
  }, [assistantMessageId, executionId, runtimeSessionId]);

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: TRAJECTORIES_QUERY_KEY });
  };

  const replayEvalMutation = useMutation({
    mutationFn: (trajectoryId: string) => api.replayEvalAgentRuntimeTrajectory(trajectoryId),
    onSuccess: (result) => {
      setLastReplayResult(result);
      setArtifactTab('result');
      if (result.evalPassed && result.replayReady) {
        toast.success('Локальная проверка пройдена');
      } else {
        toast.error('Локальная проверка нашла проблемы');
      }
    },
    onError: (error) => toast.error((error as Error).message || 'Локальная проверка не выполнена'),
  });

  const submitFilters = (event: React.FormEvent) => {
    event.preventDefault();
    const params = new URLSearchParams();
    if (sessionIdInput.trim()) params.set('sessionId', sessionIdInput.trim());
    if (assistantMessageIdInput.trim()) params.set('assistantMessageId', assistantMessageIdInput.trim());
    params.set('limit', String(Math.max(1, Math.min(limit || 50, 200))));
    navigate(`/ai-agent-testing/trajectories?${params.toString()}`);
  };

  const busy = listQuery.isFetching || byMessageQuery.isFetching || replayEvalMutation.isPending;
  const failedCount = trajectories.filter((trajectory) => trajectory.containsError || trajectory.status === 'FAILED').length;
  const trajectoryRelations = useMemo(
    () => buildTrajectoryRelations(selectedTrajectory, trajectories),
    [selectedTrajectory, trajectories]
  );
  const evidenceView = useMemo(
    () => trajectoryEvidence(selectedTrajectory, lastReplayResult),
    [selectedTrajectory, lastReplayResult]
  );
  const artifactValue = selectedTrajectory
    ? artifactTab === 'trace'
      ? selectedTrajectory.trace
      : artifactTab === 'replay'
        ? selectedTrajectory.replayFixture
        : artifactTab === 'eval'
          ? selectedTrajectory.evalSummary
          : lastReplayResult
    : null;
  const selectTrajectory = (trajectoryId: string) => {
    setSelectedTrajectoryId(trajectoryId);
    setArtifactTab('trace');
    setLastReplayResult(null);
    setDetailsOpen(true);
  };

  return (
    <TrajectoryWorkspace
      runtimeSessionId={runtimeSessionId}
      assistantMessageId={assistantMessageId}
      sessionIdInput={sessionIdInput}
      assistantMessageIdInput={assistantMessageIdInput}
      limit={limit}
      trajectories={trajectories}
      selectedTrajectory={selectedTrajectory}
      detailsOpen={detailsOpen}
      artifactTab={artifactTab}
      artifactValue={artifactValue}
      busy={busy}
      replayPending={replayEvalMutation.isPending || listQuery.isPlaceholderData || byMessageQuery.isPlaceholderData}
      failedCount={failedCount}
      evidenceView={evidenceView}
      lastReplayResult={lastReplayResult}
      trajectoryRelations={trajectoryRelations}
      onNavigate={navigate}
      onRefresh={refresh}
      onSubmitFilters={submitFilters}
      onSessionIdInputChange={setSessionIdInput}
      onAssistantMessageIdInputChange={setAssistantMessageIdInput}
      onLimitChange={setLimit}
      onSelectTrajectory={selectTrajectory}
      onDetailsOpenChange={setDetailsOpen}
      onArtifactTabChange={setArtifactTab}
      onReplayEval={(trajectoryId) => replayEvalMutation.mutate(trajectoryId)}
    />
  );
};

export default AgentRuntimeTrajectoriesPage;
