import { useEffect, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getDraftGenerationRun } from './api';
import { DraftGenerationProgressEvent, DraftGenerationRunResponse } from './types';

const ACTIVE_STATUSES = new Set(['QUEUED', 'RUNNING']);

function isActiveRun(run?: DraftGenerationRunResponse): boolean {
  return !!run?.status && ACTIVE_STATUSES.has(run.status);
}

export function useDraftGenerationRun(runId: string | null) {
  const queryClient = useQueryClient();
  const [progressEvent, setProgressEvent] = useState<DraftGenerationProgressEvent | null>(null);

  const runQuery = useQuery({
    queryKey: ['draft-generation-run', runId],
    queryFn: () => getDraftGenerationRun(runId as string),
    enabled: !!runId,
    refetchInterval: (query) => (isActiveRun(query.state.data) ? 5000 : false),
  });

  useEffect(() => {
    setProgressEvent(null);
    if (!runId) {
      return undefined;
    }

    const source = new EventSource(`/api/v1/tms/draft-generation-runs/${runId}/events`);
    const eventNames = ['connected', 'QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED'];

    const handleEvent = (event: MessageEvent<string>) => {
      if (!event.data) {
        return;
      }
      const parsed = JSON.parse(event.data) as DraftGenerationProgressEvent;
      setProgressEvent(parsed);

      if (parsed.status === 'COMPLETED' || parsed.status === 'FAILED' || parsed.status === 'CANCELLED') {
        queryClient.invalidateQueries({ queryKey: ['draft-generation-run', runId] });
        queryClient.invalidateQueries({ queryKey: ['draft-generation-runs'] });
      }
    };

    eventNames.forEach((eventName) => source.addEventListener(eventName, handleEvent));
    source.onerror = () => {
      queryClient.invalidateQueries({ queryKey: ['draft-generation-run', runId] });
    };

    return () => {
      eventNames.forEach((eventName) => source.removeEventListener(eventName, handleEvent));
      source.close();
    };
  }, [queryClient, runId]);

  return {
    ...runQuery,
    run: runQuery.data,
    progressEvent,
  };
}
