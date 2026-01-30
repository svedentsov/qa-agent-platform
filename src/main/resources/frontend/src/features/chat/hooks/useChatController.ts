import { useCallback, useState, useRef, useLayoutEffect } from 'react';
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
    const { sessions, isLoading: isSessionsLoading, setActiveBranch } = useChatSessions();
    const { messages, isLoading: isLoadingHistory, error: historyError, updateMessage, deleteMessage } = useChatMessages(sessionId);
    const { mutate: sendFeedback, isPending: isFeedbackSending } = useFeedback();

    const interaction = useChatInteraction(sessionId, messages);
    const [editingMessageId, setEditingMessageId] = useState<string | null>(null);

    const { getSelectedIds, clearSelection } = useFileSelectionStore();
    const selectedFileIds = getSelectedIds(sessionId);

    const { isDragging, ...dndHandlers } = useChatDragAndDrop(interaction.handleUploadAndAttach);

    const currentSessionData = sessions.find(s => s.sessionId === sessionId);
    const activeBranches = currentSessionData?.activeBranches || {};
    const { visibleMessages, messageBranchInfo } = useVisibleMessages(messages, activeBranches);

    const scrollManager = useScrollManager([visibleMessages, interaction.isStreaming]);
    const { setScrollPosition, getScrollPosition } = useScrollPositionStore();
    const prevSessionIdRef = useRef<string | null>(null);

    const { containerRef, scrollToBottom } = scrollManager;

    useLayoutEffect(() => {
        const container = containerRef.current;
        if (!container || isLoadingHistory) return;

        const savedPosition = getScrollPosition(sessionId);
        if (savedPosition !== undefined) {
            container.scrollTop = savedPosition;
        } else {
            scrollToBottom('auto');
        }

        const prevSessionId = prevSessionIdRef.current;
        prevSessionIdRef.current = sessionId;

        return () => {
            if (prevSessionId && container) {
                setScrollPosition(prevSessionId, container.scrollTop);
            }
        };
    }, [sessionId, isLoadingHistory, containerRef, scrollToBottom, getScrollPosition, setScrollPosition]);

    const handleUpdateMessage = useCallback((messageId: string, newContent: string) => {
        updateMessage({ messageId, newContent });
        setEditingMessageId(null);
    }, [updateMessage]);

    const handleDeleteMessage = useCallback((messageId: string) => {
        deleteMessage(messageId);
    }, [deleteMessage]);

    const handleSelectBranch = useCallback((parentId: string, childId: string) => {
        setActiveBranch({ sessionId, parentId, childId });
    }, [sessionId, setActiveBranch]);

    const handleClearSelection = useCallback(() => {
        clearSelection(sessionId);
    }, [clearSelection, sessionId]);

    return {
        state: {
            sessionId,
            messages: visibleMessages,
            messageBranchInfo,
            isLoading: isLoadingHistory || isSessionsLoading,
            isStreaming: interaction.isStreaming,
            isUploading: interaction.isUploading,
            error: historyError,
            editingMessageId,
            selectedFileIds,
            isFeedbackSending,
            isDragging
        },
        actions: {
            setEditingMessageId,
            sendMessage: interaction.handleSendMessage,
            stopGenerating: interaction.handleStopGenerating,
            uploadFile: interaction.handleUploadAndAttach,
            regenerate: interaction.handleRegenerate,
            stopStream: interaction.stopStream,
            updateMessage: handleUpdateMessage,
            deleteMessage: handleDeleteMessage,
            selectBranch: handleSelectBranch,
            sendFeedback,
            clearFileSelection: handleClearSelection,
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
