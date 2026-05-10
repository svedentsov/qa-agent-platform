import React, { FC, useMemo } from 'react';
import ReactMarkdown, { Components } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { SourceCitation } from '../../../types';
import { MarkdownSurface, MermaidDiagram } from '../../../components/shared/atoms';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { CodeBlock } from './CodeBlock';
import styles from './ChatMessage.module.css';

interface MarkdownRendererProps {
  content: string;
  className?: string;
  highlightTerm?: string;
  sources?: SourceCitation[];
  onViewSource?: (source: SourceCitation) => void;
  fallbackContent?: string;
}

const InlineCode: FC<{ children: React.ReactNode; highlightTerm: string }> = React.memo(({ children, highlightTerm }) => (
  <code>
    <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
  </code>
));

const CitationBadge: FC<{
  citationId: string;
  sources: SourceCitation[] | undefined;
  onViewSource?: (source: SourceCitation) => void;
}> = ({ citationId, sources, onViewSource }) => {
  const sourceIndex = sources?.findIndex((source) => source.chunkId === citationId);
  const source = sourceIndex !== undefined && sourceIndex !== -1 ? sources![sourceIndex] : null;

  if (!source) {
    return <span className={`${styles.citationBadge} ${styles.citationBadgeUnknown}`} title={`Источник ${citationId} не найден`}>?</span>;
  }

  const handleClick = (event: React.MouseEvent) => {
    event.preventDefault();
    event.stopPropagation();
    onViewSource?.(source);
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

const splitTextWithCitations = (
  text: string,
  sources: SourceCitation[] | undefined,
  onViewSource?: (source: SourceCitation) => void,
): React.ReactNode[] => {
  const regex = /\[\[(.*?)\]\]/g;
  const parts: React.ReactNode[] = [];
  let lastIndex = 0;
  let match;

  while ((match = regex.exec(text)) !== null) {
    if (match.index > lastIndex) {
      parts.push(text.substring(lastIndex, match.index));
    }

    const citationId = match[1];
    parts.push(
      <CitationBadge
        key={`${citationId}-${match.index}`}
        citationId={citationId}
        sources={sources}
        onViewSource={onViewSource}
      />,
    );

    lastIndex = regex.lastIndex;
  }

  if (lastIndex < text.length) {
    parts.push(text.substring(lastIndex));
  }

  return parts;
};

export const MarkdownRenderer: FC<MarkdownRendererProps> = React.memo(({
  content,
  className,
  highlightTerm = '',
  sources,
  onViewSource,
  fallbackContent = '',
}) => {
  const markdownComponents: Components = useMemo(() => ({
    p: ({ children }) => {
      const processedChildren = React.Children.map(children, (child) => {
        if (typeof child === 'string') {
          return splitTextWithCitations(child, sources, onViewSource);
        }
        return child;
      });
      return <p><TextHighlighter highlight={highlightTerm}>{processedChildren}</TextHighlighter></p>;
    },
    li: ({ children }) => {
      const processedChildren = React.Children.map(children, (child) => {
        if (typeof child === 'string') {
          return splitTextWithCitations(child, sources, onViewSource);
        }
        return child;
      });
      return <li><TextHighlighter highlight={highlightTerm}>{processedChildren}</TextHighlighter></li>;
    },
    h1: ({ children }) => <h1><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h1>,
    h2: ({ children }) => <h2><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h2>,
    h3: ({ children }) => <h3><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h3>,
    pre: ({ children }) => <>{children}</>,
    code: ({ className: codeClassName, children }) => {
      const match = /language-(\w+)/.exec(codeClassName || '');
      if (match?.[1]?.toLowerCase() === 'mermaid') {
        return <MermaidDiagram chart={String(children).replace(/\n$/, '')} />;
      }
      return match
        ? <CodeBlock language={match[1]} highlightTerm={highlightTerm}>{String(children).replace(/\n$/, '')}</CodeBlock>
        : <InlineCode highlightTerm={highlightTerm}>{children}</InlineCode>;
    },
  }), [highlightTerm, onViewSource, sources]);

  return (
    <MarkdownSurface className={className}>
      <ReactMarkdown remarkPlugins={[remarkGfm]} components={markdownComponents}>
        {content || fallbackContent}
      </ReactMarkdown>
    </MarkdownSurface>
  );
});

export default MarkdownRenderer;
