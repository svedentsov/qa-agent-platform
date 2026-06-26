import { FC, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import type { CSSProperties, PointerEvent as ReactPointerEvent } from 'react';
import {
  ArrowDown,
  ArrowUp,
  Eye,
  EyeOff,
  GitCompareArrows,
  LayoutTemplate,
  MessageSquarePlus,
  MoreVertical,
  Monitor,
  PanelLeft,
  Plus,
  UploadCloud,
} from 'lucide-react';
import { useChatController } from './hooks/useChatController';
import { useChatSidebarStore } from '../../state/useChatSidebarStore';
import { useChatPreferencesStore } from '../../state/useChatPreferencesStore';
import { useDebounce } from '../../hooks/useDebounce';
import { ChatMessage } from './components/ChatMessage';
import { ChatInput } from './components/ChatInput';
import { NavigationItemRenameForm } from '../../components/navigation-list';
import { Tooltip } from '../../components/Tooltip';
import { ScrollOverlay } from '../../components/scroll/organisms/ScrollOverlay';
import { useChatTurnMarkers } from './hooks/useChatTurnMarkers';
import {
  formatGenerationDuration,
  formatTokenSpeed,
  formatTokenTotal,
  summarizeMessageGenerationStats,
} from './utils/generationStats';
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

type ChatScrollLongPressDirection = 'up' | 'down';

const CHAT_SCROLL_LONG_PRESS_DELAY_MS = 500;
const CODEX_E2E_CHAT_SEND_PARAM = 'codexE2eChatSend';

const isLocalE2EHost = () => {
  if (typeof window === 'undefined') {
    return false;
  }

  return ['localhost', '127.0.0.1', '[::1]', '::1'].includes(window.location.hostname);
};

const stringIdsOrUndefined = (value: unknown): string[] | undefined => {
  if (!Array.isArray(value)) {
    return undefined;
  }

  return value.filter((item): item is string => typeof item === 'string' && item.trim().length > 0);
};

const parseCodexE2EChatPayload = (rawPayload: string) => {
  const parsed = JSON.parse(rawPayload) as Record<string, unknown>;
  const text = typeof parsed.text === 'string' ? parsed.text : '';
  const interactionMode = parsed.interactionMode === 'AGENT' ? 'AGENT' : 'CHAT';
  const modelName = typeof parsed.modelName === 'string' && parsed.modelName.trim().length > 0
    ? parsed.modelName
    : undefined;

  return {
    text,
    fileIds: stringIdsOrUndefined(parsed.fileIds),
    knowledgePageIds: stringIdsOrUndefined(parsed.knowledgePageIds),
    modelName,
    interactionMode,
  };
};

export const App: FC<AppProps> = ({
  sessionId,
  chatTitle,
  isChatSidebarOpen = false,
  onToggleChatSidebar,
  onCreateChat,
  onRenameChat,
}) => {
  const { state, actions, refs, scroll } = useChatController({ sessionId });
  const sendMessage = actions.sendMessage;
  const headerTitle = chatTitle?.trim() || 'ChatGPT';
  const [isRenamingTitle, setIsRenamingTitle] = useState(false);
  const [draftChatName, setDraftChatName] = useState(headerTitle);
  const [isTokenDetailsOpen, setIsTokenDetailsOpen] = useState(false);
  const tokenDetailsRef = useRef<HTMLDivElement>(null);
  const composerOverlayRef = useRef<HTMLDivElement>(null);
  const composerHoverTargetRef = useRef<HTMLDivElement>(null);
  const scrollButtonLongPressTimerRef = useRef<number | null>(null);
  const scrollButtonLongPressDirectionRef = useRef<ChatScrollLongPressDirection | null>(null);
  const scrollButtonLongPressActivatedRef = useRef(false);
  const skipScrollButtonClickRef = useRef(false);
  const processedE2EPayloadRef = useRef<string | null>(null);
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
  const scrollDownTooltip = turnNavigation.canScrollToNextTurn
    ? 'Рљ СЃР»РµРґСѓСЋС‰РµРјСѓ СЃРѕРѕР±С‰РµРЅРёСЋ'
    : 'Рљ РЅРёР·Сѓ С‡Р°С‚Р°';
  const scrollDownAriaLabel = turnNavigation.canScrollToNextTurn
    ? 'РџСЂРѕРєСЂСѓС‚РёС‚СЊ Рє СЃР»РµРґСѓСЋС‰РµРјСѓ СЃРѕРѕР±С‰РµРЅРёСЋ РїРѕР»СЊР·РѕРІР°С‚РµР»СЏ'
    : 'РџСЂРѕРєСЂСѓС‚РёС‚СЊ РІ РЅРёР· С‡Р°С‚Р°';
  const messageCountLabel = `${state.messages.length.toLocaleString('ru-RU')} сообщений`;
  const tokenSummary = useMemo(() => summarizeMessageGenerationStats(state.messages), [state.messages]);
  const formattedTokenCount = formatTokenTotal(tokenSummary.totalTokens) ?? 'нет данных';
  const formattedTokenSpeed = formatTokenSpeed(tokenSummary.tokensPerSecond) ?? 'нет данных';
  const formattedDuration = formatGenerationDuration(tokenSummary.totalDurationMs) ?? 'нет данных';
  const tokenChipLabel = formatTokenTotal(tokenSummary.totalTokens)
    ?? formatGenerationDuration(tokenSummary.totalDurationMs)
    ?? 'нет метрик';
  const layoutButtonTitle = contentLayout === 'centered' ? 'Макет: по центру' : 'Макет: на всю ширину';
  const metricsButtonTitle = showGenerationMetrics ? 'Метрики генерации: показывать' : 'Метрики генерации: скрывать';
  const chatContainerStyle = useMemo(() => ({
    '--chat-composer-overlay-height': `${composerOverlayHeight}px`,
  }) as CSSProperties, [composerOverlayHeight]);
  const trimmedDraftChatName = draftChatName.trim();

  useEffect(() => {
    if (!isRenamingTitle) {
      setDraftChatName(headerTitle);
    }
  }, [headerTitle, isRenamingTitle]);

  useEffect(() => {
    if (!isLocalE2EHost() || state.isLoading || state.isStreaming) {
      return;
    }

    const url = new URL(window.location.href);
    const rawPayload = url.searchParams.get(CODEX_E2E_CHAT_SEND_PARAM);
    if (!rawPayload || processedE2EPayloadRef.current === rawPayload) {
      return;
    }

    try {
      const payload = parseCodexE2EChatPayload(rawPayload);
      const hasText = payload.text.trim().length > 0;
      const hasFiles = (payload.fileIds?.length ?? 0) > 0;
      const hasKnowledge = (payload.knowledgePageIds?.length ?? 0) > 0;
      if (!hasText && !hasFiles && !hasKnowledge) {
        return;
      }

      processedE2EPayloadRef.current = rawPayload;
      url.searchParams.delete(CODEX_E2E_CHAT_SEND_PARAM);
      window.history.replaceState(null, '', `${url.pathname}${url.search}${url.hash}`);
      sendMessage(
        payload.text,
        payload.fileIds,
        payload.knowledgePageIds,
        undefined,
        payload.modelName,
        payload.interactionMode,
      );
    } catch (error) {
      console.warn('Failed to process Codex E2E chat payload:', error);
    }
  }, [sendMessage, state.isLoading, state.isStreaming]);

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
    const updateComposerHoverState = (event: PointerEvent | MouseEvent) => {
      const target = composerHoverTargetRef.current;

      if (!target) {
        setIsComposerHovered(false);
        return;
      }

      const composerElement = target.querySelector('[class*="inputWrapper"]') as HTMLElement | null;
      const rect = (composerElement ?? target).getBoundingClientRect();
      const isInside = event.clientX >= rect.left
        && event.clientX <= rect.right
        && event.clientY >= rect.top
        && event.clientY <= rect.bottom;

      setIsComposerHovered(previous => previous === isInside ? previous : isInside);
    };

    const resetComposerHoverState = () => setIsComposerHovered(false);

    window.addEventListener('pointermove', updateComposerHoverState, { passive: true });
    window.addEventListener('mousemove', updateComposerHoverState, { passive: true });
    window.addEventListener('pointerleave', resetComposerHoverState);
    window.addEventListener('mouseleave', resetComposerHoverState);

    return () => {
      window.removeEventListener('pointermove', updateComposerHoverState);
      window.removeEventListener('mousemove', updateComposerHoverState);
      window.removeEventListener('pointerleave', resetComposerHoverState);
      window.removeEventListener('mouseleave', resetComposerHoverState);
    };
  }, []);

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
                <NavigationItemRenameForm
                  value={draftChatName}
                  onChange={setDraftChatName}
                  onSubmit={submitInlineRename}
                  onCancel={cancelInlineRename}
                  className={styles.headerRenameForm}
                />
              ) : (
                onRenameChat ? (
                  <div className={styles.headerTitleTooltip}>
                    <Tooltip content={headerTitle} position="bottom">
                      <h1 className={styles.headerTitle}>
                        <button
                          type="button"
                          data-button-height="auto"
                          data-button-width="auto"
                          className={styles.headerTitleButton}
                          onClick={startInlineRename}
                          aria-label="Переименовать чат"
                        >
                          {headerTitle}
                        </button>
                      </h1>
                    </Tooltip>
                  </div>
                ) : (
                  <div className={styles.headerTitleTooltip}>
                    <Tooltip content={headerTitle} position="bottom">
                      <h1 className={styles.headerTitle}>{headerTitle}</h1>
                    </Tooltip>
                  </div>
                )
              )}
            </div>
            <div className={styles.tokenContainer} ref={tokenDetailsRef}>
              <Tooltip content="Детали метрик" position="bottom">
                <button
                  type="button"
                  data-button-height="auto"
                  data-button-width="auto"
                  className={styles.tokenChip}
                  onClick={() => setIsTokenDetailsOpen(isOpen => !isOpen)}
                  aria-expanded={isTokenDetailsOpen}
                  aria-label="Показать детали метрик"
                >
                  {tokenChipLabel}
                </button>
              </Tooltip>
              {isTokenDetailsOpen && (
                <div className={styles.tokenDetailsPopover} role="dialog" aria-label="Детали метрик">
                  <div className={styles.tokenDetailsRow}>
                    <span>Всего токенов</span>
                    <strong>{formattedTokenCount}</strong>
                  </div>
                  <div className={styles.tokenDetailsRow}>
                    <span>Ответов</span>
                    <strong>{tokenSummary.responseCount.toLocaleString('ru-RU')}</strong>
                  </div>
                  <div className={styles.tokenDetailsRow}>
                    <span>Модель</span>
                    <strong>{tokenSummary.latestModel || 'нет данных'}</strong>
                  </div>
                  <div className={styles.tokenDetailsRow}>
                    <span>Длительность</span>
                    <strong>{formattedDuration}</strong>
                  </div>
                  <div className={styles.tokenDetailsRow}>
                    <span>Скорость</span>
                    <strong>{formattedTokenSpeed}</strong>
                  </div>
                </div>
              )}
            </div>
            <span className={styles.headerMeta}>{messageCountLabel}</span>
          </div>
        </div>
        <div className={styles.chatHeaderActions}>
          {onToggleChatSidebar && (
            <Tooltip content={isChatSidebarOpen ? 'Скрыть историю чатов' : 'Показать историю чатов'} position="bottom">
              <button
                type="button"
                data-button-height="auto"
                data-button-width="auto"
                className={styles.headerIconButton}
                onClick={onToggleChatSidebar}
                aria-label={isChatSidebarOpen ? 'Скрыть историю чатов' : 'Показать историю чатов'}
                aria-expanded={isChatSidebarOpen}
              >
                <PanelLeft size={18} strokeWidth={2} />
              </button>
            </Tooltip>
          )}
          <Tooltip content={layoutButtonTitle} position="bottom">
            <button
              type="button"
              data-button-height="auto"
              data-button-width="auto"
              className={`${styles.headerIconButton} ${contentLayout === 'centered' ? styles.headerIconButtonActive : ''}`}
              onClick={toggleContentLayout}
              aria-label={contentLayout === 'centered' ? 'Переключить чат на всю ширину' : 'Переключить чат по центру'}
              aria-pressed={contentLayout === 'centered'}
            >
              {contentLayout === 'centered'
                ? <LayoutTemplate size={18} strokeWidth={2} />
                : <Monitor size={18} strokeWidth={2} />}
            </button>
          </Tooltip>
          <Tooltip content={metricsButtonTitle} position="bottom">
            <button
              type="button"
              data-button-height="auto"
              data-button-width="auto"
              className={`${styles.headerIconButton} ${showGenerationMetrics ? styles.headerIconButtonActive : ''}`}
              onClick={toggleGenerationMetrics}
              aria-label={showGenerationMetrics ? 'Скрыть метрики генерации' : 'Показать метрики генерации'}
              aria-pressed={showGenerationMetrics}
            >
              {showGenerationMetrics
                ? <Eye size={18} strokeWidth={2} />
                : <EyeOff size={18} strokeWidth={2} />}
            </button>
          </Tooltip>
          <Tooltip content="Сравнить" position="bottom">
            <span className={`${styles.headerIconButton} ${styles.headerDecorativeIcon} ${styles.wideHeaderAction}`} aria-hidden="true">
              <GitCompareArrows size={18} strokeWidth={2} />
            </span>
          </Tooltip>
          {onCreateChat && (
            <Tooltip content="Новый чат" position="bottom">
              <button
                type="button"
                data-button-height="auto"
                data-button-width="auto"
                className={`${styles.headerIconButton} ${styles.newChatButton}`}
                onClick={onCreateChat}
                aria-label="Создать новый чат"
              >
                <Plus size={19} strokeWidth={2.25} />
              </button>
            </Tooltip>
          )}
          <Tooltip content="Еще" position="bottom">
            <span className={`${styles.headerIconButton} ${styles.headerDecorativeIcon}`} aria-hidden="true">
              <MoreVertical size={19} strokeWidth={2.1} />
            </span>
          </Tooltip>
        </div>
      </header>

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
            onUpload={actions.uploadFile}
            isUploading={state.isUploading}
            selectedFileIds={state.selectedFileIds}
            onClearSelection={actions.clearFileSelection}
            layoutMode={contentLayout}
          />
        </div>
      </div>
    </div>
  );
};
