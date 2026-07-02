import { useCallback, useMemo } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { v4 as uuidv4 } from 'uuid';
import { Message, ChatSession, PromptUsage, ChatAgentMention, ChatInteractionMode, AgentRuntimeControlCommandType } from '../types';
import { useStreamManager } from './useStreamManager';
import { useStreamingStore } from '../state/streamingStore';
import { useFileSelectionStore } from '../state/useFileSelectionStore';
import { useFileUpload } from '../features/knowledge/hooks/useFileUpload';
import { cleanLlmResponse } from '../utils/formatters';

const hasIds = (ids?: string[]) => Array.isArray(ids) && ids.length > 0;
const SOURCE_NAME_PATTERN = /[\p{L}\p{N}._-]+\.(?:txt|md|pdf|csv|json|docx?|xlsx?|ya?ml)/giu;

const attachmentIds = (message: Message, type: 'FILE' | 'KNOWLEDGE') =>
    message.attachments
        ?.filter(attachment => attachment.type === type)
        .map(attachment => attachment.id)
        .filter(Boolean) ?? [];

const sourceNames = (value?: string) => {
    if (!value) {
        return [];
    }
    SOURCE_NAME_PATTERN.lastIndex = 0;
    return Array.from(value.matchAll(SOURCE_NAME_PATTERN))
        .map(match => match[0]?.trim().toLowerCase())
        .filter(Boolean);
};

const attachmentNames = (message: Message) =>
    message.attachments
        ?.map(attachment => attachment.name?.trim().toLowerCase())
        .filter(Boolean) ?? [];

const latestAgentSourceContext = (messages: Message[], query?: string) => {
    const mentionedNames = sourceNames(query);
    for (let index = messages.length - 1; index >= 0; index -= 1) {
        const message = messages[index];
        if (message.type !== 'user') {
            continue;
        }

        const fileIds = hasIds(message.fileIds) ? message.fileIds : attachmentIds(message, 'FILE');
        const knowledgePageIds = hasIds(message.knowledgePageIds) ? message.knowledgePageIds : attachmentIds(message, 'KNOWLEDGE');

        if (hasIds(fileIds) || hasIds(knowledgePageIds)) {
            if (mentionedNames.length > 0) {
                const names = attachmentNames(message);
                const matchesNamedSource = names.some(name => mentionedNames.includes(name));
                if (!matchesNamedSource) {
                    continue;
                }
            }
            return {
                fileIds: hasIds(fileIds) ? fileIds : undefined,
                knowledgePageIds: hasIds(knowledgePageIds) ? knowledgePageIds : undefined,
            };
        }
    }

    return {};
};

const useFileAttachment = (sessionId: string) => {
    const { uploadFilesAsync, isUploading } = useFileUpload();
    const { toggleSelection, getSelectedIds } = useFileSelectionStore();

    const handleUploadAndAttach = useCallback((file: File) => {
        const promise = uploadFilesAsync([file]).then(({ successful }) => {
            if (successful.length > 0) {
                const uploadedFileId = successful[0].id;
                if (!getSelectedIds(sessionId).has(uploadedFileId)) {
                    toggleSelection(sessionId, uploadedFileId);
                }
            }
        });

        toast.promise(promise, {
            loading: 'Загрузка файла...',
            success: 'Файл успешно загружен и прикреплен.',
            error: 'Ошибка при загрузке файла.',
        });
    }, [getSelectedIds, uploadFilesAsync, sessionId, toggleSelection]);

    return { handleUploadAndAttach, isUploading };
};

const useMessageSender = (sessionId: string) => {
    const queryClient = useQueryClient();
    const { startStream, stopStream, requestStreamStatus, requestStreamSteer, requestStreamControl } = useStreamManager();
    const activateBranchInCache = useCallback((parentMessageId: string, childMessageId: string) => {
        queryClient.setQueriesData<ChatSession[]>({ queryKey: ['chatSessions'] }, (oldSessions) =>
            oldSessions?.map(session => {
                if (session.sessionId !== sessionId) {
                    return session;
                }

                return {
                    ...session,
                    activeBranches: {
                        ...(session.activeBranches || {}),
                        [parentMessageId]: childMessageId,
                    },
                };
            }) ?? []
        );
    }, [queryClient, sessionId]);

    const sendMessage = useCallback((inputText: string, fileIds?: string[], knowledgePageIds?: string[], promptUsages?: PromptUsage[], modelName?: string, interactionMode: ChatInteractionMode = 'AGENT', agentMentions?: ChatAgentMention[]) => {
        const historyBeforeSend = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
        const shouldInheritAgentSourceContext = interactionMode === 'AGENT'
            && fileIds === undefined
            && knowledgePageIds === undefined;
        const inheritedSourceContext = shouldInheritAgentSourceContext
            ? latestAgentSourceContext(historyBeforeSend, inputText)
            : {};
        const resolvedFileIds = hasIds(fileIds) ? fileIds : inheritedSourceContext.fileIds ?? fileIds;
        const resolvedKnowledgePageIds = hasIds(knowledgePageIds) ? knowledgePageIds : inheritedSourceContext.knowledgePageIds ?? knowledgePageIds;
        const userMessage: Message = {
            id: uuidv4(),
            type: 'user',
            text: inputText,
            createdAt: new Date().toISOString(),
            fileIds: resolvedFileIds,
            knowledgePageIds: resolvedKnowledgePageIds,
            promptUsages,
            agentMentions,
            modelName,
            interactionMode
        };

        const assistantMessage: Message = {
            id: uuidv4(),
            type: 'assistant',
            text: '',
            parentId: userMessage.id,
            isStreaming: true,
            createdAt: new Date().toISOString(),
            interactionMode
        };

        queryClient.setQueryData<Message[]>(['messages', sessionId], (old = []) => [...old, userMessage, assistantMessage]);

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

        startStream(sessionId, inputText, assistantMessage.id, [...historyBeforeSend, userMessage], resolvedFileIds, resolvedKnowledgePageIds, undefined, promptUsages, modelName, interactionMode, agentMentions);
    }, [queryClient, sessionId, startStream]);

    const regenerateMessage = useCallback((messageToRegenerate: Message, currentMessages: Message[]) => {
        let userMessage: Message | undefined;
        let historySlice: Message[];
        let parentMessageId: string | undefined;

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
        if (parentMessageId) {
            activateBranchInCache(parentMessageId, newAssistantMessage.id);
        }

        const modelName = userMessage.modelName ?? (messageToRegenerate.type === 'assistant' ? messageToRegenerate.generationStats?.model : undefined);
        startStream(sessionId, userMessage.text, newAssistantMessage.id, historySlice, userMessage.fileIds, userMessage.knowledgePageIds, parentMessageId, userMessage.promptUsages, modelName, userMessage.interactionMode, userMessage.agentMentions);
    }, [activateBranchInCache, queryClient, sessionId, startStream]);

    return { sendMessage, regenerateMessage, stopStream, requestStreamStatus, requestStreamSteer, requestStreamControl };
};

export function useChatInteraction(sessionId: string, messages: Message[]) {
    const queryClient = useQueryClient();
    const { sendMessage, regenerateMessage, stopStream, requestStreamStatus, requestStreamSteer, requestStreamControl } = useMessageSender(sessionId);
    const { handleUploadAndAttach, isUploading } = useFileAttachment(sessionId);
    const activeStreams = useStreamingStore((state) => state.activeStreams);

    const isStreaming = useMemo(() => {
        return messages.some(m => m.isStreaming && activeStreams.has(m.id));
    }, [messages, activeStreams]);

    const getActiveStreamingMessageId = useCallback(() => {
        const streamingMessage = messages.find(m => m.isStreaming && activeStreams.has(m.id));
        if (streamingMessage) {
            return streamingMessage.id;
        }
        return Array.from(activeStreams.keys()).at(-1) ?? null;
    }, [messages, activeStreams]);

    const handleRegenerate = useCallback((message: Message) => {
        const currentMessages = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
        regenerateMessage(message, currentMessages);
    }, [queryClient, sessionId, regenerateMessage]);

    const handleStopGenerating = useCallback(() => {
        const streamingMessageId = getActiveStreamingMessageId();
        if (streamingMessageId) {
            stopStream(streamingMessageId);
        }
    }, [getActiveStreamingMessageId, stopStream]);

    const handleRequestRuntimeStatus = useCallback(() => {
        const streamingMessageId = getActiveStreamingMessageId();
        if (streamingMessageId) {
            requestStreamStatus(streamingMessageId);
        }
    }, [getActiveStreamingMessageId, requestStreamStatus]);

    const handleSteerRuntime = useCallback((message: string) => {
        const streamingMessageId = getActiveStreamingMessageId();
        if (!streamingMessageId) {
            return Promise.resolve(false);
        }
        return requestStreamSteer(streamingMessageId, message);
    }, [getActiveStreamingMessageId, requestStreamSteer]);

    const handleRuntimeControl = useCallback((type: Extract<AgentRuntimeControlCommandType, 'APPROVE' | 'REJECT' | 'CANCEL' | 'RESUME'>) => {
        const streamingMessageId = getActiveStreamingMessageId();
        if (!streamingMessageId) {
            return Promise.resolve(false);
        }
        return requestStreamControl(streamingMessageId, type);
    }, [getActiveStreamingMessageId, requestStreamControl]);

    return {
        handleSendMessage: sendMessage,
        handleRegenerate,
        handleStopGenerating,
        handleRequestRuntimeStatus,
        handleSteerRuntime,
        handleApproveRuntime: () => handleRuntimeControl('APPROVE'),
        handleRejectRuntime: () => handleRuntimeControl('REJECT'),
        handleCancelRuntime: () => handleRuntimeControl('CANCEL'),
        handleResumeRuntime: () => handleRuntimeControl('RESUME'),
        handleUploadAndAttach,
        stopStream,
        isStreaming,
        isUploading,
    };
}
