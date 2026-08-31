import { useCallback } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Message, ThinkingStep, ChatSession, PromptUsage, ChatAgentMention, ChatInteractionMode, WorkflowTraceEvent, AgentRuntimeControlCommandType } from '../types';
import {
  api,
  AssistantStreamCursorExpiredError,
  AssistantStreamProtocolError,
  streamChatResponse,
} from '../api';
import { useNotificationStore } from '../state/notificationStore';
import { useSessionStore } from '../state/sessionStore';
import {
  PersistedAssistantStreamDescriptor,
  useStreamingStore,
} from '../state/streamingStore';
import { cleanLlmResponse } from '../utils/formatters';
import { normalizeGenerationStats } from '../features/chat/utils/generationStats';
import { sortChatSessionsByActivity } from '../features/chat/utils/chatSessionSorting';
import { CHAT_HISTORY_CONTEXT_LIMIT } from '../features/chat/hooks/chatInputTypes';

const STREAM_TEXT_FLUSH_INTERVAL_MS = 33;
const CANCELLED_GENERATION_TEXT = 'Генерация остановлена пользователем.';
const STREAM_DISCONNECTED_TEXT = 'Соединение с сервером прервано. После восстановления сервиса обновите страницу или повторите запрос.';
const STREAM_FAILURE_TEXT = 'Произошла ошибка в потоке.';
const AGENT_STREAM_STARTED_STEP = 'Поток событий агентского режима открыт';
const RUNTIME_INTERRUPTED_EVENT = 'runtime.interrupted';
const RUNTIME_STATUS_EVENT = 'runtime.status';

const priorHistoryForTransport = (historyThroughCurrentTurn: Message[], query: string): Message[] => {
  const lastMessage = historyThroughCurrentTurn[historyThroughCurrentTurn.length - 1];
  const priorHistory = lastMessage?.type === 'user' && lastMessage.text === query
    ? historyThroughCurrentTurn.slice(0, -1)
    : historyThroughCurrentTurn;
  return priorHistory.slice(-CHAT_HISTORY_CONTEXT_LIMIT);
};

const visibleStreamError = (error: unknown): string => {
  const message = error instanceof Error ? error.message.trim() : '';
  if (
    error instanceof TypeError
    || /failed to fetch|networkerror|load failed/i.test(message)
  ) {
    return STREAM_DISCONNECTED_TEXT;
  }
  return message || STREAM_FAILURE_TEXT;
};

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
    case 'PROVIDER_ERROR':
      return 'ошибка провайдера';
    case 'TIMEOUT':
      return 'тайм-аут';
    case 'CONTROLLED_STOP':
      return 'остановлено контролируемо';
    case 'BUDGET_EXHAUSTED':
      return 'бюджет исчерпан';
    case 'INCOMPLETE':
      return 'неполный результат';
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

const durableWorkflowTraceSnapshot = (traceEvent: WorkflowTraceEvent): WorkflowTraceEvent[] | null => {
  if (traceEvent.event !== 'turn_committed' || !Array.isArray(traceEvent.details?.events)) {
    return null;
  }

  const snapshot = traceEvent.details.events.flatMap((value): WorkflowTraceEvent[] => {
    if (!value || typeof value !== 'object' || Array.isArray(value)) {
      return [];
    }
    const record = value as Record<string, unknown>;
    if (typeof record.event !== 'string' || !record.event.trim()) {
      return [];
    }
    return [{
      event: record.event,
      title: typeof record.title === 'string' ? record.title : undefined,
      message: typeof record.message === 'string' ? record.message : undefined,
      details: record.details && typeof record.details === 'object' && !Array.isArray(record.details)
        ? record.details as Record<string, unknown>
        : undefined,
    }];
  });

  return snapshot.length > 0 ? snapshot : null;
};

export function useStreamManager() {
  const queryClient = useQueryClient();
  const { addNotification } = useNotificationStore();
  const {
    startStream: startStreamInStore,
    stopStream: stopStreamInStore,
    updateStreamState,
    getAbortController,
    removeAbortController,
    markEventApplied,
    markRecoveryRequired,
    removeStreamDescriptor,
  } = useStreamingStore();

  const startStream = useCallback(async (
    sessionId: string,
    query: string,
    assistantMessageId: string,
    clientTurnId: string,
    historyThroughCurrentTurn: Message[],
    fileIds?: string[],
    knowledgePageIds?: string[],
    parentMessageId?: string,
    promptUsages?: PromptUsage[],
    modelName?: string,
    interactionMode?: ChatInteractionMode,
    agentMentions?: ChatAgentMention[],
    persistedDescriptor?: PersistedAssistantStreamDescriptor,
  ) => {
    const descriptor: PersistedAssistantStreamDescriptor = persistedDescriptor ?? {
      version: 1,
      assistantMessageId,
      sessionId,
      command: {
        query,
        clientTurnId,
        // The transport serializes history as role/content only. Persist that minimal equivalent
        // plus stable UI identity instead of retaining citations, prompts or attachments twice.
        history: historyThroughCurrentTurn.map(message => ({
          id: message.id,
          type: message.type,
          text: message.text,
          createdAt: message.createdAt,
        })),
        fileIds,
        knowledgePageIds,
        parentMessageId,
        promptUsages,
        modelName,
        interactionMode,
        agentMentions,
      },
      lastAppliedEventId: null,
      lastAppliedSequence: null,
      expectedCorrelationId: clientTurnId,
      terminal: false,
      updatedAt: new Date().toISOString(),
    };
    const abortController = startStreamInStore(assistantMessageId, sessionId, descriptor);
    let collectedThinkingSteps: ThinkingStep[] = [];
    let pendingContent = '';
    let contentFlushTimer: ReturnType<typeof setTimeout> | null = null;
    let wasAborted = false;
    let recoveryRequired = false;
    const finalMessage: Message = {
      ...(descriptor.assistantDraft ?? {}),
      id: assistantMessageId,
      type: 'assistant',
      text: descriptor.assistantDraft?.text ?? '',
      createdAt: descriptor.assistantDraft?.createdAt ?? new Date().toISOString(),
      isStreaming: false,
      // The transport parent identifies the turn being regenerated/edited. The optimistic
      // assistant belongs to the last USER in the submitted history, which is a distinct USER id
      // for edited-prompt forks and the same id for ordinary regeneration.
      parentId: historyThroughCurrentTurn.length > 0
        ? historyThroughCurrentTurn[historyThroughCurrentTurn.length - 1].id
        : parentMessageId,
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
      for await (const event of streamChatResponse(
        query,
        sessionId,
        clientTurnId,
        abortController.signal,
        priorHistoryForTransport(historyThroughCurrentTurn, query),
        fileIds,
        knowledgePageIds,
        parentMessageId,
        promptUsages,
        modelName,
        interactionMode,
        agentMentions,
        {
          lastAppliedEventId: descriptor.lastAppliedEventId,
          lastAppliedSequence: descriptor.lastAppliedSequence,
          expectedCorrelationId: descriptor.expectedCorrelationId,
          onEventApplied: metadata => markEventApplied(assistantMessageId, metadata, finalMessage),
        },
      )) {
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
                        title: event.title,
                        message: event.message,
                        details: event.details,
                    };
                    const durableSnapshot = durableWorkflowTraceSnapshot(traceEvent);
                    const nextTrace = durableSnapshot ?? [...(finalMessage.workflowTrace || []), traceEvent];
                    const statusText = [...nextTrace]
                        .reverse()
                        .map(workflowTraceStatusText)
                        .find((value): value is string => Boolean(value)) ?? null;
                    finalMessage.workflowTrace = nextTrace;
                    updateStreamState(assistantMessageId, (prevState) => ({
                        ...prevState,
                        workflowTrace: durableSnapshot ?? [...prevState.workflowTrace, traceEvent],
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
            case 'artifact':
                flushPendingContent();
                finalMessage.artifacts = [...(finalMessage.artifacts ?? []), event.artifact];
                updateStreamState(assistantMessageId, (prevState) => ({
                  ...prevState,
                  artifacts: [...(prevState.artifacts ?? []), event.artifact],
                }));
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
            case 'done':
                flushPendingContent();
                finalMessage.runtimeStatus = event.runtimeStatus;
                finalMessage.assistantOutcome = event.outcome;
                updateStreamState(assistantMessageId, {
                    statusText: event.message || runtimeStatusText(event.runtimeStatus),
                });
                break;
            case 'error':
                flushPendingContent();
                finalMessage.error = event.message;
                finalMessage.assistantOutcome = event.outcome;
                finalMessage.errorCode = event.errorCode;
                finalMessage.errorDiagnosticReference = event.diagnosticReference;
                updateStreamState(assistantMessageId, {
                    error: event.message,
                    assistantOutcome: event.outcome,
                    errorCode: event.errorCode,
                    errorDiagnosticReference: event.diagnosticReference,
                });
                break;
        }
      }
    } catch (error) {
        const err = error instanceof Error ? error : new Error(STREAM_FAILURE_TEXT);
        wasAborted = err.name === 'AbortError';
        if (!wasAborted) {
            if (err instanceof AssistantStreamCursorExpiredError) {
              recoveryRequired = true;
              markRecoveryRequired(assistantMessageId, 'CURSOR_EXPIRED');
            } else if (err instanceof AssistantStreamProtocolError) {
              recoveryRequired = true;
              markRecoveryRequired(assistantMessageId, 'PROTOCOL_RESYNC_REQUIRED');
            }
            const visibleError = visibleStreamError(err);
            toast.error(visibleError);
            finalMessage.error = visibleError;
        } else {
            if (!finalMessage.text.trim()) {
                finalMessage.text = CANCELLED_GENERATION_TEXT;
            }
            collectedThinkingSteps = appendProcessStep(collectedThinkingSteps, CANCELLED_GENERATION_TEXT, 'COMPLETED');
            if (interactionMode === 'AGENT') {
                finalMessage.runtimeStatus = 'CANCELLED';
                finalMessage.workflowTrace = [
                  ...(finalMessage.workflowTrace || []),
                  {
                    event: RUNTIME_INTERRUPTED_EVENT,
                    title: CANCELLED_GENERATION_TEXT,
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
      stopStreamInStore(assistantMessageId);
      removeAbortController(assistantMessageId);
      if (recoveryRequired) {
        // The optimistic draft may be incomplete. Let the canonical conversation projection
        // replace it; never synthesize a new turn or overwrite the refetched state here.
        void queryClient.invalidateQueries({ queryKey: ['messages', sessionId] });
        void queryClient.invalidateQueries({ queryKey: ['chatSessions'] });
        void queryClient.invalidateQueries({ queryKey: ['chatBranches', sessionId] });
        return;
      }
      const finalizedSteps = collectedThinkingSteps.map(step => ({
          ...step,
          status: 'COMPLETED' as const
      }));
      finalMessage.thinkingProcess = finalizedSteps;
      queryClient.setQueryData<Message[]>(['messages', sessionId], (oldData = []) =>
        oldData.map(msg => msg.id === assistantMessageId ? finalMessage : msg)
      );
      queryClient.setQueriesData<ChatSession[]>({ queryKey: ['chatSessions'] }, (oldSessions) => {
          if (!oldSessions) return [];
          const previewContent = cleanLlmResponse(finalMessage.text) || finalMessage.error || '';
          const updatedSessions = oldSessions.map(session => {
              if (session.sessionId === sessionId) {
                  return {
                      ...session,
                      lastMessageContent: previewContent,
                      lastMessageTimestamp: new Date().toISOString()
                  };
              }
              return session;
          });
          return sortChatSessionsByActivity(updatedSessions);
      });

      const currentSessionId = useSessionStore.getState().currentSessionId;
      if (sessionId !== currentSessionId) {
        addNotification(sessionId);
      }
      if (!wasAborted) {
        setTimeout(() => {
            queryClient.invalidateQueries({ queryKey: ['messages', sessionId] });
            queryClient.invalidateQueries({ queryKey: ['chatSessions'] });
            queryClient.invalidateQueries({ queryKey: ['chatBranches', sessionId] });
        }, 500);
      }
    }
  }, [
    queryClient,
    updateStreamState,
    addNotification,
    startStreamInStore,
    stopStreamInStore,
    removeAbortController,
    markEventApplied,
    markRecoveryRequired,
  ]);

  const resumePersistedStream = useCallback((assistantMessageId: string): Promise<void> | undefined => {
    const state = useStreamingStore.getState();
    const descriptor = state.streamDescriptors.get(assistantMessageId);
    if (!descriptor || descriptor.terminal || descriptor.recoveryReason || state.abortControllers.has(assistantMessageId)) {
      return undefined;
    }
    const command = descriptor.command;
    return startStream(
      descriptor.sessionId,
      command.query,
      descriptor.assistantMessageId,
      command.clientTurnId,
      command.history,
      command.fileIds,
      command.knowledgePageIds,
      command.parentMessageId,
      command.promptUsages,
      command.modelName,
      command.interactionMode,
      command.agentMentions,
      descriptor,
    );
  }, [startStream]);

  const stopStream = useCallback((assistantMessageId: string) => {
    const currentState = useStreamingStore.getState();
    const controller = getAbortController(assistantMessageId);
    const streamDescriptor = currentState.streamDescriptors.get(assistantMessageId);
    const abortStream = () => {
      if (controller) {
        // A deliberate user stop is terminal for this client attempt. The versioned SSE
        // connection is only a durable-journal projection, so aborting it must not leave
        // a recovery descriptor that would immediately attach another projection.
        removeStreamDescriptor(assistantMessageId);
        controller.abort();
        stopStreamInStore(assistantMessageId);
        removeAbortController(assistantMessageId);
      }
    };

    // Release the long-lived SSE request before opening the cancellation request. Browsers may
    // otherwise queue the second same-origin request behind the still-open response body, which
    // lets the detached run reach a successful terminal state before cancellation is delivered.
    abortStream();

    if (streamDescriptor) {
      void api.cancelAssistantStream({
        clientTurnId: streamDescriptor.command.clientTurnId,
        sessionId: streamDescriptor.sessionId,
      })
        .then(() => {
          // The server owns the terminal outcome. Reconcile even when cancellation lost a race
          // with an already-committed result instead of leaving an optimistic local state behind.
          void queryClient.invalidateQueries({ queryKey: ['messages', streamDescriptor.sessionId] });
          void queryClient.invalidateQueries({ queryKey: ['chatSessions'] });
          void queryClient.invalidateQueries({ queryKey: ['chatBranches', streamDescriptor.sessionId] });
        })
        .catch(error => {
          console.warn('Не удалось подтвердить остановку серверного выполнения:', error);
          toast.error('Не удалось подтвердить остановку на сервере. Состояние чата будет обновлено.');
          void queryClient.invalidateQueries({ queryKey: ['messages', streamDescriptor.sessionId] });
          void queryClient.invalidateQueries({ queryKey: ['chatSessions'] });
          void queryClient.invalidateQueries({ queryKey: ['chatBranches', streamDescriptor.sessionId] });
        });
    }
  }, [getAbortController, stopStreamInStore, removeAbortController, removeStreamDescriptor, queryClient]);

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

  return {
    startStream,
    resumePersistedStream,
    stopStream,
    requestStreamStatus,
    requestStreamSteer,
    requestStreamControl,
  };
}
