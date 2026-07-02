import { useEffect, useRef, useCallback, useState } from 'react';

/**
 * Событие прогресса обогащения.
 */
export interface EnrichmentProgressEvent {
  sessionId: string;
  projectId: string | null;
  testCaseId: string | null;
  completedCount: number;
  totalCount: number;
  /** Общий прогресс сессии (0-100) */
  progress: number;
  /** Прогресс конкретного тест-кейса (0-100, null если неизвестен) */
  testCaseProgress: number | null;
  status: 'STARTED' | 'PROCESSING' | 'COMPLETED' | 'FAILED' | 'SESSION_COMPLETED' | 'CONNECTED';
  message: string;
  testCaseTitle: string | null;
  timestamp: string;
}

interface UseEnrichmentProgressOptions {
  projectId?: string;
  sessionId?: string;
  onEvent?: (event: EnrichmentProgressEvent) => void;
  onSessionCompleted?: (event: EnrichmentProgressEvent) => void;
  enabled?: boolean;
}

interface EnrichmentProgressState {
  isConnected: boolean;
  currentSession: EnrichmentProgressEvent | null;
  sessions: Map<string, EnrichmentProgressEvent>;
  testCaseProgress: Map<string, EnrichmentProgressEvent>;
}

/**
 * Хук для подписки на события потока прогресса обогащения.
 */
export function useEnrichmentProgress(options: UseEnrichmentProgressOptions = {}) {
  const {
    projectId,
    sessionId,
    onEvent,
    onSessionCompleted,
    enabled = true,
  } = options;

  const eventSourceRef = useRef<EventSource | null>(null);
  const reconnectTimeoutRef = useRef<NodeJS.Timeout | null>(null);
  const reconnectAttemptsRef = useRef(0);
  const mountedRef = useRef(false);
  
  // Храним колбэки в ref, чтобы избежать пересоздания connect
  const onEventRef = useRef(onEvent);
  const onSessionCompletedRef = useRef(onSessionCompleted);
  
  // Обновляем refs при изменении колбэков
  useEffect(() => {
    onEventRef.current = onEvent;
    onSessionCompletedRef.current = onSessionCompleted;
  }, [onEvent, onSessionCompleted]);

  const [state, setState] = useState<EnrichmentProgressState>({
    isConnected: false,
    currentSession: null,
    sessions: new Map(),
    testCaseProgress: new Map(),
  });

  // Функция отключения
  const disconnect = useCallback(() => {
    if (eventSourceRef.current) {
      // Проверяем readyState перед закрытием
      const es = eventSourceRef.current;
      if (es.readyState !== EventSource.CLOSED) {
        es.close();
      }
      eventSourceRef.current = null;
    }
    if (reconnectTimeoutRef.current) {
      clearTimeout(reconnectTimeoutRef.current);
      reconnectTimeoutRef.current = null;
    }
    reconnectAttemptsRef.current = 0;
    setState(prev => ({ ...prev, isConnected: false }));
  }, []);

  // Функция подключения - без зависимостей от колбэков
  const connect = useCallback(() => {
    // Проверяем, нужно ли подключаться
    if (!enabled) {
      return;
    }
    
    // Если уже есть активное соединение, проверяем его состояние
    if (eventSourceRef.current) {
      const readyState = eventSourceRef.current.readyState;
      if (readyState === EventSource.OPEN || readyState === EventSource.CONNECTING) {
        return;
      }
      // Соединение закрыто, очищаем
      eventSourceRef.current = null;
    }

    const params = new URLSearchParams();
    if (projectId) params.append('projectId', projectId);
    if (sessionId) params.append('sessionId', sessionId);

    const url = `/api/tms/enrichment/progress/stream${params.toString() ? '?' + params.toString() : ''}`;
    
    try {
      const eventSource = new EventSource(url);
      eventSourceRef.current = eventSource;

      eventSource.onopen = () => {
        reconnectAttemptsRef.current = 0;
        setState(prev => ({ ...prev, isConnected: true }));
      };

      eventSource.onerror = (error) => {
        console.error('Ошибка соединения с потоком событий:', error, 'состояние:', eventSource.readyState);
        
        // Закрываем соединение
        if (eventSource.readyState !== EventSource.CLOSED) {
          eventSource.close();
        }
        eventSourceRef.current = null;
        setState(prev => ({ ...prev, isConnected: false }));

        // Переподключение с экспоненциальной задержкой
        if (mountedRef.current && reconnectAttemptsRef.current < 5) {
          const delay = Math.min(1000 * Math.pow(2, reconnectAttemptsRef.current), 30000);
          reconnectAttemptsRef.current++;

          reconnectTimeoutRef.current = setTimeout(() => {
            if (mountedRef.current) {
              connect();
            }
          }, delay);
        } else if (reconnectAttemptsRef.current >= 5) {
          console.error('Достигнут лимит попыток переподключения к потоку событий. Переподключение остановлено.');
        }
      };

      // Подтверждение начального подключения.
      eventSource.addEventListener('connected', (event: MessageEvent) => {
        reconnectAttemptsRef.current = 0;
        setState(prev => ({ ...prev, isConnected: true }));
      });

      // Heartbeat подтверждает, что соединение живо.
      eventSource.addEventListener('heartbeat', () => {
        reconnectAttemptsRef.current = 0;
      });

      // Обрабатываем разные типы событий.
      const eventTypes = ['STARTED', 'PROCESSING', 'COMPLETED', 'FAILED', 'SESSION_COMPLETED'];
      
      eventTypes.forEach(eventType => {
        eventSource.addEventListener(eventType, (event: MessageEvent) => {
          try {
            const data = JSON.parse(event.data) as EnrichmentProgressEvent;

            setState(prev => {
              const newSessions = new Map(prev.sessions);
              const newTestCaseProgress = new Map(prev.testCaseProgress);

              // Обновляем состояние сессии.
              newSessions.set(data.sessionId, data);

              // Обновляем прогресс тест-кейса.
              if (data.testCaseId) {
                newTestCaseProgress.set(data.testCaseId, data);
              }

              return {
                ...prev,
                currentSession: data,
                sessions: newSessions,
                testCaseProgress: newTestCaseProgress,
              };
            });

            // Вызываем колбэки через ref.
            onEventRef.current?.(data);
            
            if (data.status === 'SESSION_COMPLETED') {
              onSessionCompletedRef.current?.(data);
            }
          } catch (e) {
            console.error('Не удалось разобрать событие потока:', e);
          }
        });
      });

      // Также слушаем универсальные message-события.
      eventSource.onmessage = (event: MessageEvent) => {
        try {
          const data = JSON.parse(event.data) as EnrichmentProgressEvent;

          setState(prev => {
            const newSessions = new Map(prev.sessions);
            const newTestCaseProgress = new Map(prev.testCaseProgress);

            newSessions.set(data.sessionId, data);
            if (data.testCaseId) {
              newTestCaseProgress.set(data.testCaseId, data);
            }

            return {
              ...prev,
              currentSession: data,
              sessions: newSessions,
              testCaseProgress: newTestCaseProgress,
            };
          });

          onEventRef.current?.(data);
          
          if (data.status === 'SESSION_COMPLETED') {
            onSessionCompletedRef.current?.(data);
          }
        } catch (e) {
          console.error('Не удалось разобрать сообщение потока:', e);
        }
      };
    } catch (e) {
      console.error('Не удалось создать подключение к потоку событий:', e);
    }
  }, [enabled, projectId, sessionId]); // Убраны onEvent и onSessionCompleted из зависимостей

  // Эффект для управления подключением
  useEffect(() => {
    mountedRef.current = true;
    
    if (enabled) {
      // Небольшая задержка для предотвращения множественных подключений при монтировании
      const initTimeout = setTimeout(() => {
        if (mountedRef.current) {
          connect();
        }
      }, 50);
      
      return () => {
        clearTimeout(initTimeout);
        mountedRef.current = false;
        disconnect();
      };
    } else {
      disconnect();
    }
    
    return () => {
      mountedRef.current = false;
      disconnect();
    };
  }, [enabled, projectId, sessionId, connect, disconnect]);

  const getTestCaseProgress = useCallback((testCaseId: string): EnrichmentProgressEvent | null => {
    return state.testCaseProgress.get(testCaseId) || null;
  }, [state.testCaseProgress]);

  const getSessionProgress = useCallback((sessionId: string): EnrichmentProgressEvent | null => {
    return state.sessions.get(sessionId) || null;
  }, [state.sessions]);

  const clearTestCaseProgress = useCallback((testCaseId: string) => {
    setState(prev => {
      const newTestCaseProgress = new Map(prev.testCaseProgress);
      newTestCaseProgress.delete(testCaseId);
      return { ...prev, testCaseProgress: newTestCaseProgress };
    });
  }, []);

  return {
    ...state,
    connect,
    disconnect,
    getTestCaseProgress,
    getSessionProgress,
    clearTestCaseProgress,
  };
}

export default useEnrichmentProgress;
