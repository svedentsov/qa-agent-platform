import { useCallback, useEffect, useRef } from 'react';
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
 * @param {React.RefObject<HTMLInputElement>} searchInputRef - Ref для поля поиска (для focus hotkey).
 * @returns Объект с обработчиками действий и состоянием (`isStreaming`, `isUploading`).
 */
export function useChatInteraction(sessionId: string, searchInputRef: React.RefObject<HTMLInputElement>) {
  const queryClient = useQueryClient();
  const { startStream, stopStream } = useStreamManager();
  const { uploadFilesAsync, isUploading } = useFileUpload();
  const { toggleSelection } = useFileSelectionStore();

  const activeStreams = useStreamingStore((state) => state.activeStreams);
  const isStreaming = activeStreams.size > 0;

  useEffect(() => {
    const handleGlobalKeyDown = (event: KeyboardEvent) => {
      if (event.ctrlKey && event.code === 'KeyF') {
        event.preventDefault();
        searchInputRef.current?.focus();
      }
    };
    document.addEventListener('keydown', handleGlobalKeyDown);
    return () => document.removeEventListener('keydown', handleGlobalKeyDown);
  }, [searchInputRef]);

  const handleSendMessage = useCallback((inputText: string, fileIds?: string[]) => {
    const userMessage: Message = { id: uuidv4(), type: 'user', text: inputText, createdAt: new Date().toISOString(), fileIds };
    const assistantMessage: Message = { id: uuidv4(), type: 'assistant', text: '', parentId: userMessage.id, isStreaming: true, createdAt: new Date().toISOString() };

    const currentMessages = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
    queryClient.setQueryData<Message[]>(['messages', sessionId], [...currentMessages, userMessage, assistantMessage]);

    startStream(sessionId, inputText, assistantMessage.id, [...currentMessages, userMessage], fileIds);
  }, [queryClient, sessionId, startStream]);

  /**
   * Универсальный обработчик для повторной генерации ответа.
   * Корректно работает при вызове как от сообщения ассистента, так и от сообщения пользователя.
   */
  const handleRegenerate = useCallback((messageToRegenerate: Message) => {
    const allMessages = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
    let userMessageForReprompt: Message | undefined;
    let historySlice: Message[];

    if (messageToRegenerate.type === 'assistant') {
        // Сценарий 1: Клик по кнопке "Повторить" у сообщения ассистента
        if (!messageToRegenerate.parentId) return;
        const parentIndex = allMessages.findIndex(m => m.id === messageToRegenerate.parentId);
        if (parentIndex === -1) return;
        userMessageForReprompt = allMessages[parentIndex];
        historySlice = allMessages.slice(0, parentIndex + 1);
    } else {
        // Сценарий 2: Клик по кнопке "Повторить" у сообщения пользователя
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
    activeStreams.forEach((_, messageId) => stopStream(messageId));
  }, [activeStreams, stopStream]);

  const handleUploadAndAttach = useCallback((file: File) => {
    toast.promise(
      uploadFilesAsync([file]).then(({ successful }) => {
        if (successful.length > 0) {
          toggleSelection(sessionId, successful[0].id);
        }
      }),
      {
        loading: 'Загрузка файла...',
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
    isStreaming,
    isUploading,
  };
}
