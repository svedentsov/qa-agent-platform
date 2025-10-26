import { useRef, useCallback } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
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
  const abortControllersRef = useRef<Map<string, AbortController>>(new Map());
  const { addNotification } = useNotificationStore();
  const { startStream: startStreamInStore, stopStream: stopStreamInStore, updateStreamState } = useStreamingStore();

  /**
   * Запускает и управляет полным жизненным циклом стриминга ответа.
   */
  const startStream = useCallback(async (
    sessionId: string,
    query: string,
    assistantMessageId: string,
    history: Message[],
    fileIds?: string[]
  ) => {
    // 1. Инициализируем состояние в легковесном сторе
    startStreamInStore(assistantMessageId);
    const abortController = new AbortController();
    abortControllersRef.current.set(assistantMessageId, abortController);

    // 2. Локальный аккумулятор для финального сообщения
    const finalMessage: Message = {
      id: assistantMessageId,
      type: 'assistant',
      text: '',
      createdAt: new Date().toISOString(),
      isStreaming: false,
      parentId: history[history.length - 1]?.id,
    };

    try {
      for await (const event of streamChatResponse(query, sessionId, abortController.signal, history, fileIds)) {
        // 3. Обрабатываем события, обновляя легковесный стор
        switch (event.type) {
            case 'task_started':
                finalMessage.taskId = event.taskId;
                updateStreamState(assistantMessageId, { taskId: event.taskId });
                break;
            case 'status_update':
                updateStreamState(assistantMessageId, { statusText: event.text });
                break;
            case 'thinking_thought':
                const newStep: ThinkingStep = { name: event.stepName, status: event.status };
                updateStreamState(assistantMessageId, {
                    statusText: event.status === 'RUNNING' ? `Выполняю: ${event.stepName}...` : null,
                    thinkingSteps: new Map([[event.stepName, newStep]])
                });
                break;
            case 'content':
                 // Сбрасываем "мысли", как только пошел основной контент
                updateStreamState(assistantMessageId, { statusText: null, thinkingSteps: new Map() });
                finalMessage.text += event.text;
                queryClient.setQueryData<Message[]>(['messages', sessionId], (old = []) =>
                    old.map(m => m.id === assistantMessageId ? { ...m, text: finalMessage.text } : m)
                );
                break;
            case 'sources':
                finalMessage.sources = event.sources;
                finalMessage.queryFormationHistory = event.queryFormationHistory;
                finalMessage.finalPrompt = event.finalPrompt;
                finalMessage.trustScoreReport = event.trustScoreReport;
                break;
            case 'code':
                finalMessage.text = event.generatedCode;
                finalMessage.finalPrompt = event.finalPrompt;
                break;
            case 'error':
                finalMessage.error = event.message;
                break;
            case 'done':
                break;
        }
      }
    } catch (error) {
      if ((error as Error).name !== 'AbortError') {
        toast.error((error as Error).message || 'Произошла неизвестная ошибка в потоке.');
        finalMessage.error = (error as Error).message;
      }
    } finally {
      // 4. Финализация: обновляем React Query одним вызовом
      stopStreamInStore(assistantMessageId);
      abortControllersRef.current.delete(assistantMessageId);

      queryClient.setQueryData<Message[]>(['messages', sessionId], (oldData = []) =>
        oldData.map(msg => msg.id === assistantMessageId ? finalMessage : msg)
      );

      // 5. Проверяем, нужно ли показать уведомление
      const currentSessionId = useSessionStore.getState().currentSessionId;
      if (sessionId !== currentSessionId) {
        addNotification(sessionId);
      }

      // 6. Инвалидируем связанные квери для обновления UI (список чатов)
      await queryClient.invalidateQueries({ queryKey: ['chatSessions'] });
    }
  }, [queryClient, updateStreamState, addNotification, startStreamInStore, stopStreamInStore]);

  /**
   * Останавливает активный стрим по его ID.
   */
  const stopStream = useCallback((assistantMessageId: string) => {
    const controller = abortControllersRef.current.get(assistantMessageId);
    if (controller) {
      controller.abort();
      toast.success('Генерация ответа остановлена.');
    }
  }, []);

  return { startStream, stopStream };
}
