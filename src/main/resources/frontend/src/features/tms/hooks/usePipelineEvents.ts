import { useEffect, useState, useCallback, useRef } from 'react';
import { PipelineExecutionEvent, PipelineEventType } from '../types';

interface UsePipelineEventsOptions {
  executionId?: string;
  onEvent?: (event: PipelineExecutionEvent) => void;
  onCompleted?: (event: PipelineExecutionEvent) => void;
  onFailed?: (event: PipelineExecutionEvent) => void;
  onWaitingApproval?: (event: PipelineExecutionEvent) => void;
  autoReconnect?: boolean;
  maxReconnectAttempts?: number;
}

interface UsePipelineEventsReturn {
  events: PipelineExecutionEvent[];
  isConnected: boolean;
  error: Error | null;
  reconnectAttempts: number;
  clearEvents: () => void;
  disconnect: () => void;
  reconnect: () => void;
}

const API_BASE_URL = import.meta.env.VITE_API_URL || '';

/**
 * Хук для подписки на SSE события выполнения пайплайнов.
 * Позволяет отслеживать прогресс выполнения в реальном времени.
 */
export const usePipelineEvents = (options: UsePipelineEventsOptions = {}): UsePipelineEventsReturn => {
  const {
    executionId,
    onEvent,
    onCompleted,
    onFailed,
    onWaitingApproval,
    autoReconnect = true,
    maxReconnectAttempts = 5
  } = options;

  const [events, setEvents] = useState<PipelineExecutionEvent[]>([]);
  const [isConnected, setIsConnected] = useState(false);
  const [error, setError] = useState<Error | null>(null);
  const [reconnectAttempts, setReconnectAttempts] = useState(0);

  const eventSourceRef = useRef<EventSource | null>(null);
  const reconnectTimeoutRef = useRef<NodeJS.Timeout | null>(null);

  const isTerminalEvent = useCallback((type: PipelineEventType): boolean => {
    return type === PipelineEventType.COMPLETED
      || type === PipelineEventType.FAILED
      || type === PipelineEventType.CANCELLED;
  }, []);

  const connect = useCallback(() => {
    // Очищаем предыдущее соединение
    if (eventSourceRef.current) {
      eventSourceRef.current.close();
    }

    // Формируем URL
    const url = executionId
      ? `${API_BASE_URL}/api/v1/pipelines/executions/${executionId}/stream`
      : `${API_BASE_URL}/api/v1/pipelines/stream`;

    try {
      const eventSource = new EventSource(url);
      eventSourceRef.current = eventSource;

      eventSource.onopen = () => {
        setIsConnected(true);
        setError(null);
        setReconnectAttempts(0);
        console.log('[SSE] Connected to pipeline events stream');
      };

      eventSource.onerror = (err) => {
        setIsConnected(false);
        const newError = new Error('SSE connection error');
        setError(newError);
        console.error('[SSE] Connection error:', err);

        // Автоматическое переподключение
        if (autoReconnect && reconnectAttempts < maxReconnectAttempts) {
          const delay = Math.min(1000 * Math.pow(2, reconnectAttempts), 30000);
          console.log(`[SSE] Reconnecting in ${delay}ms (attempt ${reconnectAttempts + 1}/${maxReconnectAttempts})`);
          
          reconnectTimeoutRef.current = setTimeout(() => {
            setReconnectAttempts(prev => prev + 1);
            connect();
          }, delay);
        }
      };

      eventSource.onmessage = (message) => {
        try {
          const event: PipelineExecutionEvent = JSON.parse(message.data);
          
          // Игнорируем heartbeat события (они нужны только для поддержания соединения)
          if (event.stageName === 'heartbeat' || event.data?.heartbeat) {
            console.debug('[SSE] Heartbeat received');
            return;
          }
          
          setEvents(prev => [...prev, event]);

          // Вызываем колбэки
          onEvent?.(event);

          if (event.type === PipelineEventType.COMPLETED) {
            onCompleted?.(event);
          }

          if (event.type === PipelineEventType.FAILED) {
            onFailed?.(event);
          }

          if (event.type === PipelineEventType.WAITING_APPROVAL) {
            onWaitingApproval?.(event);
          }

          // Закрываем соединение при терминальном событии
          if (isTerminalEvent(event.type)) {
            eventSource.close();
            setIsConnected(false);
          }
        } catch (e) {
          console.error('[SSE] Failed to parse event:', e);
        }
      };

    } catch (e) {
      setError(e instanceof Error ? e : new Error('Failed to create EventSource'));
    }
  }, [executionId, autoReconnect, reconnectAttempts, maxReconnectAttempts, onEvent, onCompleted, onFailed, onWaitingApproval, isTerminalEvent]);

  const disconnect = useCallback(() => {
    if (eventSourceRef.current) {
      eventSourceRef.current.close();
      eventSourceRef.current = null;
    }
    if (reconnectTimeoutRef.current) {
      clearTimeout(reconnectTimeoutRef.current);
      reconnectTimeoutRef.current = null;
    }
    setIsConnected(false);
  }, []);

  const reconnect = useCallback(() => {
    disconnect();
    setReconnectAttempts(0);
    connect();
  }, [disconnect, connect]);

  const clearEvents = useCallback(() => setEvents([]), []);

  useEffect(() => {
    connect();

    return () => {
      disconnect();
    };
  }, [executionId]); // Переподписываемся только при изменении executionId

  return {
    events,
    isConnected,
    error,
    reconnectAttempts,
    clearEvents,
    disconnect,
    reconnect
  };
};

export default usePipelineEvents;