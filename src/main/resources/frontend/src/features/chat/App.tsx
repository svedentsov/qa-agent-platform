import React, { FC } from 'react';
import { MessageSquarePlus, UploadCloud } from 'lucide-react';
import { useChatController } from './hooks/useChatController';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatMessage } from './components/ChatMessage';
import { ChatInput } from './components/ChatInput';
import styles from './App.module.css';

interface AppProps {
  /** @param sessionId - Уникальный идентификатор активной сессии чата. */
  sessionId: string;
}

/**
 * Корневой компонент чата (Container Component).
 * Координирует отображение сообщений, индикаторов загрузки и области ввода.
 * Реализует логику Drag-and-Drop и автоматическую фокусировку при смене сессии.
 */
export const App: FC<AppProps> = ({ sessionId }) => {
  const { state, actions, refs, ui } = useChatController({ sessionId });

  const searchTerm = useChatSidebarStore(s => s.searchTerm);
  const contentLayout = useThemeStore(s => s.contentLayout);
  const debouncedSearchTerm = useDebounce(searchTerm, 300);

  const isLastMessage = (msgId: string) =>
      state.messages.length > 0 && state.messages[state.messages.length - 1].id === msgId;

  const messagesWrapperClass = `${styles.messagesWrapper} ${contentLayout === 'centered' ? styles.messagesWrapperCentered : ''}`;

  return (
    <div
        className={styles.chatContainer}
        onDragEnter={actions.handleDragEnter}
        onDragOver={actions.handleDragOver}
        onDragLeave={actions.handleDragLeave}
        onDrop={actions.handleDrop}
    >
      {/* Оверлей для перетаскивания файлов */}
      {state.isDragging && (
          <div className={styles.dragOverlay}>
              <UploadCloud className={styles.dragIcon} />
              <span className={styles.dragMessage}>Отпустите файлы здесь</span>
          </div>
      )}

      {/* Основной контейнер сообщений */}
      <div className={`${styles.chatMessageContainer} customScrollbar`} ref={refs.containerRef}>
        <div className={messagesWrapperClass}>
          {state.isLoading && (
             <div className={styles.centered}>
                 <div className={styles.spinner} role="status" aria-label="Загрузка истории" />
             </div>
          )}

          {state.error && (
             <div className={styles.errorAlert}>
                 Не удалось загрузить историю: {(state.error as Error).message}
             </div>
          )}

          {/* Состояние пустого чата */}
          {!state.isLoading && state.messages.length === 0 && (
             <div className={styles.emptyState}>
                 <div className={styles.emptyIconWrapper}>
                    <MessageSquarePlus className={styles.emptyIcon} />
                 </div>
                 <h2 className={styles.emptyTitle}>Чем могу помочь?</h2>
                 <p className={styles.emptyDescription}>
                     Задайте вопрос, попросите сгенерировать код или загрузите документы для анализа.
                 </p>
             </div>
          )}

          {/* Список сообщений */}
          {!state.isLoading && state.messages.map((msg) => (
            <ChatMessage
              key={msg.id}
              sessionId={sessionId}
              message={msg}
              isLastInTurn={isLastMessage(msg.id)}
              branchInfo={state.messageBranchInfo.get(msg.id)}
              isEditing={state.editingMessageId === msg.id}
              highlightTerm={debouncedSearchTerm}
              onStartEdit={() => actions.setEditingMessageId(msg.id)}
              onCancelEdit={() => actions.setEditingMessageId(null)}
              onRegenerate={() => actions.regenerate(msg)}
              onUpdateContent={actions.updateMessage}
              onDelete={() => actions.deleteMessage(msg.id)}
              onStop={() => actions.stopStream(msg.id)}
              onSelectBranch={(childId) => actions.selectBranch(msg.parentId!, childId)}
              onSendFeedback={(isHelpful) => msg.taskId && actions.sendFeedback({ taskId: msg.taskId, isHelpful })}
              isFeedbackSending={state.isFeedbackSending}
            />
          ))}

          {/* Индикатор ожидания начала генерации (до появления первого токена) */}
          {state.isStreaming && !state.messages.some(m => m.isStreaming) && (
              <div className={`${styles.messageWrapper} ${styles.assistant}`}>
                  <div className={styles.thinkingIndicator}>
                      <div className={styles.avatar} aria-hidden="true">🤖</div>
                      <div className={styles.thinkingBubble}>
                          <div className={styles.dotFlashing}></div>
                      </div>
                  </div>
              </div>
          )}
          <div ref={refs.messagesEndRef} />
        </div>
      </div>

      {/* Панель ввода с привязкой к sessionId для сброса состояния и автофокуса */}
      <ChatInput
        key={sessionId}
        onSendMessage={actions.sendMessage}
        isLoading={state.isStreaming}
        onStopGenerating={actions.stopGenerating}
        showScrollButton={ui.showScrollButton}
        showTopBorder={ui.showTopBorder}
        onScrollToBottom={() => actions.scrollToBottom('smooth')}
        onUpload={actions.uploadFile}
        isUploading={state.isUploading}
        selectedFileIds={state.selectedFileIds}
        onClearSelection={actions.clearFileSelection}
        layoutMode={contentLayout}
      />
    </div>
  );
};
