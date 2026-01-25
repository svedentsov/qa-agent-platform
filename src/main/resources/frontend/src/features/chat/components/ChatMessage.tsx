import React, { FC, useState } from 'react';
import { Message, SourceCitation } from '../../../types';
import { useStreamingStore } from '../../../state/streamingStore';
import { useThemeStore } from '../../../state/useThemeStore';
import { MessageContent } from './MessageContent';
import { MessageActions } from './MessageActions';
import { BranchControls } from './BranchControls';
import { ThinkingThoughts } from './ThinkingThoughts';
import { Sources } from './Sources';
import { SourceViewerModal } from './SourceViewerModal';
import { TrustScoreIndicator } from './TrustScoreIndicator';
import { ValidationBadge } from './ValidationBadge';
import { GenerationMetrics } from './GenerationMetrics';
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

export const ChatMessage: FC<ChatMessageProps> = React.memo(({
  sessionId, message, isLastInTurn, branchInfo, isEditing, highlightTerm,
  onStartEdit, onCancelEdit, onRegenerate, onUpdateContent, onDelete, onStop, onSelectBranch, onSendFeedback, isFeedbackSending
}) => {
  const [viewingSource, setViewingSource] = useState<SourceCitation | null>(null);
  const isUser = message.type === 'user';
  const showGenerationMetrics = useThemeStore(state => state.showGenerationMetrics);
  const streamState = useStreamingStore(state => state.activeStreams.get(message.id));
  const liveText = streamState?.text || message.text;
  const handleSelectBranch = (newChildId: string) => {
    if (message.parentId) {
      onSelectBranch(newChildId);
    }
  };

  if (message.isStreaming && !liveText) {
    return (
        <div className={`${styles.messageWrapper} ${styles.assistant}`}>
            <ThinkingThoughts assistantMessageId={message.id} />
        </div>
    );
  }

  const liveMessage = { ...message, text: liveText };

  return (
    <>
      <div className={`${styles.messageWrapper} ${isUser ? styles.user : styles.assistant} ${isEditing ? styles.isEditing : ''}`} tabIndex={-1}>
        <div className={styles.contentWrapper}>
          <MessageContent
            message={liveMessage}
            isEditing={isEditing}
            highlightTerm={highlightTerm}
            onSave={(newContent) => onUpdateContent(message.id, newContent)}
            onCancel={onCancelEdit}
          />
          {!isEditing && !isUser && (
            <>
              {/* Блок метаданных ответа */}
              <div className={styles.metaRow} style={{display: 'flex', gap: '0.5rem', alignItems: 'center', flexWrap: 'wrap', marginTop: '0.5rem'}}>
                  {liveMessage.validationReport && <ValidationBadge report={liveMessage.validationReport} />}
                  {liveMessage.trustScoreReport && <TrustScoreIndicator report={liveMessage.trustScoreReport} />}
              </div>

              {/* Отображение метрик генерации с учетом настройки */}
              {liveMessage.generationStats && !liveMessage.isStreaming && showGenerationMetrics && (
                  <GenerationMetrics stats={liveMessage.generationStats} />
              )}

              <Sources message={liveMessage} onViewSource={setViewingSource} />
            </>
          )}
          <div className={`${styles.messageMetaContainer} ${isLastInTurn || isEditing || (branchInfo && branchInfo.total > 1) ? styles.metaVisible : ''}`}>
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
                      message={liveMessage}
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
