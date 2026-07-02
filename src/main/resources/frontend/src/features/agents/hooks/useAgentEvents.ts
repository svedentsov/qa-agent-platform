// React hook для событий агентов в реальном времени (WebSocket/SSE)
import { useEffect, useState, useCallback, useRef } from 'react';
import { AgentExecutionEvent } from '../types';
import { agentMetricsApi } from '../api/agentMetricsApi';

interface UseAgentEventsOptions {
  enabled?: boolean;
  reconnectInterval?: number;
  onEvent?: (event: AgentExecutionEvent) => void;
  onError?: (error: Event) => void;
}

interface UseAgentEventsResult {
  events: AgentExecutionEvent[];
  isConnected: boolean;
  error: Event | null;
  reconnect: () => void;
  clearEvents: () => void;
}

export const useAgentEvents = (
  options: UseAgentEventsOptions = {}
): UseAgentEventsResult => {
  const {
    enabled = true,
    reconnectInterval = 5000,
    onEvent,
    onError,
  } = options;

  const [events, setEvents] = useState<AgentExecutionEvent[]>([]);
  const [isConnected, setIsConnected] = useState(false);
  const [error, setError] = useState<Event | null>(null);
  
  const eventSourceRef = useRef<EventSource | null>(null);
  const reconnectTimeoutRef = useRef<NodeJS.Timeout | null>(null);

  const connect = useCallback(() => {
    if (!enabled) return;

    // Закрываем существующее подключение.
    if (eventSourceRef.current) {
      eventSourceRef.current.close();
    }

    try {
      const eventSource = agentMetricsApi.createEventSource(60);
      eventSourceRef.current = eventSource;

      eventSource.onopen = () => {
        setIsConnected(true);
        setError(null);
      };

      eventSource.onmessage = (event) => {
        try {
          const data = JSON.parse(event.data) as AgentExecutionEvent;
          setEvents((prev) => {
            // Храним последние 100 событий.
            const updated = [data, ...prev].slice(0, 100);
            return updated;
          });
          onEvent?.(data);
        } catch (e) {
          console.error('Не удалось разобрать данные события:', e);
        }
      };

      eventSource.onerror = (e) => {
        setIsConnected(false);
        setError(e);
        onError?.(e);
        eventSource.close();
        
        // Планируем переподключение.
        reconnectTimeoutRef.current = setTimeout(() => {
          connect();
        }, reconnectInterval);
      };
    } catch (e) {
      setError(e as Event);
    }
  }, [enabled, reconnectInterval, onEvent, onError]);

  const reconnect = useCallback(() => {
    if (reconnectTimeoutRef.current) {
      clearTimeout(reconnectTimeoutRef.current);
    }
    connect();
  }, [connect]);

  const clearEvents = useCallback(() => {
    setEvents([]);
  }, []);

  useEffect(() => {
    connect();

    return () => {
      if (eventSourceRef.current) {
        eventSourceRef.current.close();
      }
      if (reconnectTimeoutRef.current) {
        clearTimeout(reconnectTimeoutRef.current);
      }
    };
  }, [connect]);

  return {
    events,
    isConnected,
    error,
    reconnect,
    clearEvents,
  };
};

export default useAgentEvents;
