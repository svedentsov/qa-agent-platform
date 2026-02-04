import React, { FC, memo } from 'react';
import { Message } from '../../../types';
import { useThemeStore } from '../../../state/useThemeStore';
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

export const ChatMessage: FC<ChatMessageProps> = memo((props) => {
  const { message, isEditing, branchInfo, isLastInTurn, isFeedbackSending, actions, highlightTerm } = props;

  const {
      viewingSource,
      setViewingSource,
      handleBranchSelection,
      handleFeedback,
      handleSaveContent
  } = useMessageActions(message, actions);

  const showGenerationMetrics = useThemeStore(state => state.showGenerationMetrics);
  const isUser = message.type === 'user';

  // Logic for "thinking" state visualization
  const isThinkingOnly = message.isStreaming && (!message.text);

  if (isThinkingOnly) {
    return (
        <div className={`${styles.messageWrapper} ${styles.assistant}`}>
            <ThinkingThoughts assistantMessageId={message.id} />
        </div>
    );
  }

  return (
    <>
      <div className={`${styles.messageWrapper} ${isUser ? styles.user : styles.assistant} ${isEditing ? styles.isEditing : ''}`} tabIndex={-1}>
        <div className={styles.contentWrapper}>

          {message.attachments && message.attachments.length > 0 && (
              <MessageAttachments attachments={message.attachments} />
          )}

          <MessageContent
            message={message}
            isEditing={isEditing}
            highlightTerm={highlightTerm}
            onSave={handleSaveContent}
            onCancel={actions.onCancelEdit}
          />

          <MessageMeta message={message} showMetrics={showGenerationMetrics} isEditing={isEditing} />

          {!isEditing && !isUser && (
              <Sources message={message} onViewSource={setViewingSource} />
          )}

          <div className={`${styles.messageMetaContainer} ${isLastInTurn || isEditing || (branchInfo && branchInfo.total > 1) ? styles.metaVisible : ''}`}>
            <div className={styles.messageActions}>
                {branchInfo && branchInfo.total > 1 && message.parentId && !isEditing && (
                  <BranchControls
                    current={branchInfo.current}
                    total={branchInfo.total}
                    onPrev={() => handleBranchSelection(branchInfo.siblings[branchInfo.current - 2].id)}
                    onNext={() => handleBranchSelection(branchInfo.siblings[branchInfo.current].id)}
                  />
                )}

                {!isEditing && (
                   <MessageActions
                      message={message}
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
