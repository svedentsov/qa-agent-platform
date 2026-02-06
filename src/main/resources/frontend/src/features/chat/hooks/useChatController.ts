import { useCallback, useState, useRef, useLayoutEffect, useMemo } from 'react';
import { useChatMessages } from '../../../hooks/useChatMessages';
import { useChatSessions } from '../../../hooks/useChatSessions';
import { useChatInteraction } from '../../../hooks/useChatInteraction';
import { useFileSelectionStore } from '../../../state/useFileSelectionStore';
import { useFeedback } from '../../../hooks/useFeedback';
import { useScrollManager } from '../../../hooks/useScrollManager';
import { useScrollPositionStore } from '../../../state/useScrollPositionStore';
import { useVisibleMessages } from '../../../hooks/useVisibleMessages';
import { useChatDragAndDrop } from './useChatDragAndDrop';

interface ChatControllerProps {
    sessionId: string;
}

export const useChatController = ({ sessionId }: ChatControllerProps) => {
    const { sessions, isLoading: sessionsLoading, setActiveBranch } = useChatSessions();
    const { messages, isLoading: messagesLoading, error: historyError, updateMessage, deleteMessage } = useChatMessages(sessionId);
    const { mutate: sendFeedback, isPending: feedbackSending } = useFeedback();
    const interaction = useChatInteraction(sessionId, messages);
    const [editingMessageId, setEditingMessageId] = useState<string | null>(null);

    const { getSelectedIds, clearSelection } = useFileSelectionStore();
    const selectedFileIds = getSelectedIds(sessionId);

    const { isDragging, ...dndHandlers } = useChatDragAndDrop(interaction.handleUploadAndAttach);

    const currentSession = useMemo(() => sessions.find(s => s.sessionId === sessionId), [sessions, sessionId]);
    const { visibleMessages, messageBranchInfo } = useVisibleMessages(messages, currentSession?.activeBranches || {});

    const scrollManager = useScrollManager([visibleMessages, interaction.isStreaming]);
    const { setScrollPosition, getScrollPosition } = useScrollPositionStore();
    const prevSessionIdRef = useRef<string | null>(null);

    useLayoutEffect(() => {
        const container = scrollManager.containerRef.current;
        if (!container || messagesLoading) return;

        const saved = getScrollPosition(sessionId);
        if (saved !== undefined) {
            container.scrollTop = saved;
        } else {
            scrollManager.scrollToBottom('auto');
        }

        const prevId = prevSessionIdRef.current;
        prevSessionIdRef.current = sessionId;

        return () => {
            if (prevId && container) setScrollPosition(prevId, container.scrollTop);
        };
    }, [sessionId, messagesLoading, scrollManager.containerRef]);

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
            error: historyError,
            editingMessageId,
            selectedFileIds,
            isFeedbackSending: feedbackSending,
            isDragging
        },
        actions: {
            setEditingMessageId,
            sendMessage: interaction.handleSendMessage,
            stopGenerating: interaction.handleStopGenerating,
            uploadFile: interaction.handleUploadAndAttach,
            regenerate: interaction.handleRegenerate,
            stopStream: interaction.stopStream,
            updateMessage: handleUpdate,
            deleteMessage,
            selectBranch: handleSelectBranch,
            sendFeedback,
            clearFileSelection: () => clearSelection(sessionId),
            scrollToBottom: scrollManager.scrollToBottom,
            ...dndHandlers
        },
        refs: {
            containerRef: scrollManager.containerRef,
            messagesEndRef: scrollManager.messagesEndRef
        },
        ui: {
            showScrollButton: scrollManager.showScrollButton,
            showTopBorder: scrollManager.showTopBorder
        }
    };
};
