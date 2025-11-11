import { useCallback, useMemo } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { v4 as uuidv4 } from 'uuid';
import { useStreamManager } from './useStreamManager';
import { Message } from '../types';
import { useStreamingStore } from '../state/streamingStore';
import { useFileSelectionStore } from '../state/useFileSelectionStore';
import { useFileUpload } from '../features/file-manager/useFileUpload';

/**
 * Хук, инкапсулирующий всю бизнес-логику действий пользователя в чате.
 * Управляет отправкой, регенерацией, остановкой сообщений и загрузкой файлов.
 *
 * @param {string} sessionId - ID текущей сессии чата.
 * @param {Message[]} messages - Массив сообщений текущей сессии для определения локального статуса стриминга.
 * @returns Объект с обработчиками действий и состоянием (`isStreaming`, `isUploading`).
 */
export function useChatInteraction(sessionId: string, messages: Message[]) {
  const queryClient = useQueryClient();
  const { startStream, stopStream } = useStreamManager();
  const { uploadFilesAsync, isUploading } = useFileUpload();
  const { toggleSelection } = useFileSelectionStore();

  const activeStreams = useStreamingStore((state) => state.activeStreams);

  // Вычисляем состояние стриминга ЛОКАЛЬНО для текущей сессии.
  const isStreamingForThisSession = useMemo(() => {
    // Сообщение считается стримящимся, если оно есть в `messages` И его ID есть в `activeStreams`.
    return messages.some(m => m.isStreaming && activeStreams.has(m.id));
  }, [messages, activeStreams]);


  const handleSendMessage = useCallback((inputText: string, fileIds?: string[]) => {
    const userMessage: Message = { id: uuidv4(), type: 'user', text: inputText, createdAt: new Date().toISOString(), fileIds };
    const assistantMessage: Message = { id: uuidv4(), type: 'assistant', text: '', parentId: userMessage.id, isStreaming: true, createdAt: new Date().toISOString() };

    const currentMessages = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
    queryClient.setQueryData<Message[]>(['messages', sessionId], [...currentMessages, userMessage, assistantMessage]);

    startStream(sessionId, inputText, assistantMessage.id, [...currentMessages, userMessage], fileIds);
  }, [queryClient, sessionId, startStream]);

  const handleRegenerate = useCallback((messageToRegenerate: Message) => {
    const allMessages = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
    let userMessageForReprompt: Message | undefined;
    let historySlice: Message[];

    if (messageToRegenerate.type === 'assistant') {
        if (!messageToRegenerate.parentId) return;
        const parentIndex = allMessages.findIndex(m => m.id === messageToRegenerate.parentId);
        if (parentIndex === -1) return;
        userMessageForReprompt = allMessages[parentIndex];
        historySlice = allMessages.slice(0, parentIndex + 1);
    } else {
        userMessageForReprompt = messageToRegenerate;
        const messageIndex = allMessages.findIndex(m => m.id === userMessageForReprompt!.id);
        if (messageIndex === -1) return;
        historySlice = allMessages.slice(0, messageIndex + 1);
    }

    if (!userMessageForReprompt) {
        toast.error("Не удалось найти исходный запрос для повторной генерации.");
        return;
    }

    const newAssistantMessage: Message = {
        id: uuidv4(),
        type: 'assistant',
        text: '',
        parentId: userMessageForReprompt.id,
        isStreaming: true,
        createdAt: new Date().toISOString(),
    };

    queryClient.setQueryData<Message[]>(['messages', sessionId], (old = []) => [...old, newAssistantMessage]);
    startStream(sessionId, userMessageForReprompt.text, newAssistantMessage.id, historySlice, userMessageForReprompt.fileIds);
  }, [queryClient, sessionId, startStream]);

  const handleStopGenerating = useCallback(() => {
    const streamingMessage = messages.find(m => m.isStreaming && activeStreams.has(m.id));
    if (streamingMessage) {
      stopStream(streamingMessage.id);
    }
  }, [messages, activeStreams, stopStream]);

  const handleUploadAndAttach = useCallback((file: File) => {
    toast.promise(
      uploadFilesAsync([file]).then(({ successful }) => {
        if (successful.length > 0) {
          toggleSelection(sessionId, successful[0].id);
        }
      }),
      {
        loading: 'Загрузка файла...',
        success: 'Файл успешно загружен и прикреплен.',
        error: 'Ошибка при загрузке файла.',
      }
    );
  }, [uploadFilesAsync, sessionId, toggleSelection]);

  return {
    handleSendMessage,
    handleRegenerate,
    handleStopGenerating,
    handleUploadAndAttach,
    stopStream,
    isStreaming: isStreamingForThisSession, // Возвращаем локальное состояние
    isUploading,
  };
}
