import React, { FC, memo, useMemo } from 'react';
import { Message } from '../../../types';
import { useChatPreferencesStore } from '../../../state/useChatPreferencesStore';
import { useStreamingStore } from '../../../state/streamingStore';
import { MessageContent } from './MessageContent';
import { MessageActions } from './MessageActions';
import { MessageAttachments } from './MessageAttachments';
import { BranchControls } from './BranchControls';
import { ThinkingThoughts } from './ThinkingThoughts';
import { Sources } from './Sources';
import { SourceViewerModal } from './SourceViewerModal';
import { TrustScoreIndicator } from './TrustScoreIndicator';
import { ValidationBadge } from './ValidationBadge';
import { GenerationMetrics } from './GenerationMetrics';
import { useMessageActions } from '../hooks/useMessageActions';
import { formatChatMessageMetaDate, formatDateTimeFull } from '../../../utils/formatters';
import { Tooltip } from '../../../components/Tooltip';
import styles from './ChatMessage.module.css';
import chatViewStyles from '../../../components/markdown/ChatMarkdownView.module.css';

export interface ChatMessageProps {
  sessionId: string;
  message: Message;
  isLastInTurn: boolean;
  branchInfo?: { total: number; current: number; siblings: Message[] };
  isEditing: boolean;
  highlightTerm: string;
  actions: {
      onStartEdit: () => void;
      onCancelEdit: () => void;
      onRegenerate: () => void;
      onUpdateContent: (id: string, content: string) => void;
      onDelete: () => void;
      onSelectBranch: (childId: string) => void;
      onSendFeedback: (isHelpful: boolean) => void;
  };
  isFeedbackSending: boolean;
}

const MessageMeta: FC<{ message: Message, showMetrics: boolean, isEditing: boolean }> = ({ message, showMetrics, isEditing }) => {
    if (isEditing || message.type === 'user') return null;
    const hasStatusReports = Boolean(message.validationReport || message.trustScoreReport);

    return (
        <>
            {hasStatusReports && (
                <div className={styles.metaRow} style={{display: 'flex', gap: '0.5rem', alignItems: 'center', flexWrap: 'wrap', marginTop: '0.5rem'}}>
                    {message.validationReport && <ValidationBadge report={message.validationReport} />}
                    {message.trustScoreReport && <TrustScoreIndicator report={message.trustScoreReport} />}
                </div>
            )}

            {message.generationStats && !message.isStreaming && showMetrics && (
                <GenerationMetrics stats={message.generationStats} />
            )}
        </>
    );
};

export const ChatMessage: FC<ChatMessageProps> = memo((props) => {
  const { message, isEditing, branchInfo, isLastInTurn, isFeedbackSending, actions, highlightTerm } = props;
  const activeStream = useStreamingStore((state) => state.activeStreams.get(message.id));
  const {
      viewingSource,
      setViewingSource,
      handleBranchSelection,
      handleFeedback,
      handleSaveContent
  } = useMessageActions(message, actions);

  const showGenerationMetrics = useChatPreferencesStore(state => state.showGenerationMetrics);
  const isUser = message.type === 'user';

  const effectiveMessage = useMemo(() => {
      if (activeStream) {
          return {
              ...message,
              text: activeStream.text || "",
              sources: activeStream.sources ?? message.sources,
              queryFormationHistory: activeStream.queryFormationHistory ?? message.queryFormationHistory,
              finalPrompt: activeStream.finalPrompt ?? message.finalPrompt,
              trustScoreReport: activeStream.trustScoreReport ?? message.trustScoreReport,
              validationReport: activeStream.validationReport ?? message.validationReport,
              generationStats: activeStream.generationStats ?? message.generationStats,
              workflowTrace: activeStream.workflowTrace,
              error: activeStream.error ?? message.error,
              assistantOutcome: activeStream.assistantOutcome ?? message.assistantOutcome,
              errorCode: activeStream.errorCode ?? message.errorCode,
              errorDiagnosticReference: activeStream.errorDiagnosticReference ?? message.errorDiagnosticReference,
              isStreaming: true
          };
      }
      return message;
  }, [
      message,
      activeStream?.text,
      activeStream?.sources,
      activeStream?.queryFormationHistory,
      activeStream?.finalPrompt,
      activeStream?.trustScoreReport,
      activeStream?.validationReport,
      activeStream?.generationStats,
      activeStream?.workflowTrace,
      activeStream?.error,
      activeStream?.assistantOutcome,
      activeStream?.errorCode,
      activeStream?.errorDiagnosticReference,
      !!activeStream
  ]);
  const messageTimeLabel = formatChatMessageMetaDate(effectiveMessage.createdAt);
  const messageTimeTitle = messageTimeLabel ? formatDateTimeFull(effectiveMessage.createdAt) : '';
  const hasBranchControls = Boolean(branchInfo && branchInfo.total > 1 && effectiveMessage.parentId && !isEditing);
  const hasMessageActions = !isEditing && !effectiveMessage.isStreaming;
  const shouldShowTimestamp = Boolean(messageTimeLabel && (hasMessageActions || hasBranchControls || isEditing));
  const shouldShowMetaContainer = hasBranchControls || hasMessageActions || shouldShowTimestamp;

  return (
    <>
      <div
        className={`${styles.messageWrapper} ${chatViewStyles.messageWrapper} ${isUser ? `${styles.user} ${chatViewStyles.user}` : `${styles.assistant} ${chatViewStyles.assistant}`} ${isEditing ? `${styles.isEditing} ${chatViewStyles.isEditing}` : ''}`}
        tabIndex={-1}
      >
        <div className={`${styles.contentWrapper} ${chatViewStyles.contentWrapper}`}>
          {!isUser && (
              <ThinkingThoughts message={effectiveMessage} sessionId={props.sessionId} />
          )}
          {effectiveMessage.attachments && effectiveMessage.attachments.length > 0 && (
              <MessageAttachments attachments={effectiveMessage.attachments} />
          )}
          {(effectiveMessage.text !== "" || isEditing || effectiveMessage.error || effectiveMessage.isStreaming) && (
              <MessageContent
                message={effectiveMessage}
                isEditing={isEditing}
                highlightTerm={highlightTerm}
                onSave={handleSaveContent}
                onCancel={actions.onCancelEdit}
                onViewSource={setViewingSource}
              />
          )}
          <MessageMeta message={effectiveMessage} showMetrics={showGenerationMetrics} isEditing={isEditing} />
          {!isEditing && !isUser && (
              <Sources message={effectiveMessage} onViewSource={setViewingSource} />
          )}
          {shouldShowMetaContainer && (
          <div
            className={`${styles.messageMetaContainer} ${isLastInTurn || isEditing || (branchInfo && branchInfo.total > 1) ? styles.metaVisible : ''}`}
            data-chat-message-meta="true"
          >
            <div className={styles.messageActions} data-chat-message-actions="true">
                {hasBranchControls && branchInfo && (
                  <BranchControls
                    current={branchInfo.current}
                    total={branchInfo.total}
                    onPrev={() => handleBranchSelection(branchInfo.siblings[branchInfo.current - 2].id)}
                    onNext={() => handleBranchSelection(branchInfo.siblings[branchInfo.current].id)}
                  />
                )}

                {hasMessageActions && (
                   <MessageActions
                      message={effectiveMessage}
                      isLastInTurn={isLastInTurn}
                      isFeedbackSending={isFeedbackSending}
                      onRegenerate={actions.onRegenerate}
                      onStartEdit={actions.onStartEdit}
                      onDelete={actions.onDelete}
                      onSendFeedback={handleFeedback}
                   />
                )}
            </div>
            {shouldShowTimestamp && (
              <div className={styles.messageTimestampContainer} data-chat-message-meta="true">
                <Tooltip content={messageTimeTitle} position="bottom">
                  <time
                    className={styles.messageTimestamp}
                    dateTime={effectiveMessage.createdAt}
                    aria-label={`Время сообщения: ${messageTimeLabel}`}
                  >
                    {messageTimeLabel}
                  </time>
                </Tooltip>
              </div>
            )}
          </div>
          )}
        </div>
      </div>

      <SourceViewerModal
        isOpen={!!viewingSource}
        onClose={() => setViewingSource(null)}
        source={viewingSource}
      />
    </>
  );
});
