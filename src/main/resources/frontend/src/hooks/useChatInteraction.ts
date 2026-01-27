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

        // 1. Оптимистичное обновление списка СООБЩЕНИЙ в текущем чате
        queryClient.setQueryData<Message[]>(['messages', sessionId], (old = []) => [...old, userMessage, assistantMessage]);

        // 2. Оптимистичное обновление САЙДБАРА (списка сессий)
        queryClient.setQueriesData<ChatSession[]>({ queryKey: ['chatSessions'] }, (oldSessions) => {
            if (!oldSessions) return [];

            const updatedSessions = oldSessions.map(session => {
                if (session.sessionId === sessionId) {
                    return {
                        ...session,
                        lastMessageContent: inputText, // Сразу показываем текст пользователя
                        lastMessageTimestamp: new Date().toISOString() // Обновляем время
                    };
                }
                return session;
            });

            // Сортируем, чтобы активный чат прыгнул вверх
            return updatedSessions.sort((a, b) => {
                const timeA = new Date(a.lastMessageTimestamp || 0).getTime();
                const timeB = new Date(b.lastMessageTimestamp || 0).getTime();
                return timeB - timeA;
            });
        });

        // Запуск стрима. Передаем историю без assistantMessage, так как он еще пуст
        startStream(sessionId, inputText, assistantMessage.id, [...(queryClient.getQueryData<Message[]>(['messages', sessionId]) || []).slice(0, -1), userMessage], fileIds);
    }, [queryClient, sessionId, startStream]);

    const regenerateMessage = useCallback((messageToRegenerate: Message, currentMessages: Message[]) => {
        let userMessage: Message | undefined;
        let historySlice: Message[];
        let parentMessageId: string | undefined;

        // Определение контекста для регенерации
        if (messageToRegenerate.type === 'assistant') {
            if (!messageToRegenerate.parentId) {
                // Если у ассистента нет родителя (очень старые чаты), берем предыдущее сообщение как родителя
                const index = currentMessages.findIndex(m => m.id === messageToRegenerate.id);
                if (index > 0) {
                     userMessage = currentMessages[index - 1];
                     parentMessageId = userMessage.id;
                     historySlice = currentMessages.slice(0, index);
                } else {
                    return; // Невозможно определить контекст
                }
            } else {
                const parentIndex = currentMessages.findIndex(m => m.id === messageToRegenerate.parentId);
                if (parentIndex === -1) return;

                userMessage = currentMessages[parentIndex];
                // Ищем родителя - это и есть ID сообщения пользователя, на которое мы отвечаем.
                // Это КЛЮЧЕВОЙ момент для избежания дубликатов на бэкенде.
                parentMessageId = userMessage.id;

                // История для контекста: все сообщения ДО сообщения пользователя + само сообщение пользователя
                historySlice = currentMessages.slice(0, parentIndex + 1);
            }
        } else {
            // Регенерация ответа на сообщение пользователя (нажата кнопка на сообщении юзера)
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
            parentId: parentMessageId, // Явно связываем на клиенте
            isStreaming: true,
            createdAt: new Date().toISOString(),
        };

        // Оптимистичное обновление: добавляем новое сообщение в конец списка.
        // Реальное положение будет определено сервером и логикой ветвления при следующей загрузке.
        queryClient.setQueryData<Message[]>(['messages', sessionId], (old = []) => [...old, newAssistantMessage]);

        // Запуск стрима с передачей parentMessageId
        startStream(sessionId, userMessage.text, newAssistantMessage.id, historySlice, userMessage.fileIds, parentMessageId);
    }, [queryClient, sessionId, startStream]);

    return { sendMessage, regenerateMessage, stopStream };
};

/**
 * Фасадный хук, объединяющий логику отправки сообщений и работы с файлами.
 * Предоставляет единый интерфейс для компонента ChatApp.
 *
 * @param {string} sessionId - ID текущей сессии.
 * @param {Message[]} messages - Список сообщений для вычисления состояния стриминга.
 */
export function useChatInteraction(sessionId: string, messages: Message[]) {
    const queryClient = useQueryClient();
    const { sendMessage, regenerateMessage, stopStream } = useMessageSender(sessionId);
    const { handleUploadAndAttach, isUploading } = useFileAttachment(sessionId);
    const activeStreams = useStreamingStore((state) => state.activeStreams);

    // Локальное вычисляемое свойство: стримится ли что-то в ДАННОЙ сессии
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
