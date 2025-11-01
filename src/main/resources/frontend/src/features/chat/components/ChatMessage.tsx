import React, { FC, useState } from 'react';
import { Message, SourceCitation } from '../../types';
import { MessageContent } from './MessageContent';
import { MessageActions } from './MessageActions';
import { BranchControls } from './BranchControls';
import { ThinkingThoughts } from './ThinkingThoughts';
import { Sources } from './Sources';
import { SourceViewerModal } from './SourceViewerModal';
import { TrustScoreIndicator } from './TrustScoreIndicator';
import { InspectorToolbar } from './InspectorToolbar';
import { Timer } from 'lucide-react';
import styles from './ChatMessage.module.css';

export interface ChatMessageProps {
  sessionId: string;
  message: Message;
  isLastInTurn: boolean;
  branchInfo?: { total: number; current: number; siblings: Message[] };
  isEditing: boolean;
  highlightTerm: string;
  onStartEdit: () => void;
  onCancelEdit: () => void;
  onRegenerate: () => void;
  onUpdateContent: (messageId: string, newContent: string) => void;
  onDelete: () => void;
  onStop: () => void;
  onSelectBranch: (childId: string) => void;
  onSendFeedback: (isHelpful: boolean) => void;
  isFeedbackSending: boolean;
}

const GenerationMetadata: FC<{ durationMs?: number }> = ({ durationMs }) => {
    // ... (без изменений)
};

export const ChatMessage: FC<ChatMessageProps> = React.memo(({
  sessionId, message, isLastInTurn, branchInfo, isEditing, highlightTerm,
  onStartEdit, onCancelEdit, onRegenerate, onUpdateContent, onDelete, onStop, onSelectBranch, onSendFeedback, isFeedbackSending
}) => {
  const [viewingSource, setViewingSource] = useState<SourceCitation | null>(null);
  const isUser = message.type === 'user';

  const handleSelectBranch = (newChildId: string) => {
    if (message.parentId) {
      onSelectBranch(newChildId);
    }
  };

  if (message.isStreaming && !message.text) {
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
          {!isEditing && !isUser && <InspectorToolbar message={message} />}
          <MessageContent
            message={message}
            isEditing={isEditing}
            highlightTerm={highlightTerm}
            onSave={(newContent) => onUpdateContent(message.id, newContent)}
            onCancel={onCancelEdit}
          />
          {!isEditing && !isUser && (
            <>
              <Sources message={message} onViewSource={setViewingSource} />
              {message.trustScoreReport && <TrustScoreIndicator report={message.trustScoreReport} />}
            </>
          )}
          <div className={`${styles.messageMetaContainer} ${isLastInTurn || isEditing || (branchInfo && branchInfo.total > 1) ? styles.metaVisible : ''}`}>
            {!isUser && !isEditing && <GenerationMetadata durationMs={message.generationDurationMs} />}

            <div className={styles.messageActions}>
                {branchInfo && branchInfo.total > 1 && message.parentId && !isEditing && (
                  <BranchControls
                    current={branchInfo.current}
                    total={branchInfo.total}
                    onPrev={() => handleSelectBranch(branchInfo.siblings[branchInfo.current - 2].id)}
                    onNext={() => handleSelectBranch(branchInfo.siblings[branchInfo.current].id)}
                  />
                )}
                {!isEditing && (
                   <MessageActions
                      message={message}
                      isLastInTurn={isLastInTurn}
                      isFeedbackSending={isFeedbackSending}
                      onRegenerate={onRegenerate}
                      onStartEdit={onStartEdit}
                      onDelete={onDelete}
                      onStop={onStop}
                      onSendFeedback={onSendFeedback}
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
