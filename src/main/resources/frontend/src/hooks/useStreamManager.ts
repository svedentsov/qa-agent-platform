import { useCallback } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Message, ThinkingStep, ChatSession, PromptUsage, ChatAgentMention, ChatInteractionMode, WorkflowTraceEvent } from '../types';
import { streamChatResponse } from '../api';
import { useNotificationStore } from '../state/notificationStore';
import { useSessionStore } from '../state/sessionStore';
import { useStreamingStore } from '../state/streamingStore';
import { cleanLlmResponse } from '../utils/formatters';
import { normalizeGenerationStats } from '../features/chat/utils/generationStats';

const STREAM_TEXT_FLUSH_INTERVAL_MS = 33;
const CANCELLED_GENERATION_TEXT = 'Генерация остановлена пользователем.';
const AGENT_STREAM_STARTED_STEP = 'SSE-поток агентского режима открыт';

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
      return CANCELLED_GENERATION_TEXT;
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
        } else if (!finalMessage.text.trim()) {
            finalMessage.text = CANCELLED_GENERATION_TEXT;
            collectedThinkingSteps = appendProcessStep(collectedThinkingSteps, CANCELLED_GENERATION_TEXT, 'COMPLETED');
            if (interactionMode === 'AGENT') {
                finalMessage.workflowTrace = [
                  ...(finalMessage.workflowTrace || []),
                  {
                    event: 'workflow_cancelled',
                    message: CANCELLED_GENERATION_TEXT,
                    details: { status: 'CANCELLED' },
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
    if (controller) {
      controller.abort();
      stopStreamInStore(assistantMessageId);
      removeAbortController(assistantMessageId);
    }
  }, [getAbortController, stopStreamInStore, removeAbortController]);

  return { startStream, stopStream };
}
