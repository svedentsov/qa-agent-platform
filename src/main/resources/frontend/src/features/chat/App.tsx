import React, { FC, useCallback, useRef, useState } from 'react';
import { useChatMessages } from '../../hooks/useChatMessages';
import { useScrollManager } from '../../hooks/useScrollManager';
import { useVisibleMessages } from '../../hooks/useVisibleMessages';
import { useChatInteraction } from '../../hooks/useChatInteraction';
import { useFileSelectionStore } from '../../state/useFileSelectionStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useChatSessions } from '../../hooks/useChatSessions';
import { useFeedback } from '../../hooks/useFeedback';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatMessage } from './components/ChatMessage';
import { ChatInput } from './components/ChatInput';
import styles from './App.module.css';

/**
 * @interface AppProps
 * @description Пропсы для корневого компонента чата.
 * @param {string} sessionId - ID текущей активной сессии чата.
 */
interface AppProps {
  sessionId: string;
}

/**
 * Корневой компонент приложения "Чат".
 * Является оркестратором для всех дочерних компонентов и хуков, связанных с чатом.
 * @param {AppProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const App: FC<AppProps> = ({ sessionId }) => {
  const { sessions, isLoading: isSessionsLoading, setActiveBranch } = useChatSessions();
  const { messages, isLoading: isLoadingHistory, error: historyError, updateMessage, deleteMessage } = useChatMessages(sessionId);
  const { mutate: sendFeedback, isPending: isFeedbackSending } = useFeedback();

  const {
    handleSendMessage, handleRegenerate, handleStopGenerating, handleUploadAndAttach, stopStream, isStreaming, isUploading
  } = useChatInteraction(sessionId, messages);
  const [editingMessageId, setEditingMessageId] = useState<string | null>(null);

  const searchTerm = useChatSidebarStore(state => state.searchTerm);
  const debouncedSearchTerm = useDebounce(searchTerm, 300);

  const { getSelectedIds, clearSelection } = useFileSelectionStore();
  const selectedFileIds = getSelectedIds(sessionId);
  const contentLayout = useThemeStore(state => state.contentLayout);

  const currentSessionData = sessions.find(s => s.sessionId === sessionId);
  const activeBranches = currentSessionData?.activeBranches || {};

  const { visibleMessages, messageBranchInfo } = useVisibleMessages(messages, activeBranches);
  const { containerRef, messagesEndRef, showScrollButton, showTopBorder, scrollToBottom } = useScrollManager([visibleMessages, isStreaming]);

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

  const isLastMessage = (msgId: string) => visibleMessages.length > 0 && visibleMessages[visibleMessages.length - 1].id === msgId;
  const messagesWrapperClass = `${styles.messagesWrapper} ${contentLayout === 'centered' ? styles.messagesWrapperCentered : ''}`;
  const isInitialLoading = isLoadingHistory || isSessionsLoading;

  return (
    <div className={styles.chatContainer}>
      <div className={`${styles.chatMessageContainer} customScrollbar`} ref={containerRef}>
        <div className={messagesWrapperClass}>
          {isInitialLoading && <div className={styles.centered}><div className={styles.spinner} role="status" aria-label="Загрузка истории"></div></div>}
          {historyError && <div className={styles.errorAlert}>Не удалось загрузить историю: {(historyError as Error).message}</div>}

          {!isInitialLoading && visibleMessages.map((msg) => (
            <ChatMessage
              key={msg.id}
              sessionId={sessionId}
              message={msg}
              isLastInTurn={isLastMessage(msg.id)}
              branchInfo={messageBranchInfo.get(msg.id)}
              isEditing={editingMessageId === msg.id}
              highlightTerm={debouncedSearchTerm}
              onStartEdit={() => setEditingMessageId(msg.id)}
              onCancelEdit={() => setEditingMessageId(null)}
              onRegenerate={() => handleRegenerate(msg)}
              onUpdateContent={handleUpdateMessage}
              onDelete={() => handleDeleteMessage(msg.id)}
              onStop={() => stopStream(msg.id)}
              onSelectBranch={(childId) => handleSelectBranch(msg.parentId!, childId)}
              onSendFeedback={(isHelpful) => msg.taskId && sendFeedback({ taskId: msg.taskId, isHelpful })}
              isFeedbackSending={isFeedbackSending}
            />
          ))}
          {isStreaming && !visibleMessages.some(m => m.isStreaming) && (
              <div className={`${styles.messageWrapper} ${styles.assistant}`}>
                  <div className={styles.thinkingIndicator}>
                      <div className={styles.avatar} aria-hidden="true">🤖</div>
                      <div className={styles.thinkingBubble}>
                          <div className={styles.dotFlashing}></div>
                      </div>
                  </div>
              </div>
          )}
          <div ref={messagesEndRef} />
        </div>
      </div>
      <ChatInput
        onSendMessage={handleSendMessage}
        isLoading={isStreaming}
        onStopGenerating={handleStopGenerating}
        showScrollButton={showScrollButton}
        showTopBorder={showTopBorder}
        onScrollToBottom={() => scrollToBottom('smooth')}
        onUpload={handleUploadAndAttach}
        isUploading={isUploading}
        selectedFileIds={selectedFileIds}
        onClearSelection={() => clearSelection(sessionId)}
        layoutMode={contentLayout}
      />
    </div>
  );
};
