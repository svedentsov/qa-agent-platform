import { useEffect, useRef, useCallback, useState } from 'react';

/**
 * Типы событий совместной работы агентов
 */
export const CollaborationEventType = {
  AGENT_STARTED: 'AGENT_STARTED',
  AGENT_PROGRESS: 'AGENT_PROGRESS',
  AGENT_COMPLETED: 'AGENT_COMPLETED',
  AGENT_FAILED: 'AGENT_FAILED',
  DELEGATION_CREATED: 'DELEGATION_CREATED',
  DELEGATION_ACCEPTED: 'DELEGATION_ACCEPTED',
  DELEGATION_REJECTED: 'DELEGATION_REJECTED',
  WORKFLOW_PENDING: 'WORKFLOW_PENDING',
  WORKFLOW_APPROVED: 'WORKFLOW_APPROVED',
  WORKFLOW_REJECTED: 'WORKFLOW_REJECTED',
  NOTIFICATION_CREATED: 'NOTIFICATION_CREATED',
  TEST_CASE_UPDATED: 'TEST_CASE_UPDATED',
} as const;

export type CollaborationEventTypeType = typeof CollaborationEventType[keyof typeof CollaborationEventType];

/**
 * Событие совместной работы агентов
 */
export interface AgentCollaborationEvent {
  eventId: string;
  eventType: CollaborationEventTypeType;
  agentName: string;
  targetAgent?: string;
  testCaseId?: string;
  projectId?: string;
  description?: string;
  data?: Record<string, unknown>;
  timestamp: string;
}

/**
 * Параметры подписки
 */
export interface SubscriptionParams {
  projectId?: string;
  testCaseId?: string;
  agentName?: string;
}

/**
 * Состояние подключения
 */
export interface ConnectionState {
  isConnected: boolean;
  isConnecting: boolean;
  error: string | null;
  reconnectAttempts: number;
}

/**
 * Опции хука
 */
export interface UseAgentCollaborationEventsOptions {
  url?: string;
  reconnect?: boolean;
  reconnectInterval?: number;
  maxReconnectAttempts?: number;
  onEvent?: (event: AgentCollaborationEvent) => void;
  onConnect?: () => void;
  onDisconnect?: () => void;
  onError?: (error: Error) => void;
}

/**
 * Результат хука
 */
export interface UseAgentCollaborationEventsResult {
  events: AgentCollaborationEvent[];
  lastEvent: AgentCollaborationEvent | null;
  connectionState: ConnectionState;
  subscribe: (params: SubscriptionParams) => void;
  unsubscribe: () => void;
  clearEvents: () => void;
}

const DEFAULT_URL = '/api/v1/testcases/collaboration/ws';
const DEFAULT_RECONNECT_INTERVAL = 3000;
const DEFAULT_MAX_RECONNECT_ATTEMPTS = 5;

/**
 * Хук для подписки на real-time события совместной работы агентов через WebSocket.
 * 
 * @example
 * ```tsx
 * const { events, lastEvent, connectionState } = useAgentCollaborationEvents({
 *   projectId: '123',
 *   onEvent: (event) => console.log('New event:', event),
 * });
 * ```
 */
export function useAgentCollaborationEvents(
  params?: SubscriptionParams,
  options?: UseAgentCollaborationEventsOptions
): UseAgentCollaborationEventsResult {
  const {
    url = DEFAULT_URL,
    reconnect = true,
    reconnectInterval = DEFAULT_RECONNECT_INTERVAL,
    maxReconnectAttempts = DEFAULT_MAX_RECONNECT_ATTEMPTS,
    onEvent,
    onConnect,
    onDisconnect,
    onError,
  } = options || {};

  const [events, setEvents] = useState<AgentCollaborationEvent[]>([]);
  const [lastEvent, setLastEvent] = useState<AgentCollaborationEvent | null>(null);
  const [connectionState, setConnectionState] = useState<ConnectionState>({
    isConnected: false,
    isConnecting: false,
    error: null,
    reconnectAttempts: 0,
  });

  const wsRef = useRef<WebSocket | null>(null);
  const reconnectTimeoutRef = useRef<NodeJS.Timeout | null>(null);
  const mountedRef = useRef(true);

  const buildUrl = useCallback((subscriptionParams?: SubscriptionParams): string => {
    const queryParts: string[] = [];
    
    if (subscriptionParams?.projectId) {
      queryParts.push(`projectId=${subscriptionParams.projectId}`);
    }
    if (subscriptionParams?.testCaseId) {
      queryParts.push(`testCaseId=${subscriptionParams.testCaseId}`);
    }
    if (subscriptionParams?.agentName) {
      queryParts.push(`agentName=${encodeURIComponent(subscriptionParams.agentName)}`);
    }

    const queryString = queryParts.length > 0 ? `?${queryParts.join('&')}` : '';
    
    // Определяем протокол (ws или wss)
    const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    const host = window.location.host;
    
    return `${protocol}//${host}${url}${queryString}`;
  }, [url]);

  const connect = useCallback((subscriptionParams?: SubscriptionParams) => {
    if (!mountedRef.current) return;

    // Очищаем предыдущее соединение
    if (wsRef.current) {
      wsRef.current.close();
      wsRef.current = null;
    }

    setConnectionState(prev => ({
      ...prev,
      isConnecting: true,
      error: null,
    }));

    const wsUrl = buildUrl(subscriptionParams);
    
    try {
      const ws = new WebSocket(wsUrl);
      wsRef.current = ws;

      ws.onopen = () => {
        if (!mountedRef.current) return;
        
        setConnectionState(prev => ({
          ...prev,
          isConnected: true,
          isConnecting: false,
          error: null,
          reconnectAttempts: 0,
        }));
        
        onConnect?.();
      };

      ws.onmessage = (event) => {
        if (!mountedRef.current) return;

        try {
          const collaborationEvent: AgentCollaborationEvent = JSON.parse(event.data);
          
          setLastEvent(collaborationEvent);
          setEvents(prev => [...prev.slice(-99), collaborationEvent]); // Храним последние 100 событий
          
          onEvent?.(collaborationEvent);
        } catch (e) {
          console.error('Failed to parse collaboration event:', e);
        }
      };

      ws.onerror = (error) => {
        if (!mountedRef.current) return;
        
        const errorMessage = 'WebSocket connection error';
        
        setConnectionState(prev => ({
          ...prev,
          isConnected: false,
          isConnecting: false,
          error: errorMessage,
        }));
        
        onError?.(new Error(errorMessage));
      };

      ws.onclose = () => {
        if (!mountedRef.current) return;
        
        setConnectionState(prev => ({
          ...prev,
          isConnected: false,
          isConnecting: false,
        }));
        
        onDisconnect?.();

        // Попытка переподключения
        if (reconnect && connectionState.reconnectAttempts < maxReconnectAttempts) {
          reconnectTimeoutRef.current = setTimeout(() => {
            if (mountedRef.current) {
              setConnectionState(prev => ({
                ...prev,
                reconnectAttempts: prev.reconnectAttempts + 1,
              }));
              connect(subscriptionParams);
            }
          }, reconnectInterval);
        }
      };
    } catch (error) {
      const errorMessage = error instanceof Error ? error.message : 'Failed to create WebSocket';
      
      setConnectionState(prev => ({
        ...prev,
        isConnected: false,
        isConnecting: false,
        error: errorMessage,
      }));
      
      onError?.(new Error(errorMessage));
    }
  }, [buildUrl, reconnect, reconnectInterval, maxReconnectAttempts, connectionState.reconnectAttempts, onConnect, onDisconnect, onError, onEvent]);

  const subscribe = useCallback((subscriptionParams: SubscriptionParams) => {
    connect(subscriptionParams);
  }, [connect]);

  const unsubscribe = useCallback(() => {
    if (reconnectTimeoutRef.current) {
      clearTimeout(reconnectTimeoutRef.current);
      reconnectTimeoutRef.current = null;
    }
    
    if (wsRef.current) {
      wsRef.current.close();
      wsRef.current = null;
    }
    
    setConnectionState({
      isConnected: false,
      isConnecting: false,
      error: null,
      reconnectAttempts: 0,
    });
  }, []);

  const clearEvents = useCallback(() => {
    setEvents([]);
    setLastEvent(null);
  }, []);

  // Автоматическое подключение при монтировании если переданы параметры
  useEffect(() => {
    mountedRef.current = true;
    
    if (params) {
      connect(params);
    }

    return () => {
      mountedRef.current = false;
      unsubscribe();
    };
  }, [params?.projectId, params?.testCaseId, params?.agentName]); // eslint-disable-line react-hooks/exhaustive-deps

  return {
    events,
    lastEvent,
    connectionState,
    subscribe,
    unsubscribe,
    clearEvents,
  };
}

/**
 * Хук для отслеживания прогресса выполнения агента.
 */
export function useAgentProgress(agentName: string, testCaseId?: string) {
  const [progress, setProgress] = useState<number>(0);
  const [status, setStatus] = useState<'idle' | 'running' | 'completed' | 'failed'>('idle');
  const [result, setResult] = useState<Record<string, unknown> | null>(null);
  const [error, setError] = useState<string | null>(null);

  const { lastEvent } = useAgentCollaborationEvents(
    { agentName, testCaseId },
    {
      onEvent: (event) => {
        if (event.agentName !== agentName) return;
        if (testCaseId && event.testCaseId !== testCaseId) return;

        switch (event.eventType) {
          case CollaborationEventType.AGENT_STARTED:
            setStatus('running');
            setProgress(0);
            setError(null);
            setResult(null);
            break;
          
          case CollaborationEventType.AGENT_PROGRESS:
            setProgress(event.data?.progress as number ?? progress);
            break;
          
          case CollaborationEventType.AGENT_COMPLETED:
            setStatus('completed');
            setProgress(100);
            setResult(event.data?.result as Record<string, unknown> ?? null);
            break;
          
          case CollaborationEventType.AGENT_FAILED:
            setStatus('failed');
            setError(event.data?.error as string ?? 'Unknown error');
            break;
        }
      },
    }
  );

  const reset = useCallback(() => {
    setProgress(0);
    setStatus('idle');
    setResult(null);
    setError(null);
  }, []);

  return { progress, status, result, error, reset, lastEvent };
}

export default useAgentCollaborationEvents;