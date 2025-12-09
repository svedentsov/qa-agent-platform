import React, { FC, useMemo } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { Message } from '../../../types';
import { CodeBlock } from './CodeBlock';
import { MessageEditor } from './MessageEditor';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { cleanLlmResponse } from '../../../utils/formatters';
import styles from './ChatMessage.module.css';

interface MessageContentProps {
  message: Message;
  isEditing: boolean;
  highlightTerm: string;
  onSave: (newContent: string) => void;
  onCancel: () => void;
}

const InlineCode: FC<{ children: React.ReactNode, highlightTerm: string }> = ({ children, highlightTerm }) => {
    return (
        <code className={styles.inlineCode}>
            <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
        </code>
    );
};

export const MessageContent: FC<MessageContentProps> = ({ message, isEditing, highlightTerm, onSave, onCancel }) => {
  const isUser = message.type === 'user';

  // Используем утилиту для очистки текста
  const displayContent = useMemo(() => {
      return isUser ? message.text : cleanLlmResponse(message.text);
  }, [message.text, isUser]);

  const markdownComponents = useMemo(() => ({
      p: ({ children }: { children?: React.ReactNode }) => (
        <p><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></p>
      ),
      li: ({ children }: { children?: React.ReactNode }) => (
        <li><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></li>
      ),
      h1: ({ children }: { children?: React.ReactNode }) => <h1><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h1>,
      h2: ({ children }: { children?: React.ReactNode }) => <h2><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h2>,
      h3: ({ children }: { children?: React.ReactNode }) => <h3><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h3>,
      code: ({ node, className, children, ...props }: any) => {
        const match = /language-(\w+)/.exec(className || '');
        return match
            ? <CodeBlock language={match[1]} highlightTerm={highlightTerm}>{String(children).replace(/\n$/, '')}</CodeBlock>
            : <InlineCode highlightTerm={highlightTerm}>{children}</InlineCode>;
      },
      table: ({ node, ...props }: any) => <table className={styles.markdownTable} {...props} />,
  }), [highlightTerm]);

  if (isEditing) {
    return <MessageEditor initialText={message.text} onSave={onSave} onCancel={onCancel} />;
  }

  const contentBubbleClass = isUser ? styles.userBubble : styles.assistantBubble;
  const errorClass = message.error ? styles.isError : '';

  return (
      <div className={`${styles.bubble} ${contentBubbleClass} ${errorClass}`}>
        <ReactMarkdown remarkPlugins={[remarkGfm]} components={markdownComponents}>
          {displayContent || (message.error ? `**Ошибка:** ${message.error}` : '')}
        </ReactMarkdown>
      </div>
  );
};
