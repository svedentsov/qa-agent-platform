import React, { FC, memo, useMemo } from 'react';
import { FileText } from 'lucide-react';
import { Message } from '../../../types';
import { useThemeStore } from '../../../state/useThemeStore';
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
import { useRouter } from '../../../hooks/useRouter';
import styles from './ChatMessage.module.css';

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
      onStop: () => void;
      onSelectBranch: (childId: string) => void;
      onSendFeedback: (isHelpful: boolean) => void;
  };
  isFeedbackSending: boolean;
}

const MessageMeta: FC<{ message: Message, showMetrics: boolean, isEditing: boolean }> = ({ message, showMetrics, isEditing }) => {
    if (isEditing || message.type === 'user') return null;

    return (
        <>
            <div className={styles.metaRow} style={{display: 'flex', gap: '0.5rem', alignItems: 'center', flexWrap: 'wrap', marginTop: '0.5rem'}}>
                {message.validationReport && <ValidationBadge report={message.validationReport} />}
                {message.trustScoreReport && <TrustScoreIndicator report={message.trustScoreReport} />}
            </div>

            {message.generationStats && !message.isStreaming && showMetrics && (
                <GenerationMetrics stats={message.generationStats} />
            )}
        </>
    );
};

const PromptUsageBadges: FC<{ message: Message }> = ({ message }) => {
    const { navigate } = useRouter();
    if (message.type !== 'user' || !message.promptUsages?.length) return null;

    return (
        <div className={styles.promptUsageRow}>
            {message.promptUsages.map((usage, index) => (
                <a
                    key={`${usage.promptId}-${index}`}
                    className={styles.promptUsageBadge}
                    href={`/prompts?promptId=${usage.promptId}`}
                    aria-label={`Открыть промпт ${usage.promptName || usage.promptId}`}
                    title={usage.renderedContentHash ? `hash: ${usage.renderedContentHash}` : undefined}
                    onClick={(event) => {
                        event.preventDefault();
                        navigate(`/prompts?promptId=${usage.promptId}`);
                    }}
                >
                    <FileText size={13} />
                    <span>{usage.promptName || usage.promptId}</span>
                </a>
            ))}
        </div>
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

  const showGenerationMetrics = useThemeStore(state => state.showGenerationMetrics);
  const isUser = message.type === 'user';

  const effectiveMessage = useMemo(() => {
      if (activeStream) {
          return {
              ...message,
              text: activeStream.text || "",
              isStreaming: true
          };
      }
      return message;
  }, [message, activeStream?.text, !!activeStream]);

  return (
    <>
      <div className={`${styles.messageWrapper} ${isUser ? styles.user : styles.assistant} ${isEditing ? styles.isEditing : ''}`} tabIndex={-1}>
        <div className={styles.contentWrapper}>
          {!isUser && (
              <ThinkingThoughts message={effectiveMessage} />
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
          <PromptUsageBadges message={effectiveMessage} />
          <MessageMeta message={effectiveMessage} showMetrics={showGenerationMetrics} isEditing={isEditing} />
          {!isEditing && !isUser && (
              <Sources message={effectiveMessage} onViewSource={setViewingSource} />
          )}
          <div className={`${styles.messageMetaContainer} ${isLastInTurn || isEditing || (branchInfo && branchInfo.total > 1) ? styles.metaVisible : ''}`}>
            <div className={styles.messageActions}>
                {branchInfo && branchInfo.total > 1 && effectiveMessage.parentId && !isEditing && (
                  <BranchControls
                    current={branchInfo.current}
                    total={branchInfo.total}
                    onPrev={() => handleBranchSelection(branchInfo.siblings[branchInfo.current - 2].id)}
                    onNext={() => handleBranchSelection(branchInfo.siblings[branchInfo.current].id)}
                  />
                )}

                {!isEditing && (
                   <MessageActions
                      message={effectiveMessage}
                      isLastInTurn={isLastInTurn}
                      isFeedbackSending={isFeedbackSending}
                      onRegenerate={actions.onRegenerate}
                      onStartEdit={actions.onStartEdit}
                      onDelete={actions.onDelete}
                      onStop={actions.onStop}
                      onSendFeedback={handleFeedback}
                   />
                )}
            </div>
          </div>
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
