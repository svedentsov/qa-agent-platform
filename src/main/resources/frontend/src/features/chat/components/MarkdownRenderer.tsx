import React, { FC, useMemo } from 'react';
import ReactMarkdown, { Components } from 'react-markdown';
import remarkGfm from 'remark-gfm';
import { MarkdownSurface, MermaidDiagram } from '../../../components/shared/atoms';
import { TextHighlighter } from '../../../components/TextHighlighter';
import { CodeBlock } from './CodeBlock';
import { MarkdownTableFrame } from './MarkdownTableFrame';
import {
  AdmonitionBlock,
  InlineCode,
  MarkdownTableCellContent,
  renderInlineText,
  renderParagraphChildren,
  renderSupportedHtmlFragments,
  type NestedMarkdownComponent,
} from './markdownRendererContent';
import type { MarkdownRendererProps } from './markdownRendererTypes';
import {
  decodeMarkdownText,
  getPlainTextChildren,
  normalizeComparisonTables,
  normalizeMarkdownPreviewText,
  parseAdmonitionBlock,
  sanitizeUrl,
  splitMarkdownSegments,
} from './markdownRendererUtils';
import styles from './ChatMessage.module.css';

const NestedMarkdown: NestedMarkdownComponent = ({
  content,
  highlightTerm,
  sources,
  onViewSource,
}) => (
  <MarkdownRenderer
    className={styles.markdownNestedSurface}
    content={normalizeMarkdownPreviewText(content)}
    highlightTerm={highlightTerm}
    sources={sources}
    onViewSource={onViewSource}
    isNested
  />
);

export const MarkdownRenderer: FC<MarkdownRendererProps> = React.memo(({
  content,
  className,
  highlightTerm = '',
  sources,
  onViewSource,
  fallbackContent = '',
  isNested = false,
}) => {
  const normalizedContent = useMemo(
    () => normalizeComparisonTables(content || fallbackContent),
    [content, fallbackContent],
  );
  const markdownSegments = useMemo(() => splitMarkdownSegments(normalizedContent), [normalizedContent]);
  const rendererOptions = useMemo(() => ({
    highlightTerm,
    sources,
    onViewSource,
    NestedMarkdownComponent: NestedMarkdown,
  }), [highlightTerm, onViewSource, sources]);

  const markdownComponents: Components = useMemo(() => ({
    p: ({ children }) => {
      const renderedChildren = renderParagraphChildren(children, rendererOptions);
      const plainText = getPlainTextChildren(children);
      if (plainText !== null && (parseAdmonitionBlock(plainText) || /^<(?:details|div)\b/i.test(normalizeMarkdownPreviewText(plainText).trim()))) {
        return <>{renderedChildren}</>;
      }

      return <p>{renderedChildren}</p>;
    },
    li: ({ children }) => <li>{renderParagraphChildren(children, rendererOptions)}</li>,
    h1: ({ children }) => <h1><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h1>,
    h2: ({ children }) => <h2><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h2>,
    h3: ({ children }) => <h3><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h3>,
    h4: ({ children }) => <h4><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h4>,
    h5: ({ children }) => <h5><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h5>,
    h6: ({ children }) => <h6><TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter></h6>,
    pre: ({ children }) => <>{children}</>,
    code: ({ className: codeClassName, children }) => {
      const codeText = decodeMarkdownText(String(children)).replace(/\n$/, '');
      const match = /language-([^\s]+)/.exec(codeClassName || '');
      if (match?.[1]?.toLowerCase() === 'mermaid') {
        return <MermaidDiagram chart={codeText} />;
      }
      if (match || codeText.includes('\n')) {
        return <CodeBlock language={match?.[1] ?? 'text'} highlightTerm={highlightTerm}>{codeText}</CodeBlock>;
      }
      return <InlineCode highlightTerm={highlightTerm}>{codeText}</InlineCode>;
    },
    table: ({ children, node, ...tableProps }) => {
      void node;
      return <MarkdownTableFrame {...tableProps}>{children}</MarkdownTableFrame>;
    },
    th: ({ children, node, ...cellProps }) => {
      void node;
      return (
        <th {...cellProps}>
          <MarkdownTableCellContent {...rendererOptions}>
            {children}
          </MarkdownTableCellContent>
        </th>
      );
    },
    td: ({ children, node, ...cellProps }) => {
      void node;
      return (
        <td {...cellProps}>
          <MarkdownTableCellContent {...rendererOptions}>
            {children}
          </MarkdownTableCellContent>
        </td>
      );
    },
    a: ({ children, href, node, ...anchorProps }) => {
      void node;
      const safeHref = sanitizeUrl(href);
      if (!safeHref) {
        return (
          <span title="Небезопасная ссылка отключена">
            <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
            {' (небезопасная ссылка)'}
          </span>
        );
      }
      const isExternal = Boolean(safeHref && /^https?:\/\//i.test(safeHref));
      return (
        <a
          {...anchorProps}
          href={safeHref}
          target={isExternal ? '_blank' : undefined}
          rel={isExternal ? 'noopener noreferrer' : undefined}
        >
          <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
        </a>
      );
    },
    img: ({ src, alt, title, node }) => {
      void node;
      const safeSrc = sanitizeUrl(src);
      if (!safeSrc) {
        return null;
      }

      return <img src={safeSrc} alt={alt ?? ''} title={title} loading="lazy" decoding="async" />;
    },
    input: ({ type, checked, node, ...inputProps }) => {
      void node;
      if (type === 'checkbox') {
        return (
          <input
            {...inputProps}
            type="checkbox"
            checked={Boolean(checked)}
            readOnly
            disabled
            className={styles.markdownTaskCheckbox}
          />
        );
      }

      return <input {...inputProps} type={type} readOnly disabled />;
    },
  }), [highlightTerm, rendererOptions]);

  return (
    <MarkdownSurface className={`${isNested ? styles.markdownNestedRoot : ''} ${className ?? ''}`.trim()}>
      {markdownSegments.map((segment, index) => {
        if (segment.type === 'html') {
          return (
            <React.Fragment key={`${segment.type}-${index}`}>
              {renderSupportedHtmlFragments(segment.content, rendererOptions) ?? renderInlineText(segment.content, rendererOptions)}
            </React.Fragment>
          );
        }

        if (segment.type === 'admonition') {
          const admonition = parseAdmonitionBlock(segment.content);
          if (admonition) {
            return (
              <AdmonitionBlock
                key={`${segment.type}-${index}`}
                type={admonition.type}
                title={admonition.title}
                highlightTerm={highlightTerm}
                sources={sources}
                onViewSource={onViewSource}
                NestedMarkdownComponent={NestedMarkdown}
              >
                {admonition.body}
              </AdmonitionBlock>
            );
          }
        }

        return (
          <ReactMarkdown key={`${segment.type}-${index}`} remarkPlugins={[remarkGfm]} components={markdownComponents}>
            {segment.content}
          </ReactMarkdown>
        );
      })}
    </MarkdownSurface>
  );
});

export default MarkdownRenderer;
