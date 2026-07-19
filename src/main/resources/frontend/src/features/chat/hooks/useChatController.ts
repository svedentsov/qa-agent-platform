import { useCallback, useState, useRef, useLayoutEffect, useMemo, useEffect } from 'react';
import { useChatMessages } from '../../../hooks/useChatMessages';
import { useChatSessions } from '../../../hooks/useChatSessions';
import { useChatInteraction } from '../../../hooks/useChatInteraction';
import { useFileSelectionStore } from '../../../state/useFileSelectionStore';
import { useFeedback } from '../../../hooks/useFeedback';
import { useScrollManager } from '../../../hooks/useScrollManager';
import { useScrollPositionStore } from '../../../state/useScrollPositionStore';
import { useVisibleMessages } from '../../../hooks/useVisibleMessages';
import { useChatDragAndDrop } from './useChatDragAndDrop';
import { useRouter } from '../../../hooks/useRouter';

interface ChatControllerProps {
    sessionId: string;
}

interface HttpStatusLikeError {
    status?: number;
}

const EMPTY_FILE_SELECTION = new Set<string>();

const httpStatus = (error: unknown): number | undefined => {
    return error && typeof error === 'object'
        ? (error as HttpStatusLikeError).status
        : undefined;
};

export const useChatController = ({ sessionId }: ChatControllerProps) => {
    const { navigate } = useRouter();
    const { sessions, isLoading: sessionsLoading, isFetching: sessionsFetching, setActiveBranch } = useChatSessions();
    const { messages, isLoading: messagesLoading, error: historyError, updateMessage, deleteMessage } = useChatMessages(sessionId);
    const { mutate: sendFeedback, isPending: feedbackSending } = useFeedback();
    const interaction = useChatInteraction(sessionId, messages);
    const [editingMessageId, setEditingMessageId] = useState<string | null>(null);

    const selectedFileIds = useFileSelectionStore(
        useCallback(state => state.selections.get(sessionId) ?? EMPTY_FILE_SELECTION, [sessionId])
    );
    const clearSelection = useFileSelectionStore(state => state.clearSelection);
    const toggleSelection = useFileSelectionStore(state => state.toggleSelection);

    const { isDragging, ...dndHandlers } = useChatDragAndDrop(interaction.handleUploadAndAttach);

    const currentSession = useMemo(() => sessions.find(s => s.sessionId === sessionId), [sessions, sessionId]);
    const { visibleMessages, messageBranchInfo } = useVisibleMessages(messages, currentSession?.activeBranches || {});

    const scrollManager = useScrollManager([visibleMessages, interaction.isStreaming]);

    const setScrollPosition = useScrollPositionStore(s => s.setScrollPosition);
    const getScrollPosition = useScrollPositionStore(s => s.getScrollPosition);

    const { containerRef, scrollToBottom } = scrollManager;
    const prevSessionIdRef = useRef<string>(sessionId);

    const isHistoryNotFound = httpStatus(historyError) === 404;
    const isKnownSession = Boolean(currentSession);
    const hasConversationState = messages.length > 0 || interaction.isStreaming;
    const lastConfirmedSessionIdRef = useRef<string | null>(null);
    const isConfirmedSession = isKnownSession || hasConversationState;
    const wasKnownSession = isConfirmedSession || lastConfirmedSessionIdRef.current === sessionId;
    const shouldSuppressHistoryNotFound = isHistoryNotFound
        && (sessionsLoading || sessionsFetching || wasKnownSession);
    const visibleHistoryError = shouldSuppressHistoryNotFound ? null : historyError;

    useLayoutEffect(() => {
        if (isConfirmedSession) {
            lastConfirmedSessionIdRef.current = sessionId;
        }
    }, [isConfirmedSession, sessionId]);

    useEffect(() => {
        if (isHistoryNotFound && !sessionsLoading && !sessionsFetching && !wasKnownSession) {
            navigate('/chat');
        }
    }, [isHistoryNotFound, navigate, sessionsFetching, sessionsLoading, wasKnownSession]);

    useLayoutEffect(() => {
        const container = containerRef.current;
        if (!container || messagesLoading) return;

        if (prevSessionIdRef.current !== sessionId) {
            const lastSessionId = prevSessionIdRef.current;
            setScrollPosition(lastSessionId, container.scrollTop);
            prevSessionIdRef.current = sessionId;
        }

        const saved = getScrollPosition(sessionId);
        if (saved !== undefined) {
            container.scrollTop = saved;
        } else {
            scrollToBottom('auto');
        }

    }, [sessionId, messagesLoading, containerRef, getScrollPosition, setScrollPosition, scrollToBottom]);

    useEffect(() => {
        return () => {
            const container = containerRef.current;
            if (container && sessionId) {
                setScrollPosition(sessionId, container.scrollTop);
            }
        };
    }, [sessionId, containerRef, setScrollPosition]);

    const handleUpdate = useCallback((id: string, content: string) => {
        updateMessage({ messageId: id, newContent: content });
        setEditingMessageId(null);
    }, [updateMessage]);

    const handleSelectBranch = useCallback((parentId: string, childId: string) => {
        setActiveBranch({ sessionId, parentId, childId });
    }, [sessionId, setActiveBranch]);

    return {
        state: {
            messages: visibleMessages,
            messageBranchInfo,
            isLoading: messagesLoading || sessionsLoading,
            isStreaming: interaction.isStreaming,
            isUploading: interaction.isUploading,
            uploadFailures: interaction.uploadFailures,
            error: visibleHistoryError,
            editingMessageId,
            selectedFileIds,
            isFeedbackSending: feedbackSending,
            isDragging
        },
        actions: {
            setEditingMessageId,
            sendMessage: interaction.handleSendMessage,
            stopGenerating: interaction.handleStopGenerating,
            requestRuntimeStatus: interaction.handleRequestRuntimeStatus,
            steerRuntime: interaction.handleSteerRuntime,
            approveRuntime: interaction.handleApproveRuntime,
            rejectRuntime: interaction.handleRejectRuntime,
            cancelRuntime: interaction.handleCancelRuntime,
            resumeRuntime: interaction.handleResumeRuntime,
            uploadFile: interaction.handleUploadAndAttach,
            retryUpload: interaction.handleRetryUpload,
            dismissUpload: interaction.handleDismissUpload,
            regenerate: interaction.handleRegenerate,
            stopStream: interaction.stopStream,
            updateMessage: handleUpdate,
            deleteMessage,
            selectBranch: handleSelectBranch,
            sendFeedback,
            toggleFileSelection: (fileId: string) => toggleSelection(sessionId, fileId),
            clearFileSelection: () => clearSelection(sessionId),
            ...dndHandlers
        },
        refs: {
            containerRef: scrollManager.containerRef,
            messagesEndRef: scrollManager.messagesEndRef
        },
        scroll: {
            isAtTop: scrollManager.isAtTop,
            isAtBottom: scrollManager.isAtBottom,
            isScrollable: scrollManager.isScrollable,
            scrollByPage: scrollManager.scrollByPage,
            scrollToBottom: scrollManager.scrollToBottom,
        }
    };
};
