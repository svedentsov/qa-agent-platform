import { useCallback, useMemo } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { v4 as uuidv4 } from 'uuid';
import { Message, ChatSession } from '../types';
import { useStreamManager } from './useStreamManager';
import { useStreamingStore } from '../state/streamingStore';
import { useFileSelectionStore } from '../state/useFileSelectionStore';
import { useFileUpload } from '../features/file-manager/useFileUpload';

/**
 * Хук для управления логикой прикрепления файлов к чату.
 * Инкапсулирует взаимодействие с API загрузки и обновлением стора выбора.
 */
const useFileAttachment = (sessionId: string) => {
    const { uploadFilesAsync, isUploading } = useFileUpload();
    const { toggleSelection } = useFileSelectionStore();

    const handleUploadAndAttach = useCallback((file: File) => {
        const promise = uploadFilesAsync([file]).then(({ successful }) => {
            if (successful.length > 0) {
                toggleSelection(sessionId, successful[0].id);
            }
        });

        toast.promise(promise, {
            loading: 'Загрузка файла...',
            success: 'Файл успешно загружен и прикреплен.',
            error: 'Ошибка при загрузке файла.',
        });
    }, [uploadFilesAsync, sessionId, toggleSelection]);

    return { handleUploadAndAttach, isUploading };
};

/**
 * Хук для отправки и регенерации сообщений.
 * Изолирует логику манипуляции с кэшем React Query и запуском стрима.
 */
const useMessageSender = (sessionId: string) => {
    const queryClient = useQueryClient();
    const { startStream, stopStream } = useStreamManager();

    const sendMessage = useCallback((inputText: string, fileIds?: string[]) => {
        const userMessage: Message = {
            id: uuidv4(),
            type: 'user',
            text: inputText,
            createdAt: new Date().toISOString(),
            fileIds
        };

        const assistantMessage: Message = {
            id: uuidv4(),
            type: 'assistant',
            text: '',
            parentId: userMessage.id,
            isStreaming: true,
            createdAt: new Date().toISOString()
        };

        // 1. Оптимистичное обновление списка СООБЩЕНИЙ
        queryClient.setQueryData<Message[]>(['messages', sessionId], (old = []) => [...old, userMessage, assistantMessage]);

        // 2. Оптимистичное обновление САЙДБАРА
        queryClient.setQueriesData<ChatSession[]>({ queryKey: ['chatSessions'] }, (oldSessions) => {
            if (!oldSessions) return [];

            const updatedSessions = oldSessions.map(session => {
                if (session.sessionId === sessionId) {
                    return {
                        ...session,
                        lastMessageContent: inputText,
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

        // Запуск стрима. Передаем fileIds!
        startStream(sessionId, inputText, assistantMessage.id, [...(queryClient.getQueryData<Message[]>(['messages', sessionId]) || []).slice(0, -1), userMessage], fileIds);
    }, [queryClient, sessionId, startStream]);

    const regenerateMessage = useCallback((messageToRegenerate: Message, currentMessages: Message[]) => {
        let userMessage: Message | undefined;
        let historySlice: Message[];
        let parentMessageId: string | undefined;

        // Определение контекста для регенерации
        if (messageToRegenerate.type === 'assistant') {
            if (!messageToRegenerate.parentId) {
                const index = currentMessages.findIndex(m => m.id === messageToRegenerate.id);
                if (index > 0) {
                     userMessage = currentMessages[index - 1];
                     parentMessageId = userMessage.id;
                     historySlice = currentMessages.slice(0, index);
                } else {
                    return;
                }
            } else {
                const parentIndex = currentMessages.findIndex(m => m.id === messageToRegenerate.parentId);
                if (parentIndex === -1) return;

                userMessage = currentMessages[parentIndex];
                parentMessageId = userMessage.id;
                historySlice = currentMessages.slice(0, parentIndex + 1);
            }
        } else {
            userMessage = messageToRegenerate;
            parentMessageId = userMessage.id;
            const messageIndex = currentMessages.findIndex(m => m.id === userMessage.id);
            if (messageIndex === -1) return;
            historySlice = currentMessages.slice(0, messageIndex + 1);
        }

        if (!userMessage) {
            toast.error("Не удалось найти исходный запрос для повторной генерации.");
            return;
        }

        const newAssistantMessage: Message = {
            id: uuidv4(),
            type: 'assistant',
            text: '',
            parentId: parentMessageId,
            isStreaming: true,
            createdAt: new Date().toISOString(),
        };

        queryClient.setQueryData<Message[]>(['messages', sessionId], (old = []) => [...old, newAssistantMessage]);

        // ИЗМЕНЕНИЕ: Передаем userMessage.fileIds при регенерации
        startStream(sessionId, userMessage.text, newAssistantMessage.id, historySlice, userMessage.fileIds, parentMessageId);
    }, [queryClient, sessionId, startStream]);

    return { sendMessage, regenerateMessage, stopStream };
};

/**
 * Фасадный хук, объединяющий логику отправки сообщений и работы с файлами.
 */
export function useChatInteraction(sessionId: string, messages: Message[]) {
    const queryClient = useQueryClient();
    const { sendMessage, regenerateMessage, stopStream } = useMessageSender(sessionId);
    const { handleUploadAndAttach, isUploading } = useFileAttachment(sessionId);
    const activeStreams = useStreamingStore((state) => state.activeStreams);

    const isStreaming = useMemo(() => {
        return messages.some(m => m.isStreaming && activeStreams.has(m.id));
    }, [messages, activeStreams]);

    const handleRegenerate = useCallback((message: Message) => {
        const currentMessages = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
        regenerateMessage(message, currentMessages);
    }, [queryClient, sessionId, regenerateMessage]);

    const handleStopGenerating = useCallback(() => {
        const streamingMessage = messages.find(m => m.isStreaming && activeStreams.has(m.id));
        if (streamingMessage) {
            stopStream(streamingMessage.id);
        }
    }, [messages, activeStreams, stopStream]);

    return {
        handleSendMessage: sendMessage,
        handleRegenerate,
        handleStopGenerating,
        handleUploadAndAttach,
        stopStream,
        isStreaming,
        isUploading,
    };
}
