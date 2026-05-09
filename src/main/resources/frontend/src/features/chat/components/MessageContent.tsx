import React, { FC, useMemo } from 'react';
import ReactMarkdown, { Components } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { Message, SourceCitation } from '../../../types';
import { CodeBlock } from './CodeBlock';
import { MessageEditor } from './MessageEditor';
import { MarkdownSurface } from '../../../components/shared/atoms';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { cleanLlmResponse } from '../../../utils/formatters';
import styles from './ChatMessage.module.css';

interface MessageContentProps {
  message: Message;
  isEditing: boolean;
  highlightTerm: string;
  onSave: (newContent: string) => void;
  onCancel: () => void;
  onViewSource?: (source: SourceCitation) => void;
}

const InlineCode: FC<{ children: React.ReactNode, highlightTerm: string }> = React.memo(({ children, highlightTerm }) => {
    return (
        <code>
            <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
        </code>
    );
});

const CitationBadge: FC<{
    citationId: string;
    sources: SourceCitation[] | undefined;
    onViewSource?: (source: SourceCitation) => void;
}> = ({ citationId, sources, onViewSource }) => {
    const sourceIndex = sources?.findIndex(s => s.chunkId === citationId);
    const source = sourceIndex !== undefined && sourceIndex !== -1 ? sources![sourceIndex] : null;

    if (!source) {
        return <span className={`${styles.citationBadge} ${styles.citationBadgeUnknown}`} title={`Источник ${citationId} не найден`}>?</span>;
    }

    const handleClick = (e: React.MouseEvent) => {
        e.preventDefault();
        e.stopPropagation();
        if (onViewSource) {
            onViewSource(source);
        }
    };

    return (
        <button
            className={styles.citationBadge}
            onClick={handleClick}
            title={source.sourceName}
        >
            {sourceIndex! + 1}
        </button>
    );
};

// Функция для расщепления текста на части (текст + цитаты)
const splitTextWithCitations = (text: string, sources: SourceCitation[] | undefined, onViewSource?: (s: SourceCitation) => void): React.ReactNode[] => {
    // Регулярка ищет [[ID]]
    const regex = /\[\[(.*?)\]\]/g;
    const parts: React.ReactNode[] = [];
    let lastIndex = 0;
    let match;

    while ((match = regex.exec(text)) !== null) {
        // Добавляем текст до цитаты
        if (match.index > lastIndex) {
            parts.push(text.substring(lastIndex, match.index));
        }

        // Добавляем компонент цитаты
        const citationId = match[1];
        parts.push(
            <CitationBadge
                key={`${citationId}-${match.index}`}
                citationId={citationId}
                sources={sources}
                onViewSource={onViewSource}
            />
        );

        lastIndex = regex.lastIndex;
    }

    // Добавляем остаток текста
    if (lastIndex < text.length) {
        parts.push(text.substring(lastIndex));
    }

    return parts;
};

export const MessageContent: FC<MessageContentProps> = React.memo(({ message, isEditing, highlightTerm, onSave, onCancel, onViewSource }) => {
  const isUser = message.type === 'user';

  const displayContent = useMemo(() => {
      return isUser ? message.text : cleanLlmResponse(message.text);
  }, [message.text, isUser]);

  const markdownComponents: Components = useMemo(() => ({
      p: ({ children }) => {
          const processedChildren = React.Children.map(children, child => {
              if (typeof child === 'string') {
                  return splitTextWithCitations(child, message.sources, onViewSource);
              }
              return child;
          });
          return <p><TextHighlighter highlight={highlightTerm}>{processedChildren}</TextHighlighter></p>;
      },
      li: ({ children }) => {
          const processedChildren = React.Children.map(children, child => {
              if (typeof child === 'string') {
                  return splitTextWithCitations(child, message.sources, onViewSource);
              }
              return child;
          });
          return <li><TextHighlighter highlight={highlightTerm}>{processedChildren}</TextHighlighter></li>;
      },
      // Для заголовков парсинг цитат обычно не нужен, но можно добавить по аналогии
      h1: ({ children }) => <h1><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h1>,
      h2: ({ children }) => <h2><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h2>,
      h3: ({ children }) => <h3><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h3>,
      pre: ({ children }) => <>{children}</>,
      code: ({ className, children, ...props }) => {
        const match = /language-(\w+)/.exec(className || '');
        return match
            ? <CodeBlock language={match[1]} highlightTerm={highlightTerm}>{String(children).replace(/\n$/, '')}</CodeBlock>
            : <InlineCode highlightTerm={highlightTerm}>{children}</InlineCode>;
      },
  }), [highlightTerm, message.sources, onViewSource]);

  if (isEditing) {
    return <MessageEditor initialText={message.text} onSave={onSave} onCancel={onCancel} />;
  }

  const contentBubbleClass = isUser ? styles.userBubble : styles.assistantBubble;
  const errorClass = message.error ? styles.isError : '';

  return (
      <MarkdownSurface className={`${styles.bubble} ${contentBubbleClass} ${errorClass}`}>
        <ReactMarkdown remarkPlugins={[remarkGfm]} components={markdownComponents}>
          {displayContent || (message.error ? `**Ошибка:** ${message.error}` : '')}
        </ReactMarkdown>
      </MarkdownSurface>
  );
}, (prevProps, nextProps) => {
    return (
        prevProps.message.text === nextProps.message.text &&
        prevProps.message.error === nextProps.message.error &&
        prevProps.isEditing === nextProps.isEditing &&
        prevProps.highlightTerm === nextProps.highlightTerm &&
        prevProps.message.sources === nextProps.message.sources
    );
});
