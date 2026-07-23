import React, { FC, useMemo } from 'react';
import { Message, SourceCitation } from '../../../types';
import { cleanLlmResponse } from '../../../utils/formatters';
import { MessageEditor } from './MessageEditor';
import { MarkdownRenderer } from './MarkdownRenderer';
import styles from './ChatMessage.module.css';
import chatViewStyles from '../../../components/markdown/ChatMarkdownView.module.css';

interface MessageContentProps {
  message: Message;
  isEditing: boolean;
  highlightTerm: string;
  onSave: (newContent: string) => void;
  onCancel: () => void;
  onViewSource?: (source: SourceCitation) => void;
}

export const MessageContent: FC<MessageContentProps> = React.memo(({
  message,
  isEditing,
  highlightTerm,
  onSave,
  onCancel,
  onViewSource,
}) => {
  const isUser = message.type === 'user';

  const displayContent = useMemo(() => (
    isUser ? message.text : cleanLlmResponse(message.text)
  ), [message.text, isUser]);

  if (isEditing) {
    return <MessageEditor initialText={message.text} onSave={onSave} onCancel={onCancel} />;
  }

  const contentBubbleClass = isUser
    ? `${styles.userBubble} ${chatViewStyles.userBubble}`
    : `${styles.assistantBubble} ${chatViewStyles.assistantBubble}`;
  const errorClass = message.error ? styles.isError : '';
  const bubbleClassName = `${styles.bubble} ${chatViewStyles.bubble} ${contentBubbleClass} ${errorClass}`;
  const terminalFailure = !isUser && (
    Boolean(message.error)
    || ['FAILED', 'TIMEOUT', 'PROVIDER_ERROR', 'BUDGET_EXHAUSTED', 'BLOCKED']
      .includes((message.runtimeStatus ?? '').toUpperCase())
  );
  const content = (
    <MarkdownRenderer
      className={bubbleClassName}
      content={displayContent}
      fallbackContent={message.error ? `**Ошибка:** ${message.error}` : ''}
      highlightTerm={highlightTerm}
      sources={message.sources}
      onViewSource={onViewSource}
    />
  );
  return terminalFailure ? (
    <div
      role="alert"
      aria-live="assertive"
      aria-atomic="true"
      data-assistant-terminal-alert="true"
    >
      {content}
    </div>
  ) : content;
}, (prevProps, nextProps) => (
  prevProps.message.text === nextProps.message.text
  && prevProps.message.error === nextProps.message.error
  && prevProps.message.runtimeStatus === nextProps.message.runtimeStatus
  && prevProps.isEditing === nextProps.isEditing
  && prevProps.highlightTerm === nextProps.highlightTerm
  && prevProps.message.sources === nextProps.message.sources
));
