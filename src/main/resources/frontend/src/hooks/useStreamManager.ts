import { useCallback } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { v4 as uuidv4 } from 'uuid';
import { Message, UniversalStreamResponse, ThinkingStep } from '../types';
import { streamChatResponse } from '../api';
import { useNotificationStore } from '../state/notificationStore';
import { useSessionStore } from '../state/sessionStore';
import { useStreamingStore } from '../state/streamingStore';

/**
 * Хук для управления жизненным циклом потоков данных (SSE).
 * Инкапсулирует логику запуска, обработки и остановки стриминга,
 * взаимодействуя с легковесным `useStreamingStore` для обновлений UI
 * и с `react-query` для финальной персистентности данных.
 * @returns Объект с функциями `startStream` и `stopStream`.
 */
export function useStreamManager() {
  const queryClient = useQueryClient();
  const { addNotification } = useNotificationStore();
  const { startStream: startStreamInStore, stopStream: stopStreamInStore, updateStreamState, getAbortController, removeAbortController } = useStreamingStore();

  /**
   * Запускает и управляет полным жизненным циклом стриминга ответа.
   * Теперь передает полную историю сообщений на бэкенд для контекстно-зависимой маршрутизации.
   */
  const startStream = useCallback(async (
    sessionId: string,
    query: string,
    assistantMessageId: string,
    historyForContext: Message[], // История для передачи на бэкенд
    fileIds?: string[]
  ) => {
    const abortController = startStreamInStore(assistantMessageId);

    const finalMessage: Message = {
      id: assistantMessageId,
      type: 'assistant',
      text: '',
      createdAt: new Date().toISOString(),
      isStreaming: false,
      parentId: historyForContext.length > 0 ? historyForContext[historyForContext.length - 1].id : undefined,
    };

    try {
      // Передаем историю в API-вызов
      for await (const event of streamChatResponse(query, sessionId, abortController.signal, historyForContext, fileIds)) {
        // Обрабатываем события, обновляя легковесный стор для UI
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
                updateStreamState(assistantMessageId, { statusText: null, thinkingSteps: new Map() });
                finalMessage.text += event.text;
                queryClient.setQueryData<Message[]>(['messages', sessionId], (old = []) =>
                    old.map(m => m.id === assistantMessageId ? { ...m, text: finalMessage.text, isStreaming: true } : m)
                );
                break;
            case 'sources':
                finalMessage.sources = event.sources;
                finalMessage.queryFormationHistory = event.queryFormationHistory;
                finalMessage.finalPrompt = event.finalPrompt;
                finalMessage.trustScoreReport = event.trustScoreReport;
                break;
            case 'code':
                finalMessage.text = event.generatedCode; // Код приходит одним блоком в стриме
                finalMessage.finalPrompt = event.finalPrompt;
                break;
            case 'error':
                finalMessage.error = event.message;
                break;
        }
      }
    } catch (error) {
      if ((error as Error).name !== 'AbortError') {
        toast.error((error as Error).message || 'Произошла неизвестная ошибка в потоке.');
        finalMessage.error = (error as Error).message;
      } else {
        console.log(`Поток для сообщения ${assistantMessageId} был прерван пользователем.`);
      }
    } finally {
      // Финализация: обновляем React Query одним вызовом
      stopStreamInStore(assistantMessageId);
      removeAbortController(assistantMessageId);

      queryClient.setQueryData<Message[]>(['messages', sessionId], (oldData = []) =>
        oldData.map(msg => msg.id === assistantMessageId ? finalMessage : msg)
      );

      // Проверяем, нужно ли показать уведомление
      const currentSessionId = useSessionStore.getState().currentSessionId;
      if (sessionId !== currentSessionId) {
        addNotification(sessionId);
      }

      // Инвалидируем связанные квери для обновления UI (список чатов)
      await queryClient.invalidateQueries({ queryKey: ['chatSessions'] });
    }
  }, [queryClient, updateStreamState, addNotification, startStreamInStore, stopStreamInStore, removeAbortController]);

  /**
   * Останавливает активный стрим по его ID.
   */
  const stopStream = useCallback((assistantMessageId: string) => {
    const controller = getAbortController(assistantMessageId);
    if (controller) {
      controller.abort();
      toast.success('Генерация ответа остановлена.');
      // Немедленно удаляем из стора, чтобы UI отреагировал
      stopStreamInStore(assistantMessageId);
      removeAbortController(assistantMessageId);
    }
  }, [getAbortController, stopStreamInStore, removeAbortController]);

  return { startStream, stopStream };
}
