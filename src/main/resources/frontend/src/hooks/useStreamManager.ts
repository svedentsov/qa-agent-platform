import { useCallback } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { Message, ThinkingStep, ChatSession } from '../types';
import { streamChatResponse } from '../api';
import { useNotificationStore } from '../state/notificationStore';
import { useSessionStore } from '../state/sessionStore';
import { useStreamingStore } from '../state/streamingStore';
import { cleanLlmResponse } from '../utils/formatters';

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
    parentMessageId?: string
  ) => {
    // Передаем sessionId в стор
    const abortController = startStreamInStore(assistantMessageId, sessionId);

    const finalMessage: Message = {
      id: assistantMessageId,
      type: 'assistant',
      text: '',
      createdAt: new Date().toISOString(),
      isStreaming: false,
      parentId: parentMessageId ? parentMessageId : (historyForContext.length > 0 ? historyForContext[historyForContext.length - 1].id : undefined),
    };

    try {
      for await (const event of streamChatResponse(query, sessionId, abortController.signal, historyForContext, fileIds, parentMessageId)) {
        switch (event.type) {
            case 'task_started':
                finalMessage.taskId = event.taskId;
                updateStreamState(assistantMessageId, { taskId: event.taskId });
                break;
            case 'status_update':
                updateStreamState(assistantMessageId, (prevState) => ({ ...prevState, statusText: event.text }));
                break;
            case 'thinking_thought':
                const newStep: ThinkingStep = { name: event.stepName, status: event.status };
                updateStreamState(assistantMessageId, (prevState) => ({
                    statusText: event.status === 'RUNNING' ? `Выполняю: ${event.stepName}...` : prevState.statusText,
                    thinkingSteps: new Map(prevState.thinkingSteps).set(event.stepName, newStep),
                }));
                break;
            case 'content':
                updateStreamState(assistantMessageId, (prevState) => ({
                    ...prevState,
                    statusText: null,
                    thinkingSteps: new Map(),
                    text: (prevState.text || '') + event.text,
                }));
                finalMessage.text += event.text;
                break;
            case 'sources':
                finalMessage.sources = event.sources;
                finalMessage.queryFormationHistory = event.queryFormationHistory;
                finalMessage.finalPrompt = event.finalPrompt;
                finalMessage.trustScoreReport = event.trustScoreReport;
                finalMessage.validationReport = event.validationReport;
                break;
            case 'code':
                finalMessage.text = event.generatedCode;
                finalMessage.finalPrompt = event.finalPrompt;
                break;
            case 'stats':
                finalMessage.generationStats = {
                    model: event.model,
                    totalTokens: event.totalTokens,
                    durationMs: event.durationMs,
                    tokensPerSecond: event.tokensPerSecond
                };
                break;
            // ----------------------------------------

            case 'bugAnalysis':
                // Пока не сохраняем в Message
                break;

            case 'done':
                // Поток завершен успешно
                break;

            case 'error':
                finalMessage.error = event.message;
                break;
        }
      }
    } catch (error) {
        const err = error as Error;
        if (err.name !== 'AbortError') {
            toast.error(err.message || 'Произошла неизвестная ошибка в потоке.');
            finalMessage.error = err.message;
        } else {
            console.log(`Поток для сообщения ${assistantMessageId} был прерван пользователем.`);
        }
    } finally {
      stopStreamInStore(assistantMessageId);
      removeAbortController(assistantMessageId);

      // 1. Обновляем список СООБЩЕНИЙ в текущем чате (убираем флаг стриминга и добавляем статистику)
      queryClient.setQueryData<Message[]>(['messages', sessionId], (oldData = []) =>
        oldData.map(msg => msg.id === assistantMessageId ? finalMessage : msg)
      );

      // 2. Обновляем список ЧАТОВ в сайдбаре (превью и время)
      queryClient.setQueriesData<ChatSession[]>({ queryKey: ['chatSessions'] }, (oldSessions) => {
          if (!oldSessions) return [];
          const updatedSessions = oldSessions.map(session => {
              if (session.sessionId === sessionId) {
                  return {
                      ...session,
                      lastMessageContent: cleanLlmResponse(finalMessage.text), // Чистим от JSON
                      lastMessageTimestamp: new Date().toISOString()
                  };
              }
              return session;
          });
          // Сортируем: самый свежий чат вверх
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

      // Инвалидируем кэш для синхронизации с сервером
      await queryClient.invalidateQueries({ queryKey: ['chatSessions'] });
    }
  }, [queryClient, updateStreamState, addNotification, startStreamInStore, stopStreamInStore, removeAbortController]);

  const stopStream = useCallback((assistantMessageId: string) => {
    const controller = getAbortController(assistantMessageId);
    if (controller) {
      controller.abort();
      toast.success('Генерация ответа остановлена.');
      stopStreamInStore(assistantMessageId);
      removeAbortController(assistantMessageId);
    }
  }, [getAbortController, stopStreamInStore, removeAbortController]);

  return { startStream, stopStream };
}
