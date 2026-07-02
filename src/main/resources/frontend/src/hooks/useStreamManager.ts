import { useCallback } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Message, ThinkingStep, ChatSession, PromptUsage, ChatAgentMention, ChatInteractionMode, WorkflowTraceEvent, AgentRuntimeControlCommandType } from '../types';
import { api, streamChatResponse } from '../api';
import { useNotificationStore } from '../state/notificationStore';
import { useSessionStore } from '../state/sessionStore';
import { useStreamingStore } from '../state/streamingStore';
import { cleanLlmResponse } from '../utils/formatters';
import { normalizeGenerationStats } from '../features/chat/utils/generationStats';

const STREAM_TEXT_FLUSH_INTERVAL_MS = 33;
const CANCELLED_GENERATION_TEXT = 'Генерация остановлена пользователем.';
const AGENT_STREAM_STARTED_STEP = 'Поток событий агентского режима открыт';
const RUNTIME_INTERRUPTED_EVENT = 'runtime.interrupted';
const RUNTIME_STATUS_EVENT = 'runtime.status';

const runtimeStatusLabel = (status: string | null | undefined): string => {
  switch ((status || '').toUpperCase()) {
    case 'ACCEPTED':
      return 'принято';
    case 'RUNNING':
      return 'выполняется';
    case 'COMPLETED':
    case 'SUCCEEDED':
    case 'SUCCESS':
      return 'завершено успешно';
    case 'FAILED':
    case 'FAILURE':
      return 'ошибка';
    case 'CANCELLED':
      return 'отменено';
    case 'REJECTED':
      return 'отклонено';
    case 'PENDING':
    case 'PENDING_APPROVAL':
      return 'ожидает подтверждения';
    default:
      return 'неизвестен';
  }
};

const runtimeStatusText = (status: string | null | undefined): string => {
  return `Статус агентского режима: ${runtimeStatusLabel(status)}.`;
};

const runtimeControlTypeLabel = (type: string): string => {
  switch (type) {
    case 'APPROVE':
      return 'подтверждение';
    case 'REJECT':
      return 'отклонение';
    case 'CANCEL':
      return 'отмена';
    case 'RESUME':
      return 'возобновление';
    default:
      return 'управление';
  }
};

const runtimeControlText = (type: string, status: string | null | undefined): string => {
  return `Команда агентского режима «${runtimeControlTypeLabel(type)}» принята. Статус: ${runtimeStatusLabel(status)}.`;
};

const runtimeControlRequestMessage = (type: AgentRuntimeControlCommandType): string => {
  switch (type) {
    case 'APPROVE':
      return 'Пользователь подтвердил ожидающее действие агентского режима из чата.';
    case 'REJECT':
      return 'Пользователь отклонил ожидающее действие агентского режима из чата.';
    case 'CANCEL':
      return 'Пользователь отменил выполнение агентского режима из чата.';
    case 'RESUME':
      return 'Пользователь запросил возобновление агентского режима из чата.';
    default:
      return 'Пользователь отправил управляющую команду агентского режима из чата.';
  }
};

const appendProcessStep = (
  steps: ThinkingStep[],
  name: string | null | undefined,
  status: ThinkingStep['status'] = 'RUNNING'
): ThinkingStep[] => {
  const trimmedName = name?.trim();
  if (!trimmedName) {
    return steps;
  }

  const nextSteps = [...steps];
  const lastIndex = nextSteps.length - 1;
  const lastStep = lastIndex >= 0 ? nextSteps[lastIndex] : null;

  if (lastStep?.name === trimmedName) {
    nextSteps[lastIndex] = { ...lastStep, status };
    return nextSteps;
  }

  if (status === 'RUNNING' && lastStep?.status === 'RUNNING') {
    nextSteps[lastIndex] = { ...lastStep, status: 'COMPLETED' };
  }

  nextSteps.push({ name: trimmedName, status });
  return nextSteps;
};

const workflowTraceStatusText = (traceEvent: WorkflowTraceEvent): string | null => {
  if (traceEvent.message?.trim()) {
    return traceEvent.message;
  }
  switch (traceEvent.event) {
    case 'workflow_completed':
      return 'Агентский сценарий завершен';
    case 'workflow_failed':
      return 'Агентский сценарий завершился ошибкой';
    case 'workflow_cancelled':
    case RUNTIME_INTERRUPTED_EVENT:
      return CANCELLED_GENERATION_TEXT;
    case RUNTIME_STATUS_EVENT:
      return traceEvent.message?.trim() || null;
    default:
      return null;
  }
};

export function useStreamManager() {
  const queryClient = useQueryClient();
  const { addNotification } = useNotificationStore();
  const { startStream: startStreamInStore, stopStream: stopStreamInStore, updateStreamState, getAbortController, removeAbortController } = useStreamingStore();

  const startStream = useCallback(async (
    sessionId: string,
    query: string,
    assistantMessageId: string,
    historyForContext: Message[],
    fileIds?: string[],
    knowledgePageIds?: string[],
    parentMessageId?: string,
    promptUsages?: PromptUsage[],
    modelName?: string,
    interactionMode?: ChatInteractionMode,
    agentMentions?: ChatAgentMention[]
  ) => {
    const abortController = startStreamInStore(assistantMessageId, sessionId);
    let collectedThinkingSteps: ThinkingStep[] = [];
    let pendingContent = '';
    let contentFlushTimer: ReturnType<typeof setTimeout> | null = null;
    let wasAborted = false;
    const finalMessage: Message = {
      id: assistantMessageId,
      type: 'assistant',
      text: '',
      createdAt: new Date().toISOString(),
      isStreaming: false,
      parentId: parentMessageId ? parentMessageId : (historyForContext.length > 0 ? historyForContext[historyForContext.length - 1].id : undefined),
      interactionMode,
    };

    if (interactionMode === 'AGENT') {
      collectedThinkingSteps = appendProcessStep(collectedThinkingSteps, AGENT_STREAM_STARTED_STEP);
      updateStreamState(assistantMessageId, (prevState) => ({
        ...prevState,
        statusText: AGENT_STREAM_STARTED_STEP,
        thinkingSteps: appendProcessStep(prevState.thinkingSteps, AGENT_STREAM_STARTED_STEP),
      }));
    }

    const flushPendingContent = () => {
      if (!pendingContent) return;
      const textToFlush = pendingContent;
      pendingContent = '';
      updateStreamState(assistantMessageId, (prevState) => ({
        ...prevState,
        statusText: null,
        text: (prevState.text || '') + textToFlush,
      }));
    };

    const scheduleContentFlush = () => {
      if (contentFlushTimer !== null) return;
      contentFlushTimer = setTimeout(() => {
        contentFlushTimer = null;
        flushPendingContent();
      }, STREAM_TEXT_FLUSH_INTERVAL_MS);
    };

    try {
      for await (const event of streamChatResponse(query, sessionId, abortController.signal, historyForContext, fileIds, knowledgePageIds, parentMessageId, promptUsages, modelName, interactionMode, agentMentions)) {
        switch (event.type) {
            case 'task_started':
                finalMessage.taskId = event.taskId;
                updateStreamState(assistantMessageId, { taskId: event.taskId });
                break;
            case 'status_update':
                updateStreamState(assistantMessageId, (prevState) => {
                    const newSteps = appendProcessStep(prevState.thinkingSteps, event.text);
                    collectedThinkingSteps = newSteps;
                    return {
                        ...prevState,
                        statusText: event.text,
                        thinkingSteps: newSteps,
                    };
                });
                break;
            case 'thinking_thought':
                updateStreamState(assistantMessageId, (prevState) => {
                    const newSteps = [...prevState.thinkingSteps];
                    const lastStepIndex = newSteps.length - 1;
                    const lastStep = lastStepIndex >= 0 ? newSteps[lastStepIndex] : null;
                    if (lastStep && lastStep.name === event.stepName && lastStep.status === 'RUNNING') {
                        newSteps[lastStepIndex] = { ...lastStep, status: event.status };
                    } else {
                        newSteps.push({ name: event.stepName, status: event.status });
                    }
                    collectedThinkingSteps = newSteps;
                    const newStatusText = event.status === 'RUNNING'
                        ? `Выполняю: ${event.stepName}...`
                        : (lastStepIndex !== -1 ? prevState.statusText : 'Обработка...');
                    return {
                        statusText: newStatusText,
                        thinkingSteps: newSteps,
                    };
                });
                break;
            case 'content':
                pendingContent += event.text;
                finalMessage.text += event.text;
                scheduleContentFlush();
                break;
            case 'sources':
                flushPendingContent();
                finalMessage.sources = event.sources;
                finalMessage.queryFormationHistory = event.queryFormationHistory;
                finalMessage.finalPrompt = event.finalPrompt;
                finalMessage.trustScoreReport = event.trustScoreReport;
                finalMessage.validationReport = event.validationReport;
                updateStreamState(assistantMessageId, {
                    sources: event.sources,
                    queryFormationHistory: event.queryFormationHistory,
                    finalPrompt: event.finalPrompt,
                    trustScoreReport: event.trustScoreReport,
                    validationReport: event.validationReport,
                });
                break;
            case 'workflow_trace':
                flushPendingContent();
                {
                    const traceEvent = {
                        event: event.event,
                        message: event.message,
                        details: event.details,
                    };
                    const statusText = workflowTraceStatusText(traceEvent);
                    finalMessage.workflowTrace = [...(finalMessage.workflowTrace || []), traceEvent];
                    updateStreamState(assistantMessageId, (prevState) => ({
                        ...prevState,
                        workflowTrace: [...prevState.workflowTrace, traceEvent],
                        statusText: statusText ?? prevState.statusText,
                        thinkingSteps: statusText
                            ? appendProcessStep(prevState.thinkingSteps, statusText, 'COMPLETED')
                            : prevState.thinkingSteps,
                    }));
                    if (statusText) {
                        collectedThinkingSteps = appendProcessStep(collectedThinkingSteps, statusText, 'COMPLETED');
                    }
                }
                break;
            case 'code':
                flushPendingContent();
                finalMessage.text = event.generatedCode;
                finalMessage.finalPrompt = event.finalPrompt;
                break;
            case 'stats':
                finalMessage.generationStats = normalizeGenerationStats({
                    model: event.model,
                    totalTokens: event.totalTokens,
                    durationMs: event.durationMs,
                    tokensPerSecond: event.tokensPerSecond,
                    tokenMetricsApplicable: event.tokenMetricsApplicable
                });
                updateStreamState(assistantMessageId, { generationStats: finalMessage.generationStats });
                queryClient.setQueryData<Message[]>(['messages', sessionId], (oldData = []) =>
                  oldData.map(msg => msg.id === assistantMessageId ? {
                    ...msg,
                    generationStats: finalMessage.generationStats,
                  } : msg)
                );
                break;
            case 'error':
                flushPendingContent();
                finalMessage.error = event.message;
                break;
        }
      }
    } catch (error) {
        const err = error as Error;
        wasAborted = err.name === 'AbortError';
        if (!wasAborted) {
            toast.error(err.message || 'Произошла ошибка в потоке.');
            finalMessage.error = err.message;
        } else {
            if (!finalMessage.text.trim()) {
                finalMessage.text = CANCELLED_GENERATION_TEXT;
            }
            collectedThinkingSteps = appendProcessStep(collectedThinkingSteps, CANCELLED_GENERATION_TEXT, 'COMPLETED');
            if (interactionMode === 'AGENT') {
                finalMessage.workflowTrace = [
                  ...(finalMessage.workflowTrace || []),
                  {
                    event: RUNTIME_INTERRUPTED_EVENT,
                    message: CANCELLED_GENERATION_TEXT,
                    details: {
                      status: 'CANCELLED',
                      controlCommand: 'INTERRUPT',
                      source: 'chat_ui',
                    },
                  },
                ];
            }
        }
    } finally {
      if (contentFlushTimer !== null) {
        clearTimeout(contentFlushTimer);
        contentFlushTimer = null;
      }
      flushPendingContent();
      const finalizedSteps = collectedThinkingSteps.map(step => ({
          ...step,
          status: 'COMPLETED' as const
      }));
      finalMessage.thinkingProcess = finalizedSteps;
      queryClient.setQueryData<Message[]>(['messages', sessionId], (oldData = []) =>
        oldData.map(msg => msg.id === assistantMessageId ? finalMessage : msg)
      );
      stopStreamInStore(assistantMessageId);
      removeAbortController(assistantMessageId);
      queryClient.setQueriesData<ChatSession[]>({ queryKey: ['chatSessions'] }, (oldSessions) => {
          if (!oldSessions) return [];
          const updatedSessions = oldSessions.map(session => {
              if (session.sessionId === sessionId) {
                  return {
                      ...session,
                      lastMessageContent: cleanLlmResponse(finalMessage.text),
                      lastMessageTimestamp: new Date().toISOString()
                  };
              }
              return session;
          });
          return updatedSessions.sort((a, b) => {
               const timeA = new Date(a.lastMessageTimestamp || 0).getTime();
               const timeB = new Date(b.lastMessageTimestamp || 0).getTime();
               return timeB - timeA;
          });
      });

      const currentSessionId = useSessionStore.getState().currentSessionId;
      if (sessionId !== currentSessionId) {
        addNotification(sessionId);
      }
      if (!wasAborted) {
        setTimeout(() => {
            queryClient.invalidateQueries({ queryKey: ['messages', sessionId] });
            queryClient.invalidateQueries({ queryKey: ['chatSessions'] });
        }, 500);
      }
    }
  }, [queryClient, updateStreamState, addNotification, startStreamInStore, stopStreamInStore, removeAbortController]);

  const stopStream = useCallback((assistantMessageId: string) => {
    const controller = getAbortController(assistantMessageId);
    const streamState = useStreamingStore.getState().activeStreams.get(assistantMessageId);
    const abortStream = () => {
      if (controller) {
        controller.abort();
        stopStreamInStore(assistantMessageId);
        removeAbortController(assistantMessageId);
      }
    };

    if (streamState?.taskId) {
      void api.sendAgentRuntimeControlCommand({
        type: 'INTERRUPT',
        taskId: streamState.taskId,
        sessionId: streamState.sessionId,
        message: 'Пользователь остановил генерацию из чата.',
        requestedAt: new Date().toISOString(),
      })
        .catch(error => {
          console.warn('Не удалось отправить команду остановки агентского режима:', error);
        })
        .finally(abortStream);
      return;
    }
    abortStream();
  }, [getAbortController, stopStreamInStore, removeAbortController]);

  const requestStreamStatus = useCallback(async (assistantMessageId: string) => {
    const streamState = useStreamingStore.getState().activeStreams.get(assistantMessageId);
    if (!streamState?.taskId) {
      toast.error('Статус агентского режима недоступен до регистрации задачи.');
      return;
    }

    try {
      const response = await api.sendAgentRuntimeControlCommand({
        type: 'STATUS',
        taskId: streamState.taskId,
        sessionId: streamState.sessionId,
        message: 'Пользователь запросил статус агентского режима из чата.',
        requestedAt: new Date().toISOString(),
      });
      const statusText = response.message || runtimeStatusText(response.status);
      updateStreamState(assistantMessageId, (prevState) => ({
        ...prevState,
        statusText,
        thinkingSteps: appendProcessStep(prevState.thinkingSteps, statusText, 'COMPLETED'),
      }));
    } catch (error) {
      toast.error((error as Error).message || 'Не удалось запросить статус агентского режима.');
    }
  }, [updateStreamState]);

  const requestStreamSteer = useCallback(async (assistantMessageId: string, message: string): Promise<boolean> => {
    const steerMessage = message.trim();
    if (!steerMessage) {
      toast.error('Введите уточняющую инструкцию перед отправкой.');
      return false;
    }

    const streamState = useStreamingStore.getState().activeStreams.get(assistantMessageId);
    if (!streamState?.taskId) {
      toast.error('Уточнение инструкции недоступно до регистрации задачи.');
      return false;
    }

    try {
      const response = await api.sendAgentRuntimeControlCommand({
        type: 'STEER',
        taskId: streamState.taskId,
        sessionId: streamState.sessionId,
        message: steerMessage,
        requestedAt: new Date().toISOString(),
      });
      const statusText = response.message || 'Инструкция принята и поставлена в очередь активного агентского режима.';
      updateStreamState(assistantMessageId, (prevState) => ({
        ...prevState,
        statusText,
        thinkingSteps: appendProcessStep(prevState.thinkingSteps, statusText, 'COMPLETED'),
      }));
      return true;
    } catch (error) {
      toast.error((error as Error).message || 'Не удалось отправить уточняющую инструкцию.');
      return false;
    }
  }, [updateStreamState]);

  const requestStreamControl = useCallback(async (
    assistantMessageId: string,
    type: Extract<AgentRuntimeControlCommandType, 'APPROVE' | 'REJECT' | 'CANCEL' | 'RESUME'>,
  ): Promise<boolean> => {
    const streamState = useStreamingStore.getState().activeStreams.get(assistantMessageId);
    if (!streamState?.taskId) {
      toast.error('Управление агентским режимом недоступно до регистрации задачи.');
      return false;
    }

    try {
      const response = await api.sendAgentRuntimeControlCommand({
        type,
        taskId: streamState.taskId,
        sessionId: streamState.sessionId,
        message: runtimeControlRequestMessage(type),
        requestedAt: new Date().toISOString(),
      });
      const statusText = response.message || runtimeControlText(type, response.status);
      if (!response.accepted) {
        toast.error(statusText);
        return false;
      }
      updateStreamState(assistantMessageId, (prevState) => ({
        ...prevState,
        statusText,
        thinkingSteps: appendProcessStep(prevState.thinkingSteps, statusText, 'COMPLETED'),
      }));
      return response.accepted;
    } catch (error) {
      toast.error((error as Error).message || 'Не удалось отправить управляющую команду агентского режима.');
      return false;
    }
  }, [updateStreamState]);

  return { startStream, stopStream, requestStreamStatus, requestStreamSteer, requestStreamControl };
}
