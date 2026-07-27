import { FC, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  ChevronLeft,
  ChevronRight,
  Eye,
  EyeOff,
  GitCompareArrows,
  LayoutTemplate,
  Monitor,
  MoreVertical,
  PanelLeft,
  Plus,
} from 'lucide-react';
import { AppHeader } from '../../../components/containers/AppHeader';
import { NavigationItemRenameForm } from '../../../components/navigation-list';
import { Tooltip } from '../../../components/Tooltip';
import type { Message } from '../../../types';
import type { ChatBranchOption } from '../types/chatTypes';
import {
  formatGenerationDuration,
  formatTokenSpeed,
  formatTokenTotal,
  summarizeMessageGenerationStats,
} from '../utils/generationStats';
import styles from '../App.module.css';

interface ChatHeaderProps {
  headerTitle: string;
  messages: Message[];
  contentLayout: 'centered' | 'full';
  showGenerationMetrics: boolean;
  isChatSidebarOpen: boolean;
  onToggleChatSidebar?: () => void;
  onCreateChat?: () => void;
  onRenameChat?: (newName: string) => void;
  onToggleContentLayout: () => void;
  onToggleGenerationMetrics: () => void;
  branchOptions?: ChatBranchOption[];
  onSelectBranch?: (assistantMessageId: string) => void;
}

export const ChatHeader: FC<ChatHeaderProps> = ({
  headerTitle,
  messages,
  contentLayout,
  showGenerationMetrics,
  isChatSidebarOpen,
  onToggleChatSidebar,
  onCreateChat,
  onRenameChat,
  onToggleContentLayout,
  onToggleGenerationMetrics,
  branchOptions = [],
  onSelectBranch,
}) => {
  const [isRenamingTitle, setIsRenamingTitle] = useState(false);
  const [draftChatName, setDraftChatName] = useState(headerTitle);
  const [isTokenDetailsOpen, setIsTokenDetailsOpen] = useState(false);
  const tokenDetailsRef = useRef<HTMLDivElement>(null);
  const tokenSummary = useMemo(() => summarizeMessageGenerationStats(messages), [messages]);
  const formattedTokenCount = formatTokenTotal(tokenSummary.totalTokens) ?? 'нет данных';
  const formattedTokenSpeed = formatTokenSpeed(tokenSummary.tokensPerSecond) ?? 'нет данных';
  const formattedDuration = formatGenerationDuration(tokenSummary.totalDurationMs) ?? 'нет данных';
  const tokenChipLabel = formatTokenTotal(tokenSummary.totalTokens)
    ?? formatGenerationDuration(tokenSummary.totalDurationMs)
    ?? 'нет метрик';
  const layoutButtonTitle = contentLayout === 'centered' ? 'Макет: по центру' : 'Макет: на всю ширину';
  const metricsButtonTitle = showGenerationMetrics ? 'Метрики генерации: показывать' : 'Метрики генерации: скрывать';
  const messageCountLabel = `${messages.length.toLocaleString('ru-RU')} сообщений`;
  const trimmedDraftChatName = draftChatName.trim();
  const activeBranchIndex = branchOptions.findIndex(option => option.active);
  const hasBranchNavigation = branchOptions.length > 1
    && activeBranchIndex >= 0
    && Boolean(onSelectBranch);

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
    <AppHeader
      compact
      className={styles.chatHeader}
    >
      <div
        data-app-page-header-leading="true"
        className={styles.headerTitleCluster}
      >
        {onToggleChatSidebar && (
          <Tooltip content={isChatSidebarOpen ? 'Скрыть историю чатов' : 'Показать историю чатов'} position="bottom">
            <button
              type="button"
              data-button-height="auto"
              data-button-width="auto"
              className={`${styles.headerIconButton} ${styles.headerSidebarButton}`}
              onClick={onToggleChatSidebar}
              aria-label={isChatSidebarOpen ? 'Скрыть историю чатов' : 'Показать историю чатов'}
              aria-expanded={isChatSidebarOpen}
            >
              <PanelLeft size={18} strokeWidth={2} />
            </button>
          </Tooltip>
        )}
        <div className={styles.headerTitleWrap}>
          <div
            data-app-page-header-title="true"
            className={styles.headerTitleLine}
          >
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
                data-app-page-header-meta="true"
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
          <span
            data-app-page-header-meta="true"
            className={styles.headerMeta}
          >
            {messageCountLabel}
          </span>
        </div>
      </div>
      <div
        data-app-page-header-actions="true"
        className={styles.chatHeaderActions}
      >
        <Tooltip content={layoutButtonTitle} position="bottom">
          <button
            type="button"
            data-button-height="auto"
            data-button-width="auto"
            className={`${styles.headerIconButton} ${contentLayout === 'centered' ? styles.headerIconButtonActive : ''}`}
            onClick={onToggleContentLayout}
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
            onClick={onToggleGenerationMetrics}
            aria-label={showGenerationMetrics ? 'Скрыть метрики генерации' : 'Показать метрики генерации'}
            aria-pressed={showGenerationMetrics}
          >
            {showGenerationMetrics
              ? <Eye size={18} strokeWidth={2} />
              : <EyeOff size={18} strokeWidth={2} />}
          </button>
        </Tooltip>
        {hasBranchNavigation && (
          <div className={styles.headerBranchControls} aria-label="Навигация по веткам">
            <button
              type="button"
              data-button-height="auto"
              data-button-width="auto"
              className={styles.headerIconButton}
              aria-label="Предыдущая ветка"
              disabled={activeBranchIndex <= 0}
              onClick={() => onSelectBranch?.(branchOptions[activeBranchIndex - 1].assistantMessageId)}
            >
              <ChevronLeft size={17} strokeWidth={2.1} />
            </button>
            <span className={styles.headerBranchIndicator} aria-label="Активная ветка">
              <GitCompareArrows size={15} strokeWidth={2} />
              {activeBranchIndex + 1} / {branchOptions.length}
            </span>
            <button
              type="button"
              data-button-height="auto"
              data-button-width="auto"
              className={styles.headerIconButton}
              aria-label="Следующая ветка"
              disabled={activeBranchIndex >= branchOptions.length - 1}
              onClick={() => onSelectBranch?.(branchOptions[activeBranchIndex + 1].assistantMessageId)}
            >
              <ChevronRight size={17} strokeWidth={2.1} />
            </button>
          </div>
        )}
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
        <span className={styles.headerOverflowWrapper}>
          <Tooltip content="Еще" position="bottom">
            <span className={`${styles.headerIconButton} ${styles.headerDecorativeIcon}`} aria-hidden="true">
              <MoreVertical size={19} strokeWidth={2.1} />
            </span>
          </Tooltip>
        </span>
      </div>
    </AppHeader>
  );
};
