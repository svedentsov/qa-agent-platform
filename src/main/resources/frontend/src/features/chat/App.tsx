import React, { useState, useCallback } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { useChatMessages } from '../../hooks/useChatMessages';
import { useScrollManager } from '../../hooks/useScrollManager';
import { useVisibleMessages } from '../../hooks/useVisibleMessages';
import { useChatInteraction } from '../../hooks/useChatInteraction';
import { useFileSelectionStore } from '../../state/useFileSelectionStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { ChatMessage } from './components/ChatMessage';
import { ChatInput } from './components/ChatInput';
import { ChatSession } from '../../types';
import styles from './App.module.css';

/**
 * @interface AppProps
 * @description Пропсы для корневого компонента приложения чата.
 */
interface AppProps {
  /** @param {string} sessionId - ID текущей активной сессии чата. */
  sessionId: string;
}

/**
 * Главный компонент-контейнер для интерфейса чата.
 * @param {AppProps} props - Пропсы компонента.
 * @returns {React.ReactElement} Отрендеренный компонент чата.
 */
export const App: React.FC<AppProps> = ({ sessionId }) => {
  const queryClient = useQueryClient();
  const { messages, isLoading: isLoadingHistory, error: historyError, updateMessage, deleteMessage } = useChatMessages(sessionId);
  const {
    handleSendMessage,
    handleRegenerate,
    handleStopGenerating,
    handleUploadAndAttach,
    stopStream,
    isStreaming,
    isUploading
  } = useChatInteraction(sessionId);
  const [editingMessageId, setEditingMessageId] = useState<string | null>(null);

  const { getSelectedIds, clearSelection } = useFileSelectionStore();
  const selectedFileIds = getSelectedIds(sessionId);
  const contentLayout = useThemeStore(state => state.contentLayout);
  const searchTerm = useChatSidebarStore(state => state.searchTerm); // Подписываемся на состояние поиска

  const currentSessionData = queryClient.getQueryData<ChatSession[]>(['chatSessions'])?.find(s => s.sessionId === sessionId);
  const activeBranches = currentSessionData?.activeBranches || {};

  const { visibleMessages, messageBranchInfo } = useVisibleMessages(messages, activeBranches);
  const { containerRef, messagesEndRef, showScrollButton, scrollToBottom } = useScrollManager([visibleMessages]);

  const handleUpdateMessage = useCallback((messageId: string, newContent: string) => {
    updateMessage({ messageId, newContent });
    setEditingMessageId(null);
  }, [updateMessage]);

  const handleDeleteMessage = useCallback((messageId: string) => {
    deleteMessage(messageId);
  }, [deleteMessage]);

  const isLastMessage = (msgId: string) => visibleMessages.length > 0 && visibleMessages[visibleMessages.length - 1].id === msgId;

  const messagesWrapperClass = `${styles.messagesWrapper} ${contentLayout === 'centered' ? styles.messagesWrapperCentered : ''}`;

  return (
    <div className={styles.chatContainer}>
      <div className={`${styles.chatMessageContainer} customScrollbar`} ref={containerRef}>
        <div className={messagesWrapperClass}>
          {isLoadingHistory && <div className={styles.centered}><div className={styles.spinner} role="status" aria-label="Загрузка истории"></div></div>}
          {historyError && <div className={styles.errorAlert}>Не удалось загрузить историю: {(historyError as Error).message}</div>}

          {visibleMessages.map((msg) => (
            <ChatMessage
              key={msg.id}
              sessionId={sessionId}
              message={msg}
              isLastInTurn={isLastMessage(msg.id)}
              branchInfo={messageBranchInfo.get(msg.id)}
              isEditing={editingMessageId === msg.id}
              highlightTerm={searchTerm}
              onStartEdit={() => setEditingMessageId(msg.id)}
              onCancelEdit={() => setEditingMessageId(null)}
              onRegenerate={() => handleRegenerate(msg)}
              onUpdateContent={handleUpdateMessage}
              onDelete={() => handleDeleteMessage(msg.id)}
              onStop={() => stopStream(msg.id)}
            />
          ))}
          <div ref={messagesEndRef} />
        </div>
      </div>
      <ChatInput
        onSendMessage={handleSendMessage}
        isLoading={isStreaming}
        onStopGenerating={handleStopGenerating}
        showScrollButton={showScrollButton}
        onScrollToBottom={() => scrollToBottom('smooth')}
        onUpload={handleUploadAndAttach}
        isUploading={isUploading}
        selectedFileIds={selectedFileIds}
        onClearSelection={() => clearSelection(sessionId)}
      />
    </div>
  );
};
