import React, { FC, useMemo, useRef } from 'react';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { Message } from '../../../types';
import { CodeBlock } from './CodeBlock';
import { MessageEditor } from './MessageEditor';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { useSuperellipse } from '../../../hooks/useSuperellipse';
import containerStyles from '../../../components/SuperellipseContainer.module.css';
import styles from './ChatMessage.module.css';

/**
 * @interface MessageContentProps
 * @description Пропсы для компонента, отображающего содержимое сообщения.
 */
interface MessageContentProps {
  message: Message;
  isEditing: boolean;
  highlightTerm: string;
  onSave: (newContent: string) => void;
  onCancel: () => void;
}

/**
 * @description Внутренний компонент для рендеринга инлайн-кода с суперэллипсом.
 */
const InlineCode: FC<{ children: React.ReactNode, highlightTerm: string }> = ({ children, highlightTerm }) => {
    const ref = useRef<HTMLElement>(null);
    useSuperellipse(ref);
    return (
        <code ref={ref} className={`${styles.inlineCode} ${containerStyles.container}`}>
            <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
        </code>
    );
};


/**
 * Презентационный компонент, отвечающий за рендеринг содержимого сообщения.
 * @param {MessageContentProps} props - Пропсы компонента.
 * @returns {React.ReactElement}
 */
export const MessageContent: FC<MessageContentProps> = ({ message, isEditing, highlightTerm, onSave, onCancel }) => {
  const isUser = message.type === 'user';
  const bubbleRef = useRef<HTMLDivElement>(null);
  useSuperellipse(bubbleRef);

  const markdownComponents = useMemo(() => ({
      p: ({ children }: { children?: React.ReactNode }) => (
        <p><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></p>
      ),
      li: ({ children }: { children?: React.ReactNode }) => (
        <li><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></li>
      ),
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
      <div ref={bubbleRef} className={`${styles.bubble} ${contentBubbleClass} ${errorClass} ${isUser ? containerStyles.container : ''}`}>
        <ReactMarkdown remarkPlugins={[remarkGfm]} components={markdownComponents}>
          {message.text || (message.error ? `**Ошибка:** ${message.error}` : '')}
        </ReactMarkdown>
      </div>
  );
};
