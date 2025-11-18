import { useCallback, useState, useRef, useLayoutEffect, DragEvent } from 'react';
import { useChatMessages } from '../../../hooks/useChatMessages';
import { useChatSessions } from '../../../hooks/useChatSessions';
import { useChatInteraction } from '../../../hooks/useChatInteraction';
import { useFileSelectionStore } from '../../../state/useFileSelectionStore';
import { useFeedback } from '../../../hooks/useFeedback';
import { useScrollManager } from '../../../hooks/useScrollManager';
import { useScrollPositionStore } from '../../../state/useScrollPositionStore';
import { useVisibleMessages } from '../../../hooks/useVisibleMessages';

interface ChatControllerProps {
    sessionId: string;
}

/**
 * Контроллер чата. Инкапсулирует всю бизнес-логику, связывая разрозненные хуки.
 */
export const useChatController = ({ sessionId }: ChatControllerProps) => {
    // 1. Data Fetching & State
    const { sessions, isLoading: isSessionsLoading, setActiveBranch } = useChatSessions();
    const { messages, isLoading: isLoadingHistory, error: historyError, updateMessage, deleteMessage } = useChatMessages(sessionId);
    const { mutate: sendFeedback, isPending: isFeedbackSending } = useFeedback();

    // 2. Interaction Logic
    const interaction = useChatInteraction(sessionId, messages);
    const [editingMessageId, setEditingMessageId] = useState<string | null>(null);
    const [isDragging, setIsDragging] = useState(false); // Локальное состояние для DnD в чате

    // 3. File Selection
    const { getSelectedIds, clearSelection } = useFileSelectionStore();
    const selectedFileIds = getSelectedIds(sessionId);

    // 4. Message Visibility Logic
    const currentSessionData = sessions.find(s => s.sessionId === sessionId);
    const activeBranches = currentSessionData?.activeBranches || {};
    const { visibleMessages, messageBranchInfo } = useVisibleMessages(messages, activeBranches);

    // 5. Scroll Management
    const scrollManager = useScrollManager([visibleMessages, interaction.isStreaming]);
    const { setScrollPosition, getScrollPosition } = useScrollPositionStore();
    const prevSessionIdRef = useRef<string | null>(null);

    const { containerRef, scrollToBottom } = scrollManager;

    // Restore scroll position logic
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

    // 6. Action Handlers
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

    // --- Drag and Drop Handlers ---
    const handleDragEnter = useCallback((e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();
        setIsDragging(true);
    }, []);

    const handleDragOver = useCallback((e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();
        if (!isDragging) setIsDragging(true);
    }, [isDragging]);

    const handleDragLeave = useCallback((e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();

        // Проверяем, действительно ли курсор покинул контейнер, а не просто перешел на дочерний элемент
        if (e.currentTarget.contains(e.relatedTarget as Node)) {
            return;
        }
        setIsDragging(false);
    }, []);

    const handleDrop = useCallback((e: DragEvent<HTMLDivElement>) => {
        e.preventDefault();
        e.stopPropagation();
        setIsDragging(false);

        if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
            // Загружаем файлы по одному (т.к. наш текущий API взаимодействия рассчитан на один файл за раз,
            // либо можно доработать useChatInteraction для массива)
            Array.from(e.dataTransfer.files).forEach(file => {
                interaction.handleUploadAndAttach(file);
            });
        }
    }, [interaction]);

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
            isDragging // Экспортируем состояние перетаскивания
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
            // Экспортируем DnD обработчики
            handleDragEnter,
            handleDragOver,
            handleDragLeave,
            handleDrop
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
