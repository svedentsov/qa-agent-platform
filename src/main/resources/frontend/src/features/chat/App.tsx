import { FC, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  GitCompareArrows,
  MessageSquarePlus,
  MoreVertical,
  PanelLeft,
  Plus,
  Share2,
  Sparkles,
  UploadCloud,
} from 'lucide-react';
import { useChatController } from './hooks/useChatController';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useThemeStore } from '../../state/useThemeStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatMessage } from './components/ChatMessage';
import { ChatInput } from './components/ChatInput';
import { ChatItemRenameForm } from './components/molecules/ChatItemRenameForm';
import { ScrollOverlay } from '../../components/scroll/organisms/ScrollOverlay';
import { useChatTurnMarkers } from './hooks/useChatTurnMarkers';
import styles from './App.module.css';
import chatViewStyles from '../../components/markdown/ChatMarkdownView.module.css';

interface AppProps {
  sessionId: string;
  chatTitle?: string;
  isChatSidebarOpen?: boolean;
  onToggleChatSidebar?: () => void;
  onCreateChat?: () => void;
  onRenameChat?: (newName: string) => void;
}

export const App: FC<AppProps> = ({
  sessionId,
  chatTitle,
  isChatSidebarOpen = false,
  onToggleChatSidebar,
  onCreateChat,
  onRenameChat,
}) => {
  const { state, actions, refs, ui } = useChatController({ sessionId });
  const headerTitle = chatTitle?.trim() || 'ChatGPT';
  const [isRenamingTitle, setIsRenamingTitle] = useState(false);
  const [draftChatName, setDraftChatName] = useState(headerTitle);
  const [isTokenDetailsOpen, setIsTokenDetailsOpen] = useState(false);
  const tokenDetailsRef = useRef<HTMLDivElement>(null);

  const searchTerm = useChatSidebarStore(s => s.searchTerm);
  const contentLayout = useThemeStore(s => s.contentLayout);
  const debouncedSearchTerm = useDebounce(searchTerm, 300);
  const turnNavigation = useChatTurnMarkers(state.messages, refs.containerRef);

  const isLastMessage = (msgId: string) =>
      state.messages.length > 0 && state.messages[state.messages.length - 1].id === msgId;

  const messagesWrapperClass = `${styles.messagesWrapper} ${chatViewStyles.messagesWrapper} ${contentLayout === 'centered' ? `${styles.messagesWrapperCentered} ${chatViewStyles.messagesWrapperCentered}` : ''}`;
  const messageCountLabel = `${state.messages.length.toLocaleString('ru-RU')} сообщений`;
  const tokenSummary = useMemo(() => {
    const stats = state.messages
      .map(message => message.generationStats)
      .filter((statsItem): statsItem is NonNullable<typeof statsItem> => Boolean(statsItem));
    const totalTokens = stats.reduce((sum, statsItem) => sum + (statsItem.totalTokens || 0), 0);
    const totalDurationMs = stats.reduce((sum, statsItem) => sum + (statsItem.durationMs || 0), 0);
    const latestModel = stats.length > 0 ? stats[stats.length - 1].model : null;
    const tokensPerSecond = totalDurationMs > 0 ? totalTokens / (totalDurationMs / 1000) : 0;

    return {
      totalTokens,
      totalDurationMs,
      latestModel,
      responseCount: stats.length,
      tokensPerSecond,
    };
  }, [state.messages]);
  const formattedTokenCount = tokenSummary.totalTokens.toLocaleString('en-US');
  const formattedTokenSpeed = tokenSummary.tokensPerSecond > 0 ? tokenSummary.tokensPerSecond.toFixed(2) : '0.00';
  const formattedDuration = `${(tokenSummary.totalDurationMs / 1000).toFixed(tokenSummary.totalDurationMs >= 10000 ? 1 : 2)}s`;
  const trimmedDraftChatName = draftChatName.trim();

  useEffect(() => {
    if (!isRenamingTitle) {
      setDraftChatName(headerTitle);
    }
  }, [headerTitle, isRenamingTitle]);

  useEffect(() => {
    if (!isTokenDetailsOpen) {
      return undefined;
    }

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setIsTokenDetailsOpen(false);
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isTokenDetailsOpen]);

  useEffect(() => {
    if (!isTokenDetailsOpen) {
      return undefined;
    }

    const handlePointerDown = (event: PointerEvent) => {
      if (tokenDetailsRef.current && !tokenDetailsRef.current.contains(event.target as Node)) {
        setIsTokenDetailsOpen(false);
      }
    };

    document.addEventListener('pointerdown', handlePointerDown);
    return () => document.removeEventListener('pointerdown', handlePointerDown);
  }, [isTokenDetailsOpen]);

  const startInlineRename = useCallback(() => {
    setDraftChatName(headerTitle);
    setIsRenamingTitle(true);
  }, [headerTitle]);

  const cancelInlineRename = useCallback(() => {
    setIsRenamingTitle(false);
    setDraftChatName(headerTitle);
  }, [headerTitle]);

  const submitInlineRename = useCallback(() => {
    if (!trimmedDraftChatName) {
      setDraftChatName(headerTitle);
      setIsRenamingTitle(false);
      return;
    }

    if (trimmedDraftChatName !== headerTitle) {
      onRenameChat?.(trimmedDraftChatName);
    } else {
      setDraftChatName(headerTitle);
    }

    setIsRenamingTitle(false);
  }, [headerTitle, onRenameChat, trimmedDraftChatName]);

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

      <header className={styles.chatHeader}>
        <div className={styles.headerTitleCluster}>
          <div className={styles.headerTitleWrap}>
            <div className={styles.headerTitleLine}>
              {isRenamingTitle && onRenameChat ? (
                <ChatItemRenameForm
                  value={draftChatName}
                  onChange={setDraftChatName}
                  onSubmit={submitInlineRename}
                  onCancel={cancelInlineRename}
                  className={styles.headerRenameForm}
                />
              ) : (
                onRenameChat ? (
                  <h1 className={styles.headerTitle}>
                    <button
                      type="button"
                      data-button-height="auto"
                      data-button-width="auto"
                      className={styles.headerTitleButton}
                      onClick={startInlineRename}
                      title={headerTitle}
                      aria-label="Rename chat"
                    >
                      {headerTitle}
                    </button>
                  </h1>
                ) : (
                  <h1 className={styles.headerTitle} title={headerTitle}>{headerTitle}</h1>
                )
              )}
            </div>
            <div className={styles.tokenContainer} ref={tokenDetailsRef}>
              <button
                type="button"
                data-button-height="auto"
                data-button-width="auto"
                className={styles.tokenChip}
                onClick={() => setIsTokenDetailsOpen(isOpen => !isOpen)}
                aria-expanded={isTokenDetailsOpen}
                aria-label="Show token details"
              >
                {formattedTokenCount} tokens
              </button>
              {isTokenDetailsOpen && (
                <div className={styles.tokenDetailsPopover} role="dialog" aria-label="Token details">
                  <div className={styles.tokenDetailsRow}>
                    <span>Total tokens</span>
                    <strong>{formattedTokenCount}</strong>
                  </div>
                  <div className={styles.tokenDetailsRow}>
                    <span>Responses</span>
                    <strong>{tokenSummary.responseCount.toLocaleString('en-US')}</strong>
                  </div>
                  <div className={styles.tokenDetailsRow}>
                    <span>Model</span>
                    <strong>{tokenSummary.latestModel || 'n/a'}</strong>
                  </div>
                  <div className={styles.tokenDetailsRow}>
                    <span>Duration</span>
                    <strong>{formattedDuration}</strong>
                  </div>
                  <div className={styles.tokenDetailsRow}>
                    <span>Speed</span>
                    <strong>{formattedTokenSpeed} t/s</strong>
                  </div>
                </div>
              )}
            </div>
            <span className={styles.headerMeta}>{messageCountLabel}</span>
          </div>
        </div>
        <div className={styles.chatHeaderActions}>
          {onToggleChatSidebar && (
            <button
              type="button"
              data-button-height="auto"
              data-button-width="auto"
              className={styles.headerIconButton}
              onClick={onToggleChatSidebar}
              aria-label={isChatSidebarOpen ? 'Close chat history' : 'Open chat history'}
              aria-expanded={isChatSidebarOpen}
              title={isChatSidebarOpen ? 'Close chat history' : 'Open chat history'}
            >
              <PanelLeft size={18} strokeWidth={2} />
            </button>
          )}
          <span className={`${styles.headerIconButton} ${styles.headerDecorativeIcon}`} title="Make this an app" aria-hidden="true">
            <Sparkles size={18} strokeWidth={2} />
          </span>
          <span className={`${styles.headerIconButton} ${styles.headerDecorativeIcon} ${styles.wideHeaderAction}`} title="Share prompt" aria-hidden="true">
            <Share2 size={18} strokeWidth={2} />
          </span>
          <span className={`${styles.headerIconButton} ${styles.headerDecorativeIcon} ${styles.wideHeaderAction}`} title="Compare" aria-hidden="true">
            <GitCompareArrows size={18} strokeWidth={2} />
          </span>
          {onCreateChat && (
            <button
              type="button"
              data-button-height="auto"
              data-button-width="auto"
              className={`${styles.headerIconButton} ${styles.newChatButton}`}
              onClick={onCreateChat}
              aria-label="Create new chat"
            >
              <Plus size={19} strokeWidth={2.25} />
            </button>
          )}
          <span className={`${styles.headerIconButton} ${styles.headerDecorativeIcon}`} title="More actions" aria-hidden="true">
            <MoreVertical size={19} strokeWidth={2.1} />
          </span>
        </div>
      </header>

      <ScrollOverlay
        className={`${styles.chatMessageContainer} ${chatViewStyles.chatMessageContainer}`}
        ref={refs.containerRef}
        hideHorizontalScrollbar
        verticalOverlayScope="self"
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
