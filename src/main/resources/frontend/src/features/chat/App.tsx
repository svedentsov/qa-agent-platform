import { FC } from 'react';
import { MessageSquarePlus, UploadCloud } from 'lucide-react';
import { useChatController } from './hooks/useChatController';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatMessage } from './components/ChatMessage';
import { ChatInput } from './components/ChatInput';
import { ScrollOverlay } from '../../components/scroll/organisms/ScrollOverlay';
import { useChatTurnMarkers } from './hooks/useChatTurnMarkers';
import styles from './App.module.css';
import chatViewStyles from '../../components/markdown/ChatMarkdownView.module.css';

interface AppProps {
  sessionId: string;
}

export const App: FC<AppProps> = ({ sessionId }) => {
  const { state, actions, refs, ui } = useChatController({ sessionId });

  const searchTerm = useChatSidebarStore(s => s.searchTerm);
  const contentLayout = useThemeStore(s => s.contentLayout);
  const debouncedSearchTerm = useDebounce(searchTerm, 300);
  const turnNavigation = useChatTurnMarkers(state.messages, refs.containerRef);

  const isLastMessage = (msgId: string) =>
      state.messages.length > 0 && state.messages[state.messages.length - 1].id === msgId;

  const messagesWrapperClass = `${styles.messagesWrapper} ${chatViewStyles.messagesWrapper} ${contentLayout === 'centered' ? `${styles.messagesWrapperCentered} ${chatViewStyles.messagesWrapperCentered}` : ''}`;

  return (
    <div
        className={styles.chatContainer}
        onDragEnter={actions.handleDragEnter}
        onDragOver={actions.handleDragOver}
        onDragLeave={actions.handleDragLeave}
        onDrop={actions.handleDrop}
    >
      {state.isDragging && (
          <div className={styles.dragOverlay}>
              <UploadCloud className={styles.dragIcon} />
              <span className={styles.dragMessage}>Отпустите файлы здесь</span>
          </div>
      )}

      <ScrollOverlay
        className={`${styles.chatMessageContainer} ${chatViewStyles.chatMessageContainer}`}
        ref={refs.containerRef}
        hideHorizontalScrollbar
        verticalOverlayScope="parent"
        verticalMarkers={turnNavigation.markers}
        onVerticalMarkerClick={turnNavigation.scrollToTurnMarker}
      >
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

          {!state.isLoading && state.messages.map((msg) => (
            <div
              key={msg.id}
              ref={node => turnNavigation.registerMessageNode(msg.id, node)}
              className={`${styles.messageAnchor} ${chatViewStyles.messageAnchor}`}
              data-chat-message-id={msg.id}
              data-chat-message-type={msg.type}
            >
              <ChatMessage
                sessionId={sessionId}
                message={msg}
                isLastInTurn={isLastMessage(msg.id)}
                branchInfo={state.messageBranchInfo.get(msg.id)}
                isEditing={state.editingMessageId === msg.id}
                highlightTerm={debouncedSearchTerm}
                actions={{
                    onStartEdit: () => actions.setEditingMessageId(msg.id),
                    onCancelEdit: () => actions.setEditingMessageId(null),
                    onRegenerate: () => actions.regenerate(msg),
                    onUpdateContent: actions.updateMessage,
                    onDelete: () => actions.deleteMessage(msg.id),
                    onStop: () => actions.stopStream(msg.id),
                    onSelectBranch: (childId) => actions.selectBranch(msg.parentId!, childId),
                    onSendFeedback: (isHelpful) => msg.requestId && actions.sendFeedback({ requestId: msg.requestId, isHelpful })
                }}
                isFeedbackSending={state.isFeedbackSending}
              />
            </div>
          ))}

          {state.isStreaming && !state.messages.some(m => m.isStreaming) && (
              <div className={styles.streamingMessage}>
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
      </ScrollOverlay>

      <ChatInput
        key={sessionId}
        onSendMessage={actions.sendMessage}
        isLoading={state.isStreaming}
        onStopGenerating={actions.stopGenerating}
        showScrollButton={ui.showScrollButton}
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
