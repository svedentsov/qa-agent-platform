import { useCallback, useEffect, useMemo } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import toast from 'react-hot-toast';
import { v4 as uuidv4 } from 'uuid';
import { Message, ChatSession, PromptUsage, ChatAgentMention, ChatInteractionMode, AgentRuntimeControlCommandType } from '../types';
import { useStreamManager } from './useStreamManager';
import { useStreamingStore } from '../state/streamingStore';
import { useFileSelectionStore } from '../state/useFileSelectionStore';
import { useFileUpload } from '../features/knowledge/hooks/useFileUpload';
import { cleanLlmResponse } from '../utils/formatters';
import { sortChatSessionsByActivity } from '../features/chat/utils/chatSessionSorting';

const SOURCE_UUID = '[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}';
const KNOWLEDGE_PAGE_URL = new RegExp(`(?:https?://[^\\s"'<>/]+)?/knowledge/(?!files/)(${SOURCE_UUID})(?=$|[^0-9a-fA-F-])`, 'gi');
const SOURCE_FILE_URL = new RegExp(`(?:https?://[^\\s"'<>/]+)?/(?:knowledge/files|api/v1/files)/(${SOURCE_UUID})(?=$|[^0-9a-fA-F-])`, 'gi');
const INTERNAL_EXECUTION_MODELS = new Set([
    'fast-extractive',
    'fast-indexed-extractive',
    'fast-fact-index',
    'exact-cache',
    'semantic-cache',
]);

const regenerationModelName = (userModelName?: string, generatedModelName?: string): string | undefined => {
    if (userModelName) return userModelName;
    const normalizedGeneratedModel = generatedModelName?.trim();
    return normalizedGeneratedModel && !INTERNAL_EXECUTION_MODELS.has(normalizedGeneratedModel)
        ? normalizedGeneratedModel
        : undefined;
};

interface ExplicitSourceSelection {
    ids: string[];
    hasSourceLikeUrl: boolean;
}

const trustedSourceOrigin = (rawUrl: string): boolean => {
    if (rawUrl.startsWith('/')) return true;
    try {
        const candidate = new URL(rawUrl, window.location.origin);
        const currentOrigin = window.location.origin;
        const host = candidate.hostname.toLowerCase();
        return candidate.origin === currentOrigin
            || host === 'localhost'
            || host === '127.0.0.1'
            || host === '[::1]';
    } catch {
        return false;
    }
};

const explicitSourceSelection = (text: string, pattern: RegExp): ExplicitSourceSelection => {
    pattern.lastIndex = 0;
    const matches = Array.from(text.matchAll(pattern));
    const ids = matches
        .filter(match => trustedSourceOrigin(match[0]))
        .map(match => match[1].toLowerCase())
        .filter((value, index, values) => values.indexOf(value) === index);
    return { ids, hasSourceLikeUrl: matches.length > 0 };
};

const useFileAttachment = (sessionId: string) => {
    const { uploads, uploadFilesAsync, dismissUpload, isUploading } = useFileUpload();
    const { toggleSelection, getSelectedIds } = useFileSelectionStore();

    const handleUploadAndAttach = useCallback((file: File) => {
        const promise = uploadFilesAsync([file]).then(({ successful, failed = [] }) => {
            if (successful.length > 0) {
                const uploadedFileId = successful[0].id;
                if (!getSelectedIds(sessionId).has(uploadedFileId)) {
                    toggleSelection(sessionId, uploadedFileId);
                }
            }
            if (failed.length > 0) {
                throw new Error(`Не удалось загрузить файл ${failed[0].name}`);
            }
        });

        void toast.promise(promise, {
            loading: 'Загрузка файла...',
            success: 'Файл успешно загружен и прикреплен.',
            error: (error) => error instanceof Error ? error.message : 'Ошибка при загрузке файла.',
        });
    }, [getSelectedIds, uploadFilesAsync, sessionId, toggleSelection]);

    const uploadFailures = useMemo(() => uploads
        .filter(upload => upload.status === 'error')
        .map(upload => ({
            id: upload.id,
            fileName: upload.file.name,
            error: upload.error || 'Не удалось загрузить файл',
        })), [uploads]);

    const handleRetryUpload = useCallback((uploadId: string) => {
        const upload = uploads.find(candidate => candidate.id === uploadId);
        if (!upload) return;
        dismissUpload(uploadId);
        handleUploadAndAttach(upload.file);
    }, [dismissUpload, handleUploadAndAttach, uploads]);

    return {
        handleUploadAndAttach,
        uploadFailures,
        handleRetryUpload,
        handleDismissUpload: dismissUpload,
        isUploading,
    };
};

const useMessageSender = (sessionId: string) => {
    const queryClient = useQueryClient();
    const {
        startStream,
        resumePersistedStream,
        stopStream,
        requestStreamStatus,
        requestStreamSteer,
        requestStreamControl,
    } = useStreamManager();

    const sendMessage = useCallback((inputText: string, fileIds?: string[], knowledgePageIds?: string[], promptUsages?: PromptUsage[], modelName?: string, interactionMode: ChatInteractionMode = 'AGENT', agentMentions?: ChatAgentMention[]) => {
        const historyBeforeSend = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
        const userMessage: Message = {
            id: uuidv4(),
            type: 'user',
            text: inputText,
            createdAt: new Date().toISOString(),
            fileIds,
            knowledgePageIds,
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

            return sortChatSessionsByActivity(updatedSessions);
        });

        startStream(sessionId, inputText, assistantMessage.id, userMessage.id, [...historyBeforeSend, userMessage], fileIds, knowledgePageIds, undefined, promptUsages, modelName, interactionMode, agentMentions);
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

        // A transport disconnect intentionally leaves a resumable descriptor. Once the user
        // explicitly regenerates the same accepted USER turn, that detached descriptor is
        // superseded and must not be auto-resumed when the fresh descriptor updates the store.
        useStreamingStore.getState().discardDisconnectedDescriptorsForTurn(
            sessionId,
            userMessage.id,
        );

        // Optimistically project only the fork prefix plus the new answer. Persisted branch state
        // still comes from the server; keeping old siblings here would make legacy activeBranches
        // hide the streaming answer and would leak inactive descendants into the visible transcript.
        queryClient.setQueryData<Message[]>(['messages', sessionId], [...historySlice, newAssistantMessage]);
        const modelName = regenerationModelName(
            userMessage.modelName,
            messageToRegenerate.type === 'assistant' ? messageToRegenerate.generationStats?.model : undefined,
        );
        // Regeneration must reproduce the immutable source fingerprint of the original USER turn.
        // Fresh optimistic messages keep explicit ids; messages loaded from the server expose the
        // same trusted ids as display attachments.
        const fileIds = userMessage.fileIds
            ?? userMessage.attachments?.filter(attachment => attachment.type === 'FILE').map(attachment => attachment.id);
        const knowledgePageIds = userMessage.knowledgePageIds
            ?? userMessage.attachments?.filter(attachment => attachment.type === 'KNOWLEDGE').map(attachment => attachment.id);
        startStream(sessionId, userMessage.text, newAssistantMessage.id, newAssistantMessage.id, historySlice, fileIds, knowledgePageIds, parentMessageId, userMessage.promptUsages, modelName, userMessage.interactionMode, userMessage.agentMentions);
    }, [queryClient, sessionId, startStream]);

    const editMessage = useCallback((messageToEdit: Message, newContent: string, currentMessages: Message[]) => {
        if (messageToEdit.type !== 'user') {
            toast.error('Редактировать можно только пользовательский запрос.');
            return;
        }
        const editedIndex = currentMessages.findIndex(message => message.id === messageToEdit.id);
        if (editedIndex < 0 || !newContent.trim() || newContent.trim() === messageToEdit.text.trim()) {
            return;
        }

        const explicitKnowledge = explicitSourceSelection(newContent, KNOWLEDGE_PAGE_URL);
        const explicitFiles = explicitSourceSelection(newContent, SOURCE_FILE_URL);
        const explicitKnowledgeIds = explicitKnowledge.ids;
        const explicitFileIds = explicitFiles.ids;
        const hasExplicitUrl = explicitKnowledge.hasSourceLikeUrl || explicitFiles.hasSourceLikeUrl;
        const inheritedFileIds = messageToEdit.fileIds
            ?? messageToEdit.attachments?.filter(attachment => attachment.type === 'FILE').map(attachment => attachment.id);
        const inheritedKnowledgeIds = messageToEdit.knowledgePageIds
            ?? messageToEdit.attachments?.filter(attachment => attachment.type === 'KNOWLEDGE').map(attachment => attachment.id);
        const fileIds = hasExplicitUrl ? (explicitFileIds.length > 0 ? explicitFileIds : undefined) : inheritedFileIds;
        const knowledgePageIds = hasExplicitUrl
            ? (explicitKnowledgeIds.length > 0 ? explicitKnowledgeIds : undefined)
            : inheritedKnowledgeIds;
        const historyPrefix = currentMessages.slice(0, editedIndex);
        const userMessage: Message = {
            id: uuidv4(),
            type: 'user',
            text: newContent.trim(),
            createdAt: new Date().toISOString(),
            fileIds,
            knowledgePageIds,
            promptUsages: messageToEdit.promptUsages,
            agentMentions: messageToEdit.agentMentions,
            modelName: messageToEdit.modelName,
            interactionMode: messageToEdit.interactionMode,
        };
        const assistantMessage: Message = {
            id: uuidv4(),
            type: 'assistant',
            text: '',
            parentId: userMessage.id,
            isStreaming: true,
            createdAt: new Date().toISOString(),
            interactionMode: messageToEdit.interactionMode,
        };
        const editedHistory = [...historyPrefix, userMessage];
        queryClient.setQueryData<Message[]>(['messages', sessionId], [...editedHistory, assistantMessage]);
        startStream(
            sessionId,
            userMessage.text,
            assistantMessage.id,
            userMessage.id,
            editedHistory,
            fileIds,
            knowledgePageIds,
            messageToEdit.id,
            userMessage.promptUsages,
            userMessage.modelName,
            userMessage.interactionMode,
            userMessage.agentMentions,
        );
    }, [queryClient, sessionId, startStream]);

    return {
        sendMessage,
        regenerateMessage,
        editMessage,
        resumePersistedStream,
        stopStream,
        requestStreamStatus,
        requestStreamSteer,
        requestStreamControl,
    };
};

export function useChatInteraction(sessionId: string, messages: Message[]) {
    const queryClient = useQueryClient();
    const {
        sendMessage,
        regenerateMessage,
        editMessage,
        resumePersistedStream,
        stopStream,
        requestStreamStatus,
        requestStreamSteer,
        requestStreamControl,
    } = useMessageSender(sessionId);
    const {
        handleUploadAndAttach,
        uploadFailures,
        handleRetryUpload,
        handleDismissUpload,
        isUploading,
    } = useFileAttachment(sessionId);
    const activeStreams = useStreamingStore((state) => state.activeStreams);
    const streamDescriptors = useStreamingStore((state) => state.streamDescriptors);

    useEffect(() => {
        for (const descriptor of streamDescriptors.values()) {
            if (
                descriptor.sessionId !== sessionId
                || descriptor.terminal
                || descriptor.recoveryReason
                || useStreamingStore.getState().abortControllers.has(descriptor.assistantMessageId)
            ) {
                continue;
            }
            queryClient.setQueryData<Message[]>(['messages', sessionId], (current = []) => {
                if (current.some(message => message.id === descriptor.assistantMessageId)) return current;
                const draft = descriptor.assistantDraft ?? {
                    id: descriptor.assistantMessageId,
                    type: 'assistant' as const,
                    text: '',
                    createdAt: descriptor.updatedAt,
                    isStreaming: true,
                    parentId: descriptor.command.parentMessageId,
                    interactionMode: descriptor.command.interactionMode,
                };
                return [...current, { ...draft, isStreaming: true }];
            });
            void resumePersistedStream(descriptor.assistantMessageId);
        }
    }, [queryClient, resumePersistedStream, sessionId, streamDescriptors]);

    const isStreaming = useMemo(() => Array.from(activeStreams.values())
        .some(stream => stream.sessionId === sessionId), [activeStreams, sessionId]);

    const getActiveStreamingMessageId = useCallback(() => {
        const streamingMessage = messages.find(message => {
            const stream = activeStreams.get(message.id);
            return message.isStreaming && stream?.sessionId === sessionId;
        });
        if (streamingMessage) {
            return streamingMessage.id;
        }
        return Array.from(activeStreams.entries())
            .filter(([, stream]) => stream.sessionId === sessionId)
            .map(([assistantMessageId]) => assistantMessageId)
            .at(-1) ?? null;
    }, [messages, activeStreams, sessionId]);

    const handleRegenerate = useCallback((message: Message) => {
        const currentMessages = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
        regenerateMessage(message, currentMessages);
    }, [queryClient, sessionId, regenerateMessage]);

    const handleEditMessage = useCallback((message: Message, newContent: string) => {
        const currentMessages = queryClient.getQueryData<Message[]>(['messages', sessionId]) || [];
        editMessage(message, newContent, currentMessages);
    }, [editMessage, queryClient, sessionId]);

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
        handleEditMessage,
        handleStopGenerating,
        handleRequestRuntimeStatus,
        handleSteerRuntime,
        handleApproveRuntime: () => handleRuntimeControl('APPROVE'),
        handleRejectRuntime: () => handleRuntimeControl('REJECT'),
        handleCancelRuntime: () => handleRuntimeControl('CANCEL'),
        handleResumeRuntime: () => handleRuntimeControl('RESUME'),
        handleUploadAndAttach,
        uploadFailures,
        handleRetryUpload,
        handleDismissUpload,
        stopStream,
        isStreaming,
        isUploading,
    };
}
