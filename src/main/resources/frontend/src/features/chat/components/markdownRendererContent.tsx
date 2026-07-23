import React, { FC } from 'react';
import { SourceCitation } from '../../../types';
import { sourceCitationIdentity, sourceCitationTransportStatus } from './sourceCitationIdentity';
import { TextHighlighter } from '../../../components/TextHighlighter';
import type { MarkdownRendererOptions } from './markdownRendererTypes';
import {
  decodeMarkdownText,
  getAdmonitionTitle,
  getPlainTextChildren,
  normalizeMarkdownPreviewText,
  parseAdmonitionBlock,
  parseHtmlAttribute,
  parseSafeStyle,
  sanitizeUrl,
  shouldRenderNestedMarkdown,
  stripHtmlTags,
} from './markdownRendererUtils';
import styles from './ChatMessage.module.css';

export type NestedMarkdownComponent = FC<MarkdownRendererOptions & { content: string }>;

export interface NestedMarkdownOptions extends MarkdownRendererOptions {
  NestedMarkdownComponent: NestedMarkdownComponent;
}

export const InlineCode: FC<{ children: React.ReactNode; highlightTerm: string }> = React.memo(({ children, highlightTerm }) => (
  <code>
    <TextHighlighter highlight={highlightTerm}>{children}</TextHighlighter>
  </code>
));

export const AdmonitionBlock: FC<NestedMarkdownOptions & { type: string; title?: string; children: string }> = ({
  type,
  title,
  children,
  highlightTerm,
  sources,
  onViewSource,
  NestedMarkdownComponent,
}) => {
  const normalizedType = type.toLowerCase();
  return (
    <aside className={styles.markdownAdmonition} data-type={normalizedType}>
      <div className={styles.markdownAdmonitionTitle}>
        <TextHighlighter highlight={highlightTerm}>{getAdmonitionTitle(type, title)}</TextHighlighter>
      </div>
      <NestedMarkdownComponent
        content={children}
        highlightTerm={highlightTerm}
        sources={sources}
        onViewSource={onViewSource}
      />
    </aside>
  );
};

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

  if (sourceCitationTransportStatus(source) === 'UNVERIFIED') {
    return (
      <span
        className={`${styles.citationBadge} ${styles.citationBadgeUnknown}`}
        role="status"
        aria-label="Citation ожидает канонической проверки"
        data-validation-status="unverified"
      >
        ?
      </span>
    );
  }

  const handleClick = (event: React.MouseEvent) => {
    event.preventDefault();
    event.stopPropagation();
    onViewSource?.(source);
  };
  const identity = sourceCitationIdentity(source);

  return (
    <button
      className={styles.citationBadge}
      onClick={handleClick}
      title={source.sourceName}
      aria-label={`Открыть источник ${sourceIndex! + 1}: ${source.sourceName}`}
      data-citation-id={identity.citationId}
      data-evidence-id={identity.evidenceId}
      data-source-id={identity.sourceId}
      data-version-id={identity.versionId}
      data-content-hash={identity.contentHash}
      data-chunk-id={source.chunkId}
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
      parts.push(
        <React.Fragment key={`text-${lastIndex}`}>
          {text.substring(lastIndex, match.index)}
        </React.Fragment>,
      );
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
    parts.push(
      <React.Fragment key={`text-${lastIndex}`}>
        {text.substring(lastIndex)}
      </React.Fragment>,
    );
  }

  return parts;
};

export const renderInlineText = (
  text: string,
  { highlightTerm, sources, onViewSource }: MarkdownRendererOptions,
): React.ReactNode => (
  <TextHighlighter highlight={highlightTerm}>
    {splitTextWithCitations(decodeMarkdownText(text), sources, onViewSource)}
  </TextHighlighter>
);

const renderSafeHtmlElement = (
  html: string,
  options: NestedMarkdownOptions,
  key: React.Key,
): React.ReactNode | null => {
  const normalized = html.trim();
  const detailsMatch = /^<details\b[^>]*>\s*<summary\b[^>]*>([\s\S]*?)<\/summary>([\s\S]*?)<\/details>$/i.exec(normalized);
  if (detailsMatch) {
    return (
      <details key={key} className={styles.markdownDetails}>
        <summary>{renderInlineText(stripHtmlTags(detailsMatch[1]), options)}</summary>
        <options.NestedMarkdownComponent
          content={detailsMatch[2]}
          highlightTerm={options.highlightTerm}
          sources={options.sources}
          onViewSource={options.onViewSource}
        />
      </details>
    );
  }

  const divMatch = /^<div\b([^>]*)>([\s\S]*?)<\/div>$/i.exec(normalized);
  if (divMatch) {
    const classValue = parseHtmlAttribute(divMatch[1], 'class');
    const alignValue = parseHtmlAttribute(divMatch[1], 'align');
    const isCentered = /\bcenter\b/i.test(classValue ?? '') || alignValue?.toLowerCase() === 'center';
    const htmlClassName = [
      styles.markdownHtmlBlock,
      isCentered ? styles.markdownAlignCenter : '',
    ].filter(Boolean).join(' ');

    return (
      <div
        key={key}
        className={htmlClassName}
        style={parseSafeStyle(parseHtmlAttribute(divMatch[1], 'style'))}
      >
        {renderSupportedHtmlFragments(divMatch[2], options) ?? (
          <options.NestedMarkdownComponent
            content={divMatch[2]}
            highlightTerm={options.highlightTerm}
            sources={options.sources}
            onViewSource={options.onViewSource}
          />
        )}
      </div>
    );
  }

  const imgMatch = /^<img\b([^>]*)\/?>$/i.exec(normalized);
  if (imgMatch) {
    const src = sanitizeUrl(parseHtmlAttribute(imgMatch[1], 'src'));
    if (!src) {
      return null;
    }

    return (
      <img
        key={key}
        src={src}
        alt={parseHtmlAttribute(imgMatch[1], 'alt') ?? ''}
        title={parseHtmlAttribute(imgMatch[1], 'title')}
        loading="lazy"
        decoding="async"
      />
    );
  }

  const inlineMatch = /^<(sup|sub|kbd|mark|code)\b[^>]*>([\s\S]*?)<\/\1>$/i.exec(normalized);
  if (inlineMatch) {
    const tagName = inlineMatch[1].toLowerCase();
    const content = stripHtmlTags(inlineMatch[2]);
    switch (tagName) {
      case 'sup':
        return <sup key={key}>{renderInlineText(content, options)}</sup>;
      case 'sub':
        return <sub key={key}>{renderInlineText(content, options)}</sub>;
      case 'kbd':
        return <kbd key={key}>{renderInlineText(content, options)}</kbd>;
      case 'mark':
        return <mark key={key}>{renderInlineText(content, options)}</mark>;
      case 'code':
        return <InlineCode key={key} highlightTerm={options.highlightTerm}>{content}</InlineCode>;
      default:
        return null;
    }
  }

  if (/^<br\s*\/?>$/i.test(normalized)) {
    return <br key={key} />;
  }

  return null;
};

export const renderSupportedHtmlFragments = (
  text: string,
  options: NestedMarkdownOptions,
): React.ReactNode[] | null => {
  const decoded = decodeMarkdownText(text);
  const htmlRegex = /<details\b[\s\S]*?<\/details>|<div\b[\s\S]*?<\/div>|<(?:sup|sub|kbd|mark|code)\b[\s\S]*?<\/(?:sup|sub|kbd|mark|code)>|<img\b[^>]*\/?>|<br\s*\/?>/gi;
  const fragments: React.ReactNode[] = [];
  let lastIndex = 0;
  let match: RegExpExecArray | null;

  while ((match = htmlRegex.exec(decoded)) !== null) {
    if (match.index > lastIndex) {
      const textBefore = decoded.slice(lastIndex, match.index);
      if (textBefore) {
        fragments.push(
          <React.Fragment key={`text-${lastIndex}`}>
            {renderInlineText(textBefore, options)}
          </React.Fragment>,
        );
      }
    }

    const htmlNode = renderSafeHtmlElement(match[0], options, `html-${match.index}`);
    fragments.push(htmlNode ?? renderInlineText(match[0], options));
    lastIndex = htmlRegex.lastIndex;
  }

  if (lastIndex < decoded.length) {
    fragments.push(
      <React.Fragment key={`text-${lastIndex}`}>
        {renderInlineText(decoded.slice(lastIndex), options)}
      </React.Fragment>,
    );
  }

  return fragments.length > 0 ? fragments : null;
};

export const renderParagraphChildren = (
  children: React.ReactNode,
  options: NestedMarkdownOptions,
): React.ReactNode => {
  const plainText = getPlainTextChildren(children);
  if (plainText !== null) {
    const admonition = parseAdmonitionBlock(plainText);
    if (admonition) {
      return (
        <AdmonitionBlock
          type={admonition.type}
          title={admonition.title}
          highlightTerm={options.highlightTerm}
          sources={options.sources}
          onViewSource={options.onViewSource}
          NestedMarkdownComponent={options.NestedMarkdownComponent}
        >
          {admonition.body}
        </AdmonitionBlock>
      );
    }

    const htmlFragments = renderSupportedHtmlFragments(plainText, options);
    if (htmlFragments) {
      return htmlFragments;
    }

    return renderInlineText(plainText, options);
  }

  return <TextHighlighter highlight={options.highlightTerm}>{children}</TextHighlighter>;
};

export const MarkdownTableCellContent: FC<NestedMarkdownOptions & { children: React.ReactNode }> = ({
  children,
  highlightTerm,
  sources,
  onViewSource,
  NestedMarkdownComponent,
}) => {
  const plainText = getPlainTextChildren(children);
  if (plainText !== null && shouldRenderNestedMarkdown(plainText)) {
    return (
      <NestedMarkdownComponent
        content={plainText}
        highlightTerm={highlightTerm}
        sources={sources}
        onViewSource={onViewSource}
      />
    );
  }

  return (
    <>
      {renderParagraphChildren(children, { highlightTerm, sources, onViewSource, NestedMarkdownComponent })}
    </>
  );
};
