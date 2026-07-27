import { FC, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type {
  CSSProperties,
  PointerEvent as ReactPointerEvent,
  ReactNode,
} from 'react';
import {
  ArrowDown,
  ArrowUp,
  MessageSquarePlus,
  UploadCloud,
} from 'lucide-react';
import { useChatController } from './hooks/useChatController';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useChatPreferencesStore } from '../../state/useChatPreferencesStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatMessage } from './components/ChatMessage';
import { ChatInput } from './components/ChatInput';
import { ChatHeader } from './components/ChatHeader';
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
  workspaceLeading?: ReactNode;
}

type ChatScrollLongPressDirection = 'up' | 'down';

const CHAT_SCROLL_LONG_PRESS_DELAY_MS = 500;

export const App: FC<AppProps> = ({
  sessionId,
  chatTitle,
  isChatSidebarOpen = false,
  onToggleChatSidebar,
  onCreateChat,
  onRenameChat,
  workspaceLeading,
}) => {
  const { state, actions, refs, scroll } = useChatController({ sessionId });
  const sendMessage = actions.sendMessage;
  const headerTitle = chatTitle?.trim() || 'Чат';
  const composerOverlayRef = useRef<HTMLDivElement>(null);
  const composerHoverTargetRef = useRef<HTMLDivElement>(null);
  const scrollButtonLongPressTimerRef = useRef<number | null>(null);
  const scrollButtonLongPressDirectionRef = useRef<ChatScrollLongPressDirection | null>(null);
  const scrollButtonLongPressActivatedRef = useRef(false);
  const skipScrollButtonClickRef = useRef(false);
  const [composerOverlayHeight, setComposerOverlayHeight] = useState(128);
  const [isComposerHovered, setIsComposerHovered] = useState(false);
  const [activeScrollButtonLongPress, setActiveScrollButtonLongPress] = useState<ChatScrollLongPressDirection | null>(null);

  const searchTerm = useChatSidebarStore(s => s.searchTerm);
  const contentLayout = useChatPreferencesStore(s => s.contentLayout);
  const showGenerationMetrics = useChatPreferencesStore(s => s.showGenerationMetrics);
  const toggleContentLayout = useChatPreferencesStore(s => s.toggleContentLayout);
  const toggleGenerationMetrics = useChatPreferencesStore(s => s.toggleGenerationMetrics);
  const debouncedSearchTerm = useDebounce(searchTerm, 300);
  const turnNavigation = useChatTurnMarkers(state.messages, refs.containerRef);

  const isLastMessage = (msgId: string) =>
      state.messages.length > 0 && state.messages[state.messages.length - 1].id === msgId;

  const chatMessageContainerClass = [
    styles.chatMessageContainer,
    chatViewStyles.chatMessageContainer,
    contentLayout === 'full' ? styles.chatMessageContainerFull : '',
  ].filter(Boolean).join(' ');
  const messagesWrapperClass = `${styles.messagesWrapper} ${chatViewStyles.messagesWrapper} ${contentLayout === 'centered' ? `${styles.messagesWrapperCentered} ${chatViewStyles.messagesWrapperCentered}` : ''}`;
  const chatScrollControlsClass = [
    styles.chatScrollControls,
    contentLayout === 'centered' ? styles.chatScrollControlsCentered : '',
  ].filter(Boolean).join(' ');
  const scrollUpButtonClassName = [
    styles.chatScrollButton,
    activeScrollButtonLongPress === 'up' ? styles.chatScrollButtonLongPressActive : '',
  ].filter(Boolean).join(' ');
  const scrollDownButtonClassName = [
    styles.chatScrollButton,
    activeScrollButtonLongPress === 'down' ? styles.chatScrollButtonLongPressActive : '',
  ].filter(Boolean).join(' ');
  const canScrollUp = turnNavigation.canScrollToPreviousTurn || !scroll.isAtTop;
  const canScrollDown = turnNavigation.canScrollToNextTurn || !scroll.isAtBottom;
  const shouldShowChatScrollControls = scroll.isScrollable && state.messages.length > 0;
  const chatContainerStyle = useMemo(() => ({
    '--chat-composer-overlay-height': `${composerOverlayHeight}px`,
  }) as CSSProperties, [composerOverlayHeight]);

  useEffect(() => {
    const overlay = composerOverlayRef.current;

    if (!overlay) {
      return undefined;
    }

    const updateComposerHeight = () => {
      setComposerOverlayHeight(Math.ceil(overlay.getBoundingClientRect().height));
    };

    updateComposerHeight();

    if (typeof ResizeObserver === 'undefined') {
      window.addEventListener('resize', updateComposerHeight);
      return () => window.removeEventListener('resize', updateComposerHeight);
    }

    const resizeObserver = new ResizeObserver(updateComposerHeight);
    resizeObserver.observe(overlay);
    window.addEventListener('resize', updateComposerHeight);

    return () => {
      resizeObserver.disconnect();
      window.removeEventListener('resize', updateComposerHeight);
    };
  }, []);

  useEffect(() => {
    const updateHoverState = (event: PointerEvent | MouseEvent) => {
      const target = composerHoverTargetRef.current;

      if (!target) {
        setIsComposerHovered(false);
      } else {
        const composerElement = target.querySelector('[class*="inputWrapper"]') as HTMLElement | null;
        const rect = (composerElement ?? target).getBoundingClientRect();
        const isInside = event.clientX >= rect.left
          && event.clientX <= rect.right
          && event.clientY >= rect.top
          && event.clientY <= rect.bottom;

        setIsComposerHovered(previous => previous === isInside ? previous : isInside);
      }

    };

    const resetHoverState = () => {
      setIsComposerHovered(false);
    };

    window.addEventListener('pointermove', updateHoverState, { passive: true });
    window.addEventListener('mousemove', updateHoverState, { passive: true });
    window.addEventListener('pointerleave', resetHoverState);
    window.addEventListener('mouseleave', resetHoverState);

    return () => {
      window.removeEventListener('pointermove', updateHoverState);
      window.removeEventListener('mousemove', updateHoverState);
      window.removeEventListener('pointerleave', resetHoverState);
      window.removeEventListener('mouseleave', resetHoverState);
    };
  }, []);

  const scrollChatToEdge = useCallback((direction: ChatScrollLongPressDirection) => {
    if (direction === 'down') {
      scroll.scrollToBottom('auto', { stickToBottom: state.isStreaming });
      return;
    }

    const container = refs.containerRef.current;

    if (!container) {
      return;
    }

    if (typeof container.scrollTo === 'function') {
      container.scrollTo({ top: 0, behavior: 'auto' });
    } else {
      container.scrollTop = 0;
    }
  }, [refs.containerRef, scroll, state.isStreaming]);

  const handleScrollDownClick = useCallback(() => {
    if (skipScrollButtonClickRef.current) {
      skipScrollButtonClickRef.current = false;
      return;
    }

    if (turnNavigation.canScrollToNextTurn) {
      turnNavigation.scrollToAdjacentTurnMarker('next');
      return;
    }

    scroll.scrollToBottom('auto', { stickToBottom: state.isStreaming });
  }, [scroll, state.isStreaming, turnNavigation]);

  const handleScrollUpClick = useCallback(() => {
    if (skipScrollButtonClickRef.current) {
      skipScrollButtonClickRef.current = false;
      return;
    }

    if (turnNavigation.canScrollToPreviousTurn) {
      turnNavigation.scrollToAdjacentTurnMarker('previous');
      return;
    }

    scrollChatToEdge('up');
  }, [scrollChatToEdge, turnNavigation]);

  const clearScrollButtonLongPressTimer = useCallback(() => {
    if (scrollButtonLongPressTimerRef.current !== null) {
      window.clearTimeout(scrollButtonLongPressTimerRef.current);
      scrollButtonLongPressTimerRef.current = null;
    }
  }, []);

  const resetScrollButtonLongPress = useCallback(() => {
    clearScrollButtonLongPressTimer();
    scrollButtonLongPressDirectionRef.current = null;
    scrollButtonLongPressActivatedRef.current = false;
    setActiveScrollButtonLongPress(null);
  }, [clearScrollButtonLongPressTimer]);

  const handleScrollButtonPointerDown = useCallback((
    direction: ChatScrollLongPressDirection,
    event: ReactPointerEvent<HTMLButtonElement>
  ) => {
    if (event.button !== 0 || event.currentTarget.disabled) {
      return;
    }

    clearScrollButtonLongPressTimer();
    scrollButtonLongPressDirectionRef.current = direction;
    scrollButtonLongPressActivatedRef.current = false;
    setActiveScrollButtonLongPress(null);

    if (typeof event.currentTarget.setPointerCapture === 'function') {
      event.currentTarget.setPointerCapture(event.pointerId);
    }

    scrollButtonLongPressTimerRef.current = window.setTimeout(() => {
      if (scrollButtonLongPressDirectionRef.current !== direction) {
        return;
      }

      scrollButtonLongPressActivatedRef.current = true;
      setActiveScrollButtonLongPress(direction);
    }, CHAT_SCROLL_LONG_PRESS_DELAY_MS);
  }, [clearScrollButtonLongPressTimer]);

  const handleScrollButtonPointerUp = useCallback((
    direction: ChatScrollLongPressDirection,
    event: ReactPointerEvent<HTMLButtonElement>
  ) => {
    const activeDirection = scrollButtonLongPressDirectionRef.current;
    const isLongPressActivated = scrollButtonLongPressActivatedRef.current && activeDirection === direction;

    clearScrollButtonLongPressTimer();
    scrollButtonLongPressDirectionRef.current = null;
    scrollButtonLongPressActivatedRef.current = false;
    setActiveScrollButtonLongPress(null);

    if (typeof event.currentTarget.hasPointerCapture === 'function'
      && event.currentTarget.hasPointerCapture(event.pointerId)
      && typeof event.currentTarget.releasePointerCapture === 'function') {
      event.currentTarget.releasePointerCapture(event.pointerId);
    }

    if (!isLongPressActivated) {
      return;
    }

    event.preventDefault();
    event.stopPropagation();
    skipScrollButtonClickRef.current = true;
    window.setTimeout(() => {
      skipScrollButtonClickRef.current = false;
    }, 0);
    scrollChatToEdge(direction);
  }, [clearScrollButtonLongPressTimer, scrollChatToEdge]);

  useEffect(() => () => {
    if (scrollButtonLongPressTimerRef.current !== null) {
      window.clearTimeout(scrollButtonLongPressTimerRef.current);
      scrollButtonLongPressTimerRef.current = null;
    }
  }, []);

  return (
    <div
        className={styles.chatContainer}
        style={chatContainerStyle}
    >
      <ChatHeader
        headerTitle={headerTitle}
        messages={state.messages}
        contentLayout={contentLayout}
        showGenerationMetrics={showGenerationMetrics}
        isChatSidebarOpen={isChatSidebarOpen}
        onToggleChatSidebar={onToggleChatSidebar}
        onCreateChat={onCreateChat}
        onRenameChat={onRenameChat}
        onToggleContentLayout={toggleContentLayout}
        onToggleGenerationMetrics={toggleGenerationMetrics}
        branchOptions={state.branchOptions}
        onSelectBranch={actions.selectBranchOption}
      />

      <div className={styles.chatWorkspace} data-chat-workspace="true">
        {workspaceLeading}
        <div
          className={styles.chatMain}
          data-chat-main="true"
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
            className={chatMessageContainerClass}
            ref={refs.containerRef}
            hideHorizontalScrollbar
            hideVerticalScrollbar={isComposerHovered}
            hideScrollbarsWhenIdle
            verticalOverlayScope="self"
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
                  data-task-id={msg.taskId || undefined}
                  data-status={msg.runtimeStatus || undefined}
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
              {state.messages.length > 0 && (
                <div className={styles.composerUnderlaySpacer} aria-hidden="true" />
              )}
              <div ref={refs.messagesEndRef} />
            </div>
          </ScrollOverlay>

          <div className={styles.chatInputOverlay} ref={composerOverlayRef}>
            {shouldShowChatScrollControls && (
              <div className={chatScrollControlsClass} aria-label="Навигация по чату">
                <button
                  type="button"
                  data-button-height="auto"
                  data-button-width="auto"
                  className={scrollUpButtonClassName}
                  onPointerDown={(event) => handleScrollButtonPointerDown('up', event)}
                  onPointerUp={(event) => handleScrollButtonPointerUp('up', event)}
                  onPointerCancel={resetScrollButtonLongPress}
                  onClick={handleScrollUpClick}
                  disabled={!canScrollUp}
                  aria-label="Прокрутить к предыдущему сообщению пользователя"
                >
                  <ArrowUp size={18} strokeWidth={2} />
                </button>
                <button
                  type="button"
                  data-button-height="auto"
                  data-button-width="auto"
                  className={scrollDownButtonClassName}
                  onPointerDown={(event) => handleScrollButtonPointerDown('down', event)}
                  onPointerUp={(event) => handleScrollButtonPointerUp('down', event)}
                  onPointerCancel={resetScrollButtonLongPress}
                  onClick={handleScrollDownClick}
                  disabled={!canScrollDown}
                  aria-label="Прокрутить к следующему сообщению пользователя"
                >
                  <ArrowDown size={18} strokeWidth={2} />
                </button>
              </div>
            )}
            <div
              ref={composerHoverTargetRef}
              className={styles.chatInputHoverTarget}
            >
              <ChatInput
                key={sessionId}
                onSendMessage={actions.sendMessage}
                isLoading={state.isStreaming}
                onStopGenerating={actions.stopGenerating}
                onRequestRuntimeStatus={actions.requestRuntimeStatus}
                onSteerRuntime={actions.steerRuntime}
                onApproveRuntime={actions.approveRuntime}
                onRejectRuntime={actions.rejectRuntime}
                onCancelRuntime={actions.cancelRuntime}
                onResumeRuntime={actions.resumeRuntime}
                onUpload={actions.uploadFile}
                uploadFailures={state.uploadFailures}
                onRetryUpload={actions.retryUpload}
                onDismissUpload={actions.dismissUpload}
                onToggleFileSelection={actions.toggleFileSelection}
                isUploading={state.isUploading}
                selectedFileIds={state.selectedFileIds}
                onClearSelection={actions.clearFileSelection}
                layoutMode={contentLayout}
              />
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
