import { useEffect, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { TestbenchProgressEventDto } from '../types';

const ACTIVE_STATUSES = new Set(['QUEUED', 'RUNNING', 'CONNECTED']);

export function useTestbenchRunEvents(runId: string | null) {
  const queryClient = useQueryClient();
  const [progressEvent, setProgressEvent] = useState<TestbenchProgressEventDto | null>(null);
  const [streamError, setStreamError] = useState(false);

  useEffect(() => {
    setProgressEvent(null);
    setStreamError(false);

    if (!runId) {
      return;
    }

    const source = new EventSource(`/api/v1/agent-testbench/runs/${runId}/events`);

    const eventNames = ['connected', 'QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED'];

    const handleEvent = (event: MessageEvent<string>) => {
      if (!event.data) {
        return;
      }
      const parsed = JSON.parse(event.data) as TestbenchProgressEventDto;
      setProgressEvent(parsed);
      queryClient.invalidateQueries({ queryKey: ['agent-testbench', 'run', runId] });

      if (!ACTIVE_STATUSES.has(parsed.status)) {
        queryClient.invalidateQueries({ queryKey: ['agent-testbench', 'runs'] });
        source.close();
      }
    };

    eventNames.forEach((eventName) => source.addEventListener(eventName, handleEvent));

    source.onerror = () => {
      setStreamError(true);
      queryClient.invalidateQueries({ queryKey: ['agent-testbench', 'run', runId] });
      source.close();
    };

    return () => {
      eventNames.forEach((eventName) => source.removeEventListener(eventName, handleEvent));
      source.close();
    };
  }, [queryClient, runId]);

  return { progressEvent, streamError };
}
